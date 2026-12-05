package de.kriz.sprachassistent

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
    val preferences = remember(context) { AutomaticUpdateCheck(context) }
    var automatic by remember { mutableStateOf(preferences.enabled) }

    EditorialPanel {
        Text(tr(R.string.ui_app_updates), style = MaterialTheme.typography.titleLarge)
        Text(tr(R.string.ui_installierte_version_1_s, BuildConfig.VERSION_NAME))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr(R.string.ui_automatisch_nach_updates_suchen), modifier = Modifier.weight(1f))
            Switch(
                checked = automatic,
                onCheckedChange = { enabled -> preferences.enabled = enabled; automatic = enabled }
            )
        }
        Text(tr(R.string.ui_pruft_beim_offnen_hochstens_einmal_taglich_inst),
            color = MaterialTheme.colorScheme.onSurfaceVariant)

        OutlinedButton(
            enabled = !checking,
            onClick = {
                checking = true
                result = null
                message = null
                scope.launch {
                    try {
                        result = AppUpdates.check()
                        message = result?.let { tr(R.string.ui_version_1_s_ist_verfugbar, it.version) }
                            ?: tr(R.string.ui_bei_github_ist_kein_neueres_android_update_verf)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        message = tr(R.string.ui_die_updateprufung_ist_gerade_fehlgeschlagen_bit)
                    } finally {
                        checking = false
                    }
                }
            }
        ) {
            Text(if (checking) tr(R.string.ui_prufe_auf_updates) else tr(R.string.ui_auf_updates_prufen))
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        result?.let { update ->
            OutlinedButton(onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.url)))
                } catch (_: ActivityNotFoundException) {
                    message = tr(R.string.ui_auf_diesem_gerat_ist_kein_browser_fur_den_apk_d)
                }
            }) { Text(tr(R.string.ui_android_update_herunterladen)) }
        }
    }
}
