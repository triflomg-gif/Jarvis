package com.jarvis.assistant.agent

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.jarvis.assistant.core.AgentUi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Окна поверх всех приложений: статус агента с кнопкой «Стоп» и карточка «Подтвердить / Стоп».
 * Тип TYPE_ACCESSIBILITY_OVERLAY не требует отдельного разрешения «поверх других окон».
 */
class Overlay(private val service: AccessibilityService, private val onStop: () -> Unit) : AgentUi {

  private val main = Handler(Looper.getMainLooper())
  private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
  private val density = service.resources.displayMetrics.density

  private var pill: LinearLayout? = null
  private var pillText: TextView? = null
  private var pillStop: TextView? = null
  private var card: View? = null
  private var pending: CompletableDeferred<Boolean>? = null
  private val hideRunnable = Runnable { removePill() }

  private fun dp(v: Int): Int = (v * density).toInt()

  private fun params(gravity: Int, yDp: Int) =
    WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
          WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
          WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
      )
      .apply {
        this.gravity = gravity
        y = dp(yDp)
      }

  private fun bg(color: Int, stroke: Int, radiusDp: Int) =
    GradientDrawable().apply {
      setColor(color)
      cornerRadius = dp(radiusDp).toFloat()
      setStroke(dp(1), stroke)
    }

  // ---------- Статус ----------

  override fun status(text: String) {
    main.post {
      main.removeCallbacks(hideRunnable)
      ensurePill()
      pillText?.text = text
      pillStop?.visibility = View.VISIBLE
    }
  }

  override fun finished(result: String) {
    main.post {
      ensurePill()
      pillText?.text = result
      pillStop?.visibility = View.GONE
      main.removeCallbacks(hideRunnable)
      main.postDelayed(hideRunnable, 4000)
    }
  }

  /** Спрятать статус на время жеста, чтобы палец не попал в наше окно. */
  fun setPillHidden(hidden: Boolean) {
    main.post { pill?.visibility = if (hidden) View.INVISIBLE else View.VISIBLE }
  }

  private fun ensurePill() {
    if (pill != null) return
    val text =
      TextView(service).apply {
        setTextColor(Color.WHITE)
        textSize = 14f
        maxLines = 2
        maxWidth = dp(250)
      }
    val stop =
      TextView(service).apply {
        this.text = "Стоп"
        setTextColor(Color.WHITE)
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        background = bg(0xFFD32F4A.toInt(), 0xFFFF6B81.toInt(), 14)
        setPadding(dp(14), dp(6), dp(14), dp(6))
        setOnClickListener {
          // Если в этот момент висит вопрос — считаем ответ «нет».
          answer(false)
          onStop()
        }
      }
    val dot =
      View(service).apply {
        background = GradientDrawable().apply {
          shape = GradientDrawable.OVAL
          setColor(0xFF6FD3FF.toInt())
        }
      }
    val layout =
      LinearLayout(service).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = bg(0xEE0B1026.toInt(), 0xFF3A4A8A.toInt(), 22)
        setPadding(dp(14), dp(8), dp(8), dp(8))
        addView(dot, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(10) })
        addView(text, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(10) })
        addView(stop)
      }
    try {
      wm.addView(layout, params(Gravity.TOP or Gravity.CENTER_HORIZONTAL, 40))
      pill = layout
      pillText = text
      pillStop = stop
    } catch (_: Exception) {}
  }

  private fun removePill() {
    pill?.let {
      try {
        wm.removeView(it)
      } catch (_: Exception) {}
    }
    pill = null
    pillText = null
    pillStop = null
  }

  // ---------- Подтверждение ----------

  override suspend fun confirm(question: String): Boolean {
    val deferred = CompletableDeferred<Boolean>()
    main.post { showCard(question, deferred) }
    val answer = withTimeoutOrNull(90_000) { deferred.await() } ?: false
    main.post { removeCard() }
    return answer
  }

  private fun showCard(question: String, deferred: CompletableDeferred<Boolean>) {
    removeCard()
    pending = deferred
    val title =
      TextView(service).apply {
        text = "Джарвис спрашивает"
        setTextColor(0xFF9FB4FF.toInt())
        textSize = 12f
        letterSpacing = 0.08f
      }
    val q =
      TextView(service).apply {
        text = question
        setTextColor(Color.WHITE)
        textSize = 17f
        setPadding(0, dp(6), 0, dp(14))
      }
    val stop =
      TextView(service).apply {
        text = "Стоп"
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        textSize = 16f
        background = bg(0x00000000, 0xFF8A93B8.toInt(), 22)
        setPadding(dp(18), dp(12), dp(18), dp(12))
        setOnClickListener { answer(false) }
      }
    val ok =
      TextView(service).apply {
        text = "Подтвердить"
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        background = bg(0xFF7B5CFF.toInt(), 0xFFB49BFF.toInt(), 22)
        setPadding(dp(18), dp(12), dp(18), dp(12))
        setOnClickListener { answer(true) }
      }
    val row =
      LinearLayout(service).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(stop, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
        addView(ok, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f))
      }
    val layout =
      LinearLayout(service).apply {
        orientation = LinearLayout.VERTICAL
        background = bg(0xF20B1026.toInt(), 0xFF7B5CFF.toInt(), 20)
        setPadding(dp(18), dp(16), dp(18), dp(16))
        minimumWidth = (service.resources.displayMetrics.widthPixels * 0.88).toInt()
        addView(title)
        addView(q)
        addView(row)
      }
    try {
      wm.addView(layout, params(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 48))
      card = layout
    } catch (_: Exception) {
      deferred.complete(false)
    }
  }

  private fun answer(value: Boolean) {
    pending?.complete(value)
    pending = null
    removeCard()
  }

  private fun removeCard() {
    card?.let {
      try {
        wm.removeView(it)
      } catch (_: Exception) {}
    }
    card = null
  }

  fun hideAll() {
    main.post {
      pending?.complete(false)
      pending = null
      removeCard()
      removePill()
    }
  }
}
