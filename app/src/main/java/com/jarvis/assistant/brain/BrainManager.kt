package com.jarvis.assistant.brain

import android.content.Context
import com.jarvis.assistant.core.ActionLog
import com.jarvis.assistant.core.BrainProvider
import com.jarvis.assistant.core.Llm
import com.jarvis.assistant.core.LogKind
import com.jarvis.assistant.data.BrainMode
import com.jarvis.assistant.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class BrainStatus(val text: String, val ready: Boolean, val loading: Boolean)

/** Выбирает мозг по настройкам: Gemma на телефоне, Gemini в облаке или «авто». */
class BrainManager(
  private val context: Context,
  private val settings: Settings,
  private val models: ModelManager,
  private val log: ActionLog,
  private val scope: CoroutineScope,
) : BrainProvider {

  private val loadMutex = Mutex()
  @Volatile private var local: LocalLlm? = null
  @Volatile private var lastError: String? = null

  private val _status = MutableStateFlow(BrainStatus("Мозг не загружен", ready = false, loading = false))
  val status: StateFlow<BrainStatus> = _status.asStateFlow()

  /** Загрузить модель заранее, чтобы первая команда не ждала. */
  fun preload() {
    val cloudFirst = settings.brainMode == BrainMode.CLOUD ||
      (settings.brainMode == BrainMode.AUTO && settings.geminiKey.isNotBlank())
    if (cloudFirst || !models.isReady()) {
      refreshStatus()
      return
    }
    scope.launch { loadLocal() }
  }

  override suspend fun get(): Llm? =
    when (settings.brainMode) {
      BrainMode.LOCAL -> loadLocal()
      BrainMode.CLOUD -> cloud()
      // Авто: есть ключ — быстрое облако (без интернета — телефон); нет ключа — телефон.
      BrainMode.AUTO -> cloud()?.let { FallbackLlm(it) { loadLocal() } } ?: loadLocal()
    }

  override fun unavailableReason(): String =
    lastError
      ?: when (settings.brainMode) {
        BrainMode.CLOUD -> "Не указан ключ Gemini. Вкладка «Настройка» → «Мозг»."
        else ->
          "Модель ИИ ещё не скачана. Вкладка «Настройка» → «Мозг» → «Скачать». " +
            "Или вставь бесплатный ключ Gemini там же."
      }

  private fun cloud(): Llm? {
    val key = settings.geminiKey
    if (key.isBlank()) {
      if (settings.brainMode == BrainMode.CLOUD) lastError = null
      return null
    }
    return CloudLlm(key, settings.geminiModel)
  }

  suspend fun loadLocal(): LocalLlm? =
    loadMutex.withLock {
      local?.let { return@withLock it }
      if (!models.isReady()) {
        lastError = null
        refreshStatus()
        return@withLock null
      }
      _status.value = BrainStatus("Загружаю мозг…", ready = false, loading = true)
      val path = models.modelFile.absolutePath
      val cache = context.cacheDir.absolutePath
      val loaded =
        withContext(Dispatchers.IO) {
          var result: LocalLlm? = null
          var error: String? = null
          if (settings.useGpu && !settings.gpuCrashed) {
            settings.markGpuInit(true)
            try {
              result = LocalLlm.load(path, cache, useGpu = true, fast = settings.fastDecoding)
            } catch (e: Throwable) {
              error = e.message
            } finally {
              settings.markGpuInit(false)
            }
          }
          if (result == null) {
            try {
              result = LocalLlm.load(path, cache, useGpu = false, fast = settings.fastDecoding)
            } catch (e: Throwable) {
              error = e.message
            }
          }
          if (result == null) lastError = "Модель не запустилась: ${error ?: "неизвестная ошибка"}. " +
            "Возможно, телефону не хватает памяти — попробуй облачный мозг Gemini."
          result
        }
      local = loaded
      if (loaded != null) {
        lastError = null
        log.add(LogKind.INFO, "Мозг загружен: ${loaded.title}")
      } else {
        log.add(LogKind.ERROR, lastError ?: "Модель не запустилась")
      }
      refreshStatus()
      loaded
    }

  /** Выгрузить модель (например, после смены GPU/CPU в настройках). */
  fun unload() {
    scope.launch {
      loadMutex.withLock {
        local?.close()
        local = null
      }
      refreshStatus()
    }
  }

  fun refreshStatus() {
    val l = local
    _status.value =
      when {
        settings.brainMode != BrainMode.LOCAL && settings.geminiKey.isNotBlank() ->
          BrainStatus("Gemini · быстрый", ready = true, loading = false)
        settings.brainMode != BrainMode.CLOUD && l != null ->
          BrainStatus("Gemma 4 · ${l.backendName}${if (l.fastDecoding) "+" else ""}", ready = true, loading = false)
        lastError != null -> BrainStatus("Мозг: ошибка", ready = false, loading = false)
        models.isReady() && settings.brainMode != BrainMode.CLOUD ->
          BrainStatus("Модель готова", ready = true, loading = false)
        else -> BrainStatus("Мозг не настроен", ready = false, loading = false)
      }
  }
}
