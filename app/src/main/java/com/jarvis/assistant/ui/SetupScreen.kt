package com.jarvis.assistant.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.agent.JarvisAccessibilityService
import com.jarvis.assistant.brain.ModelState
import com.jarvis.assistant.core.LogKind
import com.jarvis.assistant.data.BrainMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun granted(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

@Composable
fun SetupScreen(
  resumeTick: Int,
  onRequestMic: () -> Unit,
  onRequestContacts: () -> Unit,
  onPickModelFile: () -> Unit,
) {
  val ctx = LocalContext.current
  val g = JarvisApp.graph
  val s = g.settings
  // Читаем версию настроек, чтобы экран перерисовывался при любом изменении.
  val settingsVersion = s.version.collectAsState().value
  val brainMode = remember(settingsVersion) { s.brainMode }
  val useGpu = remember(settingsVersion) { s.useGpu && !s.gpuCrashed }
  val gpuCrashed = remember(settingsVersion) { s.gpuCrashed }
  val speakReplies = remember(settingsVersion) { s.speakReplies }
  val listenOnOpen = remember(settingsVersion) { s.listenOnOpen }
  val preload = remember(settingsVersion) { s.preloadModel }
  val fastDecoding = remember(settingsVersion) { s.fastDecoding }
  val bubbleOn = remember(settingsVersion) { s.floatingBubble }
  val returnAfter = remember(settingsVersion) { s.returnAfterTask }
  val modelState by g.models.state.collectAsState()
  val brain by g.brain.status.collectAsState()
  val agentOn by JarvisAccessibilityService.connected.collectAsState()
  val micOk = remember(resumeTick) { granted(ctx, Manifest.permission.RECORD_AUDIO) }
  val contactsOk = remember(resumeTick) {
    granted(ctx, Manifest.permission.READ_CONTACTS) && granted(ctx, Manifest.permission.CALL_PHONE)
  }
  val ram = remember { g.models.totalRamGb() }

  Column(
    Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Text("Настройка", color = JColors.Text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)

    // 1. Мозг
    Section("1. Мозг (ИИ)", ok = brain.ready) {
      Text("Сейчас: ${brain.text}", color = JColors.TextDim, fontSize = 13.sp)
      if (!brain.ready && !brain.loading) {
        Text(g.brain.unavailableReason(), color = JColors.Amber, fontSize = 13.sp)
      }
      Spacer(Modifier.height(8.dp))
      Text("Gemma 4 на телефоне — бесплатно, без интернета, 2,6 ГБ", color = JColors.Text, fontSize = 15.sp)
      val ramText = "Оперативная память телефона: %.1f ГБ".format(ram)
      Text(
        if (ram < 7.3) "$ramText — маловато (нужно 8 ГБ). Может не запуститься; тогда используй Gemini ниже." else "$ramText — подходит.",
        color = if (ram < 7.3) JColors.Amber else JColors.TextDim,
        fontSize = 12.sp,
      )
      Spacer(Modifier.height(6.dp))
      when (val st = modelState) {
        ModelState.Ready -> {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Модель скачана ✓", color = JColors.Green, modifier = Modifier.weight(1f))
            TextButton(onClick = {
              g.brain.unload()
              g.models.delete()
            }) { Text("Удалить", color = JColors.Red) }
          }
        }
        is ModelState.Downloading -> {
          val p = if (st.total > 0) st.done.toFloat() / st.total else 0f
          LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth(), color = JColors.Cyan)
          Text(
            "%s %.0f%% (%.2f из %.2f ГБ)".format(
              if (st.paused) "Пауза (ждёт сеть)…" else "Скачиваю…", p * 100, st.done / 1e9, st.total / 1e9,
            ),
            color = JColors.TextDim,
            fontSize = 12.sp,
          )
          TextButton(onClick = { g.models.cancelDownload() }) { Text("Отменить", color = JColors.Red) }
        }
        is ModelState.Importing -> {
          val p = if (st.total > 0) st.done.toFloat() / st.total else 0f
          LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth(), color = JColors.Cyan)
          Text("Копирую файл… %.0f%%".format(p * 100), color = JColors.TextDim, fontSize = 12.sp)
        }
        is ModelState.Error, ModelState.Missing -> {
          if (st is ModelState.Error) Text(st.message, color = JColors.Red, fontSize = 13.sp)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { g.models.startDownload() }, colors = ButtonDefaults.buttonColors(containerColor = JColors.Violet)) {
              Text("Скачать (лучше по Wi-Fi)")
            }
            OutlinedButton(onClick = onPickModelFile) { Text("Выбрать файл") }
          }
          Text(
            "«Выбрать файл» — если скачал gemma-4-E2B-it.litertlm на компьютере и перекинул на телефон.",
            color = JColors.TextDim,
            fontSize = 12.sp,
          )
        }
      }
      if (modelState == ModelState.Ready && brainMode != BrainMode.CLOUD && !brain.text.startsWith("Gemma") && !brain.loading) {
        OutlinedButton(onClick = { g.brain.preload() }) { Text("Загрузить мозг сейчас") }
      }

      Spacer(Modifier.height(8.dp))
      Text("Режим мозга", color = JColors.Text, fontSize = 15.sp)
      ModeRow("Авто: быстрый Gemini, без интернета — телефон", brainMode == BrainMode.AUTO) { s.brainMode = BrainMode.AUTO; g.brain.refreshStatus() }
      ModeRow("Только телефон (офлайн, приватно, медленнее)", brainMode == BrainMode.LOCAL) { s.brainMode = BrainMode.LOCAL; g.brain.refreshStatus() }
      ModeRow("Только облако Gemini", brainMode == BrainMode.CLOUD) { s.brainMode = BrainMode.CLOUD; g.brain.refreshStatus() }

      ToggleRow(
        "Ускорение видеокартой (GPU)",
        if (gpuCrashed) "Прошлая попытка на GPU упала — сейчас работает процессор. Включи снова, чтобы попробовать ещё раз."
        else "Быстрее. Если приложение вылетает при загрузке — выключи.",
        useGpu,
      ) {
        s.useGpu = it
        g.brain.unload()
      }
      ToggleRow("Ускоренная генерация (MTP)", "Gemma пишет ответ быстрее. Если начнёт глючить — выключи.", fastDecoding) {
        s.fastDecoding = it
        g.brain.unload()
      }

      Spacer(Modifier.height(8.dp))
      Text("⚡ Ускорить в 5–10 раз: бесплатный ключ Gemini", color = JColors.Amber, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
      Text(
        "Ключ без карты и оплаты: aistudio.google.com → Get API key → скопируй и вставь ниже. " +
          "Ответы станут почти мгновенными, а без интернета Джарвис сам перейдёт на мозг в телефоне. " +
          "На бесплатном ключе Google может использовать запросы для улучшения своих моделей.",
        color = JColors.TextDim,
        fontSize = 12.sp,
      )
      TextButton(onClick = { open(ctx, "https://aistudio.google.com/app/apikey") }) { Text("Открыть Google AI Studio", color = JColors.Cyan) }
      var key by remember { mutableStateOf(s.geminiKey) }
      var model by remember { mutableStateOf(s.geminiModel) }
      Field("Ключ Gemini", key, password = true) {
        key = it
        s.geminiKey = it
        g.brain.refreshStatus()
      }
      Field("Модель Gemini", model) {
        model = it
        s.geminiModel = it
      }
    }

    // 2. Агент
    Section("2. Агент (нажимает кнопки за тебя)", ok = agentOn) {
      Text(
        if (agentOn) "Включён ✓" else "Выключен. Открой «Спецвозможности» → «Установленные приложения» → «Джарвис — агент» → включи.",
        color = if (agentOn) JColors.Green else JColors.TextDim,
        fontSize = 13.sp,
      )
      if (!agentOn) {
        Button(
          onClick = { start(ctx, Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)) },
          colors = ButtonDefaults.buttonColors(containerColor = JColors.Violet),
        ) { Text("Открыть «Спецвозможности»") }
        Text(
          "Переключатель серый или пишет «Ограниченная настройка»? Это защита Android для приложений не из Google Play. " +
            "Нажми кнопку ниже → в правом верхнем углу ⋮ → «Разрешить ограниченные настройки», затем вернись сюда.",
          color = JColors.Amber,
          fontSize = 12.sp,
        )
        OutlinedButton(onClick = {
          start(ctx, Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
        }) { Text("О приложении") }
      }
    }

    // 3. Микрофон
    Section("3. Микрофон", ok = micOk) {
      if (micOk) Text("Разрешено ✓", color = JColors.Green, fontSize = 13.sp)
      else Button(onClick = onRequestMic, colors = ButtonDefaults.buttonColors(containerColor = JColors.Violet)) { Text("Разрешить микрофон") }
    }

    // 4. Контакты
    Section("4. Контакты и звонки", ok = contactsOk) {
      Text("Для команд «позвони маме», «напиши Ане».", color = JColors.TextDim, fontSize = 12.sp)
      if (contactsOk) Text("Разрешено ✓", color = JColors.Green, fontSize = 13.sp)
      else Button(onClick = onRequestContacts, colors = ButtonDefaults.buttonColors(containerColor = JColors.Violet)) { Text("Разрешить") }
    }

    // 5. Работа поверх приложений
    Section("5. Поверх других приложений", ok = bubbleOn && agentOn) {
      ToggleRow(
        "Плавающая сфера",
        "Маленькая сфера на краю экрана: нажал — и говоришь задачу, не открывая Джарвиса. Двигается пальцем. Нужен включённый агент (пункт 2).",
        bubbleOn,
      ) { s.floatingBubble = it }
      ToggleRow(
        "Возвращать обратно после задачи",
        "Например, отправил сообщение в Telegram — и снова там, где был.",
        returnAfter,
      ) { s.returnAfterTask = it }
    }

    // 6. Голос и прочее
    Section("6. Голос и характер", ok = true) {
      ToggleRow("Озвучивать ответы", null, speakReplies) { s.speakReplies = it }
      ToggleRow("Слушать сразу при открытии", "Открыл приложение — и сразу говоришь команду.", listenOnOpen) { s.listenOnOpen = it }
      ToggleRow("Загружать мозг при открытии", "Первая команда будет быстрее, но занимает память.", preload) { s.preloadModel = it }
      var name by remember { mutableStateOf(s.userName) }
      Field("Как к тебе обращаться", name) {
        name = it
        s.userName = it
      }
    }
    Spacer(Modifier.height(24.dp))
  }
}

@Composable
fun JournalScreen() {
  val g = JarvisApp.graph
  val entries by g.log.entries.collectAsState()
  val fmt = remember { SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()) }
  Column(Modifier.padding(16.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text("Журнал действий", color = JColors.Text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
      TextButton(onClick = { g.log.clear() }) { Text("Очистить", color = JColors.Red) }
    }
    Text("Всё, что Джарвис сделал и о чём спрашивал.", color = JColors.TextDim, fontSize = 13.sp)
    Spacer(Modifier.height(10.dp))
    if (entries.isEmpty()) {
      Text("Пока пусто.", color = JColors.TextDim)
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
      items(entries.asReversed()) { e ->
        val (label, color) =
          when (e.kind) {
            LogKind.COMMAND -> "Команда" to JColors.Cyan
            LogKind.ACTION -> "Действие" to JColors.VioletLight
            LogKind.CONFIRM -> "Подтверждение" to JColors.Amber
            LogKind.RESULT -> "Готово" to JColors.Green
            LogKind.ERROR -> "Ошибка" to JColors.Red
            LogKind.INFO -> "Инфо" to JColors.TextDim
          }
        Column(
          Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(JColors.Panel)
            .border(1.dp, JColors.PanelBorder, RoundedCornerShape(12.dp))
            .padding(10.dp)
        ) {
          Row {
            Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(fmt.format(Date(e.time)), color = JColors.TextDim, fontSize = 11.sp)
          }
          Text(e.text, color = JColors.Text, fontSize = 14.sp)
        }
      }
    }
  }
}

// ---------- Мелкие элементы ----------

@Composable
private fun Section(title: String, ok: Boolean, content: @Composable ColumnScope.() -> Unit) {
  Column(
    Modifier.fillMaxWidth()
      .clip(RoundedCornerShape(18.dp))
      .background(JColors.Panel)
      .border(1.dp, if (ok) JColors.Green.copy(alpha = 0.35f) else JColors.PanelBorder, RoundedCornerShape(18.dp))
      .padding(14.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(title, color = JColors.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
      Icon(
        if (ok) Icons.Filled.CheckCircle else Icons.Filled.Error,
        contentDescription = null,
        tint = if (ok) JColors.Green else JColors.Amber,
        modifier = Modifier.size(20.dp),
      )
    }
    Spacer(Modifier.height(4.dp))
    content()
  }
}

@Composable
private fun ModeRow(text: String, selected: Boolean, onClick: () -> Unit) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    RadioButton(selected = selected, onClick = onClick)
    Text(text, color = JColors.Text, fontSize = 14.sp)
  }
}

@Composable
private fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
  Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      Text(title, color = JColors.Text, fontSize = 14.sp)
      if (subtitle != null) Text(subtitle, color = JColors.TextDim, fontSize = 12.sp)
    }
    Switch(
      checked = checked,
      onCheckedChange = onChange,
      colors = SwitchDefaults.colors(checkedTrackColor = JColors.Violet, checkedThumbColor = Color.White),
    )
  }
}

@Composable
private fun Field(label: String, value: String, password: Boolean = false, onChange: (String) -> Unit) {
  OutlinedTextField(
    value = value,
    onValueChange = onChange,
    label = { Text(label) },
    singleLine = true,
    modifier = Modifier.fillMaxWidth(),
    visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
    keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else KeyboardType.Text),
    colors =
      OutlinedTextFieldDefaults.colors(
        focusedBorderColor = JColors.Violet,
        unfocusedBorderColor = JColors.PanelBorder,
        cursorColor = JColors.Cyan,
      ),
  )
}

private fun start(ctx: Context, intent: Intent) {
  try {
    ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  } catch (_: Exception) {}
}

private fun open(ctx: Context, url: String) = start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
