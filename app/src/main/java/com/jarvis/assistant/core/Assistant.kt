package com.jarvis.assistant.core

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** Действия телефона без ИИ. На Android — интенты и системные службы. */
interface PhoneActions {
  fun hasContactsPermission(): Boolean
  fun findContacts(query: String): List<Contact>
  fun call(phone: String): Boolean
  fun openSms(phone: String, text: String): Boolean
  fun setAlarm(hour: Int, minute: Int): Boolean
  fun setTimer(seconds: Int): Boolean
  fun torch(on: Boolean): Boolean
  fun volume(change: VolumeChange): Boolean
  fun installedApps(): List<AppInfo>
  fun launch(packageName: String): Boolean
}

enum class Mode { IDLE, THINKING, ACTING }

/** Откуда пришла команда: из окна Джарвиса или из плавающей сферы поверх другого приложения. */
enum class Source { APP, OVERLAY }

/** Экран приложения: лента сообщений, состояние сферы, озвучка, диалог подтверждения. */
interface AssistantUi {
  fun addUser(text: String)
  fun addAssistant(text: String): Long
  fun updateAssistant(id: Long, text: String)
  fun setMode(mode: Mode)
  fun speak(text: String)
  suspend fun confirm(question: String): Boolean
}

/** Откуда брать мозг (локальный или облачный) — решает Android-часть по настройкам. */
interface BrainProvider {
  suspend fun get(): Llm?
  fun unavailableReason(): String
}

/**
 * Главный «диспетчер»: команда → быстрая команда / разговор / задача агенту.
 */
class Assistant(
  private val brain: BrainProvider,
  private val phone: PhoneActions,
  private val ui: AssistantUi,
  private val log: ActionLog,
  private val agentDevice: () -> AgentDevice?,
  private val agentUi: () -> AgentUi?,
  private val userName: () -> String,
  private val now: () -> LocalDateTime = { LocalDateTime.now() },
  /** Пакет самого Джарвиса — чтобы вернуться в него после задачи. */
  private val ownPackage: String = "",
  /** Возвращать ли пользователя туда, где он был, после задачи. */
  private val returnAfterTask: () -> Boolean = { true },
) {
  private val busy = AtomicBoolean(false)
  private val chatHistory = ArrayList<Turn>()
  @Volatile private var currentAgent: AgentLoop? = null
  @Volatile private var currentLlm: Llm? = null
  @Volatile private var stopRequested = false
  private val ru: Locale = Locale.forLanguageTag("ru")

  val isBusy: Boolean get() = busy.get()

  fun stop() {
    stopRequested = true
    currentAgent?.stop()
    currentLlm?.cancel()
  }

  suspend fun handle(input: String, source: Source = Source.APP) {
    val text = input.trim()
    if (text.isEmpty()) return
    val quick = QuickCommands.parse(text)
    if (quick is QuickCommand.Stop) {
      ui.addUser(text)
      stop()
      reply("Остановил.", speak = false)
      return
    }
    if (!busy.compareAndSet(false, true)) {
      ui.addUser(text)
      reply("Секунду, я ещё занят предыдущей задачей. Скажи «стоп», чтобы прервать.", speak = false)
      return
    }
    stopRequested = false
    try {
      ui.addUser(text)
      log.add(LogKind.COMMAND, text)
      if (quick != null && runQuick(quick)) return

      val llm = brain.get()
      if (llm == null) {
        reply(brain.unavailableReason())
        return
      }
      currentLlm = llm
      when (Router.classify(text)) {
        Route.TASK -> runAgent(text, llm, source)
        else -> chat(text, llm)
      }
    } catch (e: Exception) {
      if (e is kotlinx.coroutines.CancellationException) throw e
      log.add(LogKind.ERROR, "Ошибка: ${e.message}")
      reply("Что-то пошло не так: ${e.message ?: e.javaClass.simpleName}")
    } finally {
      currentAgent = null
      currentLlm = null
      ui.setMode(Mode.IDLE)
      busy.set(false)
    }
  }

  // ---------- Быстрые команды ----------

  /** true — команда выполнена (или объяснено, почему нет); false — пусть разбирается ИИ. */
  private suspend fun runQuick(cmd: QuickCommand): Boolean {
    when (cmd) {
      QuickCommand.Time -> reply("Сейчас ${now().format(DateTimeFormatter.ofPattern("H:mm", ru))}.")
      QuickCommand.Date -> reply("Сегодня ${now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", ru))}.")
      QuickCommand.Help -> reply(QuickCommands.HELP)
      QuickCommand.Stop -> reply("Остановил.")
      is QuickCommand.Torch ->
        if (phone.torch(cmd.on)) reply(if (cmd.on) "Фонарик включён." else "Фонарик выключен.", speak = false)
        else reply("Не получилось управлять фонариком на этом телефоне.")
      is QuickCommand.Volume -> {
        val ok = phone.volume(cmd.change)
        reply(if (ok) "Готово." else "Не получилось изменить громкость.", speak = false)
      }
      is QuickCommand.Timer -> {
        if (phone.setTimer(cmd.seconds)) {
          log.add(LogKind.RESULT, "Таймер на ${formatDuration(cmd.seconds)}")
          reply("Таймер на ${formatDuration(cmd.seconds)} запущен.")
        } else reply("Не нашёл приложение «Часы», чтобы поставить таймер.")
      }
      is QuickCommand.Alarm -> setAlarm(cmd.hour, cmd.minute)
      is QuickCommand.AlarmIn -> {
        val t = now().plusMinutes(cmd.minutes.toLong())
        setAlarm(t.hour, t.minute)
      }
      is QuickCommand.Call -> call(cmd.who)
      is QuickCommand.Sms -> sms(cmd.who, cmd.text)
      is QuickCommand.OpenApp -> {
        val apps = phone.installedApps()
        val match = AppMatcher.find(cmd.name, apps)
        if (match == null) {
          // Может, это не приложение, а задача («включи музыку») — отдаём ИИ.
          return false
        }
        if (phone.launch(match.app.packageName)) {
          log.add(LogKind.RESULT, "Открыто приложение ${match.app.label}")
          reply("Открываю «${match.app.label}».", speak = false)
        } else reply("Не получилось открыть «${match.app.label}».")
      }
    }
    return true
  }

  private fun setAlarm(h: Int, m: Int) {
    val time = "%d:%02d".format(h, m)
    if (phone.setAlarm(h, m)) {
      log.add(LogKind.RESULT, "Будильник на $time")
      reply("Будильник на $time поставлен.")
    } else reply("Не нашёл приложение «Часы», чтобы поставить будильник.")
  }

  private suspend fun call(who: String) {
    val digits = who.filter { it.isDigit() || it == '+' }
    if (digits.count { it.isDigit() } >= 5) {
      if (ui.confirm("Позвонить на номер $digits?")) {
        phone.call(digits)
        log.add(LogKind.RESULT, "Звонок на $digits")
      } else reply("Хорошо, не звоню.", speak = false)
      return
    }
    if (!phone.hasContactsPermission()) {
      reply("Дай мне доступ к контактам: вкладка «Настройка» → «Контакты и звонки».")
      return
    }
    val found = ContactMatcher.find(who, phone.findContacts(who))
    if (found.isEmpty()) {
      reply("Не нашёл «$who» в контактах.")
      return
    }
    val c = found.first().contact
    val extra = if (found.size > 1) " (нашлось ещё ${found.size - 1} похожих)" else ""
    if (ui.confirm("Позвонить: ${c.name}, ${c.phone}?$extra")) {
      if (phone.call(c.phone)) log.add(LogKind.RESULT, "Звонок: ${c.name}")
      else reply("Не получилось позвонить.")
    } else reply("Хорошо, не звоню.", speak = false)
  }

  private fun sms(who: String, text: String) {
    if (!phone.hasContactsPermission()) {
      reply("Дай мне доступ к контактам: вкладка «Настройка» → «Контакты и звонки».")
      return
    }
    val found = ContactMatcher.find(who, phone.findContacts(who))
    if (found.isEmpty()) {
      reply("Не нашёл «$who» в контактах.")
      return
    }
    val c = found.first().contact
    val body = text.replaceFirstChar { it.uppercase() }
    if (phone.openSms(c.phone, body)) {
      log.add(LogKind.RESULT, "Черновик СМС для ${c.name}: $body")
      reply("Открыл СМС для ${c.name}. Проверь текст и нажми «Отправить».")
    } else reply("Не нашёл приложение для СМС.")
  }

  // ---------- Разговор ----------

  private suspend fun chat(text: String, llm: Llm) {
    ui.setMode(Mode.THINKING)
    val id = ui.addAssistant("…")
    val req =
      LlmRequest(
        system = Prompts.chatSystem(userName()),
        history = chatHistory.takeLast(8),
        user = text,
        maxOutputTokens = 600,
        temperature = 0.7,
        session = "chat",
      )
    val answer =
      try {
        llm.generate(req) { partial -> ui.updateAssistant(id, cleanForDisplay(partial)) }
      } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        if (stopRequested) {
          ui.updateAssistant(id, "Остановил.")
          return
        }
        ui.updateAssistant(id, "Мозг не ответил: ${e.message ?: "ошибка"}")
        log.add(LogKind.ERROR, "Мозг не ответил: ${e.message}")
        return
      }
    val shown = cleanForDisplay(answer).ifBlank { "…" }
    ui.updateAssistant(id, shown)
    chatHistory.add(Turn(true, text))
    // Храним ответ ровно как его вернул мозг — так мозг узнаёт свой разговор и не пересчитывает его.
    chatHistory.add(Turn(false, answer))
    while (chatHistory.size > 16) chatHistory.removeAt(0)
    if (!stopRequested) ui.speak(cleanForSpeech(shown))
  }

  // ---------- Агент ----------

  private suspend fun runAgent(task: String, llm: Llm, source: Source) {
    val device = agentDevice()
    val aui = agentUi()
    if (device == null || aui == null) {
      reply("Чтобы я мог нажимать кнопки в приложениях, включи «Джарвис — агент» в «Спецвозможностях». Вкладка «Настройка» → пункт 2.")
      return
    }
    ui.setMode(Mode.ACTING)
    reply("Выполняю: $task", speak = false)
    // Куда вернуть пользователя после задачи.
    val origin: String? =
      if (source == Source.APP) ownPackage.ifBlank { null }
      else device.currentPackage()?.takeIf { it != ownPackage }
    if (source == Source.APP) {
      // Из окна Джарвиса агент работать не может — сворачиваемся на главный экран.
      device.perform(AgentAction.Home(), ScreenSnapshot("", "", emptyList()))
    }
    val loop = AgentLoop(llm, device, aui, log)
    currentAgent = loop
    if (stopRequested) loop.stop()
    val result = loop.run(task)
    if (origin != null && returnAfterTask() && shouldReturn(task, result.status, source)) {
      device.returnTo(origin)
    }
    val prefix =
      when (result.status) {
        AgentStatus.SUCCESS -> ""
        AgentStatus.ASKED -> "Нужно уточнение: "
        AgentStatus.STOPPED -> ""
        else -> "Не получилось: "
      }
    reply(prefix + result.say)
  }

  /** «Открой ютуб…» — пользователь хочет остаться там; иначе возвращаем его обратно. */
  private fun shouldReturn(task: String, status: AgentStatus, source: Source): Boolean {
    val t = TextUtil.stripAddress(task)
    val stayVerbs = listOf("открой", "запусти", "включи", "покажи", "найди в", "найди на", "посмотри", "зайди")
    if (stayVerbs.any { t.startsWith(it) }) return false
    // Из плавающей сферы при ошибке оставляем экран как есть — видно, где застряли.
    if (source == Source.OVERLAY && status == AgentStatus.FAILED) return false
    return true
  }

  // ---------- Вспомогательное ----------

  private fun reply(text: String, speak: Boolean = true) {
    ui.addAssistant(text)
    if (speak && !stopRequested) ui.speak(cleanForSpeech(text))
  }

  private fun formatDuration(sec: Int): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return listOfNotNull(
      if (h > 0) "$h ч" else null,
      if (m > 0) "$m мин" else null,
      if (s > 0) "$s сек" else null,
    ).joinToString(" ").ifEmpty { "0 сек" }
  }

  companion object {
    fun cleanForDisplay(s: String): String =
      s.replace(Regex("<[^>]{1,20}>"), "").replace("**", "").replace(Regex("(?m)^#+\\s*"), "").trim()

    fun cleanForSpeech(s: String): String =
      cleanForDisplay(s).replace(Regex("[*_`#>|]"), " ").replace(Regex("\\s+"), " ").trim()
  }
}
