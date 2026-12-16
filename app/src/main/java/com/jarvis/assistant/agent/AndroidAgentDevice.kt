package com.jarvis.assistant.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.core.ActionOutcome
import com.jarvis.assistant.core.AgentAction
import com.jarvis.assistant.core.AgentDevice
import com.jarvis.assistant.core.AppMatcher
import com.jarvis.assistant.core.Box
import com.jarvis.assistant.core.RawNode
import com.jarvis.assistant.core.ScreenFlattener
import com.jarvis.assistant.core.ScreenSnapshot
import com.jarvis.assistant.core.UiElement
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Реальный телефон для агента: чтение экрана и действия через службу спецвозможностей. */
class AndroidAgentDevice(private val svc: JarvisAccessibilityService) : AgentDevice {

  private var nodeBudget = 0

  override suspend fun snapshot(): ScreenSnapshot? =
    withContext(Dispatchers.Default) {
      if (JarvisAccessibilityService.instance == null) return@withContext null
      var root: AccessibilityNodeInfo? = null
      for (attempt in 0 until 4) {
        root = pickRoot()
        if (root != null) break
        delay(300)
      }
      val r = root ?: return@withContext ScreenSnapshot("unknown", "неизвестно", emptyList())
      val pkg = r.packageName?.toString() ?: "unknown"
      nodeBudget = 1500
      val raw = toRaw(r, 0)
      val keyboard =
        try {
          svc.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        } catch (_: Exception) {
          false
        }
      ScreenFlattener.flatten(listOf(raw), pkg, appLabel(pkg), keyboard)
    }

  /** Окно приложения, с которым сейчас работает пользователь (не наше и не клавиатура). */
  private fun pickRoot(): AccessibilityNodeInfo? {
    val own = svc.packageName
    try {
      val apps = svc.windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
      val ordered = apps.sortedWith(compareByDescending<AccessibilityWindowInfo> { it.isActive }.thenByDescending { it.layer })
      for (w in ordered) {
        val root = w.root ?: continue
        if (root.packageName?.toString() == own) continue
        return root
      }
    } catch (_: Exception) {}
    return svc.rootInActiveWindow?.takeIf { it.packageName?.toString() != own }
  }

  @Suppress("DEPRECATION")
  private fun toRaw(n: AccessibilityNodeInfo, depth: Int): RawNode {
    nodeBudget--
    val r = Rect()
    n.getBoundsInScreen(r)
    val children = ArrayList<RawNode>()
    if (depth < 40 && nodeBudget > 0) {
      for (i in 0 until n.childCount) {
        if (nodeBudget <= 0) break
        val c = n.getChild(i) ?: continue
        children.add(toRaw(c, depth + 1))
      }
    }
    return RawNode(
      text = n.text?.toString(),
      description = n.contentDescription?.toString(),
      hint = n.hintText?.toString(),
      className = n.className?.toString(),
      viewId = n.viewIdResourceName,
      clickable = n.isClickable,
      longClickable = n.isLongClickable,
      editable = n.isEditable,
      scrollable = n.isScrollable,
      checkable = n.isCheckable,
      checked = n.isChecked,
      password = n.isPassword,
      enabled = n.isEnabled,
      visible = n.isVisibleToUser,
      selected = n.isSelected,
      bounds = Box(r.left, r.top, r.right, r.bottom),
      children = children,
      ref = n,
    )
  }

  private fun appLabel(pkg: String): String =
    try {
      val pm = svc.packageManager
      pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) {
      pkg
    }

  override suspend fun waitForSettle() {
    delay(250)
    val start = SystemClock.uptimeMillis()
    while (SystemClock.uptimeMillis() - start < 2500) {
      if (SystemClock.uptimeMillis() - svc.lastEventAt > 320) return
      delay(80)
    }
  }

  override suspend fun currentPackage(): String? =
    withContext(Dispatchers.Default) { pickRoot()?.packageName?.toString() }

  override suspend fun returnTo(packageName: String): Boolean =
    withContext(Dispatchers.Main) {
      val intent = svc.packageManager.getLaunchIntentForPackage(packageName) ?: return@withContext false
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
      try {
        delay(1200) // дать пользователю увидеть результат
        svc.startActivity(intent)
        true
      } catch (_: Exception) {
        false
      }
    }

  override suspend fun perform(action: AgentAction, screen: ScreenSnapshot): ActionOutcome =
    withContext(Dispatchers.Main) {
      when (action) {
        is AgentAction.OpenApp -> openApp(action.app)
        is AgentAction.Tap -> tap(screen.byId(action.id))
        is AgentAction.Type -> type(screen.byId(action.id), action.text)
        is AgentAction.Enter -> enter(action.id?.let { screen.byId(it) })
        is AgentAction.Scroll -> scroll(action.id?.let { screen.byId(it) }, screen, action.down)
        is AgentAction.Back -> ActionOutcome(svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
        is AgentAction.Home -> ActionOutcome(svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME))
        else -> ActionOutcome(true)
      }
    }

  // ---------- Действия ----------

  private fun openApp(name: String): ActionOutcome {
    val apps = JarvisApp.graph.phone.installedApps()
    val match = AppMatcher.find(name, apps)
    if (match == null) {
      val similar = AppMatcher.suggestions(name, apps, 6).joinToString(", ") { "\"${it.label}\"" }
      return ActionOutcome(false, "app \"$name\" is not installed. Similar installed apps: $similar")
    }
    val intent = svc.packageManager.getLaunchIntentForPackage(match.app.packageName)
      ?: return ActionOutcome(false, "app \"${match.app.label}\" cannot be opened")
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    return try {
      svc.startActivity(intent)
      ActionOutcome(true, "opened \"${match.app.label}\"")
    } catch (e: Exception) {
      ActionOutcome(false, "cannot open: ${e.message}")
    }
  }

  private fun node(e: UiElement?): AccessibilityNodeInfo? {
    val n = e?.ref as? AccessibilityNodeInfo ?: return null
    // Узел мог устареть — обновляем; если не получилось, всё равно пробуем.
    try {
      n.refresh()
    } catch (_: Exception) {}
    return n
  }

  private suspend fun tap(e: UiElement?): ActionOutcome {
    val n = node(e) ?: return ActionOutcome(false, "element not found")
    // 1) Обычное нажатие через спецвозможности — по самому элементу или кнопке-родителю.
    var cur: AccessibilityNodeInfo? = n
    var depth = 0
    while (cur != null && depth < 4) {
      if (cur.isClickable && cur.isEnabled && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return ActionOutcome(true)
      cur = cur.parent
      depth++
    }
    // 2) Если не вышло — «палец» в центр элемента.
    val b = e!!.bounds
    return if (gestureTap(b.centerX.toFloat(), b.centerY.toFloat())) ActionOutcome(true, "tapped by gesture")
    else ActionOutcome(false, "tap failed")
  }

  private suspend fun type(e: UiElement?, text: String): ActionOutcome {
    val n = node(e) ?: return ActionOutcome(false, "element not found")
    if (!n.isFocused) {
      n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
      n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
      delay(250)
    }
    val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
    if (n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return ActionOutcome(true)
    // Запасной путь: через буфер обмена и «Вставить».
    return try {
      val cm = svc.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
      cm.setPrimaryClip(ClipData.newPlainText("jarvis", text))
      if (n.performAction(AccessibilityNodeInfo.ACTION_PASTE)) ActionOutcome(true, "pasted")
      else ActionOutcome(false, "this field does not accept text")
    } catch (e2: Exception) {
      ActionOutcome(false, "typing failed: ${e2.message}")
    }
  }

  private fun enter(e: UiElement?): ActionOutcome {
    val n = node(e) ?: svc.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
      ?: return ActionOutcome(false, "no focused input")
    val ok = n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
    return if (ok) ActionOutcome(true) else ActionOutcome(false, "this input has no Enter action; tap the search/send button instead")
  }

  private suspend fun scroll(e: UiElement?, screen: ScreenSnapshot, down: Boolean): ActionOutcome {
    val target =
      node(e)
        ?: screen.elements.filter { it.scrollable }
          .maxByOrNull { (it.bounds.right - it.bounds.left).toLong() * (it.bounds.bottom - it.bounds.top) }
          ?.let { node(it) }
    if (target != null) {
      var cur: AccessibilityNodeInfo? = target
      var depth = 0
      val act = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
      while (cur != null && depth < 4) {
        if (cur.isScrollable && cur.performAction(act)) return ActionOutcome(true)
        cur = cur.parent
        depth++
      }
    }
    // Жест «свайп» по середине экрана.
    val dm = svc.resources.displayMetrics
    val x = dm.widthPixels / 2f
    val y1 = dm.heightPixels * if (down) 0.72f else 0.32f
    val y2 = dm.heightPixels * if (down) 0.32f else 0.72f
    return if (gestureSwipe(x, y1, x, y2)) ActionOutcome(true, "swiped") else ActionOutcome(false, "scroll failed")
  }

  // ---------- Жесты ----------

  private suspend fun gestureTap(x: Float, y: Float): Boolean {
    val path = Path().apply { moveTo(x, y) }
    return dispatch(GestureDescription.StrokeDescription(path, 0, 60))
  }

  private suspend fun gestureSwipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
    val path = Path().apply {
      moveTo(x1, y1)
      lineTo(x2, y2)
    }
    return dispatch(GestureDescription.StrokeDescription(path, 0, 350))
  }

  private suspend fun dispatch(stroke: GestureDescription.StrokeDescription): Boolean {
    // Прячем свой статус, чтобы «палец» не попал в него.
    svc.overlay.setPillHidden(true)
    delay(60)
    val ok =
      suspendCancellableCoroutine { cont ->
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val sent =
          svc.dispatchGesture(
            gesture,
            object : AccessibilityService.GestureResultCallback() {
              override fun onCompleted(gestureDescription: GestureDescription?) {
                if (cont.isActive) cont.resume(true)
              }

              override fun onCancelled(gestureDescription: GestureDescription?) {
                if (cont.isActive) cont.resume(false)
              }
            },
            null,
          )
        if (!sent && cont.isActive) cont.resume(false)
      }
    svc.overlay.setPillHidden(false)
    return ok
  }
}
