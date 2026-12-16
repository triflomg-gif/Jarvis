package com.jarvis.assistant.core

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import java.io.StringReader

/**
 * Маленькие модели иногда оборачивают JSON в ```json ... ``` или дописывают текст вокруг.
 * Здесь мы аккуратно вытаскиваем первый целый JSON-объект из ответа.
 */
object JsonExtract {

  fun firstObject(text: String): JsonObject? {
    val cleaned = text.replace("```json", "```").replace("```JSON", "```")
    var start = cleaned.indexOf('{')
    while (start >= 0) {
      val end = matchingBrace(cleaned, start)
      if (end > start) {
        parse(cleaned.substring(start, end + 1))?.let { return it }
      }
      start = cleaned.indexOf('{', start + 1)
    }
    return null
  }

  /** Индекс закрывающей скобки с учётом строк и экранирования, или -1. */
  private fun matchingBrace(s: String, start: Int): Int {
    var depth = 0
    var inString = false
    var escaped = false
    for (i in start until s.length) {
      val c = s[i]
      if (inString) {
        when {
          escaped -> escaped = false
          c == '\\' -> escaped = true
          c == '"' -> inString = false
        }
        continue
      }
      when (c) {
        '"' -> inString = true
        '{' -> depth++
        '}' -> {
          depth--
          if (depth == 0) return i
        }
      }
    }
    return -1
  }

  private fun parse(s: String): JsonObject? =
    try {
      val reader = JsonReader(StringReader(s))
      reader.setStrictness(Strictness.LENIENT)
      val el = JsonParser.parseReader(reader)
      if (el.isJsonObject) el.asJsonObject else null
    } catch (_: Exception) {
      null
    }

  fun JsonObject.str(key: String): String? {
    val el = get(key) ?: return null
    if (el.isJsonNull) return null
    return try {
      if (el.isJsonPrimitive) el.asString else el.toString()
    } catch (_: Exception) {
      null
    }
  }

  /** Число из 5, "5", "[5]", "#5". */
  fun JsonObject.intLike(key: String): Int? {
    val el = get(key) ?: return null
    if (el.isJsonNull) return null
    return try {
      if (el.isJsonPrimitive && el.asJsonPrimitive.isNumber) el.asDouble.toInt()
      else Regex("-?\\d+").find(el.asString)?.value?.toInt()
    } catch (_: Exception) {
      null
    }
  }
}
