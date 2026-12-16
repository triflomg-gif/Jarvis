package com.jarvis.assistant.core

enum class Route { TASK, CHAT, UNSURE }

/** Быстро решает: это просьба что-то сделать на телефоне или просто вопрос. */
object Router {

  private val taskVerbs =
    listOf(
      "закажи", "заказать", "вызови", "напиши", "отправь", "открой", "запусти", "найди в", "найди на", "поищи в",
      "включи", "выключи", "поставь", "добавь", "удали", "купи", "забронируй", "оплати", "переведи деньги",
      "запиши", "сохрани", "создай", "отметь", "проложи", "построй маршрут", "поставь на паузу", "перемотай",
      "лайкни", "подпишись", "скачай", "установи", "сфотографируй", "сделай фото", "сделай скриншот",
      "ответь", "перешли", "скинь", "зайди", "проверь в", "посмотри в", "прочитай", "закрой", "вернись",
    )

  private val appWords =
    listOf("телеграм", "ватсап", "вотсап", "ютуб", "такси", "яндекс", "озон", "вайлдберриз", "инстаграм",
      "тикток", "вк", "карты", "спотифай", "настройк", "гугл", "хром", "почт", "приложени")

  private val questionStarts =
    listOf("что ", "кто ", "как ", "почему", "зачем", "сколько", "когда", "где ", "какой", "какая", "какие",
      "какое", "расскажи", "объясни", "посоветуй", "придумай", "переведи на", "что такое", "чем ", "можно ли",
      "стоит ли", "в чем", "правда ли", "помоги", "давай поговорим", "привет", "как дела", "спасибо")

  fun classify(text: String): Route {
    val t = TextUtil.stripAddress(text)
    if (t.isEmpty()) return Route.CHAT
    val startsWithTask = taskVerbs.any { t.startsWith(it) }
    val mentionsApp = appWords.any { t.contains(it) }
    val isQuestion = questionStarts.any { t.startsWith(it) } || text.trim().endsWith("?")
    return when {
      startsWithTask -> Route.TASK
      isQuestion && !mentionsApp -> Route.CHAT
      mentionsApp && !isQuestion -> Route.TASK
      else -> Route.UNSURE
    }
  }

  /** Разбор ответа модели-маршрутизатора. */
  fun parseLlmAnswer(answer: String): Route {
    val a = answer.uppercase()
    return when {
      a.contains("TASK") -> Route.TASK
      else -> Route.CHAT
    }
  }
}
