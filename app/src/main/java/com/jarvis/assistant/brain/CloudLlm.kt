package com.jarvis.assistant.brain

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.assistant.core.Llm
import com.jarvis.assistant.core.LlmException
import com.jarvis.assistant.core.LlmRequest
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Запасной мозг: Google Gemini через БЕСПЛАТНЫЙ ключ из Google AI Studio (без карты).
 * У бесплатного уровня есть лимит запросов в минуту, поэтому запросы идут не чаще раза в [minIntervalMs].
 */
class CloudLlm(
  private val apiKey: String,
  private val model: String,
  /** Пауза между шагами агента: бесплатный уровень разрешает ~10–15 запросов в минуту. */
  private val minIntervalMs: Long = 4_200,
) : Llm {

  override val title: String = "Gemini в облаке ($model)"

  private val mutex = Mutex()
  @Volatile private var connection: HttpURLConnection? = null
  @Volatile private var cancelled = false
  private var lastCallAt = 0L

  override suspend fun generate(request: LlmRequest, onPartial: ((String) -> Unit)?): String =
    mutex.withLock {
      cancelled = false
      var attempt = 0
      while (true) {
        attempt++
        // Разговор не ждём, шаги агента — с паузой, чтобы не упереться в лимит.
        val wait = if (request.session == "agent" || attempt > 1) lastCallAt + minIntervalMs - System.currentTimeMillis() else 0L
        if (wait > 0) delay(wait)
        if (cancelled) throw LlmException("Остановлено")
        lastCallAt = System.currentTimeMillis()
        val stream = onPartial != null
        val (code, body) = withContext(Dispatchers.IO) { post(buildBody(request), if (stream) onPartial else null) }
        if (cancelled) throw LlmException("Остановлено")
        if (code == 429 && attempt == 1) {
          // Лимит бесплатного уровня: подождём и попробуем ещё раз.
          delay(20_000)
          continue
        }
        if (code !in 200..299) throw LlmException(errorMessage(code, body))
        val text = if (stream) body else extractText(body)
        onPartial?.invoke(text)
        return@withLock text
      }
      @Suppress("UNREACHABLE_CODE") ""
    }

  override fun cancel() {
    cancelled = true
    try {
      connection?.disconnect()
    } catch (_: Exception) {}
  }

  private fun buildBody(r: LlmRequest): String {
    val contents = JsonArray()
    for (t in r.history) contents.add(content(if (t.fromUser) "user" else "model", t.text))
    contents.add(content("user", r.user))
    val root = JsonObject()
    root.add("systemInstruction", JsonObject().apply { add("parts", parts(r.system)) })
    root.add("contents", contents)
    root.add(
      "generationConfig",
      JsonObject().apply {
        addProperty("temperature", r.temperature)
        // У «думающих» моделей мысли тоже считаются в лимит, поэтому даём запас.
        addProperty("maxOutputTokens", maxOf(2048, r.maxOutputTokens))
      },
    )
    return root.toString()
  }

  private fun content(role: String, text: String) =
    JsonObject().apply {
      addProperty("role", role)
      add("parts", parts(text))
    }

  private fun parts(text: String) = JsonArray().apply { add(JsonObject().apply { addProperty("text", text) }) }

  /**
   * Запрос к Gemini. Если передан [onStream] — ответ приходит по кусочкам (SSE) и сразу показывается;
   * тогда возвращается уже склеенный текст.
   */
  private fun post(body: String, onStream: ((String) -> Unit)?): Pair<Int, String> {
    val method = if (onStream != null) "streamGenerateContent?alt=sse" else "generateContent"
    val url =
      URI.create("https://generativelanguage.googleapis.com/v1beta/models/${URLEncoder.encode(model, "UTF-8")}:$method")
        .toURL()
    val c = url.openConnection() as HttpURLConnection
    connection = c
    try {
      c.requestMethod = "POST"
      c.connectTimeout = 15_000
      c.readTimeout = 90_000
      c.doOutput = true
      c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
      c.setRequestProperty("x-goog-api-key", apiKey)
      c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
      val code = c.responseCode
      if (code in 200..299 && onStream != null) {
        val sb = StringBuilder()
        c.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
          while (true) {
            if (cancelled) break
            val line = reader.readLine() ?: break
            if (!line.startsWith("data:")) continue
            val json = line.removePrefix("data:").trim()
            if (json.isEmpty() || json == "[DONE]") continue
            val piece =
              try {
                extractText(json)
              } catch (_: LlmException) {
                ""
              }
            if (piece.isNotEmpty()) {
              sb.append(piece)
              onStream(sb.toString())
            }
          }
        }
        if (sb.isEmpty() && !cancelled) throw LlmException("Gemini вернул пустой ответ")
        return code to sb.toString()
      }
      val stream = if (code in 200..299) c.inputStream else c.errorStream
      val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
      return code to text
    } catch (e: LlmException) {
      throw e
    } catch (e: Exception) {
      if (cancelled) throw LlmException("Остановлено")
      throw LlmException("Нет связи с Gemini: ${e.message}", e, offline = true)
    } finally {
      connection = null
      c.disconnect()
    }
  }

  private fun extractText(body: String): String {
    return try {
      val root = JsonParser.parseString(body).asJsonObject
      val candidates = root.getAsJsonArray("candidates")
      if (candidates == null || candidates.size() == 0) {
        val reason = root.getAsJsonObject("promptFeedback")?.get("blockReason")?.asString
        throw LlmException(if (reason != null) "Gemini отказался отвечать ($reason)" else "Gemini вернул пустой ответ")
      }
      val parts = candidates[0].asJsonObject.getAsJsonObject("content")?.getAsJsonArray("parts")
      val sb = StringBuilder()
      parts?.forEach { p ->
        val o = p.asJsonObject
        val isThought = o.get("thought")?.asBoolean == true
        if (!isThought) o.get("text")?.asString?.let { sb.append(it) }
      }
      sb.toString()
    } catch (e: LlmException) {
      throw e
    } catch (e: Exception) {
      throw LlmException("Непонятный ответ Gemini: ${e.message}", e)
    }
  }

  private fun errorMessage(code: Int, body: String): String {
    val msg =
      try {
        JsonParser.parseString(body).asJsonObject.getAsJsonObject("error")?.get("message")?.asString
      } catch (_: Exception) {
        null
      }
    return when (code) {
      400 -> "Gemini: неверный запрос или ключ. ${msg ?: ""}".trim()
      401, 403 -> "Gemini: ключ не подходит. Проверь его в «Настройке». ${msg ?: ""}".trim()
      404 -> "Gemini: нет модели «$model». Укажи другую в «Настройке». ${msg ?: ""}".trim()
      429 -> "Gemini: исчерпан бесплатный лимит запросов, попробуй через минуту."
      else -> "Gemini: ошибка $code. ${msg ?: ""}".trim()
    }
  }
}
