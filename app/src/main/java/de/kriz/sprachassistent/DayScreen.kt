package de.kriz.sprachassistent

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val dayDateFormat: DateTimeFormatter
    get() = DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL).withLocale(AppLanguage.locale)

@Composable
internal fun HomeDays(
    recordings: List<RecordingItem>,
    dates: List<LocalDate>,
    today: LocalDate,
    listState: LazyListState,
    onOpen: (LocalDate) -> Unit,
    onUsage: () -> Unit,
    footer: @Composable () -> Unit,
    content: LazyListScope.() -> Unit
) {
    var showCalendar by rememberSaveable { mutableStateOf(false) }
    if (showCalendar) {
        DayCalendar(earliestYear = dates.minOfOrNull { it.year }, onDismiss = { showCalendar = false }) {
            showCalendar = false
            onOpen(it)
        }
    }
    val counts = remember(recordings) { recordings.groupingBy { it.day }.eachCount() }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        content()
        item { Text(tr(R.string.ui_aufnahmen_nach_tag), style = MaterialTheme.typography.titleLarge) }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { showCalendar = true }) { Text(tr(R.string.ui_datum_wahlen)) }
                OutlinedButton(onClick = onUsage) { Text(tr(R.string.ui_nutzungsstatistik)) }
            }
        }
        items(dates, key = LocalDate::toString) { date ->
            val count = counts[date] ?: 0
            OutlinedCard(
                onClick = { onOpen(date) },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = androidx.compose.material3.CardDefaults.outlinedCardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            ) {
                Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            if (date == today) tr(R.string.ui_heute_1_s, date.format(dayDateFormat)) else date.format(dayDateFormat),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            tr(R.string.ui__1_s_aufnahmen, count),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("›", style = MaterialTheme.typography.titleLarge)
                }
            }
        }
        item { footer() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayCalendar(earliestYear: Int?, onDismiss: () -> Unit, onOpen: (LocalDate) -> Unit) {
    val today = LocalDate.now()
    val todayUtc = today.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    val state = rememberDatePickerState(
        initialSelectedDateMillis = todayUtc,
        yearRange = minOf(earliestYear ?: today.year, today.year - 10)..today.year,
        selectableDates = remember(todayUtc) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= todayUtc
            }
        }
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = state.selectedDateMillis != null,
                onClick = {
                    state.selectedDateMillis?.let { utcMillis ->
                        onOpen(Instant.ofEpochMilli(utcMillis).atOffset(ZoneOffset.UTC).toLocalDate())
                    }
                }
            ) { Text(tr(R.string.ui_tag_offnen)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.ui_abbrechen)) } }
    ) {
        DatePicker(state)
    }
}

private data class DayContent(val note: DayNote, val attachments: List<DayAttachment>, val sourceHash: String, val hasSource: Boolean, val missing: Int)

@Composable
internal fun DayScreen(
    date: LocalDate,
    recordings: List<RecordingItem>,
    aiState: LocalAiState,
    onSummarize: (List<File>) -> Unit,
    onClose: () -> Unit,
    onSettings: () -> Unit,
    onError: (String) -> Unit,
    recordingCard: @Composable (RecordingItem) -> Unit,
    heading: (@Composable () -> Unit)? = null
) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val store = remember(context) { DayStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val files = remember(recordings) { recordings.map { it.file } }
    var content by remember { mutableStateOf<DayContent?>(null) }
    var reload by remember { mutableStateOf(0) }
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var manualTextOpen by rememberSaveable { mutableStateOf(false) }
    var shareOpen by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<DayAttachment?>(null) }
    var working by remember { mutableStateOf(false) }
    var pendingPdf by rememberSaveable { mutableStateOf<String?>(null) }

    fun runWork(action: suspend () -> Unit) {
        if (working) return
        working = true
        scope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                onError(error.message ?: tr(R.string.ui_der_vorgang_konnte_nicht_abgeschlossen_werden))
            } finally {
                working = false
            }
        }
    }

    LaunchedEffect(recordings, aiState.dayRevision, reload) {
        try {
            content = withContext(Dispatchers.IO) {
                val note = store.load(date)
                val source = daySource(files, note)
                DayContent(note, store.attachments(date), sourceDigest(files, source), source.isNotBlank(),
                    files.count { AnalysisStore.load(it)?.transcript.isNullOrBlank() })
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            onError(error.message ?: tr(R.string.ui_der_tag_konnte_nicht_geladen_werden))
        }
    }

    val importFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) runWork {
            val errors = withContext(Dispatchers.IO) {
                uris.count { uri -> runCatching { store.importAttachment(date, uri) }.isFailure }
            }
            reload++
            if (errors > 0) onError(tr(R.string.ui__1_s_datei_en_konnten_nicht_hinzugefugt_werden, errors))
        }
    }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val file = pendingPdf?.let(::File)
        pendingPdf = null
        if (uri != null && file != null) runWork {
            withContext(Dispatchers.IO) {
                val output = context.contentResolver.openOutputStream(uri, "wt")
                    ?: throw IOException(tr(R.string.ui_pdf_konnte_nicht_gespeichert_werden))
                output.use { target -> file.inputStream().use { it.copyTo(target) } }
            }
        }
    }
    fun shareFile(kind: DayShare, save: Boolean = false) {
        shareOpen = false
        runWork {
            val export = withContext(Dispatchers.IO) { DayExport(date, store.load(date), files, store.attachments(date)) }
            val file = withContext(Dispatchers.IO) { export.createShareFile(context, kind) }
            if (save) {
                pendingPdf = file.absolutePath
                savePdf.launch(file.name)
            } else shareDay(context, export.title, file = file, mime = kind.mime)
        }
    }

    val data = content
    val aiBusy = aiState.dayProcessing != null || aiState.processingPath != null
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            if (heading == null) EditorialHeading(date.format(dayDateFormat), tr(R.string.ui_alle_tage), onClose)
            else heading()
        }
        if (data == null) {
            item { Text(tr(R.string.ui_tag_wird_geladen)) }
        } else {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { shareOpen = true }, enabled = !working && !aiBusy) { Text(tr(R.string.ui_tag_teilen)) }
                    OutlinedButton(onClick = { shareFile(DayShare.PDF, save = true) }, enabled = !working && !aiBusy) {
                        Text(tr(R.string.ui_pdf_speichern))
                    }
                    if (recordings.isNotEmpty()) {
                        TextButton(onClick = {
                            scope.launch {
                                val audioHeading = listState.layoutInfo.totalItemsCount - recordings.size - 1
                                if (audioHeading >= 0) listState.animateScrollToItem(audioHeading)
                            }
                        }) { Text(tr(R.string.ui_zu_den_aufnahmen)) }
                    }
                }
            }
            item {
                EditorialPanel {
                    Text(tr(R.string.ui_zusammenfassung), style = MaterialTheme.typography.titleLarge)
                    if (data.note.summary.isNotBlank()) {
                        if (data.note.summarySource != data.sourceHash) {
                            Text(
                                tr(R.string.ui_aufnahmen_oder_notizen_haben_sich_geandert_aktu),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        SelectionContainer { Text(data.note.summary) }
                    } else {
                        Text(tr(R.string.ui_fur_diesen_tag_wurde_noch_keine_zusammenfassung), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (data.missing > 0) Text(tr(R.string.ui__1_s_aufnahme_n_ohne_transkript, data.missing), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!aiState.modelInstalled) {
                        Text(tr(R.string.ui_fur_die_zusammenfassung_wird_das_lokale_ki_mode), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = onSettings) { Text(tr(R.string.ui_einstellungen_offnen)) }
                    }
                    if (aiState.dayProcessing == date) Text(aiState.dayStatus)
                    Button(
                        onClick = { onSummarize(files) },
                        shape = MaterialTheme.shapes.small,
                        enabled = aiState.modelInstalled && !aiBusy && !working &&
                            (files.isNotEmpty() || data.hasSource)
                    ) { Text(if (data.note.summary.isBlank()) tr(R.string.ui_tag_zusammenfassen) else tr(R.string.ui_zusammenfassung_aktualisieren)) }
                }
            }
            item {
                EditorialPanel {
                    Text(tr(R.string.ui_eigene_notizen), style = MaterialTheme.typography.titleLarge)
                    if (data.note.formattedNote.isNotBlank()) FormattedDayNote(data.note.richText)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { manualTextOpen = true }, enabled = !working) { Text(tr(R.string.ui_text_hinzufugen)) }
                        if (data.note.richText.isNotBlank()) {
                            TextButton(onClick = { editorOpen = true }, enabled = !working) { Text(tr(R.string.ui_notiz_bearbeiten)) }
                        }
                    }
                }
            }
            item {
                EditorialPanel {
                    Text(tr(R.string.ui_anhange), style = MaterialTheme.typography.titleLarge)
                    OutlinedButton(onClick = { importFiles.launch(arrayOf("*/*")) }, enabled = !working) {
                        Text(tr(R.string.ui_bilder_oder_dateien_anhangen))
                    }
                }
            }
            items(data.attachments, key = { it.file.absolutePath }) { attachment ->
                EditorialPanel {
                    if (attachment.mimeType.startsWith("image/")) AttachmentPreview(attachment)
                    Text(attachment.name)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            runCatching { openAttachment(context, attachment) }
                                .onFailure { onError(tr(R.string.ui_fur_diese_datei_ist_keine_passende_app_verfugba)) }
                        }) { Text(tr(R.string.ui_offnen)) }
                        TextButton(onClick = { removing = attachment }, enabled = !working) { Text(tr(R.string.ui_entfernen)) }
                    }
                }
            }
            item {
                Text(tr(R.string.ui_aufnahmen), style = MaterialTheme.typography.titleLarge)
                if (recordings.isEmpty()) Text(tr(R.string.ui_fur_diesen_tag_gibt_es_keine_aufnahmen))
            }
            items(recordings, key = { it.file.absolutePath }) { recordingCard(it) }
        }
    }

    if (manualTextOpen) {
        ManualTextDialog(date, onDismiss = { manualTextOpen = false }) { warning ->
            manualTextOpen = false
            reload++
            if (warning != null) onError(warning)
        }
    }

    if (editorOpen && data != null) {
        DayNoteEditor(data.note.richText, onClose = { editorOpen = false }, onSave = { richText ->
            runWork {
                withContext(Dispatchers.IO) { store.update(date) { it.copy(richText = richText) } }
                editorOpen = false
                reload++
            }
        })
    }
    removing?.let { attachment ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(tr(R.string.ui_anhang_entfernen)) },
            text = { Text(attachment.name) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    runWork {
                        withContext(Dispatchers.IO) { store.deleteAttachment(attachment) }
                        reload++
                    }
                }) { Text(tr(R.string.ui_entfernen)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(tr(R.string.ui_abbrechen)) } }
        )
    }

    if (shareOpen && data != null) {
        AlertDialog(
            onDismissRequest = { shareOpen = false },
            title = { Text(tr(R.string.ui_tag_teilen)) },
            text = {
                Column {
                    TextButton(onClick = {
                        shareOpen = false
                        runWork {
                            val export = withContext(Dispatchers.IO) { DayExport(date, store.load(date), files, store.attachments(date)) }
                            val text = withContext(Dispatchers.IO) { export.text }
                            if (text.length <= 60_000) shareDay(context, export.title, text = text)
                            else {
                                val file = withContext(Dispatchers.IO) { export.createShareFile(context, DayShare.TXT) }
                                shareDay(context, export.title, file = file, mime = DayShare.TXT.mime)
                            }
                        }
                    }) { Text(tr(R.string.ui_text_uber_android_teilen)) }
                    TextButton(onClick = {
                        shareOpen = false
                        runWork {
                            val text = withContext(Dispatchers.IO) {
                                DayExport(date, store.load(date), files, store.attachments(date)).text
                            }
                            if (text.length > 60_000) {
                                onError(tr(R.string.ui_der_text_ist_zu_lang_fur_die_zwischenablage_tei))
                            } else {
                                context.getSystemService(ClipboardManager::class.java)
                                    ?.setPrimaryClip(ClipData.newPlainText(tr(R.string.ui_tagesubersicht), text))
                            }
                        }
                    }) { Text(tr(R.string.ui_text_fur_andere_kis_kopieren)) }
                    TextButton(onClick = { shareFile(DayShare.TXT) }) { Text(tr(R.string.ui_textdatei_teilen)) }
                    TextButton(onClick = { shareFile(DayShare.PDF) }) { Text(tr(R.string.ui_pdf_teilen)) }
                    TextButton(onClick = { shareFile(DayShare.ZIP) }) { Text(tr(R.string.ui_zip_mit_audio_und_anhangen_teilen)) }
                }
            },
            confirmButton = { TextButton(onClick = { shareOpen = false }) { Text(tr(R.string.ui_schliessen)) } }
        )
    }
}

@Composable
private fun AttachmentPreview(attachment: DayAttachment) {
    val bitmap by produceState<ImageBitmap?>(null, attachment.file) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(attachment.file.absolutePath, options)
                var sample = 1
                while (maxOf(options.outWidth, options.outHeight) / sample > 800) sample *= 2
                options.inJustDecodeBounds = false
                options.inSampleSize = sample
                BitmapFactory.decodeFile(attachment.file.absolutePath, options)?.asImageBitmap()
            }.getOrNull()
        }
    }
    bitmap?.let { Image(it, contentDescription = tr(R.string.ui_vorschau), Modifier.fillMaxWidth().heightIn(max = 180.dp)) }
}
