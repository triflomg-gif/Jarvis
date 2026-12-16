package com.jarvis.assistant.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.agent.JarvisAccessibilityService
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

  private val g by lazy { JarvisApp.graph }
  private var resumeTick by mutableIntStateOf(0)
  private var autoListenPending = true

  private val micPermission =
    registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
      resumeTick++
      if (ok) startListening() else toast("Без микрофона можно писать команды текстом.")
    }

  private val contactsPermission =
    registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { resumeTick++ }

  private val pickModel =
    registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      if (uri != null) lifecycleScope.launch { g.models.importFrom(uri) }
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    if (g.settings.preloadModel) g.brain.preload()
    setContent { JarvisTheme { Root() } }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    autoListenPending = true
  }

  override fun onResume() {
    super.onResume()
    g.feed.appVisible = true
    resumeTick++
    g.brain.refreshStatus()
    if (autoListenPending && g.settings.listenOnOpen && hasMic() && !g.assistant.isBusy) startListening()
    autoListenPending = false
  }

  override fun onPause() {
    g.feed.appVisible = false
    g.voice.stop()
    super.onPause()
  }

  private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

  private fun onMic() {
    if (g.voice.listening.value) {
      g.voice.stop()
      return
    }
    if (!hasMic()) {
      micPermission.launch(Manifest.permission.RECORD_AUDIO)
      return
    }
    startListening()
  }

  private fun startListening() {
    g.speaker.stop()
    g.voice.start(onResult = { text -> g.submit(text) }, onError = { msg -> toast(msg) })
  }

  private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

  @Composable
  private fun Root() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val confirm by g.feed.confirmRequest.collectAsState()
    val agentOn by JarvisAccessibilityService.connected.collectAsState()
    val brain by g.brain.status.collectAsState()
    val needsSetup = (!brain.ready && !brain.loading) || !agentOn

    Box(Modifier.fillMaxSize()) {
      SpaceBackground()
      Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.weight(1f)) {
          when (tab) {
            0 -> HomeScreen(onOpenSetup = { tab = 3 }, needsSetup = needsSetup)
            1 -> JournalScreen()
            2 -> AbilitiesScreen(onTry = {
              tab = 0
              g.submit(it)
            })
            else ->
              SetupScreen(
                resumeTick = resumeTick,
                onRequestMic = { micPermission.launch(Manifest.permission.RECORD_AUDIO) },
                onRequestContacts = {
                  contactsPermission.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE))
                },
                onPickModelFile = { pickModel.launch(arrayOf("*/*")) },
              )
          }
        }
        BottomBar(tab, onTab = { tab = it }, onMic = {
          tab = 0
          onMic()
        })
      }
    }

    // Подтверждение для быстрых команд, когда приложение открыто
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

  @Composable
  private fun BottomBar(tab: Int, onTab: (Int) -> Unit, onMic: () -> Unit) {
    val mode by g.feed.mode.collectAsState()
    val listening by g.voice.listening.collectAsState()
    val busy = mode != com.jarvis.assistant.core.Mode.IDLE
    Row(
      Modifier.fillMaxWidth()
        .background(Color(0xE6070A1C))
        .padding(horizontal = 8.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      NavItem(Icons.Filled.Home, "Главная", tab == 0, Modifier.weight(1f)) { onTab(0) }
      NavItem(Icons.Filled.History, "Журнал", tab == 1, Modifier.weight(1f)) { onTab(1) }
      Box(Modifier.weight(1.2f), contentAlignment = Alignment.Center) {
        Box(
          Modifier.size(64.dp)
            .clip(CircleShape)
            .background(
              Brush.radialGradient(
                when {
                  busy -> listOf(JColors.Red, Color(0xFF6A1028))
                  listening -> listOf(JColors.Cyan, Color(0xFF1B4E7A))
                  else -> listOf(JColors.VioletLight, JColors.Violet, Color(0xFF3A2A8A))
                }
              )
            )
            .border(1.5.dp, Color.White.copy(alpha = 0.35f), CircleShape)
            .clickable { if (busy) g.assistant.stop() else onMic() },
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            if (busy || listening) Icons.Filled.Stop else Icons.Filled.Mic,
            contentDescription = if (busy) "Стоп" else "Говорить",
            tint = Color.White,
            modifier = Modifier.size(30.dp),
          )
        }
      }
      NavItem(Icons.Filled.AutoAwesome, "Умения", tab == 2, Modifier.weight(1f)) { onTab(2) }
      NavItem(Icons.Filled.Settings, "Настройка", tab == 3, Modifier.weight(1f)) { onTab(3) }
    }
  }

  @Composable
  private fun NavItem(icon: ImageVector, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
      modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Icon(icon, contentDescription = label, tint = if (selected) Color.White else JColors.TextDim, modifier = Modifier.size(24.dp))
      Text(label, color = if (selected) JColors.Text else JColors.TextDim, fontSize = 11.sp)
    }
  }
}
