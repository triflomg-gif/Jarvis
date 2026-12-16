package com.jarvis.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.ChatMessage
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.core.Mode

@Composable
fun HomeScreen(onMic: () -> Unit, onOpenSetup: () -> Unit, needsSetup: Boolean) {
  val g = JarvisApp.graph
  val messages by g.feed.messages.collectAsState()
  val mode by g.feed.mode.collectAsState()
  val listening by g.voice.listening.collectAsState()
  val partial by g.voice.partial.collectAsState()
  val level by g.voice.level.collectAsState()
  val speaking by g.speaker.speaking.collectAsState()
  val brain by g.brain.status.collectAsState()
  var input by remember { mutableStateOf("") }
  val listState = rememberLazyListState()

  LaunchedEffect(messages.size, messages.lastOrNull()?.text?.length) {
    if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
  }

  Column(Modifier.padding(horizontal = 16.dp)) {
    // Шапка
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
      Text("Д Ж А Р В И С", color = JColors.TextDim, fontSize = 13.sp, letterSpacing = 3.sp, modifier = Modifier.weight(1f))
      StatusChip(brain.text, brain.ready, brain.loading)
    }

    if (needsSetup) {
      Spacer(Modifier.height(10.dp))
      Box(
        Modifier.fillMaxWidth()
          .clip(RoundedCornerShape(14.dp))
          .background(JColors.Violet.copy(alpha = 0.18f))
          .border(1.dp, JColors.Violet.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
          .clickable { onOpenSetup() }
          .padding(12.dp)
      ) {
        Text("Настрой меня: скачай мозг и включи агента → вкладка «Настройка»", color = JColors.Text, fontSize = 14.sp)
      }
    }

    // Сфера
    Box(Modifier.fillMaxWidth().height(230.dp), contentAlignment = Alignment.Center) {
      Orb(mode, listening, level, speaking, Modifier.size(220.dp).clickable { onMic() })
    }
    val caption =
      when {
        listening -> partial.ifBlank { "Слушаю…" }
        mode == Mode.THINKING -> "Думаю…"
        mode == Mode.ACTING -> "Работаю в приложениях…"
        messages.isEmpty() -> "Нажми на сферу или микрофон и скажи, что сделать"
        else -> ""
      }
    Text(
      caption,
      color = JColors.TextDim,
      fontSize = 15.sp,
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth().height(44.dp),
      maxLines = 2,
    )

    // Лента
    LazyColumn(
      state = listState,
      modifier = Modifier.weight(1f).fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      items(messages, key = { it.id }) { m -> Bubble(m) }
    }

    // Ввод
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
      OutlinedTextField(
        value = input,
        onValueChange = { input = it },
        modifier = Modifier.weight(1f),
        placeholder = { Text("Напиши команду…", color = JColors.TextDim) },
        maxLines = 3,
        shape = RoundedCornerShape(22.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = {
          g.submit(input)
          input = ""
        }),
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedBorderColor = JColors.Violet,
            unfocusedBorderColor = JColors.PanelBorder,
            focusedContainerColor = JColors.Panel,
            unfocusedContainerColor = JColors.Panel,
            cursorColor = JColors.Cyan,
          ),
        trailingIcon = {
          if (input.isNotBlank()) {
            IconButton(onClick = {
              g.submit(input)
              input = ""
            }) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Отправить", tint = JColors.Cyan) }
          }
        },
      )
      Spacer(Modifier.size(10.dp))
      val busy = mode != Mode.IDLE
      Box(
        Modifier.size(58.dp)
          .clip(CircleShape)
          .background(
            Brush.radialGradient(
              if (busy) listOf(JColors.Red, Color(0xFF7A1430)) else listOf(JColors.VioletLight, JColors.Violet)
            )
          )
          .clickable {
            if (busy) g.assistant.stop() else onMic()
          },
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          if (busy || listening) Icons.Filled.Stop else Icons.Filled.Mic,
          contentDescription = if (busy) "Стоп" else "Говорить",
          tint = Color.White,
          modifier = Modifier.size(28.dp),
        )
      }
    }
  }
}

@Composable
private fun Bubble(m: ChatMessage) {
  Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start) {
    Box(
      Modifier.widthIn(max = 300.dp)
        .clip(RoundedCornerShape(16.dp))
        .background(if (m.fromUser) JColors.Violet.copy(alpha = 0.28f) else JColors.Panel)
        .border(
          1.dp,
          if (m.fromUser) JColors.Violet.copy(alpha = 0.5f) else JColors.PanelBorder,
          RoundedCornerShape(16.dp),
        )
        .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
      Text(m.text, color = JColors.Text, fontSize = 15.sp, lineHeight = 20.sp)
    }
  }
}

@Composable
fun StatusChip(text: String, ready: Boolean, loading: Boolean) {
  val c = when {
    loading -> JColors.Amber
    ready -> JColors.Green
    else -> JColors.Red
  }
  Row(
    Modifier.clip(RoundedCornerShape(12.dp))
      .background(c.copy(alpha = 0.12f))
      .border(1.dp, c.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
      .padding(horizontal = 10.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.size(7.dp).clip(CircleShape).background(c))
    Spacer(Modifier.size(6.dp))
    Text(text, color = JColors.Text, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
  }
}
