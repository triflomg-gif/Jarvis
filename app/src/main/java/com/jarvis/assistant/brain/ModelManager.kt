package com.jarvis.assistant.brain

import android.app.ActivityManager
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import com.jarvis.assistant.data.Settings
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class ModelState {
  object Missing : ModelState()
  data class Downloading(val done: Long, val total: Long, val paused: Boolean) : ModelState()
  data class Importing(val done: Long, val total: Long) : ModelState()
  object Ready : ModelState()
  data class Error(val message: String) : ModelState()
}

/** Скачивание и хранение файла модели Gemma 4 (2,6 ГБ). */
class ModelManager(private val context: Context, private val settings: Settings, private val scope: CoroutineScope) {

  private val dir: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "models")
  val modelFile: File = File(dir, FILE_NAME)
  private val partFile: File = File(dir, "$FILE_NAME.download")

  private val _state = MutableStateFlow<ModelState>(if (isReady()) ModelState.Ready else ModelState.Missing)
  val state: StateFlow<ModelState> = _state.asStateFlow()

  private var watcher: Job? = null

  fun isReady(): Boolean = modelFile.exists() && modelFile.length() >= MIN_BYTES

  /** Сколько оперативной памяти у телефона, в гигабайтах. */
  fun totalRamGb(): Double {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val info = ActivityManager.MemoryInfo()
    am.getMemoryInfo(info)
    return info.totalMem / 1024.0 / 1024.0 / 1024.0
  }

  /** Свободное место в папке модели, в байтах. */
  fun freeBytes(): Long {
    dir.mkdirs()
    return dir.usableSpace
  }

  /** При запуске приложения: продолжить следить за начатым скачиванием. */
  fun resume() {
    if (isReady()) {
      _state.value = ModelState.Ready
      return
    }
    if (settings.downloadId >= 0) watch(settings.downloadId)
  }

  fun startDownload() {
    if (isReady()) {
      _state.value = ModelState.Ready
      return
    }
    if (freeBytes() < EXPECTED_BYTES + 300L * 1024 * 1024) {
      _state.value = ModelState.Error("Мало места: нужно около 3 ГБ свободной памяти.")
      return
    }
    if (context.getExternalFilesDir(null) == null) {
      _state.value = ModelState.Error("Память телефона недоступна для скачивания. Попробуй «Выбрать файл».")
      return
    }
    cancelDownload()
    dir.mkdirs()
    partFile.delete()
    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val request =
      DownloadManager.Request(Uri.parse(MODEL_URL))
        .setTitle("Джарвис: модель ИИ")
        .setDescription("Gemma 4 E2B, 2,6 ГБ — скачивается один раз")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalFilesDir(context, null, "models/$FILE_NAME.download")
        .setAllowedOverMetered(true)
        .setAllowedOverRoaming(false)
    val id =
      try {
        dm.enqueue(request)
      } catch (e: Exception) {
        _state.value = ModelState.Error("Не удалось начать скачивание: ${e.message}")
        return
      }
    settings.downloadId = id
    _state.value = ModelState.Downloading(0, EXPECTED_BYTES, false)
    watch(id)
  }

  fun cancelDownload() {
    watcher?.cancel()
    watcher = null
    val id = settings.downloadId
    if (id >= 0) {
      val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
      try {
        dm.remove(id)
      } catch (_: Exception) {}
      settings.downloadId = -1
    }
    partFile.delete()
    if (!isReady()) _state.value = ModelState.Missing
  }

  private fun watch(id: Long) {
    watcher?.cancel()
    watcher =
      scope.launch(Dispatchers.IO) {
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        while (isActive) {
          val q = DownloadManager.Query().setFilterById(id)
          val cursor = dm.query(q)
          if (cursor == null || !cursor.moveToFirst()) {
            cursor?.close()
            settings.downloadId = -1
            _state.value = if (isReady()) ModelState.Ready else ModelState.Missing
            return@launch
          }
          val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
          val done = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
          val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
          val reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
          cursor.close()
          when (status) {
            DownloadManager.STATUS_SUCCESSFUL -> {
              settings.downloadId = -1
              finishFile(partFile)
              return@launch
            }
            DownloadManager.STATUS_FAILED -> {
              settings.downloadId = -1
              partFile.delete()
              _state.value = ModelState.Error("Скачивание не удалось (код $reason). Проверь интернет и попробуй ещё раз.")
              return@launch
            }
            DownloadManager.STATUS_PAUSED ->
              _state.value = ModelState.Downloading(done, if (total > 0) total else EXPECTED_BYTES, true)
            else -> _state.value = ModelState.Downloading(done, if (total > 0) total else EXPECTED_BYTES, false)
          }
          delay(1000)
        }
      }
  }

  private fun finishFile(downloaded: File) {
    if (downloaded.length() < MIN_BYTES) {
      downloaded.delete()
      _state.value = ModelState.Error("Файл скачался не полностью. Попробуй ещё раз.")
      return
    }
    modelFile.delete()
    if (!downloaded.renameTo(modelFile)) {
      _state.value = ModelState.Error("Не удалось сохранить файл модели.")
      return
    }
    _state.value = ModelState.Ready
  }

  /** Если модель скачана на компьютере: выбрать файл .litertlm на телефоне и скопировать к себе. */
  suspend fun importFrom(uri: Uri) {
    withContext(Dispatchers.IO) {
      dir.mkdirs()
      val tmp = File(dir, "$FILE_NAME.import")
      try {
        val total =
          (context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L)
            .let { if (it > 0) it else EXPECTED_BYTES }
        if (total in 1 until MIN_BYTES) {
          _state.value = ModelState.Error("Это не тот файл: нужен gemma-4-E2B-it.litertlm (2,6 ГБ).")
          return@withContext
        }
        if (freeBytes() < total + 100L * 1024 * 1024) {
          _state.value = ModelState.Error("Мало места для копирования модели.")
          return@withContext
        }
        _state.value = ModelState.Importing(0, total)
        val input = context.contentResolver.openInputStream(uri) ?: throw IllegalStateException("файл не открывается")
        input.use { ins ->
          tmp.outputStream().use { out ->
            val buf = ByteArray(1 shl 20)
            var done = 0L
            var lastReport = 0L
            while (true) {
              val n = ins.read(buf)
              if (n < 0) break
              out.write(buf, 0, n)
              done += n
              if (done - lastReport > 32L * 1024 * 1024) {
                lastReport = done
                _state.value = ModelState.Importing(done, total)
              }
            }
          }
        }
        finishFile(tmp)
      } catch (e: Exception) {
        tmp.delete()
        _state.value = ModelState.Error("Не удалось скопировать файл: ${e.message}")
      }
    }
  }

  fun delete() {
    cancelDownload()
    modelFile.delete()
    _state.value = ModelState.Missing
  }

  companion object {
    const val FILE_NAME = "gemma-4-E2B-it.litertlm"
    const val MODEL_URL =
      "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm"
    const val EXPECTED_BYTES = 2_588_147_712L
    /** Чуть меньше ожидаемого размера — защита от недокачанного файла. */
    const val MIN_BYTES = 2_400_000_000L
  }
}
