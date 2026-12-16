package com.jarvis.assistant.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class BrainMode { AUTO, LOCAL, CLOUD }

/** Настройки приложения. Ключ Gemini хранится в зашифрованном хранилище. */
class Settings(context: Context) {

  private val prefs: SharedPreferences = context.getSharedPreferences("jarvis", Context.MODE_PRIVATE)

  @Suppress("DEPRECATION")
  private val secure: SharedPreferences =
    try {
      val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
      EncryptedSharedPreferences.create(
        context,
        "jarvis_secure",
        key,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
      )
    } catch (_: Exception) {
      // На редких телефонах хранилище ключей сломано — тогда обычные закрытые настройки приложения.
      context.getSharedPreferences("jarvis_secure_fallback", Context.MODE_PRIVATE)
    }

  /** Счётчик изменений — чтобы экран настроек перерисовывался. */
  private val _version = MutableStateFlow(0)
  val version: StateFlow<Int> = _version.asStateFlow()

  private fun changed() {
    _version.value = _version.value + 1
  }

  var brainMode: BrainMode
    get() = runCatching { BrainMode.valueOf(prefs.getString("brain_mode", BrainMode.AUTO.name)!!) }.getOrDefault(BrainMode.AUTO)
    set(v) {
      prefs.edit().putString("brain_mode", v.name).apply()
      changed()
    }

  var useGpu: Boolean
    get() = prefs.getBoolean("use_gpu", true)
    set(v) {
      prefs.edit().putBoolean("use_gpu", v).putBoolean("gpu_crashed", false).apply()
      changed()
    }

  /** Если прошлый запуск упал при загрузке на видеокарте — дальше грузим на процессоре. */
  val gpuCrashed: Boolean
    get() = prefs.getBoolean("gpu_crashed", false)

  /** Ставится перед загрузкой на GPU и снимается после. Синхронно (commit), чтобы пережить падение. */
  fun markGpuInit(inProgress: Boolean) {
    prefs.edit().putBoolean("gpu_init", inProgress).commit()
  }

  /** Вызывается при старте: если флаг остался — значит, упали во время загрузки на GPU. */
  fun detectGpuCrash() {
    if (prefs.getBoolean("gpu_init", false)) {
      prefs.edit().putBoolean("gpu_init", false).putBoolean("gpu_crashed", true).commit()
    }
  }

  var geminiKey: String
    get() = secure.getString("gemini_key", "") ?: ""
    set(v) {
      secure.edit().putString("gemini_key", v.trim()).apply()
      changed()
    }

  var geminiModel: String
    get() = prefs.getString("gemini_model", DEFAULT_GEMINI_MODEL) ?: DEFAULT_GEMINI_MODEL
    set(v) {
      prefs.edit().putString("gemini_model", v.trim().ifEmpty { DEFAULT_GEMINI_MODEL }).apply()
      changed()
    }

  var speakReplies: Boolean
    get() = prefs.getBoolean("speak", true)
    set(v) {
      prefs.edit().putBoolean("speak", v).apply()
      changed()
    }

  var listenOnOpen: Boolean
    get() = prefs.getBoolean("listen_on_open", false)
    set(v) {
      prefs.edit().putBoolean("listen_on_open", v).apply()
      changed()
    }

  var preloadModel: Boolean
    get() = prefs.getBoolean("preload", true)
    set(v) {
      prefs.edit().putBoolean("preload", v).apply()
      changed()
    }

  /** MTP — ускоренная генерация на телефоне. */
  var fastDecoding: Boolean
    get() = prefs.getBoolean("fast_decoding", true)
    set(v) {
      prefs.edit().putBoolean("fast_decoding", v).apply()
      changed()
    }

  /** Плавающая сфера поверх других приложений. */
  var floatingBubble: Boolean
    get() = prefs.getBoolean("bubble", true)
    set(v) {
      prefs.edit().putBoolean("bubble", v).apply()
      changed()
    }

  var bubbleY: Int
    get() = prefs.getInt("bubble_y", -1)
    set(v) {
      prefs.edit().putInt("bubble_y", v).apply()
    }

  var bubbleRight: Boolean
    get() = prefs.getBoolean("bubble_right", true)
    set(v) {
      prefs.edit().putBoolean("bubble_right", v).apply()
    }

  /** После задачи вернуть туда, где был пользователь. */
  var returnAfterTask: Boolean
    get() = prefs.getBoolean("return_after", true)
    set(v) {
      prefs.edit().putBoolean("return_after", v).apply()
      changed()
    }

  var userName: String
    get() = prefs.getString("user_name", "") ?: ""
    set(v) {
      prefs.edit().putString("user_name", v.trim()).apply()
      changed()
    }

  var downloadId: Long
    get() = prefs.getLong("download_id", -1L)
    set(v) {
      prefs.edit().putLong("download_id", v).apply()
    }

  companion object {
    const val DEFAULT_GEMINI_MODEL = "gemini-flash-latest"
  }
}
