package de.kriz.sprachassistent

import android.content.SharedPreferences
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

internal enum class VoiceInput(val label: String) {
    WHISPER("WhisperIME+"), ANDROID("Android Offline"), MURENA("Murena")
}

@Stable
internal class AssistantUiPreferences(private val store: SharedPreferences) {
    var scale by mutableFloatStateOf(store.getFloat("ui_scale", 1f).coerceIn(0.8f, 1.25f))
        private set
    var voice by mutableStateOf(VoiceInput.entries.firstOrNull {
        it.name == store.getString("voice_input", null)
    } ?: VoiceInput.WHISPER)
        private set

    fun setUiScale(value: Float) {
        scale = value.coerceIn(0.8f, 1.25f)
        store.edit().putFloat("ui_scale", scale).apply()
    }

    fun selectVoice(value: VoiceInput) {
        voice = value
        store.edit().putString("voice_input", value.name).apply()
    }
}

internal val LocalAssistantUi = staticCompositionLocalOf<AssistantUiPreferences> {
    error("Darstellungseinstellungen fehlen")
}
