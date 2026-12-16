package com.jarvis.assistant.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.core.Mode
import com.jarvis.assistant.core.QuickCommand
import com.jarvis.assistant.core.QuickCommands
import com.jarvis.assistant.core.Route
import com.jarvis.assistant.core.Router
import com.jarvis.assistant.core.Source
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Мини-Джарвис поверх текущего приложения: открывается плавающей сферой.
 * Вопросы — ответ прямо здесь. Задачи — панель прячется, и агент работает в том приложении, где ты был.
 */
class QuickActivity : ComponentActivity() {

  private val g by lazy { JarvisApp.graph }
  /** id последнего сообщения до открытия панели — показываем только новое. */
  private var startId = 0L

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    startId = g.feed.messages.value.lastOrNull()?.id ?: 0L
    setContent { JarvisTheme { Panel() } }
  }

  override fun onResume() {
    super.onResume()
    g.feed.panelVisible = true
    if (hasMic() && !g.voice.listening.value && !g.assistant.isBusy) listen()
  }

  override fun onPause() {
    g.feed.panelVisible = false
    g.voice.stop()
    super.onPause()
  }

  private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

  private fun listen() {
    g.speaker.stop()
    g.voice.start(onResult = { send(it) }, onError = {})
  }

  /** Решаем: ответить здесь или спрятаться и дать агенту экран. */
  private fun send(text: String) {
    if (text.isBlank()) return
    val quick = QuickCommands.parse(text)
    val needsScreen =
      quick is QuickCommand.OpenApp || (quick == null && Router.classify(text) == Route.TASK)
    if (needsScreen) {
      finish()
      g.scope.launch {
        delay(450) // панель успевает исчезнуть, агент видит приложение под ней
        g.submit(text, Source.OVERLAY)
      }
    } else {
      g.submit(text, Source.OVERLAY)
    }
  }

  @Composable
  private fun Panel() {
    val messages by g.feed.messages.collectAsState()
    val mode by g.feed.mode.collectAsState()
    val listening by g.voice.listening.collectAsState()
    val partial by g.voice.partial.collectAsState()
    val level by g.voice.level.collectAsState()
    val speaking by g.speaker.speaking.collectAsState()
    val confirm by g.feed.confirmRequest.collectAsState()
    var input by remember { mutableStateOf("") }
    val fresh = messages.filter { it.id > startId }
    val lastUser = fresh.lastOrNull { it.fromUser }?.text
    val lastAnswer = fresh.lastOrNull { !it.fromUser }?.text

    Box(
      Modifier.fillMaxSize()
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() }
        .safeDrawingPadding(),
      contentAlignment = Alignment.BottomCenter,
    ) {
      Column(
        Modifier.fillMaxWidth()
          .padding(10.dp)
          .clip(RoundedCornerShape(28.dp))
          .background(Brush.verticalGradient(listOf(Color(0xF20B0F2A), Color(0xF5060815))))
          .border(1.dp, JColors.Violet.copy(alpha = 0.5f), RoundedCornerShape(28.dp))
          // Нажатия внутри панели не закрывают её
          .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
          .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Sphere3D(mode, listening, level, speaking, Modifier.fillMaxWidth().height(170.dp), particles = 700)
        val caption =
          when {
            listening -> partial.ifBlank { "Слушаю…" }
            mode == Mode.THINKING -> "Думаю…"
            lastUser != null -> lastUser
            else -> "Скажи, что сделать"
          }
        Text(caption, color = if (listening) JColors.Cyan else JColors.TextDim, fontSize = 15.sp, textAlign = TextAlign.Center)
        if (lastAnswer != null) {
          Spacer(Modifier.height(8.dp))
          Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
            Text(lastAnswer, color = JColors.Text, fontSize = 16.sp, lineHeight = 22.sp)
          }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier.weight(1f),
            placeholder = { Text("Или напиши…", color = JColors.TextDim) },
            singleLine = true,
            shape = RoundedCornerShape(22.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = {
              send(input)
              input = ""
            }),
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = JColors.Violet,
                unfocusedBorderColor = JColors.PanelBorder,
                cursorColor = JColors.Cyan,
              ),
            trailingIcon = {
              if (input.isNotBlank()) {
                IconButton(onClick = {
                  send(input)
                  input = ""
                }) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Отправить", tint = JColors.Cyan) }
              }
            },
          )
          Spacer(Modifier.size(10.dp))
          val busy = mode != Mode.IDLE
          Box(
            Modifier.size(54.dp)
              .clip(CircleShape)
              .background(
                Brush.radialGradient(
                  if (busy) listOf(JColors.Red, Color(0xFF6A1028)) else listOf(JColors.VioletLight, JColors.Violet)
                )
              )
              .clickable {
                when {
                  busy -> g.assistant.stop()
                  listening -> g.voice.stop()
                  hasMic() -> listen()
                }
              },
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              if (busy || listening) Icons.Filled.Stop else Icons.Filled.Mic,
              contentDescription = null,
              tint = Color.White,
              modifier = Modifier.size(26.dp),
            )
          }
        }
        if (!hasMic()) {
          Text("Разреши микрофон в Джарвисе → «Настройка», чтобы говорить.", color = JColors.Amber, fontSize = 12.sp)
        }
      }
    }

    confirm?.let { req ->
      AlertDialog(
        onDismissRequest = { g.feed.answerConfirm(false) },
        title = { Text("Джарвис спрашивает") },
        text = { Text(req.question) },
        confirmButton = { TextButton(onClick = { g.feed.answerConfirm(true) }) { Text("Да", color = JColors.Cyan) } },
        dismissButton = { TextButton(onClick = { g.feed.answerConfirm(false) }) { Text("Нет", color = JColors.TextDim) } },
        containerColor = Color(0xFF0E1330),
      )
    }
  }
}
