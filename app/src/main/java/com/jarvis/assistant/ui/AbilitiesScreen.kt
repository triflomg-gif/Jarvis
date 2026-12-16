package com.jarvis.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class Ability(val title: String, val note: String, val color: Color, val examples: List<String>)

private val abilities =
  listOf(
    Ability("Разговор", "Обычный ИИ-собеседник с памятью разговора", JColors.Cyan,
      listOf("Расскажи интересный факт", "Придумай поздравление маме", "Как сварить идеальный рис?")),
    Ability("Агент", "Сам открывает приложения и нажимает кнопки. Деньги и отправка — только после твоего «да»", JColors.Amber,
      listOf("Закажи такси домой", "Напиши в телеграм Ане, что опоздаю", "Найди в ютубе рецепт борща", "Открой настройки и включи Bluetooth")),
    Ability("Мгновенно, без ИИ", "Работают сразу, даже без модели", JColors.Green,
      listOf("Позвони маме", "Будильник на 7:30", "Таймер на 10 минут", "Включи фонарик", "Сделай погромче", "Который час")),
    Ability("Поверх любых приложений", "Нажми плавающую сферу на краю экрана — и говори, не открывая Джарвиса", JColors.VioletLight,
      emptyList()),
  )

@Composable
fun AbilitiesScreen(onTry: (String) -> Unit) {
  Column(
    Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text("Что я умею", color = JColors.Text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
    Text("Нажми на пример — и я сразу его выполню.", color = JColors.TextDim, fontSize = 13.sp)
    abilities.forEach { a ->
      Column(
        Modifier.fillMaxWidth()
          .clip(RoundedCornerShape(18.dp))
          .background(JColors.Panel)
          .border(1.dp, a.color.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
          .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(a.title, color = a.color, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(a.note, color = JColors.TextDim, fontSize = 13.sp)
        a.examples.forEach { ex ->
          Text(
            "«$ex»",
            color = JColors.Text,
            fontSize = 15.sp,
            modifier =
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(a.color.copy(alpha = 0.08f))
                .clickable { onTry(ex) }
                .padding(horizontal = 12.dp, vertical = 10.dp),
          )
        }
      }
    }
    Spacer(Modifier.height(16.dp))
  }
}
