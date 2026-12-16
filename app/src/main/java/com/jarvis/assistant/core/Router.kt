package com.jarvis.assistant.core

enum class Route { TASK, CHAT, UNSURE }

/** Быстро решает: это просьба что-то сделать на телефоне или просто вопрос. */
object Router {

  private val taskVerbs =
    listOf(
      "закажи", "заказать", "вызови", "отправь в", "открой", "запусти", "найди в", "найди на", "поищи в",
      "включи", "выключи", "поставь", "добавь", "удали", "купи", "забронируй", "оплати", "переведи деньги",
      "сохрани в", "отметь", "проложи", "построй маршрут", "поставь на паузу", "перемотай",
      "лайкни", "подпишись", "скачай", "установи", "сфотографируй", "сделай фото", "сделай скриншот",
      "ответь в", "перешли", "скинь", "зайди", "проверь в", "посмотри в", "закрой", "вернись",
    )

  private val appWords =
    listOf("телеграм", "ватсап", "вотсап", "ютуб", "такси", "яндекс", "озон", "вайлдберриз", "инстаграм",
      "тикток", "вк", "карты", "спотифай", "настройк", "гугл", "хром", "почт", "приложени", "заметк",
      "календар", "напоминани", "вайбер", "вотсап", "фото", "галере", "камер", "контакт")

  private val questionStarts =
    listOf("что ", "кто ", "как ", "почему", "зачем", "сколько", "когда", "где ", "какой", "какая", "какие",
      "какое", "расскажи", "объясни", "посоветуй", "придумай", "переведи на", "что такое", "чем ", "можно ли",
      "стоит ли", "в чем", "правда ли", "помоги", "давай поговорим", "привет", "как дела", "спасибо")

  fun classify(text: String): Route {
    val t = TextUtil.stripAddress(text)
    if (t.isEmpty()) return Route.CHAT
    // «напиши/отправь Ане что …» — сообщение человеку; «напиши стих» — просто разговор.
    val messageToSomeone = Regex("^(напиши|отправь|ответь) [^ ]+ (что|:)").containsMatchIn(t)
    val startsWithTask = taskVerbs.any { t.startsWith(it) } || messageToSomeone ||
      (Regex("^(напиши|отправь|ответь|создай|запиши|добавь) ").containsMatchIn(t) && appWords.any { t.contains(it) })
    val mentionsApp = appWords.any { t.contains(it) }
    val isQuestion = questionStarts.any { t.startsWith(it) } || text.trim().endsWith("?")
    // По умолчанию — разговор. Агент запускается, только когда явно просят что-то сделать.
    return when {
      startsWithTask && !isQuestion -> Route.TASK
      startsWithTask && mentionsApp -> Route.TASK
      mentionsApp && !isQuestion && t.split(' ').size >= 3 -> Route.TASK
      else -> Route.CHAT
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
