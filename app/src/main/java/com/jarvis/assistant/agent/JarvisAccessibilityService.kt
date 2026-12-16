package com.jarvis.assistant.agent

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.core.AgentUi
import com.jarvis.assistant.core.Mode
import com.jarvis.assistant.ui.QuickActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * «Руки» Джарвиса. Система запускает эту службу, когда пользователь включает её в «Спецвозможностях».
 * Служба видит экран, нажимает кнопки и показывает поверх всего статус и окно подтверждения.
 */
class JarvisAccessibilityService : AccessibilityService() {

  @Volatile var lastEventAt: Long = 0L
    private set

  lateinit var overlay: Overlay
    private set

  lateinit var device: AndroidAgentDevice
    private set

  val agentUi: AgentUi
    get() = overlay

  override fun onServiceConnected() {
    super.onServiceConnected()
    overlay = Overlay(this) { JarvisApp.graph.assistant.stop() }
    device = AndroidAgentDevice(this)
    instance = this
    _connected.value = true
    watchBubble()
  }

  private var bubbleJob: Job? = null

  /** Плавающая сфера видна, когда включена в настройках, Джарвис не открыт и агент не работает. */
  private fun watchBubble() {
    val g = JarvisApp.graph
    bubbleJob?.cancel()
    bubbleJob =
      g.scope.launch {
        combine(g.settings.version, g.feed.appVisibleFlow, g.feed.mode) { _, visible, mode ->
            g.settings.floatingBubble && !visible && mode != Mode.ACTING
          }
          .collect { show ->
            overlay.setBubbleVisible(
              show,
              onTap = { openPanel() },
              savedY = g.settings.bubbleY,
              right = g.settings.bubbleRight,
              onMoved = { y, right ->
                g.settings.bubbleY = y
                g.settings.bubbleRight = right
              },
            )
          }
      }
  }

  private fun openPanel() {
    try {
      startActivity(
        Intent(this, QuickActivity::class.java)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
      )
    } catch (_: Exception) {}
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    // Свои же окна (статус, подтверждение) не считаем «изменением экрана».
    if (event?.packageName?.toString() == packageName) return
    lastEventAt = SystemClock.uptimeMillis()
  }

  override fun onInterrupt() {}

  override fun onDestroy() {
    disconnect()
    super.onDestroy()
  }

  private fun disconnect() {
    bubbleJob?.cancel()
    bubbleJob = null
    if (instance === this) instance = null
    _connected.value = false
    if (::overlay.isInitialized) overlay.hideAll()
  }

  companion object {
    @Volatile var instance: JarvisAccessibilityService? = null
      private set

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()
  }
}
