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
    themes: ThemeControls,
    onPrepareSpeech: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val ui = LocalAssistantUi.current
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
            message = tr(R.string.ui_download_konnte_nicht_gestartet_werden_bitte_ve)
        } catch (_: SecurityException) {
            message = tr(R.string.ui_android_hat_den_start_des_downloads_abgelehnt)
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
        item { EditorialHeading(tr(R.string.ui_einstellungen), tr(R.string.ui_zuruck), onBack) }
        item {
            EditorialPanel {
                Text(tr(R.string.ui_darstellung), style = MaterialTheme.typography.titleLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Appearance.entries.forEach { option ->
                        FilterChip(
                            selected = appearance == option,
                            onClick = { onAppearance(option) },
                            enabled = !themes.busy,
                            label = { Text(option.title) }
                        )
                    }
                }
                ImportedThemeSettings(themes)
                Text("Oberflächengröße · ${kotlin.math.round(ui.scale * 100).toInt()} %")
                androidx.compose.material3.Slider(
                    value = ui.scale, onValueChange = ui::setUiScale,
                    valueRange = 0.8f..1.25f, steps = 8
                )
                TextButton(onClick = { ui.setUiScale(1f) }) { Text("Auf 100 % zurücksetzen") }
            }
        }
        item {
            EditorialPanel {
                Text("Spracheingabe im Gedächtnis", style = MaterialTheme.typography.titleLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VoiceInput.entries.forEach { option ->
                        FilterChip(ui.voice == option, { ui.selectVoice(option) }, label = { Text(option.label) })
                    }
                }
                if (ui.voice == VoiceInput.MURENA) Text("Murena verwendet die in Android aktive Tastatur. Wähle die Murena-Spracheingabe dort einmal aus.")
            }
        }
        item { LanguageSettings() }
        item { UpdateSettings() }
        item {
            EditorialPanel {
                Text(tr(R.string.ui_deutsche_spracherkennung), style = MaterialTheme.typography.titleLarge)
                Text(tr(R.string.ui_erstellt_deutsche_transkripte_direkt_auf_diesem), color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    ai.speechInstalled -> Text(tr(R.string.ui_deutsch_ist_offline_verfugbar))
                    ai.speechInstalling -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(ai.speechStatus, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else -> {
                        Button(onClick = onPrepareSpeech) { Text(tr(R.string.ui_deutsch_herunterladen_ca_45_mb)) }
                        if (ai.speechStatus.isNotBlank()) Text(ai.speechStatus, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            EditorialPanel {
                Text(tr(R.string.ui_lokales_ki_modell), style = MaterialTheme.typography.titleLarge)
                Text(tr(R.string.ui_fur_zusammenfassungen_fragen_und_korrekturvorsc), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        OutlinedButton(onClick = { ModelDownloadService.pause(context) }) { Text(tr(R.string.ui_pausieren)) }
                    }
                    ai.modelInstalled || download.installed -> Text(tr(R.string.ui_modell_ist_offline_verfugbar))
                    else -> {
                        Button(onClick = { confirm = true }, enabled = !launching) {
                            Text(if (partialBytes > 0) tr(R.string.ui_download_fortsetzen) else tr(R.string.ui_ki_modell_herunterladen_1_s, ModelDownloader.MODEL_SIZE_LABEL))
                        }
                        if (download.message.isNotBlank()) Text(download.message, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
                    }
                }
                if (!notificationsEnabled && !ai.modelInstalled) {
                    Text(tr(R.string.ui_fur_die_anzeige_in_der_android_statusleiste_sin), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }) { Text(tr(R.string.ui_benachrichtigungen_offnen)) }
                }
            }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(tr(R.string.ui_lokales_ki_modell_laden)) },
            text = { Text(tr(R.string.ui_das_modell_ist_etwa_1_s_gross_der_download_kann, ModelDownloader.MODEL_SIZE_LABEL)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    launching = true
                    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                            context, Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED) {
                        requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else start()
                }) { Text(tr(R.string.ui_download_starten)) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(tr(R.string.ui_abbrechen)) } }
        )
    }
}
