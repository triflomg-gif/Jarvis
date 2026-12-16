package com.jarvis.assistant.brain

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.jarvis.assistant.core.Llm
import com.jarvis.assistant.core.LlmException
import com.jarvis.assistant.core.LlmRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Gemma 4 прямо на телефоне через Google LiteRT-LM. Бесплатно и без интернета.
 *
 * Важно: одновременно живёт только один диалог с моделью (так надёжнее на любых телефонах),
 * поэтому все запросы идут по очереди через [mutex].
 */
class LocalLlm private constructor(
  private val engine: Engine,
  val backendName: String,
) : Llm {

  override val title: String = "Gemma 4 на телефоне ($backendName)"

  private val mutex = Mutex()
  @Volatile private var active: Conversation? = null
  @Volatile private var closed = false

  override suspend fun generate(request: LlmRequest, onPartial: ((String) -> Unit)?): String =
    mutex.withLock {
      withContext(Dispatchers.IO) {
        if (closed) throw LlmException("Модель выгружена")
        val config =
          ConversationConfig(
            systemInstruction = Contents.of(request.system),
            initialMessages =
              request.history.map { if (it.fromUser) Message.user(it.text) else Message.model(it.text) },
            samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = request.temperature.coerceAtLeast(0.0)),
            maxOutputToken = request.maxOutputTokens,
          )
        val conversation =
          try {
            engine.createConversation(config)
          } catch (e: Exception) {
            throw LlmException("Не удалось начать диалог с моделью: ${e.message}", e)
          }
        active = conversation
        try {
          // Режим «размышлений» выключаем: так быстрее (как в приложении Google по умолчанию).
          val extra: Map<String, Any> = mapOf("enable_thinking" to false)
          if (onPartial == null) {
            conversation.sendMessage(request.user, extra).toString()
          } else {
            val sb = StringBuilder()
            conversation.sendMessageAsync(request.user, extra).collect { chunk ->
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
          try {
            conversation.close()
          } catch (_: Exception) {}
        }
      }
    }

  override fun cancel() {
    try {
      active?.cancelProcess()
    } catch (_: Exception) {}
  }

  fun close() {
    closed = true
    cancel()
    try {
      engine.close()
    } catch (_: Exception) {}
  }

  companion object {
    /**
     * Загружает модель. Это долго (до 10–20 секунд), вызывать не из главного потока.
     * @param useGpu true — видеокарта телефона (быстрее), false — процессор (надёжнее).
     */
    fun load(modelPath: String, cacheDir: String?, useGpu: Boolean, maxTokens: Int = 4096): LocalLlm {
      val backend: Backend = if (useGpu) Backend.GPU() else Backend.CPU()
      val engine =
        Engine(EngineConfig(modelPath = modelPath, backend = backend, maxNumTokens = maxTokens, cacheDir = cacheDir))
      try {
        engine.initialize()
      } catch (e: Exception) {
        try {
          engine.close()
        } catch (_: Exception) {}
        throw LlmException("Модель не запустилась на ${if (useGpu) "видеокарте" else "процессоре"}: ${e.message}", e)
      }
      return LocalLlm(engine, if (useGpu) "GPU" else "CPU")
    }
  }
}
