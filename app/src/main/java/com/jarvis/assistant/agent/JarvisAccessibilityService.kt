package com.jarvis.assistant.agent

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.core.AgentUi
import kotlinx.coroutines.flow.MutableStateFlow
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
