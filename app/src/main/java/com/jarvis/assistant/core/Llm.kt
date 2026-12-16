package com.jarvis.assistant.core

/** Одна реплика диалога. */
data class Turn(val fromUser: Boolean, val text: String)

/** Запрос к «мозгу». */
data class LlmRequest(
  val system: String,
  val history: List<Turn>,
  val user: String,
  val maxOutputTokens: Int,
  val temperature: Double,
)

/**
 * Любой мозг: локальная модель на телефоне или облако.
 * Ядро не знает, какой именно мозг работает, — поэтому его легко подменить и проверить.
 */
interface Llm {
  /** Короткое название для журнала: «Gemma 4 (на телефоне)» и т.п. */
  val title: String

  /** Сгенерировать ответ. [onPartial] получает уже накопленный текст по мере генерации. */
  suspend fun generate(request: LlmRequest, onPartial: ((String) -> Unit)? = null): String

  /** Прервать текущую генерацию (кнопка «Стоп»). */
  fun cancel()
}

class LlmException(message: String, cause: Throwable? = null) : Exception(message, cause)
