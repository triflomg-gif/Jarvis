package com.jarvis.assistant.ui

import android.graphics.Paint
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.jarvis.assistant.core.Mode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Объёмная сфера из частиц.
 * - Вращается в 3D, ближние частицы крупнее и ярче, дальние — тусклее.
 * - «Дышит» и покрывается волнами от громкости голоса (твоего — при записи, Джарвиса — когда он говорит).
 * - Цвет показывает состояние: фиолетовый — ждёт, голубой — слушает, сиреневый — думает, янтарный — действует.
 */
@Composable
fun Sphere3D(
  mode: Mode,
  listening: Boolean,
  level: Float,
  speaking: Boolean,
  modifier: Modifier = Modifier,
  particles: Int = 1100,
) {
  val geo = remember(particles) { SphereGeometry(particles) }
  val paints = remember { SpherePaints() }

  val listeningS = rememberUpdatedState(listening)
  val levelS = rememberUpdatedState(level)
  val speakingS = rememberUpdatedState(speaking)
  val modeS = rememberUpdatedState(mode)

  var time by remember { mutableFloatStateOf(0f) }
  var energy by remember { mutableFloatStateOf(0.08f) }
  var rotY by remember { mutableFloatStateOf(0f) }
  var tint by remember { mutableFloatStateOf(0f) } // 0..1 сколько «цвета состояния» примешано

  LaunchedEffect(Unit) {
    var last = 0L
    while (true) {
      withFrameNanos { now ->
        if (last != 0L) {
          val dt = ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
          time += dt
          val m = modeS.value
          val target =
            when {
              listeningS.value -> 0.22f + levelS.value * 0.95f
              speakingS.value -> 0.22f + 0.45f * abs(sin(time * 7.3f)) * (0.55f + 0.45f * abs(sin(time * 2.1f + 1f)))
              m == Mode.THINKING -> 0.32f + 0.08f * sin(time * 3f)
              m == Mode.ACTING -> 0.28f
              else -> 0.07f
            }
          energy += (target - energy) * min(1f, dt * 9f)
          val speed =
            when {
              m == Mode.THINKING -> 1.9f
              m == Mode.ACTING -> 1.3f
              listeningS.value -> 0.9f
              else -> 0.35f
            }
          rotY = (rotY + dt * speed * (1f + energy)) % (2f * PI.toFloat())
          val tintTarget = if (m != Mode.IDLE || listeningS.value || speakingS.value) 1f else 0f
          tint += (tintTarget - tint) * min(1f, dt * 3f)
        }
        last = now
      }
    }
  }

  Canvas(modifier) {
    paints.density = density
    val m = modeS.value
    val stateColor =
      when {
        listeningS.value -> Color(0xFF5FD8FF)
        m == Mode.ACTING -> Color(0xFFFFB547)
        m == Mode.THINKING -> Color(0xFFC07CFF)
        speakingS.value -> Color(0xFF9FE8FF)
        else -> Color(0xFF8B6CFF)
      }
    val base = lerp(Color(0xFF8B6CFF), stateColor, tint)
    val highlight = lerp(Color(0xFFBFD4FF), Color.White, energy.coerceIn(0f, 1f))

    val cx = size.width / 2f
    val cy = size.height / 2f
    val radius = min(size.width, size.height) * 0.30f
    val e = energy

    // Ореол
    drawCircle(
      Brush.radialGradient(
        listOf(base.copy(alpha = 0.42f + 0.25f * e), base.copy(alpha = 0.10f), Color.Transparent),
        center = Offset(cx, cy),
        radius = radius * (1.75f + 0.5f * e),
      ),
      radius = radius * (1.75f + 0.5f * e),
      center = Offset(cx, cy),
    )

    geo.project(time, rotY, e, cx, cy, radius)

    drawIntoCanvas { c ->
      val nc = c.nativeCanvas
      // Сначала дальние частицы и дальние половины орбит
      for (b in 0 until SphereGeometry.BUCKETS / 2) drawBucket(nc, geo, paints, b, base, highlight)
      paints.ring.color = base.copy(alpha = 0.30f).toArgb()
      paints.ring.strokeWidth = 1.6f * density
      nc.drawPoints(geo.ringBack, 0, geo.ringBackCount * 2, paints.ring)
      paints.ring.color = Color(0xFFFFB547).copy(alpha = 0.35f).toArgb()
      nc.drawPoints(geo.goldBack, 0, geo.goldBackCount * 2, paints.ring)
    }

    // Ядро
    drawCircle(
      Brush.radialGradient(
        listOf(Color.White.copy(alpha = 0.85f), highlight.copy(alpha = 0.55f), base.copy(alpha = 0.0f)),
        center = Offset(cx, cy),
        radius = radius * (0.42f + 0.25f * e),
      ),
      radius = radius * (0.42f + 0.25f * e),
      center = Offset(cx, cy),
    )

    drawIntoCanvas { c ->
      val nc = c.nativeCanvas
      for (b in SphereGeometry.BUCKETS / 2 until SphereGeometry.BUCKETS) drawBucket(nc, geo, paints, b, base, highlight)
      paints.ring.color = highlight.copy(alpha = 0.75f).toArgb()
      paints.ring.strokeWidth = 2.0f * density
      nc.drawPoints(geo.ringFront, 0, geo.ringFrontCount * 2, paints.ring)
      paints.ring.color = Color(0xFFFFC870).copy(alpha = 0.85f).toArgb()
      nc.drawPoints(geo.goldFront, 0, geo.goldFrontCount * 2, paints.ring)

      // Спутники на орбитах
      paints.sat.color = Color.White.toArgb()
      paints.sat.strokeWidth = 4.2f * density
      nc.drawPoints(geo.sats, 0, geo.satCount * 2, paints.sat)

      // Звуковая волна вокруг сферы — когда кто-то говорит
      if (listeningS.value || speakingS.value) {
        paints.wave.color = stateColor.copy(alpha = 0.55f + 0.4f * e).toArgb()
        paints.wave.strokeWidth = 1.5f * density
        val n = 96
        var k = 0
        for (i in 0 until n) {
          val a = i * 2f * PI.toFloat() / n
          val wob = 0.5f + 0.5f * sin(a * 5f + time * 9f) * sin(a * 3f - time * 6f)
          val len = radius * (0.04f + e * 0.22f * wob)
          val r0 = radius * 1.42f
          geo.wave[k++] = cx + cos(a) * r0
          geo.wave[k++] = cy + sin(a) * r0
          geo.wave[k++] = cx + cos(a) * (r0 + len)
          geo.wave[k++] = cy + sin(a) * (r0 + len)
        }
        nc.drawLines(geo.wave, 0, k, paints.wave)
      }
    }
  }
}

private fun drawBucket(
  nc: android.graphics.Canvas,
  geo: SphereGeometry,
  paints: SpherePaints,
  b: Int,
  base: Color,
  highlight: Color,
) {
  val count = geo.bucketCount[b]
  if (count == 0) return
  val depth = (b + 0.5f) / SphereGeometry.BUCKETS // 0 — дальше всего, 1 — ближе всего
  val color = lerp(base, highlight, depth * depth)
  paints.dot.color = color.copy(alpha = 0.18f + 0.82f * depth).toArgb()
  paints.dot.strokeWidth = (0.9f + 1.9f * depth) * paints.density
  nc.drawPoints(geo.buckets[b], 0, count * 2, paints.dot)
}

private class SpherePaints {
  var density = 1f
  val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
  val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
  val sat = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
  val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
}

/** Точки сферы и орбит; все массивы выделены один раз, в кадре только пересчитываются. */
private class SphereGeometry(private val n: Int) {
  companion object {
    const val BUCKETS = 6
    const val RING_POINTS = 110
  }

  private val ux = FloatArray(n)
  private val uy = FloatArray(n)
  private val uz = FloatArray(n)

  val buckets = Array(BUCKETS) { FloatArray(n * 2) }
  val bucketCount = IntArray(BUCKETS)

  val ringBack = FloatArray(RING_POINTS * 2 * 2)
  val ringFront = FloatArray(RING_POINTS * 2 * 2)
  var ringBackCount = 0
  var ringFrontCount = 0
  val goldBack = FloatArray(RING_POINTS * 2)
  val goldFront = FloatArray(RING_POINTS * 2)
  var goldBackCount = 0
  var goldFrontCount = 0
  val sats = FloatArray(6)
  var satCount = 0
  val wave = FloatArray(96 * 4)

  init {
    // Равномерное распределение по сфере (спираль Фибоначчи)
    val golden = PI.toFloat() * (3f - sqrt(5f))
    for (i in 0 until n) {
      val y = 1f - (i + 0.5f) * 2f / n
      val r = sqrt(1f - y * y)
      val th = golden * i
      ux[i] = cos(th) * r
      uy[i] = y
      uz[i] = sin(th) * r
    }
  }

  fun project(t: Float, rotY: Float, e: Float, cx: Float, cy: Float, radius: Float) {
    for (b in 0 until BUCKETS) bucketCount[b] = 0
    val cyR = cos(rotY)
    val syR = sin(rotY)
    val tilt = 0.38f + 0.12f * sin(t * 0.4f)
    val cx2 = cos(tilt)
    val sx2 = sin(tilt)
    val focal = 3.4f
    val breathe = 1f + 0.025f * sin(t * 1.6f)

    for (i in 0 until n) {
      val x0 = ux[i]
      val y0 = uy[i]
      val z0 = uz[i]
      // Волны по поверхности: сильнее, когда громче
      val w = sin(x0 * 4.1f + t * 2.3f) * sin(y0 * 5.3f - t * 1.9f) * sin(z0 * 3.7f + t * 1.4f)
      val d = breathe * (1f + e * 0.30f * w + e * 0.06f)
      // Поворот вокруг Y, затем наклон вокруг X
      val x1 = x0 * cyR + z0 * syR
      val z1 = -x0 * syR + z0 * cyR
      val y2 = y0 * cx2 - z1 * sx2
      val z2 = y0 * sx2 + z1 * cx2
      val x = x1 * d
      val y = y2 * d
      val z = z2 * d
      val p = focal / (focal - z)
      val px = cx + x * radius * p
      val py = cy + y * radius * p
      var b = (((z / d) + 1f) * 0.5f * BUCKETS).toInt()
      if (b < 0) b = 0
      if (b >= BUCKETS) b = BUCKETS - 1
      val k = bucketCount[b] * 2
      buckets[b][k] = px
      buckets[b][k + 1] = py
      bucketCount[b]++
    }

    // Орбиты: две сиреневые и одна золотая, каждая в своей плоскости
    ringBackCount = 0
    ringFrontCount = 0
    goldBackCount = 0
    goldFrontCount = 0
    satCount = 0
    ring(1.30f, 1.15f, rotY * 0.6f + t * 0.25f, cyR, syR, cx2, sx2, focal, cx, cy, radius, gold = false, satPhase = t * 0.9f)
    ring(1.42f, -0.75f, -rotY * 0.4f + 1.1f, cyR, syR, cx2, sx2, focal, cx, cy, radius, gold = false, satPhase = -t * 0.6f + 2f)
    ring(1.20f, 0.25f, t * 0.35f + 0.5f, cyR, syR, cx2, sx2, focal, cx, cy, radius, gold = true, satPhase = t * 1.3f + 4f)
  }

  private fun ring(
    r: Float, inclination: Float, node: Float,
    cyR: Float, syR: Float, cx2: Float, sx2: Float, focal: Float,
    cx: Float, cy: Float, radius: Float, gold: Boolean, satPhase: Float,
  ) {
    val ci = cos(inclination)
    val si = sin(inclination)
    val cn = cos(node)
    val sn = sin(node)
    for (j in 0..RING_POINTS) {
      val a = if (j < RING_POINTS) j * 2f * PI.toFloat() / RING_POINTS else satPhase
      // Окружность в плоскости XZ, наклонённая и повёрнутая
      var x = cos(a) * r
      var y = 0f
      var z = sin(a) * r
      val y1 = y * ci - z * si
      val z1 = y * si + z * ci
      y = y1
      z = z1
      val x2 = x * cn + z * sn
      val z2 = -x * sn + z * cn
      x = x2
      z = z2
      // Общий поворот сцены, как у сферы
      val x3 = x * cyR + z * syR
      val z3 = -x * syR + z * cyR
      val y4 = y * cx2 - z3 * sx2
      val z4 = y * sx2 + z3 * cx2
      val p = focal / (focal - z4)
      val px = cx + x3 * radius * p
      val py = cy + y4 * radius * p
      if (j == RING_POINTS) {
        sats[satCount * 2] = px
        sats[satCount * 2 + 1] = py
        satCount++
        continue
      }
      if (gold) {
        if (z4 >= 0) {
          goldFront[goldFrontCount * 2] = px
          goldFront[goldFrontCount * 2 + 1] = py
          goldFrontCount++
        } else {
          goldBack[goldBackCount * 2] = px
          goldBack[goldBackCount * 2 + 1] = py
          goldBackCount++
        }
      } else {
        if (z4 >= 0) {
          ringFront[ringFrontCount * 2] = px
          ringFront[ringFrontCount * 2 + 1] = py
          ringFrontCount++
        } else {
          ringBack[ringBackCount * 2] = px
          ringBack[ringBackCount * 2 + 1] = py
          ringBackCount++
        }
      }
    }
  }
}
