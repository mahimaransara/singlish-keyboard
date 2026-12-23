package lk.singlish.keyboard

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.inputmethod.InputConnection

/** Voice typing through the speech service that is already on the phone. */
class Voice(
    private val context: Context,
    private val connection: () -> InputConnection?,
    private val status: (message: Int?, listening: Boolean) -> Unit,
) : RecognitionListener {
    private var recognizer: SpeechRecognizer? = null
    val listening get() = recognizer != null

    fun allowed() = context.checkPermission(Manifest.permission.RECORD_AUDIO, android.os.Process.myPid(), android.os.Process.myUid()) == PackageManager.PERMISSION_GRANTED

    fun start(sinhala: Boolean) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return status(R.string.voice_missing, false)
        val language = if (sinhala) "si-LK" else "en-US"
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).also {
            it.setRecognitionListener(this)
            it.startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            )
        }
        status(R.string.voice_listening, true)
    }

    /** Stops at once and keeps the words shown so far. */
    fun stop() {
        if (!listening) return
        connection()?.finishComposingText()
        end(null)
    }

    private fun end(message: Int?) {
        recognizer?.destroy()
        recognizer = null
        status(message, false)
    }

    private fun Bundle?.text() = this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

    override fun onPartialResults(results: Bundle?) {
        val text = results.text()
        if (listening && text.isNotEmpty()) connection()?.setComposingText(text, 1)
    }

    override fun onResults(results: Bundle?) {
        if (!listening) return
        val text = results.text()
        if (text.isNotEmpty()) connection()?.commitText("$text ", 1)
        end(if (text.isEmpty()) R.string.voice_nothing else null)
    }

    override fun onError(error: Int) {
        if (!listening) return
        connection()?.finishComposingText()
        end(
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> R.string.voice_nothing
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> R.string.voice_network
                LANGUAGE_NOT_SUPPORTED, LANGUAGE_UNAVAILABLE -> R.string.voice_language
                else -> R.string.voice_failed
            }
        )
    }

    override fun onReadyForSpeech(params: Bundle?) = Unit
    override fun onBeginningOfSpeech() = Unit
    override fun onRmsChanged(rms: Float) = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() = Unit
    override fun onEvent(type: Int, params: Bundle?) = Unit

    private companion object {
        // SpeechRecognizer names these only from Android 12.
        const val LANGUAGE_NOT_SUPPORTED = 12
        const val LANGUAGE_UNAVAILABLE = 13
    }
}
