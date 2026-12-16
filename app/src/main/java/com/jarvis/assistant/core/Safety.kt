package com.jarvis.assistant.core

/**
 * Правила безопасности. Они проверяются В КОДЕ перед каждым действием,
 * поэтому модель не может их обойти, даже если ошибётся или её «уговорят» текстом на экране.
 */
object Safety {

  sealed class Verdict {
    object Allow : Verdict()
    data class Confirm(val question: String) : Verdict()
    data class Block(val reason: String) : Verdict()
  }

  /** Слова на кнопках, после которых что-то необратимо: деньги, отправка, удаление. */
  private val riskyStems =
    listOf(
      // деньги и заказы
      "оплат", "заплат", "купить", "куплю", "покуп", "заказ", "оформ", "вызвать", "вызов такси",
      "перевест", "перевод", "списат", "пополн", "подписат", "подписк", "бронир", "забронир",
      "в корзину", "checkout", "pay", "buy", "purchase", "order", "book", "subscribe", "transfer",
      "תשלום", "לשלם", "הזמן", "קנה",
      // подтверждения
      "подтверд", "confirm", "соглас", "agree", "accept", "принять",
      // отправка
      "отправ", "send", "post", "опубликов", "publish", "поделит", "share", "ответить всем", "reply all",
      "שלח",
      // удаление и опасные настройки
      "удал", "delete", "remove", "стереть", "erase", "очистить истор", "очистить данн", "очистить все",
      "clear all", "clear data", "clear history", "сброс", "reset",
      "выйти из аккаунт", "log out", "logout", "sign out", "заблокир", "block", "отключ аккаунт",
      "מחק",
      // установка и права
      "установить", "install", "разрешить", "allow",
    )

  /** Части viewId иконок без подписи. */
  private val riskyViewIds =
    listOf("send", "pay", "buy", "order", "delete", "remove", "confirm", "submit", "checkout", "trash", "post")

  /** Банки и кошельки: здесь каждое нажатие — только с подтверждением. */
  private val sensitivePackages =
    listOf(
      "bank", "sber", "tinkoff", "tbank", "vtb", "alfabank", "raiffeisen", "gazprombank", "otpbank",
      "sovcombank", "pochtabank", "rshb", "qiwi", "yoomoney", "yandex.money", "paypal", "wallet",
      "revolut", "wise", "binance", "bybit", "crypto", "coinbase", "trustwallet", "metamask",
      "leumi", "hapoalim", "discount", "mizrahi", "fibi", "bit.android", "colu.bit", "paybox", "pepper",
      "isracard", "cal4u", "max.co.il", "kaspi", "halyk", "monobank", "privatbank", "pay.",
    )

  /** Приложения, в которые агент не лезет совсем. */
  private val forbiddenPackages =
    listOf(
      "com.android.settings.password", "com.google.android.gms.auth", "com.android.vending.billing",
      "com.google.android.apps.authenticator", "authenticator", "keepass", "bitwarden", "1password",
      "lastpass", "com.jarvis.assistant",
    )

  fun isSensitiveApp(pkg: String): Boolean {
    val p = pkg.lowercase()
    return sensitivePackages.any { p.contains(it) }
  }

  fun isForbiddenApp(pkg: String): Boolean {
    val p = pkg.lowercase()
    return forbiddenPackages.any { p.contains(it) }
  }

  fun isRiskyText(text: String): Boolean {
    val t = TextUtil.normalize(text)
    return riskyStems.any { t.contains(it) }
  }

  private fun isRiskyViewId(viewId: String?): Boolean {
    val v = viewId?.lowercase() ?: return false
    return riskyViewIds.any { v.contains(it) }
  }

  private fun looksLikeSearch(e: UiElement?): Boolean {
    val t = TextUtil.normalize(e?.allText ?: return false)
    return listOf("search", "поиск", "найти", "искать", "query", "חיפוש", "куда", "where", "адрес")
      .any { t.contains(it) }
  }

  fun check(action: AgentAction, screen: ScreenSnapshot): Verdict {
    val app = screen.appLabel.ifBlank { screen.packageName }
    if (isForbiddenApp(screen.packageName) && action !is AgentAction.Back && action !is AgentAction.Home &&
      action !is AgentAction.OpenApp && action !is AgentAction.Done && action !is AgentAction.Fail &&
      action !is AgentAction.Ask
    ) {
      return Verdict.Block("В приложении «$app» я ничего не нажимаю — это защищённая зона.")
    }
    val sensitive = isSensitiveApp(screen.packageName)
    return when (action) {
      is AgentAction.Tap -> {
        val e = screen.byId(action.id) ?: return Verdict.Allow
        val label = e.label.ifBlank { e.viewId ?: "кнопка без подписи" }
        when {
          sensitive -> Verdict.Confirm("Нажать «$label» в «$app»? Это финансовое приложение.")
          isRiskyText(e.label) || isRiskyViewId(e.viewId) -> Verdict.Confirm("Нажать «$label» в «$app»?")
          else -> Verdict.Allow
        }
      }
      is AgentAction.Type -> {
        val e = screen.byId(action.id)
        when {
          e != null && e.password -> Verdict.Block("Пароли я не ввожу — введи сам.")
          looksLikeCardOrCode(action.text) -> Verdict.Block("Номера карт и коды я не ввожу — введи сам.")
          sensitive -> Verdict.Confirm("Ввести «${TextUtil.truncate(action.text, 60)}» в «$app»?")
          else -> Verdict.Allow
        }
      }
      is AgentAction.Enter -> {
        val e = action.id?.let { screen.byId(it) }
        when {
          sensitive -> Verdict.Confirm("Нажать «Ввод» в «$app»?")
          looksLikeSearch(e) -> Verdict.Allow
          else -> {
            val value = e?.value?.takeIf { it.isNotBlank() }
            if (value != null) Verdict.Confirm("Отправить «${TextUtil.truncate(value, 80)}» в «$app»?")
            else Verdict.Confirm("Нажать «Ввод» в «$app»? Это может что-то отправить.")
          }
        }
      }
      else -> Verdict.Allow
    }
  }

  /** Похоже на номер карты (13–19 цифр) — не вводим. */
  private fun looksLikeCardOrCode(text: String): Boolean {
    val digits = text.filter { it.isDigit() }
    val onlyDigitsAndSpaces = text.all { it.isDigit() || it == ' ' || it == '-' }
    return (onlyDigitsAndSpaces && digits.length in 13..19)
  }
}
