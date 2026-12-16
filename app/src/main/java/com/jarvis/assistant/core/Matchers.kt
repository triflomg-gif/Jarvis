package com.jarvis.assistant.core

data class Contact(val name: String, val phone: String)

data class AppInfo(val label: String, val packageName: String)

/** Поиск контакта по фразе «маме», «Сергею Петрову», «Ане». */
object ContactMatcher {

  data class Match(val contact: Contact, val score: Int)

  fun find(query: String, contacts: List<Contact>): List<Match> {
    val qWords = TextUtil.normalize(query).split(' ').filter { it.isNotBlank() }
    if (qWords.isEmpty()) return emptyList()
    val qStems = qWords.map { TextUtil.stem(it) }
    val scored =
      contacts.mapNotNull { c ->
        val nameWords = TextUtil.normalize(c.name).split(' ').filter { it.isNotBlank() }
        if (nameWords.isEmpty()) return@mapNotNull null
        var score = 0
        for ((i, qw) in qWords.withIndex()) {
          val qs = qStems[i]
          var best = 0
          for (nw in nameWords) {
            val ns = TextUtil.stem(nw)
            best = maxOf(
              best,
              when {
                nw == qw -> 10
                ns == qs && qs.length >= 2 -> 8
                qs.length >= 3 && (nw.startsWith(qs) || ns.startsWith(qs)) -> 6
                TextUtil.translit(nw) == TextUtil.translit(qw) -> 7
                qs.length >= 4 && TextUtil.similarity(ns, qs) >= 0.75 -> 4
                else -> 0
              },
            )
          }
          score += best
        }
        if (score > 0) Match(c, score) else null
      }
    val top = scored.maxOfOrNull { it.score } ?: return emptyList()
    // Нужно совпадение по каждому слову запроса хотя бы «по основе».
    if (top < 6 * qWords.size / 2 + 2) return emptyList()
    return scored.filter { it.score == top }.distinctBy { it.contact.phone.filter(Char::isDigit) }
  }
}

/** Поиск приложения по названию: «ютуб», «яндекс такси», «телеграм». */
object AppMatcher {

  /** Народные названия → то, что ищем в названии или пакете приложения. */
  private val aliases: Map<String, List<String>> =
    mapOf(
      "ютуб" to listOf("youtube"), "ютюб" to listOf("youtube"),
      "телеграм" to listOf("telegram"), "телега" to listOf("telegram"), "телеграмм" to listOf("telegram"),
      "ватсап" to listOf("whatsapp"), "вотсап" to listOf("whatsapp"), "вацап" to listOf("whatsapp"),
      "вайбер" to listOf("viber"), "инстаграм" to listOf("instagram"), "инста" to listOf("instagram"),
      "тикток" to listOf("tiktok"), "вк" to listOf("vk", "вконтакте"), "вконтакте" to listOf("vk", "вконтакте"),
      "фейсбук" to listOf("facebook"), "твиттер" to listOf("twitter", "x"), "дискорд" to listOf("discord"),
      "хром" to listOf("chrome"), "гугл" to listOf("google"), "джимейл" to listOf("gmail"), "почта" to listOf("gmail", "mail", "почта"),
      "карты" to listOf("maps", "карты"), "гугл карты" to listOf("maps"), "навигатор" to listOf("navigator", "навигатор", "waze"),
      "вейз" to listOf("waze"), "уэйз" to listOf("waze"),
      "такси" to listOf("yandex go", "go", "taxi", "uber", "gett"), "яндекс такси" to listOf("yandex go", "taxi"),
      "яндекс го" to listOf("yandex go"), "убер" to listOf("uber"), "гетт" to listOf("gett"),
      "спотифай" to listOf("spotify"), "музыка" to listOf("music", "музыка"), "яндекс музыка" to listOf("яндекс музыка", "yandex music"),
      "камера" to listOf("camera", "камера"), "галерея" to listOf("gallery", "photos", "галерея", "фото"),
      "фото" to listOf("photos", "gallery", "фото"), "настройки" to listOf("settings", "настройки"),
      "калькулятор" to listOf("calculator", "калькулятор"), "календарь" to listOf("calendar", "календарь"),
      "часы" to listOf("clock", "часы"), "будильник" to listOf("clock", "часы"),
      "сообщения" to listOf("messages", "сообщения"), "смс" to listOf("messages", "сообщения"),
      "телефон" to listOf("phone", "dialer", "телефон"), "контакты" to listOf("contacts", "контакты"),
      "плей маркет" to listOf("play store", "play маркет", "google play"), "маркет" to listOf("play store", "play маркет"),
      "озон" to listOf("ozon"), "вайлдберриз" to listOf("wildberries"), "вб" to listOf("wildberries"),
      "алиэкспресс" to listOf("aliexpress"), "али" to listOf("aliexpress"),
      "сбер" to listOf("сбер", "sber"), "тинькофф" to listOf("т-банк", "tinkoff", "t-bank"),
      "заметки" to listOf("notes", "keep", "заметки"), "файлы" to listOf("files", "файлы"),
      "переводчик" to listOf("translate", "переводчик"), "погода" to listOf("weather", "погода"),
      "нетфликс" to listOf("netflix"), "кинопоиск" to listOf("кинопоиск", "kinopoisk"),
    )

  data class Match(val app: AppInfo, val score: Double)

  fun find(query: String, apps: List<AppInfo>): Match? = ranked(query, apps).firstOrNull()?.takeIf { it.score >= 0.62 }

  fun suggestions(query: String, apps: List<AppInfo>, n: Int = 6): List<AppInfo> = ranked(query, apps).take(n).map { it.app }

  private fun ranked(query: String, apps: List<AppInfo>): List<Match> {
    val q = TextUtil.normalize(query).removePrefix("приложение ").trim()
    if (q.isEmpty()) return emptyList()
    val targets = (aliases[q].orEmpty() + q).distinct()
    return apps
      .map { app ->
        val label = TextUtil.normalize(app.label)
        val pkg = app.packageName.lowercase()
        var best = 0.0
        for (t in targets) {
          val tl = TextUtil.translit(t)
          val score =
            when {
              label == t -> 1.0
              label.startsWith(t) && t.length >= 2 -> 0.92
              label.split(' ').any { it == t } -> 0.9
              t.length >= 4 && label.contains(t) -> 0.85
              t.length >= 4 && pkg.contains(TextUtil.compact(tl)) -> 0.8
              else -> maxOf(
                TextUtil.similarity(TextUtil.compact(label), TextUtil.compact(t)),
                TextUtil.similarity(TextUtil.compact(TextUtil.translit(label)), TextUtil.compact(tl)),
              ) * 0.9
            }
          best = maxOf(best, score)
        }
        Match(app, best)
      }
      .sortedByDescending { it.score }
  }
}
