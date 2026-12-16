package com.jarvis.assistant.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import com.jarvis.assistant.core.Mode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Светящаяся сфера: орбиты вращаются, а цвет и скорость показывают состояние.
 * Голубая — слушаю, фиолетовая — думаю, янтарная — действую в приложениях.
 */
@Composable
fun Orb(mode: Mode, listening: Boolean, level: Float, speaking: Boolean, modifier: Modifier = Modifier) {
  val target =
    when {
      listening -> JColors.Cyan
      mode == Mode.ACTING -> JColors.Amber
      mode == Mode.THINKING -> JColors.Violet
      speaking -> Color(0xFF9FE3FF)
      else -> Color(0xFF7FA6FF)
    }
  val color by animateColorAsState(target, tween(600), label = "orbColor")
  val speedTarget =
    when {
      mode == Mode.THINKING -> 90f
      mode == Mode.ACTING -> 70f
      listening -> 45f
      else -> 18f
    }
  val speed by animateFloatAsState(speedTarget, tween(800), label = "orbSpeed")
  val lvl by animateFloatAsState(if (listening) level else if (speaking) 0.35f else 0f, tween(120), label = "orbLevel")

  var angle by remember { mutableFloatStateOf(0f) }
  var breath by remember { mutableFloatStateOf(0f) }
  val speedState = rememberUpdatedState(speed)
  LaunchedEffect(Unit) {
    var last = 0L
    var t = 0f
    while (true) {
      withFrameNanos { now ->
        if (last != 0L) {
          val dt = (now - last) / 1_000_000_000f
          angle = (angle + dt * speedState.value) % 360f
          t += dt
          breath = ((sin(t * 2.2f) + 1f) / 2f)
        }
        last = now
      }
    }
  }

  Canvas(modifier) {
    val c = center
    val base = size.minDimension / 2f
    val r = base * 0.52f * (1f + 0.04f * breath + 0.16f * lvl)

    // Ореол
    drawCircle(
      Brush.radialGradient(listOf(color.copy(alpha = 0.38f), color.copy(alpha = 0.08f), Color.Transparent), c, base),
      radius = base,
      center = c,
    )
    // Ядро
    drawCircle(
      Brush.radialGradient(
        listOf(Color.White.copy(alpha = 0.95f), color.copy(alpha = 0.75f), color.copy(alpha = 0.10f), Color.Transparent),
        c,
        r * 0.62f,
      ),
      radius = r * 0.62f,
      center = c,
    )
    // «Широты» сферы — вращающиеся эллипсы
    for (i in 0 until 6) {
      rotate(angle + i * 30f, c) {
        drawOval(
          color = color.copy(alpha = 0.55f),
          topLeft = Offset(c.x - r, c.y - r * 0.30f),
          size = Size(r * 2f, r * 0.60f),
          style = Stroke(width = 1.3f * density),
        )
      }
    }
    // Внешнее кольцо и пунктирная орбита
    drawCircle(color.copy(alpha = 0.8f), radius = r * 1.02f, center = c, style = Stroke(width = 1.6f * density))
    rotate(-angle * 0.6f, c) {
      drawCircle(
        color.copy(alpha = 0.5f),
        radius = r * 1.28f,
        center = c,
        style = Stroke(width = 1.2f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * density, 10f * density))),
      )
    }
    // Частицы на орбитах
    for (k in 0 until 5) {
      val a = ((angle * (1.2f + k * 0.35f)) + k * 72f) * (PI.toFloat() / 180f)
      val rr = r * (1.12f + 0.07f * k)
      drawCircle(
        Color.White.copy(alpha = 0.85f),
        radius = (1.6f + k * 0.3f) * density,
        center = Offset(c.x + cos(a) * rr, c.y + sin(a) * rr * 0.92f),
      )
    }
  }
}
