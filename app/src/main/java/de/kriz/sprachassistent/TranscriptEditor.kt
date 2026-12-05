package de.kriz.sprachassistent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

@Composable
internal fun TranscriptEditor(
    transcript: String,
    original: String,
    state: LocalAiState,
    onSuggest: (String, String, String) -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit,
    onSave: (String) -> Unit
) {
    var draft by androidx.compose.runtime.remember { mutableStateOf(TextFieldValue(transcript)) }
    var selectedStart by rememberSaveable { mutableStateOf(0) }
    var selectedEnd by rememberSaveable { mutableStateOf(0) }
    var showOriginal by rememberSaveable { mutableStateOf(false) }
    val start = draft.selection.min
    val end = draft.selection.max
    val hasSuggestion = state.suggestion.isNotBlank()
    val waiting = state.suggesting || hasSuggestion

    AlertDialog(
        onDismissRequest = {
            if (!state.suggesting) {
                onClear()
                onClose()
            }
        },
        title = { Text(tr(R.string.ui_transkript_korrigieren)) },
        text = {
            Column(
                Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    readOnly = waiting,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(tr(R.string.ui_transkript)) },
                    maxLines = 10
                )
                if (state.modelInstalled) {
                    Text(tr(R.string.ui_markiere_bis_zu_1_200_zeichen_fur_einen_lokalen))
                    TextButton(
                        onClick = {
                            selectedStart = start
                            selectedEnd = end
                            onSuggest(draft.text.substring(start, end),
                                draft.text.substring((start - 320).coerceAtLeast(0), start),
                                draft.text.substring(end, (end + 320).coerceAtMost(draft.text.length)))
                        },
                        enabled = !waiting && end - start in 1..1200
                    ) { Text(if (state.suggesting) tr(R.string.ui_vorschlag_wird_erstellt) else tr(R.string.ui_korrektur_vorschlagen)) }
                }
                if (hasSuggestion) {
                    Text(state.suggestion)
                    TextButton(onClick = {
                        if (selectedStart in 0..selectedEnd && selectedEnd <= draft.text.length) {
                            draft = TextFieldValue(
                                draft.text.replaceRange(selectedStart, selectedEnd, state.suggestion),
                                TextRange(selectedStart + state.suggestion.length)
                            )
                        }
                        onClear()
                    }) { Text(tr(R.string.ui_vorschlag_in_entwurf_ubernehmen)) }
                    TextButton(onClick = onClear) { Text(tr(R.string.ui_vorschlag_verwerfen)) }
                }
                if (original.isNotBlank()) {
                    TextButton(onClick = { showOriginal = !showOriginal }) {
                        Text(if (showOriginal) tr(R.string.ui_original_ausblenden) else tr(R.string.ui_original_anzeigen))
                    }
                    if (showOriginal) Text(original)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft.text) }, enabled = !waiting && draft.text.isNotBlank()) { Text(tr(R.string.ui_speichern)) }
        },
        dismissButton = {
            TextButton(onClick = { onClear(); onClose() }, enabled = !state.suggesting) { Text(tr(R.string.ui_abbrechen)) }
        }
    )
}
