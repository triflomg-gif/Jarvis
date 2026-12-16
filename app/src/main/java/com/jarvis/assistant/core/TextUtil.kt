package com.jarvis.assistant.core

import java.util.Locale

/** Работа с текстом: нормализация речи, транслит, похожесть строк. */
object TextUtil {

  private val wakeWords = listOf("джарвис", "jarvis", "джервис", "жарвис")
  private val politeWords = setOf("пожалуйста", "плиз", "please", "будь добр", "будь любезен")

  /** Нижний регистр, ё→е, без знаков препинания и лишних пробелов. */
  fun normalize(s: String): String =
    s.lowercase(Locale.ROOT)
      .replace('ё', 'е')
      .replace(Regex("[\"«»“”„!?.,;]"), " ")
      .replace(Regex("\\s+"), " ")
      .trim()

  /** Убирает обращение «Джарвис,» и «пожалуйста». */
  fun stripAddress(s: String): String {
    var t = normalize(s)
    for (w in wakeWords) {
      if (t.startsWith("$w ")) t = t.removePrefix("$w ").trim()
      if (t == w) return ""
    }
    for (p in politeWords) {
      t = t.replace(Regex("(^|\\s)${Regex.escape(p)}(\\s|$)"), " ")
    }
    return t.replace(Regex("\\s+"), " ").trim()
  }

  private val translitMap =
    mapOf(
      'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ж' to "zh",
      'з' to "z", 'и' to "i", 'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n",
      'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f",
      'х' to "h", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "sch", 'ъ' to "", 'ы' to "y",
      'ь' to "", 'э' to "e", 'ю' to "yu", 'я' to "ya",
    )

  /** Русские буквы → латиница (ютуб → yutub), чтобы сравнивать с английскими названиями. */
  fun translit(s: String): String {
    val sb = StringBuilder()
    for (c in s.lowercase(Locale.ROOT).replace('ё', 'е')) sb.append(translitMap[c] ?: c.toString())
    return sb.toString()
  }

  /** Только буквы и цифры. */
  fun compact(s: String): String = s.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

  fun levenshtein(a: String, b: String): Int {
    if (a == b) return 0
    if (a.isEmpty()) return b.length
    if (b.isEmpty()) return a.length
    var prev = IntArray(b.length + 1) { it }
    var cur = IntArray(b.length + 1)
    for (i in 1..a.length) {
      cur[0] = i
      for (j in 1..b.length) {
        val cost = if (a[i - 1] == b[j - 1]) 0 else 1
        cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
      }
      val t = prev
      prev = cur
      cur = t
    }
    return prev[b.length]
  }

  /** Похожесть 0..1. */
  fun similarity(a: String, b: String): Double {
    if (a.isEmpty() && b.isEmpty()) return 1.0
    val d = levenshtein(a, b)
    return 1.0 - d.toDouble() / maxOf(a.length, b.length)
  }

  /**
   * Грубая «основа» русского слова для падежей: «маме» → «мам», «Ане» → «ан», «Сергею» → «серге».
   * Для поиска контактов этого хватает.
   */
  fun stem(word: String): String {
    val w = normalize(word)
    if (w.length <= 2) return w
    if (w.length == 3) return if (w.last() in "аеиоуыэюяь") w.dropLast(1) else w
    val endings =
      listOf("ою", "ей", "ой", "ем", "ом", "ам", "ям", "ах", "ях", "у", "ю", "е", "и", "ы", "а", "я", "ь", "й", "о")
    for (e in endings) {
      if (w.endsWith(e) && w.length - e.length >= 2) return w.dropLast(e.length)
    }
    return w
  }

  fun truncate(s: String, max: Int): String =
    if (s.length <= max) s else s.take(max - 1).trimEnd() + "…"
}
