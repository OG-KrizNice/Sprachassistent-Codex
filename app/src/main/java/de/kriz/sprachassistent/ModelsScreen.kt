package de.kriz.sprachassistent

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import kotlin.math.roundToInt

@Composable
internal fun ModelsScreen(
    ai: LocalAiState,
    appearance: Appearance,
    onAppearance: (Appearance) -> Unit,
    onPrepareSpeech: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val download by ModelDownloadService.state.collectAsStateWithLifecycle()
    val downloader = remember(context) { ModelDownloader(context) }
    val partialBytes = remember(download.active, download.message) {
        if (download.active) 0L else downloader.partialBytes
    }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var launching by rememberSaveable { mutableStateOf(false) }
    var notificationsEnabled by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    var message by rememberSaveable { mutableStateOf("") }

    fun start() {
        try {
            ModelDownloadService.start(context)
            message = ""
        } catch (_: IllegalStateException) {
            message = "Download konnte nicht gestartet werden. Bitte versuche es erneut."
        } catch (_: SecurityException) {
            message = "Android hat den Start des Downloads abgelehnt."
        } finally {
            launching = false
        }
    }

    val requestNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        start()
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { EditorialHeading("Einstellungen", "Zurück", onBack) }
        item {
            EditorialPanel {
                Text("Darstellung", style = MaterialTheme.typography.titleLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Appearance.entries.forEach { option ->
                        FilterChip(
                            selected = appearance == option,
                            onClick = { onAppearance(option) },
                            label = { Text(option.title) }
                        )
                    }
                }
            }
        }
        item { UpdateSettings() }
        item {
            EditorialPanel {
                Text("Deutsche Spracherkennung", style = MaterialTheme.typography.titleLarge)
                Text("Erstellt deutsche Transkripte direkt auf diesem Gerät.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    ai.speechInstalled -> Text("Deutsch ist offline verfügbar.")
                    ai.speechInstalling -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(ai.speechStatus, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else -> {
                        Button(onClick = onPrepareSpeech) { Text("Deutsch herunterladen · ca. 45 MB") }
                        if (ai.speechStatus.isNotBlank()) Text(ai.speechStatus, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            EditorialPanel {
                Text("Lokales KI-Modell", style = MaterialTheme.typography.titleLarge)
                Text("Für Zusammenfassungen, Fragen und Korrekturvorschläge.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    download.active -> {
                        val transfer = download.transfer
                        val progress = transfer?.progress
                        if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        Text(transfer?.let {
                            val percentage = progress?.let { value -> " · ${(value * 100).roundToInt()} %" }.orEmpty()
                            "${it.amount}$percentage · ${it.speed}"
                        } ?: download.message)
                        OutlinedButton(onClick = { ModelDownloadService.pause(context) }) { Text("Pausieren") }
                    }
                    ai.modelInstalled || download.installed -> Text("Modell ist offline verfügbar.")
                    else -> {
                        Button(onClick = { confirm = true }, enabled = !launching) {
                            Text(if (partialBytes > 0) "Download fortsetzen" else "KI-Modell herunterladen · ${ModelDownloader.MODEL_SIZE_LABEL}")
                        }
                        if (download.message.isNotBlank()) Text(download.message, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
                    }
                }
                if (!notificationsEnabled && !ai.modelInstalled) {
                    Text("Für die Anzeige in der Android-Statusleiste sind App-Benachrichtigungen erforderlich.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }) { Text("Benachrichtigungen öffnen") }
                }
            }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Lokales KI-Modell laden?") },
            text = { Text("Das Modell ist etwa ${ModelDownloader.MODEL_SIZE_LABEL} groß. Der Download kann pausiert und später fortgesetzt werden.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    launching = true
                    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                            context, Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED) {
                        requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else start()
                }) { Text("Download starten") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Abbrechen") } }
        )
    }
}
