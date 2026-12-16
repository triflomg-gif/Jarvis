package com.jarvis.assistant.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.random.Random

object JColors {
  val Space = Color(0xFF05060F)
  val SpaceDeep = Color(0xFF020309)
  val Nebula = Color(0xFF1A1450)
  val Panel = Color(0xCC0E1330)
  val PanelBorder = Color(0xFF2A3570)
  val Text = Color(0xFFE6ECFF)
  val TextDim = Color(0xFF8E9AC8)
  val Violet = Color(0xFF7B5CFF)
  val VioletLight = Color(0xFFB49BFF)
  val Cyan = Color(0xFF6FD3FF)
  val Amber = Color(0xFFFFB547)
  val Green = Color(0xFF4CD9A0)
  val Red = Color(0xFFFF5C7A)
}

@Composable
fun JarvisTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme =
      darkColorScheme(
        primary = JColors.Violet,
        onPrimary = Color.White,
        secondary = JColors.Cyan,
        background = JColors.Space,
        onBackground = JColors.Text,
        surface = Color(0xFF0E1330),
        onSurface = JColors.Text,
        surfaceVariant = Color(0xFF151B40),
        onSurfaceVariant = JColors.TextDim,
        error = JColors.Red,
      ),
    content = content,
  )
}

/** Космический фон: туманность и неподвижные звёзды. */
@Composable
fun SpaceBackground(modifier: Modifier = Modifier) {
  val stars = remember {
    val rnd = Random(42)
    List(140) { Triple(rnd.nextFloat(), rnd.nextFloat(), rnd.nextFloat()) }
  }
  Canvas(modifier.fillMaxSize()) {
    drawRect(Brush.verticalGradient(listOf(JColors.SpaceDeep, JColors.Space, Color(0xFF070A1F))))
    drawCircle(
      Brush.radialGradient(
        listOf(JColors.Nebula.copy(alpha = 0.55f), Color.Transparent),
        center = Offset(size.width * 0.75f, size.height * 0.25f),
        radius = size.minDimension * 0.9f,
      ),
      radius = size.minDimension * 0.9f,
      center = Offset(size.width * 0.75f, size.height * 0.25f),
    )
    drawCircle(
      Brush.radialGradient(
        listOf(Color(0xFF0E3A5A).copy(alpha = 0.35f), Color.Transparent),
        center = Offset(size.width * 0.15f, size.height * 0.7f),
        radius = size.minDimension * 0.8f,
      ),
      radius = size.minDimension * 0.8f,
      center = Offset(size.width * 0.15f, size.height * 0.7f),
    )
    for ((x, y, b) in stars) {
      drawCircle(
        Color.White.copy(alpha = 0.15f + b * 0.6f),
        radius = 0.6f + b * 1.6f,
        center = Offset(x * size.width, y * size.height),
      )
    }
  }
}
