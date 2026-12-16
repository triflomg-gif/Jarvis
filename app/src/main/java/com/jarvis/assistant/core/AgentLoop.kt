package com.jarvis.assistant.core

import kotlinx.coroutines.delay

/** То, чем агент управляет: экран телефона. На Android это служба спецвозможностей. */
interface AgentDevice {
  /** Текущий экран или null, если спецвозможности выключены. */
  suspend fun snapshot(): ScreenSnapshot?

  /** Выполнить действие. Для open_app — открыть приложение по названию. */
  suspend fun perform(action: AgentAction, screen: ScreenSnapshot): ActionOutcome

  /** Подождать, пока экран перестанет меняться после действия. */
  suspend fun waitForSettle()

  /** Пакет приложения на экране сейчас (чтобы потом вернуть туда пользователя). */
  suspend fun currentPackage(): String? = null

  /** Вернуть пользователя в приложение, где он был. */
  suspend fun returnTo(packageName: String): Boolean = false
}

data class ActionOutcome(val ok: Boolean, val message: String = "")

/** Связь агента с человеком: статус на экране и окно «Подтвердить / Стоп». */
interface AgentUi {
  fun status(text: String)

  /** true — пользователь нажал «Подтвердить»; false — «Стоп» или не ответил. */
  suspend fun confirm(question: String): Boolean

  /** Агент закончил: убрать статус с экрана, показать итог. */
  fun finished(result: String) {}
}

enum class AgentStatus { SUCCESS, FAILED, ASKED, STOPPED, BLOCKED }

data class AgentResult(val status: AgentStatus, val say: String, val steps: Int)

/**
 * Цикл агента: посмотреть на экран → спросить мозг → проверить безопасность → сделать → проверить результат.
 * Здесь же защита от зацикливания, лимиты по шагам и времени.
 */
class AgentLoop(
  private val llm: Llm,
  private val device: AgentDevice,
  private val ui: AgentUi,
  private val log: ActionLog,
  private val maxSteps: Int = 25,
  private val timeLimitMs: Long = 5 * 60_000L,
  private val clock: () -> Long = { System.currentTimeMillis() },
) {
  @Volatile private var stopRequested = false

  /** Кнопка «Стоп»: прерывает и думающую модель, и цикл. */
  fun stop() {
    stopRequested = true
    llm.cancel()
  }

  suspend fun run(task: String): AgentResult {
    val started = clock()
    val history = ArrayList<String>()
    var note: String? = null
    var unchangedInRow = 0
    var badReplies = 0
    var lastActionKey: String? = null
    var screen: ScreenSnapshot? = null

    log.add(LogKind.COMMAND, "Задача агенту: $task")

    for (step in 1..maxSteps) {
      if (stopRequested) return finish(AgentStatus.STOPPED, "Остановил.", step - 1)
      if (clock() - started > timeLimitMs) {
        return finish(AgentStatus.FAILED, "Слишком долго, остановился. Попробуй разбить задачу на части.", step - 1)
      }

      if (screen == null) {
        device.waitForSettle()
        screen = device.snapshot()
      }
      val current = screen ?: return finish(AgentStatus.FAILED, "Не вижу экран: включи Джарвиса в «Спецвозможностях».", step - 1)
      screen = null

      ui.status("Шаг $step · думаю…")
      val prompt = Prompts.agentStep(task, step, maxSteps, history, current, note)
      note = null

      val parsed: ParseResult =
        try {
          askModel(prompt)
        } catch (e: Exception) {
          if (stopRequested) return finish(AgentStatus.STOPPED, "Остановил.", step - 1)
          log.add(LogKind.ERROR, "Мозг не ответил: ${e.message}")
          return finish(AgentStatus.FAILED, "Мозг не ответил: ${e.message ?: "ошибка"}", step - 1)
        }
      if (stopRequested) return finish(AgentStatus.STOPPED, "Остановил.", step - 1)

      val action =
        when (parsed) {
          is ParseResult.Error -> {
            badReplies++
            history.add("$step. (your reply was invalid: ${parsed.reason})")
            log.add(LogKind.ERROR, "Непонятный ответ модели: ${parsed.reason}")
            if (badReplies >= 3) return finish(AgentStatus.FAILED, "Модель трижды ответила непонятно, остановился.", step)
            screen = current
            continue
          }
          is ParseResult.Ok -> parsed.action
        }

      when (action) {
        is AgentAction.Done -> return finish(AgentStatus.SUCCESS, action.say, step)
        is AgentAction.Fail -> return finish(AgentStatus.FAILED, action.say, step)
        is AgentAction.Ask -> return finish(AgentStatus.ASKED, action.say, step)
        else -> {}
      }

      // Проверка: такой элемент вообще есть на экране?
      val targetId =
        when (action) {
          is AgentAction.Tap -> action.id
          is AgentAction.Type -> action.id
          is AgentAction.Enter -> action.id
          is AgentAction.Scroll -> action.id
          else -> null
        }
      val target = targetId?.let { current.byId(it) }
      if (targetId != null && target == null) {
        history.add("$step. ${action.short()} -> ERROR: there is no element [$targetId] on the screen")
        screen = current
        continue
      }
      if (action is AgentAction.Type && target != null && !target.editable) {
        history.add("$step. ${action.short()} -> ERROR: [${target.id}] is not an input; tap the input field first")
        screen = current
        continue
      }

      val labelHint = target?.label?.takeIf { it.isNotBlank() }?.let { " \"${TextUtil.truncate(it, 30)}\"" } ?: ""
      log.add(LogKind.ACTION, "${humanize(action, target)}${if (action.think.isNotBlank()) " — ${action.think}" else ""}")

      // Безопасность — в коде, а не на словах модели.
      when (val verdict = Safety.check(action, current)) {
        is Safety.Verdict.Block -> {
          log.add(LogKind.ERROR, verdict.reason)
          return finish(AgentStatus.BLOCKED, verdict.reason, step)
        }
        is Safety.Verdict.Confirm -> {
          ui.status("Жду подтверждения")
          val ok = ui.confirm(verdict.question)
          log.add(LogKind.CONFIRM, "${verdict.question} → ${if (ok) "подтверждено" else "отменено"}")
          if (!ok || stopRequested) return finish(AgentStatus.STOPPED, "Хорошо, не делаю.", step)
        }
        Safety.Verdict.Allow -> {}
      }

      ui.status("Шаг $step · ${humanize(action, target)}")
      val outcome =
        try {
          if (action is AgentAction.Wait) {
            delay(1500)
            ActionOutcome(true)
          } else device.perform(action, current)
        } catch (e: Exception) {
          ActionOutcome(false, e.message ?: "error")
        }

      device.waitForSettle()
      val after = device.snapshot()
      val changed = after == null || after.fingerprint() != current.fingerprint()

      val result = buildString {
        append(if (outcome.ok) "ok" else "FAILED: ${outcome.message}")
        if (outcome.ok && outcome.message.isNotBlank()) append(" (").append(outcome.message).append(')')
        if (!changed && action !is AgentAction.Wait) append(", screen did not change")
      }
      history.add("$step. ${action.short()}$labelHint -> $result")

      if (!changed && action !is AgentAction.Wait) unchangedInRow++ else unchangedInRow = 0
      if (unchangedInRow >= 4) {
        return finish(AgentStatus.FAILED, "Застрял: экран не меняется. Остановился.", step)
      }
      if (unchangedInRow >= 2) {
        note = "Your last actions did not change the screen. Try a different element, scroll, or go back."
      }
      val key = action.short() + "@" + current.fingerprint()
      if (key == lastActionKey) note = "You repeated exactly the same action on the same screen. Do something else."
      lastActionKey = key

      screen = after
    }
    return finish(AgentStatus.FAILED, "Не уложился в $maxSteps шагов. Попробуй сформулировать задачу проще.", maxSteps)
  }

  private suspend fun askModel(prompt: String): ParseResult {
    val req = LlmRequest(Prompts.agentSystem, emptyList(), prompt, maxOutputTokens = 96, temperature = 0.2, session = "agent")
    val reply = llm.generate(req)
    val first = AgentActionParser.parse(reply)
    if (first is ParseResult.Ok || stopRequested) return first
    // Одна повторная попытка с подсказкой.
    val retry =
      LlmRequest(
        Prompts.agentSystem,
        listOf(Turn(true, prompt), Turn(false, reply)),
        Prompts.agentFixJson,
        maxOutputTokens = 96,
        temperature = 0.1,
      )
    return AgentActionParser.parse(llm.generate(retry))
  }

  private fun finish(status: AgentStatus, say: String, steps: Int): AgentResult {
    val kind = if (status == AgentStatus.SUCCESS) LogKind.RESULT else if (status == AgentStatus.ASKED) LogKind.INFO else LogKind.ERROR
    log.add(kind, "Агент: $say (шагов: $steps)")
    ui.finished(say)
    return AgentResult(status, say, steps)
  }

  companion object {
    fun humanize(a: AgentAction, target: UiElement?): String {
      val name = target?.label?.takeIf { it.isNotBlank() }?.let { "«${TextUtil.truncate(it, 30)}»" } ?: target?.let { "[${it.id}]" } ?: ""
      return when (a) {
        is AgentAction.OpenApp -> "открываю «${a.app}»"
        is AgentAction.Tap -> "нажимаю $name"
        is AgentAction.Type -> "ввожу «${TextUtil.truncate(a.text, 30)}»"
        is AgentAction.Enter -> "нажимаю «Ввод»"
        is AgentAction.Scroll -> if (a.down) "листаю вниз" else "листаю вверх"
        is AgentAction.Back -> "назад"
        is AgentAction.Home -> "на главный экран"
        is AgentAction.Wait -> "жду загрузку"
        is AgentAction.Done -> "готово"
        is AgentAction.Fail -> "не получилось"
        is AgentAction.Ask -> "нужен ответ"
      }
    }
  }
}
