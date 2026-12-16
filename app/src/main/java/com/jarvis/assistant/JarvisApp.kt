package com.jarvis.assistant

import android.app.Application
import android.content.Context
import com.jarvis.assistant.agent.JarvisAccessibilityService
import com.jarvis.assistant.brain.BrainManager
import com.jarvis.assistant.brain.ModelManager
import com.jarvis.assistant.core.ActionLog
import com.jarvis.assistant.core.Assistant
import com.jarvis.assistant.core.AssistantUi
import com.jarvis.assistant.core.Mode
import com.jarvis.assistant.core.Source
import com.jarvis.assistant.data.Settings
import com.jarvis.assistant.phone.AndroidPhoneActions
import com.jarvis.assistant.voice.Speaker
import com.jarvis.assistant.voice.VoiceInput
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class JarvisApp : Application() {
  lateinit var appGraph: AppGraph
    private set

  override fun onCreate() {
    super.onCreate()
    instance = this
    appGraph = AppGraph(this)
  }

  companion object {
    private lateinit var instance: JarvisApp
    val graph: AppGraph
      get() = instance.appGraph
  }
}

data class ChatMessage(val id: Long, val fromUser: Boolean, val text: String)

data class ConfirmRequest(val question: String, val answer: CompletableDeferred<Boolean>)

/** Все «детали» приложения в одном месте. Живут, пока жив процесс. */
class AppGraph(context: Context) {
  val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
  val settings = Settings(context)
  val log = ActionLog(File(context.filesDir, "journal.json"))
  val models = ModelManager(context, settings, scope)
  val brain = BrainManager(context, settings, models, log, scope)
  val speaker = Speaker(context, settings)
  val voice = VoiceInput(context)
  val phone = AndroidPhoneActions(context)
  val feed = Feed(speaker)

  val assistant =
    Assistant(
      brain = brain,
      phone = phone,
      ui = feed,
      log = log,
      agentDevice = { JarvisAccessibilityService.instance?.device },
      agentUi = { JarvisAccessibilityService.instance?.agentUi },
      userName = { settings.userName },
      ownPackage = context.packageName,
      returnAfterTask = { settings.returnAfterTask },
    )

  init {
    settings.detectGpuCrash()
    models.resume()
    // Модель грузим только когда открыт экран приложения (см. MainActivity),
    // а не при каждом запуске службы — чтобы не занимать память зря.
    brain.refreshStatus()
  }

  /** Отправить команду ассистенту (из текста или голоса). */
  fun submit(text: String, source: Source = Source.APP) {
    if (text.isBlank()) return
    speaker.stop()
    scope.launch { assistant.handle(text, source) }
  }
}

/** Лента сообщений и состояние экрана. Реализует связь ядра с интерфейсом. */
class Feed(private val speaker: Speaker) : AssistantUi {
  private val ids = AtomicLong(0)

  private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
  val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

  private val _mode = MutableStateFlow(Mode.IDLE)
  val mode: StateFlow<Mode> = _mode.asStateFlow()

  private val _confirm = MutableStateFlow<ConfirmRequest?>(null)
  val confirmRequest: StateFlow<ConfirmRequest?> = _confirm.asStateFlow()

  /** Виден ли сейчас экран приложения (тогда спрашиваем в нём, иначе — поверх всего). */
  private val _appVisible = MutableStateFlow(false)
  val appVisibleFlow: StateFlow<Boolean> = _appVisible.asStateFlow()
  var appVisible: Boolean
    get() = _appVisible.value
    set(v) {
      _appVisible.value = v
    }

  /** Видна ли мини-панель поверх другого приложения. */
  @Volatile var panelVisible = false

  override fun addUser(text: String) {
    val id = ids.incrementAndGet()
    _messages.update { (it + ChatMessage(id, true, text)).takeLast(200) }
  }

  override fun addAssistant(text: String): Long {
    val id = ids.incrementAndGet()
    _messages.update { (it + ChatMessage(id, false, text)).takeLast(200) }
    return id
  }

  override fun updateAssistant(id: Long, text: String) {
    _messages.update { list -> list.map { if (it.id == id) it.copy(text = text) else it } }
  }

  override fun setMode(mode: Mode) {
    _mode.value = mode
  }

  override fun speak(text: String) = speaker.speak(text)

  override suspend fun confirm(question: String): Boolean {
    val overlay = JarvisAccessibilityService.instance?.agentUi
    if (!appVisible && !panelVisible && overlay != null) return overlay.confirm(question)
    val req = ConfirmRequest(question, CompletableDeferred())
    _confirm.value = req
    val answer = withTimeoutOrNull(90_000) { req.answer.await() } ?: false
    if (_confirm.value === req) _confirm.value = null
    return answer
  }

  fun answerConfirm(value: Boolean) {
    val req = _confirm.value ?: return
    _confirm.value = null
    req.answer.complete(value)
  }

  fun clear() {
    _messages.value = emptyList()
  }
}
