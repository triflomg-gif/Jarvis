package com.jarvis.assistant.brain

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.ModelInfo
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingMode
import com.jarvis.assistant.core.Llm
import com.jarvis.assistant.core.LlmException
import com.jarvis.assistant.core.LlmRequest
import com.jarvis.assistant.core.Turn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Gemma 4 прямо на телефоне через Google LiteRT-LM. Бесплатно и без интернета.
 *
 * Ускорения:
 * - разговор ("chat") держится открытым: история не пересчитывается заново на каждую реплику;
 * - инструкция агента ("agent") считается один раз, а каждый шаг — копия уже посчитанного начала;
 * - MTP (ускоренная генерация), если модель её поддерживает.
 * Если какое-то ускорение не сработало на конкретном телефоне, автоматически работаем по-простому.
 */
class LocalLlm private constructor(
  private val engine: Engine,
  val backendName: String,
  val fastDecoding: Boolean,
) : Llm {

  override val title: String = "Gemma 4 на телефоне ($backendName${if (fastDecoding) ", MTP" else ""})"

  private val mutex = Mutex()
  @Volatile private var active: Conversation? = null
  @Volatile private var closed = false
  @Volatile private var cancelled = false

  // Открытый разговор
  private var chatConv: Conversation? = null
  private var chatSystem: String? = null
  private var chatTurns: List<Turn> = emptyList()

  // Посчитанная заранее инструкция агента
  private var prefixConv: Conversation? = null
  private var prefixSystem: String? = null
  private var cloneWorks = true

  private val noThinking: Map<String, Any> = mapOf("enable_thinking" to false)

  override suspend fun generate(request: LlmRequest, onPartial: ((String) -> Unit)?): String =
    mutex.withLock {
      withContext(Dispatchers.IO) {
        if (closed) throw LlmException("Модель выгружена")
        cancelled = false
        when (request.session) {
          "chat" -> {
            closePrefix() // одновременно держим только один открытый диалог
            chat(request, onPartial)
          }
          "agent" -> {
            closeChat() // память нужна агенту; разговор потом откроется заново
            agent(request, onPartial)
          }
          else -> {
            closeChat()
            oneShot(request, onPartial)
          }
        }
      }
    }

  private fun sampler(t: Double) = SamplerConfig(topK = 40, topP = 0.95, temperature = t.coerceAtLeast(0.0))

  private fun config(system: String, history: List<Turn>, temperature: Double, maxOut: Int, prefill: Boolean = false) =
    ConversationConfig(
      systemInstruction = Contents.of(system),
      initialMessages = history.map { if (it.fromUser) Message.user(it.text) else Message.model(it.text) },
      samplerConfig = sampler(temperature),
      maxOutputToken = maxOut,
      prefillPrefaceOnInit = prefill,
    )

  private suspend fun send(conv: Conversation, text: String, onPartial: ((String) -> Unit)?): String {
    active = conv
    try {
      return if (onPartial == null) {
        conv.sendMessage(text, noThinking).toString()
      } else {
        val sb = StringBuilder()
        conv.sendMessageAsync(text, noThinking).collect { chunk ->
          sb.append(chunk.toString())
          onPartial(sb.toString())
        }
        sb.toString()
      }
    } catch (e: Exception) {
      if (e is kotlinx.coroutines.CancellationException) throw e
      throw LlmException(e.message ?: "ошибка модели", e)
    } finally {
      active = null
    }
  }

  // ---------- Разговор ----------

  private suspend fun chat(r: LlmRequest, onPartial: ((String) -> Unit)?): String {
    // Открытый разговор подходит, если запрошенная история — это его последние реплики.
    val matches =
      (r.history.isEmpty() && chatTurns.isEmpty()) ||
        (r.history.isNotEmpty() && chatTurns.size >= r.history.size && chatTurns.takeLast(r.history.size) == r.history)
    val reusable = chatConv != null && chatSystem == r.system && chatTurns.size <= 16 && matches
    if (!reusable) openChat(r)
    return try {
      val answer = send(chatConv!!, r.user, onPartial)
      chatTurns = chatTurns + Turn(true, r.user) + Turn(false, answer)
      answer
    } catch (e: LlmException) {
      closeChat()
      if (!reusable || cancelled) throw e
      // Старый разговор переполнился или сломался — начинаем заново один раз.
      openChat(r)
      val answer = send(chatConv!!, r.user, onPartial)
      chatTurns = chatTurns + Turn(true, r.user) + Turn(false, answer)
      answer
    }
  }

  private fun openChat(r: LlmRequest) {
    closeChat()
    chatConv =
      try {
        engine.createConversation(config(r.system, r.history, r.temperature, r.maxOutputTokens))
      } catch (e: Exception) {
        throw LlmException("Не удалось начать диалог с моделью: ${e.message}", e)
      }
    chatSystem = r.system
    chatTurns = r.history
  }

  private fun closeChat() {
    try {
      chatConv?.close()
    } catch (_: Exception) {}
    chatConv = null
    chatSystem = null
    chatTurns = emptyList()
  }

  // ---------- Агент ----------

  private suspend fun agent(r: LlmRequest, onPartial: ((String) -> Unit)?): String {
    if (r.history.isEmpty() && cloneWorks) {
      try {
        if (prefixConv == null || prefixSystem != r.system) {
          closePrefix()
          prefixConv = engine.createConversation(config(r.system, emptyList(), r.temperature, r.maxOutputTokens, prefill = true))
          prefixSystem = r.system
        }
        val copy = prefixConv!!.clone()
        try {
          return send(copy, r.user, onPartial)
        } finally {
          try {
            copy.close()
          } catch (_: Exception) {}
        }
      } catch (e: LlmException) {
        throw e
      } catch (_: Exception) {
        // Копирование не поддерживается на этом телефоне — дальше без него.
        cloneWorks = false
        closePrefix()
      }
    }
    return oneShot(r, onPartial)
  }

  private fun closePrefix() {
    try {
      prefixConv?.close()
    } catch (_: Exception) {}
    prefixConv = null
    prefixSystem = null
  }

  // ---------- Одиночный запрос ----------

  private suspend fun oneShot(r: LlmRequest, onPartial: ((String) -> Unit)?): String {
    val conv =
      try {
        engine.createConversation(config(r.system, r.history, r.temperature, r.maxOutputTokens))
      } catch (e: Exception) {
        throw LlmException("Не удалось начать диалог с моделью: ${e.message}", e)
      }
    try {
      return send(conv, r.user, onPartial)
    } finally {
      try {
        conv.close()
      } catch (_: Exception) {}
    }
  }

  override fun cancel() {
    cancelled = true
    try {
      active?.cancelProcess()
    } catch (_: Exception) {}
  }

  fun close() {
    closed = true
    cancel()
    closeChat()
    closePrefix()
    try {
      engine.close()
    } catch (_: Exception) {}
  }

  companion object {
    /**
     * Загружает модель. Это долго (10–30 секунд), вызывать не из главного потока.
     * @param useGpu true — видеокарта телефона (быстрее), false — процессор (надёжнее).
     * @param fast включить MTP, если модель его поддерживает.
     */
    fun load(modelPath: String, cacheDir: String?, useGpu: Boolean, fast: Boolean, maxTokens: Int = 4096): LocalLlm {
      val mtp =
        fast &&
          try {
            ModelInfo.from(modelPath).use { info -> (info as? ModelInfo.Llm)?.hasSpeculativeDecodingSupport() == true }
          } catch (_: Exception) {
            false
          }
      val backend: Backend = if (useGpu) Backend.GPU() else Backend.CPU()
      val engine =
        Engine(
          EngineConfig(
            modelPath = modelPath,
            backend = backend,
            maxNumTokens = maxTokens,
            cacheDir = cacheDir,
            speculativeDecodingConfig = if (mtp) SpeculativeDecodingConfig(mode = SpeculativeDecodingMode.ON) else null,
          )
        )
      try {
        engine.initialize()
      } catch (e: Exception) {
        try {
          engine.close()
        } catch (_: Exception) {}
        if (mtp) return load(modelPath, cacheDir, useGpu, fast = false, maxTokens = maxTokens)
        throw LlmException("Модель не запустилась на ${if (useGpu) "видеокарте" else "процессоре"}: ${e.message}", e)
      }
      return LocalLlm(engine, if (useGpu) "GPU" else "CPU", mtp)
    }
  }
}
