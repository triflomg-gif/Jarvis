package com.jarvis.assistant.core

/** Команды, которые выполняются мгновенно, без ИИ. */
sealed class QuickCommand {
  data class Call(val who: String) : QuickCommand()
  data class Sms(val who: String, val text: String) : QuickCommand()
  data class Alarm(val hour: Int, val minute: Int) : QuickCommand()
  data class AlarmIn(val minutes: Int) : QuickCommand()
  data class Timer(val seconds: Int) : QuickCommand()
  data class Torch(val on: Boolean) : QuickCommand()
  data class OpenApp(val name: String) : QuickCommand()
  data class Volume(val change: VolumeChange) : QuickCommand()
  object Time : QuickCommand()
  object Date : QuickCommand()
  object Stop : QuickCommand()
  object Help : QuickCommand()
}

enum class VolumeChange { UP, DOWN, MUTE, MAX }

object QuickCommands {

  private val messengers =
    listOf("телеграм", "телеге", "телегу", "ватсап", "вотсап", "вацап", "whatsapp", "telegram", "вайбер", "viber",
      "вк", "вконтакте", "инстаграм", "директ", "дискорд", "почт", "email", "мейл", "гмейл")

  fun parse(input: String): QuickCommand? {
    val t = TextUtil.stripAddress(input)
    if (t.isEmpty()) return null

    if (t in setOf("стоп", "хватит", "отмена", "отмени", "остановись", "замолчи", "стой", "stop")) return QuickCommand.Stop
    if (Regex("^(что ты умеешь|что умеешь|помощь|help|какие команды|что ты можешь)").containsMatchIn(t)) return QuickCommand.Help

    if (Regex("(который час|сколько времени|сколько сейчас времени|время сейчас|какое время)").containsMatchIn(t) && t.length < 40) return QuickCommand.Time
    if (Regex("(какое сегодня число|какое число|какой сегодня день|какая сегодня дата|какой день недели)").containsMatchIn(t) && t.length < 40) return QuickCommand.Date

    // Фонарик
    Regex("^(включи|зажги|вруби|выключи|погаси|отключи|выруби)\\s+(фонарик|фонарь|свет на телефоне)$").find(t)?.let {
      val on = it.groupValues[1] in setOf("включи", "зажги", "вруби")
      return QuickCommand.Torch(on)
    }

    // Громкость
    when {
      Regex("^(сделай )?(погромче|громче|прибавь звук|увеличь громкость)$").matches(t) -> return QuickCommand.Volume(VolumeChange.UP)
      Regex("^(сделай )?(потише|тише|убавь звук|уменьши громкость)$").matches(t) -> return QuickCommand.Volume(VolumeChange.DOWN)
      Regex("^(выключи звук|без звука|беззвучный режим|включи беззвучный|отключи звук)$").matches(t) -> return QuickCommand.Volume(VolumeChange.MUTE)
      Regex("^(максимальная громкость|громкость на максимум|на всю громкость)$").matches(t) -> return QuickCommand.Volume(VolumeChange.MAX)
    }

    // Таймер: «таймер на 5 минут», «засеки 10 минут», «поставь таймер на полчаса»
    if (t.contains("таймер") || t.startsWith("засеки ")) {
      val rest = t.substringAfter("таймер", t.substringAfter("засеки ")).trim().removePrefix("на ").trim()
      val secs = parseDuration(rest)
      if (secs != null && secs > 0) return QuickCommand.Timer(secs)
    }

    // Будильник: «разбуди меня в 7:30», «поставь будильник на 7 утра», «будильник через 20 минут»
    if (t.contains("будильник") || t.startsWith("разбуди")) {
      if (t.contains("через ")) {
        parseDuration(t.substringAfterLast("через ").trim())?.let { s -> return QuickCommand.AlarmIn(maxOf(1, s / 60)) }
      }
      // Пробуем «на …» / «в …» с конца фразы: «на завтра на 7» → «7».
      val words = t.split(' ')
      for (i in words.indices.reversed()) {
        if (words[i] == "на" || words[i] == "в" || words[i] == "во") {
          parseClock(words.drop(i + 1).joinToString(" "))?.let { (h, mi) -> return QuickCommand.Alarm(h, mi) }
        }
      }
    }

    // Звонок
    Regex("^(позвони|набери|позвонить|звякни|сделай звонок|соедини с|вызови абонента)\\s+(.+)$").find(t)?.let { m ->
      val who = m.groupValues[2].removePrefix("на ").removePrefix("номер ").trim()
      if (who.isNotEmpty() && !who.contains("такси")) return QuickCommand.Call(who)
    }

    // СМС (мессенджеры — это уже работа агента)
    Regex("^(напиши|отправь|отправить|напиши смс|отправь смс|напиши сообщение|отправь сообщение)\\s+(смс |сообщение )?(\\S+)(?:\\s+(?:что|:)?\\s*(.*))?$").find(t)?.let { m ->
      if (messengers.none { t.contains(it) }) {
        val who = m.groupValues[3]
        val text = m.groupValues[4].trim()
        if (who.isNotEmpty() && text.isNotEmpty() && who !in setOf("в", "во", "на", "письмо", "мне")) {
          return QuickCommand.Sms(who, text)
        }
      }
    }

    // Открыть приложение: «открой ютуб». Если в команде есть ещё действие — это уже задача агенту.
    Regex("^(открой|запусти|включи)\\s+(приложение\\s+)?(.+)$").find(t)?.let { m ->
      val name = m.groupValues[3].trim()
      val words = name.split(' ')
      val hasMore = words.size > 3 || name.contains(" и ") || name.contains(" найди") || name.contains(" поставь")
      if (!hasMore && name.isNotEmpty()) return QuickCommand.OpenApp(name)
    }
    return null
  }

  private val numberWords =
    mapOf(
      "ноль" to 0, "один" to 1, "одну" to 1, "одна" to 1, "два" to 2, "две" to 2, "три" to 3, "четыре" to 4,
      "пять" to 5, "шесть" to 6, "семь" to 7, "восемь" to 8, "девять" to 9, "десять" to 10,
      "одиннадцать" to 11, "двенадцать" to 12, "тринадцать" to 13, "четырнадцать" to 14, "пятнадцать" to 15,
      "шестнадцать" to 16, "семнадцать" to 17, "восемнадцать" to 18, "девятнадцать" to 19, "двадцать" to 20,
      "тридцать" to 30, "сорок" to 40, "пятьдесят" to 50, "шестьдесят" to 60,
    )

  /** «5 минут», «пять минут», «полчаса», «1 час 20 минут», «90 секунд», «минуту» → секунды. */
  fun parseDuration(s: String): Int? {
    val t = TextUtil.normalize(s)
    if (t.isEmpty()) return null
    if (t.startsWith("полчаса")) return 30 * 60
    if (t.startsWith("полтора часа")) return 90 * 60
    if (t == "минуту" || t == "одну минуту") return 60
    if (t == "час" || t == "один час") return 3600
    var total = 0
    var found = false
    val re = Regex("(\\d+|[а-я]+(?: [а-я]+)?)\\s*(часов|часа|час|ч|минуты|минуту|минут|мин|секунды|секунду|секунд|сек)(?=\\s|$)")
    for (m in re.findAll(t)) {
      val n = toNumber(m.groupValues[1]) ?: continue
      val unit = m.groupValues[2]
      total += when {
        unit.startsWith("ч") -> n * 3600
        unit.startsWith("м") -> n * 60
        else -> n
      }
      found = true
    }
    if (found) return total
    // Просто число — считаем минутами: «таймер на 5».
    return toNumber(t)?.let { it * 60 }
  }

  private fun toNumber(s: String): Int? {
    s.trim().toIntOrNull()?.let { return it }
    val words = s.trim().split(' ')
    var sum = 0
    for (w in words) sum += numberWords[w] ?: return null
    return sum
  }

  /** «7:30», «7 30», «7 утра», «8 вечера», «семь», «19:05», «полночь» → (часы, минуты). */
  fun parseClock(s: String): Pair<Int, Int>? {
    var t = TextUtil.normalize(s)
    if (t.startsWith("полночь")) return 0 to 0
    if (t.startsWith("полдень")) return 12 to 0
    val evening = t.contains("вечера") || t.contains("дня") && !t.contains("утра")
    val night = t.contains("ночи")
    t = t.split(' ').filter { it !in setOf("утра", "вечера", "дня", "ночи", "часов", "часа", "час", "ровно", "минут", "минуты", "и") }
      .joinToString(" ").trim()
    var hour: Int
    var minute = 0
    val m = Regex("^(\\d{1,2})(?:[: .](\\d{1,2}))?$").find(t)
    if (m != null) {
      hour = m.groupValues[1].toInt()
      if (m.groupValues[2].isNotEmpty()) minute = m.groupValues[2].toInt()
    } else {
      val parts = t.split(' ')
      hour = numberWords[parts.getOrNull(0) ?: return null] ?: return null
      if (parts.size > 1) minute = toNumber(parts.drop(1).joinToString(" ")) ?: return null
    }
    if (evening && hour in 1..11) hour += 12
    if (night && hour == 12) hour = 0
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour to minute
  }

  const val HELP =
    "Я умею: звонить («позвони маме»), писать СМС, ставить будильник и таймер, включать фонарик, " +
      "менять громкость, открывать приложения. А ещё — выполнять задачи в приложениях: " +
      "«закажи такси домой», «напиши в телеграм Ане, что опоздаю», «найди в ютубе рецепт борща». " +
      "Перед оплатой, отправкой и удалением я всегда спрашиваю подтверждение. И просто отвечаю на вопросы."
}
