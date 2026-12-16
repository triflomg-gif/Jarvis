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
  /**
   * Подсказка мозгу для ускорения: "chat" — продолжение того же разговора (можно не пересчитывать историю),
   * "agent" — одинаковая инструкция на каждом шаге (её можно посчитать один раз).
   */
  val session: String? = null,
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

/** [offline] — нет связи с интернетом: можно переключиться на мозг в телефоне. */
class LlmException(message: String, cause: Throwable? = null, val offline: Boolean = false) : Exception(message, cause)
