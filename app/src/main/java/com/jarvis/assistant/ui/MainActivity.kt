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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
            0 -> HomeScreen(onMic = ::onMic, onOpenSetup = { tab = 2 }, needsSetup = needsSetup)
            1 -> JournalScreen()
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
        NavigationBar(containerColor = Color(0xE6070A1C)) {
          val colors =
            NavigationBarItemDefaults.colors(
              selectedIconColor = Color.White,
              selectedTextColor = JColors.Text,
              indicatorColor = JColors.Violet.copy(alpha = 0.45f),
              unselectedIconColor = JColors.TextDim,
              unselectedTextColor = JColors.TextDim,
            )
          NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Filled.Home, null) }, label = { Text("Главная") }, colors = colors)
          NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Filled.History, null) }, label = { Text("Журнал") }, colors = colors)
          NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Filled.Settings, null) }, label = { Text("Настройка") }, colors = colors)
        }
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
}
