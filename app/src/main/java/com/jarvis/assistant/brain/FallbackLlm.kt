package com.jarvis.assistant.brain

import com.jarvis.assistant.core.Llm
import com.jarvis.assistant.core.LlmException
import com.jarvis.assistant.core.LlmRequest

/** Быстрое облако, а если нет интернета — мозг в телефоне. */
class FallbackLlm(
  private val primary: Llm,
  private val fallback: suspend () -> Llm?,
) : Llm {
  @Volatile private var current: Llm = primary
  @Volatile private var offlineUntil = 0L

  override val title: String
    get() = current.title

  override suspend fun generate(request: LlmRequest, onPartial: ((String) -> Unit)?): String {
    if (System.currentTimeMillis() < offlineUntil) {
      fallback()?.let {
        current = it
        return it.generate(request, onPartial)
      }
    }
    current = primary
    return try {
      primary.generate(request, onPartial)
    } catch (e: LlmException) {
      if (!e.offline) throw e
      val backup = fallback() ?: throw e
      // Минуту не пытаемся достучаться до облака, чтобы не терять время на каждом шаге.
      offlineUntil = System.currentTimeMillis() + 60_000
      current = backup
      backup.generate(request, onPartial)
    }
  }

  override fun cancel() {
    primary.cancel()
    current.cancel()
  }
}
