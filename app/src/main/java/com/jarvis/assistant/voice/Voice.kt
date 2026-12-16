package com.jarvis.assistant.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.jarvis.assistant.data.Settings
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Распознавание речи (системный распознаватель Google, русский язык). Вызывать из главного потока. */
class VoiceInput(private val context: Context) {

  private var recognizer: SpeechRecognizer? = null

  private val _listening = MutableStateFlow(false)
  val listening: StateFlow<Boolean> = _listening.asStateFlow()

  private val _partial = MutableStateFlow("")
  val partial: StateFlow<String> = _partial.asStateFlow()

  /** Громкость голоса 0..1 — для «дыхания» сферы. */
  private val _level = MutableStateFlow(0f)
  val level: StateFlow<Float> = _level.asStateFlow()

  fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

  fun start(onResult: (String) -> Unit, onError: (String) -> Unit) {
    if (!isAvailable()) {
      onError("На телефоне нет распознавания речи. Установи приложение Google и повтори.")
      return
    }
    stop()
    val r = SpeechRecognizer.createSpeechRecognizer(context)
    recognizer = r
    r.setRecognitionListener(
      object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
          _listening.value = true
        }

        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {
          _level.value = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
          _level.value = 0f
        }

        override fun onError(error: Int) {
          finish()
          val msg =
            when (error) {
              SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> null // просто тишина
              SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нет доступа к микрофону. Вкладка «Настройка» → «Микрофон»."
              SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                "Распознаванию речи нужен интернет. Или скачай русский язык для офлайн-распознавания в настройках Google."
              SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Микрофон занят, попробуй ещё раз."
              else -> "Не расслышал (ошибка $error)."
            }
          if (msg != null) onError(msg)
        }

        override fun onResults(results: Bundle?) {
          val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
          finish()
          if (text.isNotBlank()) onResult(text)
        }

        override fun onPartialResults(partialResults: Bundle?) {
          val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
          if (text.isNotBlank()) _partial.value = text
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
      }
    )
    val intent =
      Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    _partial.value = ""
    _listening.value = true
    try {
      r.startListening(intent)
    } catch (e: Exception) {
      finish()
      onError("Не удалось включить микрофон: ${e.message}")
    }
  }

  private fun finish() {
    _listening.value = false
    _level.value = 0f
    _partial.value = ""
    try {
      recognizer?.destroy()
    } catch (_: Exception) {}
    recognizer = null
  }

  fun stop() {
    try {
      recognizer?.cancel()
    } catch (_: Exception) {}
    finish()
  }
}

/** Озвучка ответов системным синтезатором речи. */
class Speaker(context: Context, private val settings: Settings) {

  private var ready = false
  private val _speaking = MutableStateFlow(false)
  val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

  private val tts: TextToSpeech =
    TextToSpeech(context.applicationContext) { status ->
      if (status == TextToSpeech.SUCCESS) {
        ready = true
        configure()
      }
    }

  private fun configure() {
    val r = tts.setLanguage(Locale.forLanguageTag("ru-RU"))
    if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
      tts.setLanguage(Locale.getDefault())
    }
    tts.setSpeechRate(1.05f)
    tts.setOnUtteranceProgressListener(
      object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
          _speaking.value = true
        }

        override fun onDone(utteranceId: String?) {
          _speaking.value = false
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
          _speaking.value = false
        }
      }
    )
  }

  fun speak(text: String) {
    if (!settings.speakReplies || !ready || text.isBlank()) return
    tts.speak(text.take(TextToSpeech.getMaxSpeechInputLength() - 1), TextToSpeech.QUEUE_FLUSH, null, "jarvis")
  }

  fun stop() {
    if (ready) tts.stop()
    _speaking.value = false
  }
}
