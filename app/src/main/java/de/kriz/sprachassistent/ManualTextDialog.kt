package de.kriz.sprachassistent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private const val MAX_ENTRY_LENGTH = 30_000

@Composable
internal fun ManualTextDialog(
    date: LocalDate,
    onDismiss: () -> Unit,
    onSaved: (warning: String?) -> Unit
) {
    val context = LocalContext.current.applicationContext
    val store = remember(context) { DayStore(context) }
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable(date.toString()) { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by rememberSaveable(date.toString()) { mutableStateOf<String?>(null) }
    val limitExceeded = draft.length > MAX_ENTRY_LENGTH

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(tr(R.string.ui_text_eingeben)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr(R.string.ui_wird_den_eigenen_notizen_fur_1_s_hinzugefugt, date.format(dayDateFormat)))
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it; error = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(tr(R.string.ui_dein_text)) },
                    minLines = 4,
                    maxLines = 8,
                    readOnly = saving,
                    isError = limitExceeded
                )
                if (limitExceeded) {
                    Text(tr(R.string.ui_bitte_hochstens_30_000_zeichen_pro_eintrag), color = MaterialTheme.colorScheme.error)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && !limitExceeded && draft.isNotBlank(),
                onClick = {
                    if (saving) return@TextButton
                    saving = true
                    val entry = draft
                    scope.launch {
                        try {
                            val warning = withContext(Dispatchers.IO) {
                                store.appendManualText(date, entry)
                                runCatching { AutomaticAnalysis.noteSaved(context, date) }
                                    .exceptionOrNull()?.let {
                                        tr(R.string.ui_text_gespeichert_die_automatische_auswertung_ko)
                                    }
                            }
                            onSaved(warning)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            error = tr(R.string.ui_der_text_konnte_nicht_gespeichert_werden_versuc)
                        } finally {
                            saving = false
                        }
                    }
                }
            ) { Text(if (saving) tr(R.string.ui_speichert) else tr(R.string.ui_speichern)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text(tr(R.string.ui_abbrechen)) } }
    )
}
