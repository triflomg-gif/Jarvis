package com.jarvis.assistant.core

/** Прямоугольник на экране (в пикселях). */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
  val centerX: Int get() = (left + right) / 2
  val centerY: Int get() = (top + bottom) / 2
  val isEmpty: Boolean get() = right <= left || bottom <= top
}

/**
 * Узел экрана в «чистом» виде, без классов Android.
 * Android-часть переводит дерево AccessibilityNodeInfo в эти узлы, а дальше работает ядро.
 */
class RawNode(
  val text: String? = null,
  val description: String? = null,
  val hint: String? = null,
  val className: String? = null,
  val viewId: String? = null,
  val clickable: Boolean = false,
  val longClickable: Boolean = false,
  val editable: Boolean = false,
  val scrollable: Boolean = false,
  val checkable: Boolean = false,
  val checked: Boolean = false,
  val password: Boolean = false,
  val enabled: Boolean = true,
  val visible: Boolean = true,
  val selected: Boolean = false,
  val bounds: Box = Box(0, 0, 0, 0),
  val children: List<RawNode> = emptyList(),
  /** Ссылка на настоящий узел Android, чтобы потом по нему нажать. */
  val ref: Any? = null,
)

/** Элемент, который видит модель: [id] роль "надпись". */
class UiElement(
  val id: Int,
  val role: String,
  val label: String,
  val value: String?,
  val viewId: String?,
  val clickable: Boolean,
  val editable: Boolean,
  val scrollable: Boolean,
  val checked: Boolean?,
  val password: Boolean,
  val enabled: Boolean,
  val bounds: Box,
  val ref: Any?,
) {
  /** Все тексты элемента одной строкой — для проверок безопасности. */
  val allText: String
    get() = listOfNotNull(label, value, viewId).joinToString(" ")

  fun describe(): String = buildString {
    append('[').append(id).append("] ").append(role)
    if (label.isNotBlank()) append(" \"").append(label).append('"')
    else if (!viewId.isNullOrBlank()) append(" #").append(viewId)
    if (editable) append(" = \"").append(value ?: "").append('"')
    if (checked != null) append(if (checked) " (on)" else " (off)")
    if (!enabled) append(" (disabled)")
  }
}

data class ScreenSnapshot(
  val packageName: String,
  val appLabel: String,
  val elements: List<UiElement>,
  val keyboardOpen: Boolean = false,
) {
  fun byId(id: Int): UiElement? = elements.firstOrNull { it.id == id }

  /** Текст экрана для модели. */
  fun format(maxChars: Int = 3500): String {
    val sb = StringBuilder()
    sb.append("SCREEN (app: ").append(appLabel).append(")")
    if (keyboardOpen) sb.append(" [keyboard open]")
    sb.append('\n')
    if (elements.isEmpty()) {
      sb.append("(no readable elements — the screen may be loading)\n")
      return sb.toString()
    }
    var cut = 0
    for (e in elements) {
      val line = e.describe()
      if (sb.length + line.length + 1 > maxChars) {
        cut++
        continue
      }
      sb.append(line).append('\n')
    }
    if (cut > 0) sb.append("(… ").append(cut).append(" more elements not shown; scroll to see more)\n")
    return sb.toString()
  }

  /** Отпечаток экрана: изменился ли он после действия. */
  fun fingerprint(): Int {
    var h = packageName.hashCode()
    for (e in elements) {
      h = 31 * h + e.role.hashCode()
      h = 31 * h + e.label.hashCode()
      h = 31 * h + (e.value?.hashCode() ?: 0)
      h = 31 * h + (e.checked?.hashCode() ?: 0)
    }
    return h
  }
}

/** Превращает дерево узлов в короткий список элементов, понятный маленькой модели. */
object ScreenFlattener {

  private const val MAX_LABEL = 60

  fun flatten(
    roots: List<RawNode>,
    packageName: String,
    appLabel: String,
    keyboardOpen: Boolean = false,
    maxElements: Int = 90,
  ): ScreenSnapshot {
    val out = ArrayList<UiElement>()
    for (r in roots) visit(r, insideAction = false, out = out, maxElements = maxElements)
    return ScreenSnapshot(packageName, appLabel, out, keyboardOpen)
  }

  private fun visit(n: RawNode, insideAction: Boolean, out: MutableList<UiElement>, maxElements: Int) {
    if (out.size >= maxElements) return
    if (!n.visible || n.bounds.isEmpty) return

    val actionable = n.clickable || n.longClickable || n.editable || n.checkable
    val ownText = ownLabel(n)

    if (actionable) {
      val label =
        when {
          n.editable -> clean(n.hint ?: n.description ?: "")
          ownText.isNotBlank() -> ownText
          else -> clean(collectText(n, 3))
        }
      out.add(
        UiElement(
          id = out.size + 1,
          role = role(n),
          label = TextUtil.truncate(label, MAX_LABEL),
          value = if (n.editable) TextUtil.truncate(if (n.password) "•••" else clean(n.text ?: ""), MAX_LABEL) else null,
          viewId = shortViewId(n.viewId),
          clickable = n.clickable || n.longClickable || n.checkable,
          editable = n.editable,
          scrollable = n.scrollable,
          checked = if (n.checkable) n.checked else null,
          password = n.password,
          enabled = n.enabled,
          bounds = n.bounds,
          ref = n.ref,
        )
      )
      // Внутри кнопки показываем только вложенные кнопки, а не её подписи (они уже в label).
      for (c in n.children) visit(c, insideAction = true, out = out, maxElements = maxElements)
      return
    }

    if (n.scrollable) {
      out.add(
        UiElement(
          id = out.size + 1,
          role = "list",
          label = "",
          value = null,
          viewId = shortViewId(n.viewId),
          clickable = false,
          editable = false,
          scrollable = true,
          checked = null,
          password = false,
          enabled = n.enabled,
          bounds = n.bounds,
          ref = n.ref,
        )
      )
    } else if (!insideAction && ownText.isNotBlank()) {
      out.add(
        UiElement(
          id = out.size + 1,
          role = "text",
          label = TextUtil.truncate(ownText, MAX_LABEL),
          value = null,
          viewId = null,
          clickable = false,
          editable = false,
          scrollable = false,
          checked = null,
          password = false,
          enabled = n.enabled,
          bounds = n.bounds,
          ref = n.ref,
        )
      )
    }
    for (c in n.children) visit(c, insideAction = insideAction, out = out, maxElements = maxElements)
  }

  private fun ownLabel(n: RawNode): String {
    val t = clean(n.text ?: "")
    val d = clean(n.description ?: "")
    return when {
      t.isNotBlank() && d.isNotBlank() && !t.equals(d, ignoreCase = true) -> "$t ($d)"
      t.isNotBlank() -> t
      else -> d
    }
  }

  /** Собирает подписи потомков (для кнопок-карточек без своего текста). */
  private fun collectText(n: RawNode, maxParts: Int): String {
    val parts = ArrayList<String>()
    fun walk(x: RawNode) {
      if (parts.size >= maxParts || !x.visible) return
      val own = ownLabel(x)
      if (own.isNotBlank() && parts.none { it.equals(own, ignoreCase = true) }) parts.add(own)
      for (c in x.children) walk(c)
    }
    for (c in n.children) walk(c)
    return parts.joinToString(" · ")
  }

  private fun clean(s: String): String = s.replace(Regex("\\s+"), " ").trim()

  private fun shortViewId(id: String?): String? = id?.substringAfterLast('/')?.takeIf { it.isNotBlank() }

  private fun role(n: RawNode): String {
    val cls = n.className?.substringAfterLast('.')?.lowercase() ?: ""
    return when {
      n.editable -> "input"
      cls.contains("switch") || cls.contains("toggle") -> "switch"
      cls.contains("checkbox") -> "checkbox"
      cls.contains("radio") -> "radio"
      cls.contains("tab") -> "tab"
      cls.contains("image") && !cls.contains("button") -> if (n.clickable) "icon-button" else "image"
      else -> "button"
    }
  }
}
