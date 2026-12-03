package de.kriz.sprachassistent

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun UpdateSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AvailableUpdate?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    EditorialPanel {
        Text("App-Updates", style = MaterialTheme.typography.titleLarge)
        Text("Installierte Version ${BuildConfig.VERSION_NAME}")
        OutlinedButton(
            enabled = !checking,
            onClick = {
                checking = true
                result = null
                message = null
                scope.launch {
                    try {
                        result = AppUpdates.check()
                        message = result?.let { "Version ${it.version} ist verfügbar." }
                            ?: "Bei GitHub ist kein neueres Android-Update verfügbar."
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        message = "Die Updateprüfung ist gerade fehlgeschlagen. Bitte versuche es erneut."
                    } finally {
                        checking = false
                    }
                }
            }
        ) {
            Text(if (checking) "Prüfe auf Updates …" else "Auf Updates prüfen")
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        result?.let { update ->
            OutlinedButton(onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.url)))
                } catch (_: ActivityNotFoundException) {
                    message = "Auf diesem Gerät ist kein Browser für den APK-Download verfügbar."
                }
            }) { Text("Android-Update herunterladen") }
        }
    }
}
