package com.jarvis.assistant.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.ChatMessage
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.core.LogKind
import com.jarvis.assistant.core.Mode
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

fun greeting(): String {
  val h = LocalDateTime.now().hour
  return when {
    h < 5 -> "Доброй ночи"
    h < 12 -> "Доброе утро"
    h < 18 -> "Добрый день"
    else -> "Добрый вечер"
  }
}

@Composable
fun HomeScreen(onOpenSetup: () -> Unit, needsSetup: Boolean) {
  val g = JarvisApp.graph
  val messages by g.feed.messages.collectAsState()
  val mode by g.feed.mode.collectAsState()
  val listening by g.voice.listening.collectAsState()
  val partial by g.voice.partial.collectAsState()
  val level by g.voice.level.collectAsState()
  val speaking by g.speaker.speaking.collectAsState()
  val brain by g.brain.status.collectAsState()
  val log by g.log.entries.collectAsState()
  var input by remember { mutableStateOf("") }
  val listState = rememberLazyListState()
  val empty = messages.isEmpty()
  val sphereHeight by animateDpAsState(if (empty) 380.dp else 250.dp, tween(500), label = "sphereH")
  val name = g.settings.userName.ifBlank { "сэр" }

  LaunchedEffect(messages.size, messages.lastOrNull()?.text?.length) {
    if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
  }

  Column(Modifier.padding(horizontal = 18.dp)) {
    // Шапка
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text("J · A · R · V · I · S", color = JColors.TextDim, fontSize = 11.sp, letterSpacing = 2.sp)
        Text("${greeting()}, $name", color = JColors.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(
          LocalDateTime.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.forLanguageTag("ru"))),
          color = JColors.TextDim,
          fontSize = 12.sp,
        )
      }
      StatusChip(brain.text, brain.ready, brain.loading)
    }

    if (needsSetup) {
      Spacer(Modifier.height(8.dp))
      Box(
        Modifier.fillMaxWidth()
          .clip(RoundedCornerShape(14.dp))
          .background(JColors.Violet.copy(alpha = 0.16f))
          .border(1.dp, JColors.Violet.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
          .clickable { onOpenSetup() }
          .padding(horizontal = 12.dp, vertical = 9.dp)
      ) {
        Text("Настрой меня за минуту → «Настройка»", color = JColors.Text, fontSize = 13.sp)
      }
    }

    // Сфера
    Box(Modifier.fillMaxWidth().height(sphereHeight), contentAlignment = Alignment.Center) {
      Sphere3D(mode, listening, level, speaking, Modifier.fillMaxWidth().height(sphereHeight))
    }

    val caption =
      when {
        listening -> partial.ifBlank { "Слушаю…" }
        mode == Mode.THINKING -> "Думаю…"
        mode == Mode.ACTING -> "Работаю в приложениях"
        empty -> "Скажи или напиши, что сделать"
        else -> ""
      }
    if (caption.isNotEmpty()) {
      Text(
        caption,
        color = if (listening) JColors.Cyan else JColors.TextDim,
        fontSize = if (listening) 18.sp else 14.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        maxLines = 2,
      )
    }

    // Живые шаги агента
    AnimatedVisibility(visible = mode == Mode.ACTING) {
      val steps = log.takeLast(4).filter { it.kind == LogKind.ACTION || it.kind == LogKind.CONFIRM }
      Column(
        Modifier.fillMaxWidth()
          .padding(bottom = 8.dp)
          .clip(RoundedCornerShape(16.dp))
          .background(JColors.Amber.copy(alpha = 0.08f))
          .border(1.dp, JColors.Amber.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
          .padding(12.dp)
          .animateContentSize()
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("АГЕНТ РАБОТАЕТ", color = JColors.Amber, fontSize = 11.sp, letterSpacing = 1.5.sp, modifier = Modifier.weight(1f))
          Text(
            "Стоп",
            color = JColors.Red,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { g.assistant.stop() }.padding(6.dp),
          )
        }
        steps.forEach { Text("› ${it.text}", color = JColors.Text, fontSize = 13.sp, maxLines = 1) }
      }
    }

    // Лента или подсказки
    if (empty) {
      Suggestions { g.submit(it) }
      Spacer(Modifier.weight(1f))
    } else {
      LazyColumn(
        state = listState,
        modifier = Modifier.weight(1f).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        items(messages, key = { it.id }) { m -> MessageRow(m) }
      }
    }

    // Поле ввода
    OutlinedTextField(
      value = input,
      onValueChange = { input = it },
      modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
      placeholder = { Text("Спроси что-нибудь или дай задачу…", color = JColors.TextDim) },
      maxLines = 4,
      shape = RoundedCornerShape(24.dp),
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
  }
}

@Composable
private fun Suggestions(onPick: (String) -> Unit) {
  val items = listOf("Что ты умеешь?", "Закажи такси домой", "Таймер на 5 минут", "Расскажи интересный факт", "Включи фонарик")
  Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    items.forEach { s ->
      Text(
        s,
        color = JColors.Text,
        fontSize = 13.sp,
        modifier =
          Modifier.clip(RoundedCornerShape(16.dp))
            .background(JColors.Panel)
            .border(1.dp, JColors.PanelBorder, RoundedCornerShape(16.dp))
            .clickable { onPick(s) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
      )
    }
  }
}

@Composable
fun MessageRow(m: ChatMessage) {
  if (m.fromUser) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
      Box(
        Modifier.widthIn(max = 290.dp)
          .clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp))
          .background(Brush.linearGradient(listOf(JColors.Violet.copy(alpha = 0.55f), JColors.Violet.copy(alpha = 0.30f))))
          .padding(horizontal = 13.dp, vertical = 9.dp)
      ) {
        Text(m.text, color = JColors.Text, fontSize = 15.sp, lineHeight = 20.sp)
      }
    }
  } else {
    Row(Modifier.fillMaxWidth()) {
      Box(
        Modifier.padding(top = 4.dp)
          .size(10.dp)
          .clip(CircleShape)
          .background(Brush.radialGradient(listOf(JColors.Cyan, JColors.Violet)))
      )
      Spacer(Modifier.width(10.dp))
      Text(m.text, color = JColors.Text, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.weight(1f))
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
