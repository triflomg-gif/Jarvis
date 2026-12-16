package com.jarvis.assistant.core

import com.jarvis.assistant.core.JsonExtract.intLike
import com.jarvis.assistant.core.JsonExtract.str

/** Одно действие агента. */
sealed class AgentAction {
  abstract val think: String

  data class OpenApp(val app: String, override val think: String = "") : AgentAction()
  data class Tap(val id: Int, override val think: String = "") : AgentAction()
  data class Type(val id: Int, val text: String, override val think: String = "") : AgentAction()
  data class Enter(val id: Int?, override val think: String = "") : AgentAction()
  data class Scroll(val id: Int?, val down: Boolean, override val think: String = "") : AgentAction()
  data class Back(override val think: String = "") : AgentAction()
  data class Home(override val think: String = "") : AgentAction()
  data class Wait(override val think: String = "") : AgentAction()
  data class Done(val say: String, override val think: String = "") : AgentAction()
  data class Fail(val say: String, override val think: String = "") : AgentAction()
  data class Ask(val say: String, override val think: String = "") : AgentAction()

  /** Короткая запись для истории, которую видит модель. */
  fun short(): String =
    when (this) {
      is OpenApp -> "open_app \"$app\""
      is Tap -> "tap [$id]"
      is Type -> "type [$id] \"${TextUtil.truncate(text, 40)}\""
      is Enter -> if (id != null) "enter [$id]" else "enter"
      is Scroll -> "scroll ${if (down) "down" else "up"}" + (id?.let { " [$it]" } ?: "")
      is Back -> "back"
      is Home -> "home"
      is Wait -> "wait"
      is Done -> "done"
      is Fail -> "fail"
      is Ask -> "ask"
    }
}

sealed class ParseResult {
  data class Ok(val action: AgentAction) : ParseResult()
  data class Error(val reason: String) : ParseResult()
}

/** Разбирает ответ модели. Прощает типичные ошибки маленьких моделей. */
object AgentActionParser {

  private val aliases =
    mapOf(
      "open_app" to "open_app", "open" to "open_app", "launch" to "open_app", "start_app" to "open_app",
      "openapp" to "open_app",
      "tap" to "tap", "click" to "tap", "press" to "tap", "select" to "tap", "touch" to "tap",
      "type" to "type", "input" to "type", "type_text" to "type", "write" to "type", "set_text" to "type",
      "enter" to "enter", "submit" to "enter", "search" to "enter", "press_enter" to "enter",
      "scroll" to "scroll", "swipe" to "scroll", "scroll_down" to "scroll_down", "scroll_up" to "scroll_up",
      "back" to "back", "go_back" to "back", "home" to "home", "go_home" to "home",
      "wait" to "wait", "sleep" to "wait",
      "done" to "done", "finish" to "done", "finished" to "done", "complete" to "done", "answer" to "done",
      "fail" to "fail", "failed" to "fail", "impossible" to "fail", "error" to "fail",
      "ask" to "ask", "ask_user" to "ask", "question" to "ask",
    )

  fun parse(text: String): ParseResult {
    val obj = JsonExtract.firstObject(text) ?: return ParseResult.Error("reply is not a JSON object")
    val rawAction =
      (obj.str("action") ?: obj.str("type_of_action") ?: obj.str("name"))
        ?.trim()?.lowercase()?.replace(' ', '_')?.replace('-', '_')
        ?: return ParseResult.Error("missing \"action\"")
    val action = aliases[rawAction] ?: return ParseResult.Error("unknown action \"$rawAction\"")
    val think = obj.str("think") ?: obj.str("thought") ?: obj.str("reason") ?: ""
    val id = obj.intLike("id") ?: obj.intLike("element") ?: obj.intLike("element_id") ?: obj.intLike("target")
    val say = (obj.str("say") ?: obj.str("message") ?: obj.str("answer") ?: obj.str("text") ?: "").trim()

    return when (action) {
      "open_app" -> {
        val app = (obj.str("app") ?: obj.str("app_name") ?: obj.str("name_of_app") ?: obj.str("text"))?.trim()
        if (app.isNullOrEmpty()) ParseResult.Error("open_app needs \"app\"")
        else ParseResult.Ok(AgentAction.OpenApp(app, think))
      }
      "tap" -> if (id == null) ParseResult.Error("tap needs \"id\"") else ParseResult.Ok(AgentAction.Tap(id, think))
      "type" -> {
        val t = obj.str("text") ?: obj.str("value")
        when {
          id == null -> ParseResult.Error("type needs \"id\"")
          t == null -> ParseResult.Error("type needs \"text\"")
          else -> ParseResult.Ok(AgentAction.Type(id, t, think))
        }
      }
      "enter" -> ParseResult.Ok(AgentAction.Enter(id, think))
      "scroll", "scroll_down", "scroll_up" -> {
        val dir = (obj.str("dir") ?: obj.str("direction") ?: "down").lowercase()
        val down = if (action == "scroll_up") false else if (action == "scroll_down") true else !dir.startsWith("up")
        ParseResult.Ok(AgentAction.Scroll(id, down, think))
      }
      "back" -> ParseResult.Ok(AgentAction.Back(think))
      "home" -> ParseResult.Ok(AgentAction.Home(think))
      "wait" -> ParseResult.Ok(AgentAction.Wait(think))
      "done" -> ParseResult.Ok(AgentAction.Done(say.ifEmpty { "Готово." }, think))
      "fail" -> ParseResult.Ok(AgentAction.Fail(say.ifEmpty { "Не получилось." }, think))
      "ask" -> ParseResult.Ok(AgentAction.Ask(say.ifEmpty { "Уточни, пожалуйста, задачу." }, think))
      else -> ParseResult.Error("unknown action \"$rawAction\"")
    }
  }
}
