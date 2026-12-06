package de.kriz.sprachassistent

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

@Composable
internal fun Modifier.assistantSwipe(
    rtl: Boolean, onPrevious: (() -> Unit)? = null, onNext: (() -> Unit)? = null
): Modifier {
    val previous by rememberUpdatedState(onPrevious)
    val next by rememberUpdatedState(onNext)
    return pointerInput(rtl) {
        val threshold = 64.dp.toPx()
        val direction = if (rtl) -1 else 1
        var distance = 0f
        detectHorizontalDragGestures(
            onDragStart = { distance = 0f },
            onDragEnd = {
                if (distance * direction <= -threshold) next?.invoke()
                if (distance * direction >= threshold) previous?.invoke()
            }
        ) { _, amount -> distance += amount }
    }
}

@Composable
internal fun MemoryVoiceButton(enabled: Boolean, onText: (String) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val result by rememberUpdatedState(onText)
    val error by rememberUpdatedState(onError)
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var listening by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { recognizer?.destroy() } }

    fun listen() {
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            error("Auf diesem Gerät ist keine Android-Offline-Spracheingabe verfügbar.")
            return
        }
        try {
            val speech = recognizer ?: SpeechRecognizer.createOnDeviceSpeechRecognizer(context).also { recognizer = it }
            speech.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
                override fun onError(errorCode: Int) {
                    listening = false
                    error("Die Offline-Spracheingabe hat keinen Text erkannt. Du kannst auch tippen.")
                }
                override fun onResults(results: Bundle?) {
                    listening = false
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!text.isNullOrBlank()) result(text)
                }
            })
            listening = true
            speech.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, AppLanguage.locale.toLanguageTag()))
        } catch (_: RuntimeException) {
            listening = false
            error("Die Offline-Spracheingabe konnte nicht gestartet werden.")
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) listen() else error("Für die Spracheingabe ist Mikrofonzugriff nötig.")
    }
    androidx.compose.material3.IconButton(enabled = enabled, onClick = {
        if (listening) recognizer?.stopListening()
        else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen()
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }) {
        androidx.compose.material3.Icon(
            androidx.compose.ui.res.painterResource(if (listening) R.drawable.ic_memory_stop else R.drawable.ic_memory_mic),
            contentDescription = if (listening) "Aufnahme beenden" else "Sprechen · Android Offline"
        )
    }
}
