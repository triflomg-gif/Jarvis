package com.jarvis.assistant.core

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LogKind { COMMAND, ACTION, CONFIRM, RESULT, ERROR, INFO }

data class LogEntry(val time: Long, val kind: LogKind, val text: String)

/** Журнал всего, что сделал Джарвис. Хранится в файле на телефоне, последние 500 записей. */
class ActionLog(private val file: File?, private val clock: () -> Long = { System.currentTimeMillis() }) {

  private val gson = Gson()
  private val lock = Any()
  private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
  val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

  init {
    _entries.value = load()
  }

  fun add(kind: LogKind, text: String) {
    synchronized(lock) {
      val next = (_entries.value + LogEntry(clock(), kind, text)).takeLast(MAX)
      _entries.value = next
      save(next)
    }
  }

  fun clear() {
    synchronized(lock) {
      _entries.value = emptyList()
      save(emptyList())
    }
  }

  private fun load(): List<LogEntry> {
    val f = file ?: return emptyList()
    return try {
      if (!f.exists()) return emptyList()
      val type = object : TypeToken<List<LogEntry>>() {}.type
      val list: List<LogEntry>? = gson.fromJson(f.readText(), type)
      // Gson может оставить null в полях при битом файле — отбрасываем такие записи.
      list.orEmpty().filter {
        @Suppress("SENSELESS_COMPARISON")
        it != null && it.kind != null && it.text != null
      }
    } catch (_: Exception) {
      emptyList()
    }
  }

  private fun save(list: List<LogEntry>) {
    val f = file ?: return
    try {
      f.parentFile?.mkdirs()
      val tmp = File(f.path + ".tmp")
      tmp.writeText(gson.toJson(list))
      if (!tmp.renameTo(f)) {
        f.writeText(gson.toJson(list))
        tmp.delete()
      }
    } catch (_: Exception) {
      // Журнал не должен ломать работу ассистента.
    }
  }

  companion object {
    const val MAX = 500
  }
}
