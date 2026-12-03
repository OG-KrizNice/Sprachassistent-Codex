package de.kriz.sprachassistent

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas as DrawingCanvas
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.ContextCompat.registerReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val usageTracker by lazy { UsageTracker(this) }
    private var openModelsRequest by mutableStateOf(0)
    private var recordingChanged by mutableStateOf(false)
    private var recordingErrorSignal by mutableStateOf(0)

    private val recordingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioRecordingService.ACTION_RECORDING_ERROR) {
                recordingErrorSignal += 1
            } else if (intent?.action == AudioRecordingService.ACTION_AUTOMATION_ERROR) {
                (application as AssistantApplication).analysis.reportSchedulingFailure()
            } else {
                recordingChanged = !recordingChanged
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(AudioRecordingService.ACTION_RECORDING_CHANGED)
            addAction(AudioRecordingService.ACTION_RECORDING_ERROR)
            addAction(AudioRecordingService.ACTION_AUTOMATION_ERROR)
        }
        registerReceiver(this, recordingReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        recordingChanged = !recordingChanged
    }

    override fun onResume() {
        super.onResume()
        usageTracker.start()
    }

    override fun onPause() {
        usageTracker.stop()
        super.onPause()
    }

    override fun onStop() {
        runCatching { unregisterReceiver(recordingReceiver) }
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openModelsFrom(intent)
        val preferences = getSharedPreferences("appearance", MODE_PRIVATE)
        val stored = Appearance.entries.firstOrNull { it.name == preferences.getString("theme", null) } ?: Appearance.SYSTEM
        setContent {
            var appearance by remember { mutableStateOf(stored) }
            val dark = when (appearance) {
                Appearance.SYSTEM -> isSystemInDarkTheme()
                Appearance.LIGHT -> false
                Appearance.DARK -> true
            }
            LaunchedEffect(dark) {
                val transparent = android.graphics.Color.TRANSPARENT
                enableEdgeToEdge(
                    statusBarStyle = if (dark) SystemBarStyle.dark(transparent)
                        else SystemBarStyle.light(transparent, android.graphics.Color.BLACK),
                    navigationBarStyle = if (dark) SystemBarStyle.dark(Graphite.toArgb())
                        else SystemBarStyle.light(Paper.toArgb(), Graphite.toArgb())
                )
            }
            AssistantTheme(dark) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                        HomeScreen(recordingChanged, recordingErrorSignal, openModelsRequest, appearance) { theme ->
                            preferences.edit().putString("theme", theme.name).apply()
                            appearance = theme
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openModelsFrom(intent)
    }

    private fun openModelsFrom(intent: Intent) {
        if (intent.action == ModelDownloadService.OPEN_MODELS) {
            openModelsRequest++
            intent.action = null
        }
    }
}

internal data class RecordingItem(
    val file: File,
    val date: String,
    val day: LocalDate,
    val durationMs: Long,
    val size: String,
    val analysis: RecordingAnalysis?
) {
    val duration: String get() = formatDuration(durationMs)
}

@Composable
private fun HomeScreen(
    recordingChanged: Boolean,
    recordingErrorSignal: Int,
    openModelsRequest: Int,
    appearance: Appearance,
    onAppearance: (Appearance) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val aiViewModel = (context.applicationContext as AssistantApplication).analysis
    val aiState by aiViewModel.state.collectAsStateWithLifecycle()
    var recordings by remember { mutableStateOf(emptyList<RecordingItem>()) }
    var isRecording by remember { mutableStateOf(AudioRecordingService.isRecording) }
    var deleteTarget by remember { mutableStateOf<RecordingItem?>(null) }
    var analysisTarget by remember { mutableStateOf<RecordingItem?>(null) }
    var playingPath by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showModels by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openModelsRequest) { if (openModelsRequest > 0) showModels = true }
    val dayStore = remember(context) { DayStore(context.applicationContext) }
    var showUsage by rememberSaveable { mutableStateOf(false) }
    var showDays by rememberSaveable { mutableStateOf(false) }
    var selectedDay by rememberSaveable { mutableStateOf<String?>(null) }
    var editingTranscript by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf("") }
    val mediaPlayer = remember { MediaPlayer() }
    var preparedPath by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() {
        recordings = withContext(Dispatchers.IO) { loadRecordings(context) }
        isRecording = AudioRecordingService.isRecording
    }

    fun launchRecorder() {
        val intent = Intent(context, AudioRecordingService::class.java)
            .setAction(AudioRecordingService.ACTION_START)
        ContextCompat.startForegroundService(context, intent)
        isRecording = true
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchRecorder()
        else errorMessage = "Bitte erlaube Benachrichtigungen, damit die laufende Aufnahme sichtbar bleibt."
    }

    fun requestNotificationThenStart() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            launchRecorder()
        }
    }

    val microphonePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) requestNotificationThenStart()
        else errorMessage = "Ohne Mikrofonberechtigung kann die App nicht aufnehmen."
    }

    LaunchedEffect(recordingChanged, aiState.dayRevision) {
        delay(150)
        refresh()
    }

    LaunchedEffect(recordingErrorSignal) {
        if (recordingErrorSignal > 0) {
            isRecording = false
            errorMessage = "Die Aufnahme konnte nicht gestartet oder gespeichert werden. Prüfe Mikrofonberechtigung und freien Speicher."
        }
    }

    LaunchedEffect(aiState.error) {
        if (aiState.error != null) errorMessage = aiState.error
    }

    DisposableEffect(mediaPlayer) {
        onDispose { runCatching { mediaPlayer.release() } }
    }

    val recordingCard: @Composable (RecordingItem) -> Unit = { item ->
        RecordingCard(
            item = item,
            isPlaying = playingPath == item.file.absolutePath,
            isProcessing = aiState.processingPath == item.file.absolutePath,
            busy = aiState.processingPath != null || aiState.dayProcessing != null,
            onPlay = {
                try {
                    if (playingPath == item.file.absolutePath) {
                        mediaPlayer.pause()
                        playingPath = null
                    } else {
                        if (preparedPath != item.file.absolutePath) {
                            preparedPath = null
                            mediaPlayer.reset()
                            mediaPlayer.setDataSource(item.file.absolutePath)
                            mediaPlayer.setOnCompletionListener { playingPath = null }
                            mediaPlayer.prepare()
                            preparedPath = item.file.absolutePath
                        }
                        mediaPlayer.start()
                        playingPath = item.file.absolutePath
                    }
                } catch (_: Exception) {
                    playingPath = null
                    preparedPath = null
                    errorMessage = "Diese Aufnahme konnte nicht abgespielt werden."
                }
            },
            onDelete = { deleteTarget = item },
            onAnalyze = {
                analysisTarget = item
                aiViewModel.analyze(item.file)
            },
            onShowAnalysis = {
                analysisTarget = item
                question = ""
                aiViewModel.showAnalysis(item.file)
            }
        )
    }

    val date = selectedDay?.let(LocalDate::parse)
    if (showModels) {
        ModelsScreen(aiState, appearance, onAppearance, onPrepareSpeech = aiViewModel::prepareGermanSpeech, onBack = { showModels = false })
    } else if (showUsage) {
        UsageScreen(recordings, onBack = { showUsage = false })
    } else if (showDays && date != null) {
        key(date) {
            DayScreen(
                date = date,
                recordings = recordings.filter { it.day == date }.asReversed(),
                aiState = aiState,
                onSummarize = { aiViewModel.summarizeDay(date, it) },
                onClose = { selectedDay = null },
                onSettings = { showModels = true },
                onError = { errorMessage = it },
                recordingCard = recordingCard
            )
        }
    } else if (showDays) {
        val dates = (recordings.map { it.day } + dayStore.dates() + LocalDate.now()).distinct().sortedDescending()
        DayOverview(
            recordings, dates,
            onClose = { showDays = false },
            onOpen = { selectedDay = it.toString() },
            onUsage = { showUsage = true }
        )
    } else {
        Column(Modifier.fillMaxSize()) {
            Header(onDays = { showDays = true }, onSettings = { showModels = true })
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    RecordCard(
                        isRecording = isRecording,
                        onClick = {
                            if (isRecording) {
                                context.startService(Intent(context, AudioRecordingService::class.java).setAction(AudioRecordingService.ACTION_STOP))
                                isRecording = false
                            } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                requestNotificationThenStart()
                            } else {
                                microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    )
                }

                if (aiState.processingPath != null || aiState.dayProcessing != null) {
                    item {
                        EditorialPanel {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                                Text(aiState.processingStatus.ifBlank { aiState.dayStatus }, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }

                aiState.automaticError?.let { message ->
                    item { EditorialPanel { Text(message, color = MaterialTheme.colorScheme.error) } }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Aufnahmen", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                        Text(recordings.size.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                    }
                }

                if (recordings.isEmpty()) {
                    item { EmptyState() }
                } else {
                    items(recordings, key = { it.file.absolutePath }) { item ->
                        recordingCard(item)
                    }
                }

                item { PrivacyNote() }
            }
        }
    }

    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Aufnahme löschen?") },
            text = { Text("Die Audiodatei wird dauerhaft von diesem Gerät entfernt.") },
            confirmButton = {
                TextButton(onClick = {
                    val target = deleteTarget?.file
                    if (target != null && target.delete()) AnalysisStore.delete(target)
                    else if (target?.isFile == true) errorMessage = "Die Aufnahme konnte nicht gelöscht werden."
                    if (preparedPath == target?.absolutePath) {
                        runCatching { mediaPlayer.reset() }
                        preparedPath = null
                        playingPath = null
                    }
                    deleteTarget = null
                    scope.launch { refresh() }
                }) { Text("Löschen", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Abbrechen") } }
        )
    }

    val dialogTarget = analysisTarget
    if (dialogTarget != null && aiState.completedPath == dialogTarget.file.absolutePath && aiState.processingPath == null) {
        val busy = aiState.dayProcessing != null || aiState.answering
        if (editingTranscript) {
            val saved = AnalysisStore.load(dialogTarget.file)
            TranscriptEditor(
                transcript = aiState.transcript,
                original = saved?.originalTranscript.orEmpty(),
                state = aiState,
                onSuggest = aiViewModel::suggestTranscriptCorrection,
                onClear = aiViewModel::clearSuggestion,
                onClose = { editingTranscript = false },
                onSave = { text ->
                    aiViewModel.saveTranscript(dialogTarget.file, text)
                    editingTranscript = false
                }
            )
        } else AlertDialog(
            onDismissRequest = { analysisTarget = null },
            title = { Text("Gesprächsauswertung") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().height(440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Zusammenfassung", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        aiState.summary.ifBlank { "Die Transkription ist gespeichert. Eine Zusammenfassung konnte noch nicht erstellt werden." },
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.sp
                    )
                    Text("Deutsches Transkript", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(aiState.transcript, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = {
                            aiViewModel.clearSuggestion()
                            editingTranscript = true
                        }, enabled = !busy && aiState.transcript.isNotBlank()) { Text("Transkript korrigieren") }
                        if (aiState.summary.isBlank() && aiState.modelInstalled) {
                            TextButton(onClick = { aiViewModel.analyze(dialogTarget.file) }, enabled = !busy) {
                                Text("Zusammenfassung erstellen")
                            }
                        }
                    }
                    OutlinedTextField(
                        value = question,
                        onValueChange = { question = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Frage zu diesem Gespräch") },
                        minLines = 2
                    )
                    if (aiState.answering) {
                        Text("Die lokale KI formuliert eine Antwort …", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    } else if (aiState.questionAnswer.isNotBlank()) {
                        Text("Antwort", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        Text(aiState.questionAnswer, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { aiViewModel.askQuestion(dialogTarget.file, question) },
                    enabled = aiState.modelInstalled && question.isNotBlank() && !busy
                ) { Text("Fragen") }
            },
            dismissButton = { TextButton(onClick = { analysisTarget = null }) { Text("Schließen") } }
        )
    }

    if (errorMessage != null) {
        AlertDialog(
            onDismissRequest = { errorMessage = null; aiViewModel.clearError() },
            title = { Text("Hinweis") },
            text = { Text(errorMessage.orEmpty()) },
            confirmButton = { TextButton(onClick = { errorMessage = null; aiViewModel.clearError() }) { Text("OK") } }
        )
    }
}

@Composable
private fun Header(onDays: () -> Unit, onSettings: () -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Text("Sprachassistent", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onDays) { Text("Tagesübersicht") }
            TextButton(onClick = onSettings) { Text("Einstellungen") }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

private val SignalBars = listOf(5, 10, 7, 18, 30, 21, 43, 61, 43, 28, 54, 72, 50, 23, 38, 64, 82, 57, 34, 49, 74, 58, 31, 25, 45, 28, 14, 23, 14, 8, 11, 6)

@Composable
private fun RecordCard(isRecording: Boolean, onClick: () -> Unit) {
    val signal = if (isRecording) Color(0xFFFFACA3) else Accent
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = Graphite,
        contentColor = Color.White,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.background(Brush.linearGradient(listOf(Color(0xFF191D19), Color(0xFF353D2D))))
                .padding(start = 22.dp, top = 22.dp, end = 22.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                if (isRecording) "Aufnahme läuft" else "Sprachaufnahme",
                style = MaterialTheme.typography.headlineLarge,
                color = Color.White,
                modifier = Modifier.semantics { heading() }
            )
            DrawingCanvas(Modifier.fillMaxWidth().height(64.dp)) {
                val spacing = size.width / SignalBars.size
                SignalBars.forEachIndexed { index, amplitude ->
                    val x = (index + 0.5f) * spacing
                    val halfHeight = size.height * amplitude / 180f
                    drawLine(
                        color = signal.copy(alpha = 0.38f + amplitude / 150f),
                        start = Offset(x, center.y - halfHeight),
                        end = Offset(x, center.y + halfHeight),
                        strokeWidth = minOf(3.dp.toPx(), spacing / 2),
                        cap = StrokeCap.Round
                    )
                }
            }
            Button(
                onClick = onClick,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(containerColor = signal, contentColor = Ink),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.size(10.dp)
                            .clip(if (isRecording) RoundedCornerShape(2.dp) else CircleShape)
                            .background(Ink)
                    )
                    Text(if (isRecording) "Aufnahme beenden" else "Aufnahme starten")
                }
            }
        }
    }
}

@Preview(name = "Aufnahme", widthDp = 390, showBackground = true, backgroundColor = 0xFFF3F0EA)
@Preview(name = "Große Schrift", widthDp = 320, fontScale = 1.5f, showBackground = true, backgroundColor = 0xFFF3F0EA)
@Composable
private fun RecordCardPreview() {
    AssistantTheme {
        Column(Modifier.padding(20.dp)) {
            Header(onDays = {}, onSettings = {})
            RecordCard(isRecording = false, onClick = {})
        }
    }
}

@Composable
private fun RecordingCard(
    item: RecordingItem,
    isPlaying: Boolean,
    isProcessing: Boolean,
    busy: Boolean,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
    onAnalyze: () -> Unit,
    onShowAnalysis: () -> Unit
) {
    EditorialPanel {
        Text(item.date, style = MaterialTheme.typography.titleMedium)
        Text("${item.duration}  ·  ${item.size}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPlay, shape = MaterialTheme.shapes.small) {
                Text(if (isPlaying) "Pause" else "Anhören")
            }
            TextButton(
                onClick = if (item.analysis != null) onShowAnalysis else onAnalyze,
                enabled = !busy
            ) {
                Text(when {
                    item.analysis != null -> "Auswertung ansehen"
                    isProcessing -> "Wird ausgewertet …"
                    else -> "Deutsch transkribieren"
                })
            }
            TextButton(onClick = onDelete, enabled = !busy, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text("Löschen")
            }
        }
    }
}

@Composable
private fun EmptyState() {
    EditorialPanel {
        Text("Noch keine Aufnahmen", style = MaterialTheme.typography.titleMedium)
    }
}


@Composable
private fun PrivacyNote() {
    Text(
        "Deine Aufnahmen bleiben zunächst auf diesem Gerät. Bei Gesprächen mit anderen Personen bitte vorher um Zustimmung.",
        modifier = Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 12.sp,
        lineHeight = 17.sp
    )
}

internal fun savedRecordingFiles(context: Context): List<File> =
    File(context.filesDir, AudioRecordingService.RECORDINGS_DIRECTORY)
        .listFiles { file -> file.isFile && file.extension.equals("m4a", ignoreCase = true) }
        .orEmpty()
        .sortedWith(compareByDescending<File> { it.name.removePrefix("Aufnahme_").take(15) }.thenByDescending { it.name })

private fun loadRecordings(context: Context): List<RecordingItem> =
    savedRecordingFiles(context).map { file ->
            val retriever = MediaMetadataRetriever()
            val durationMs = runCatching {
                retriever.setDataSource(file.absolutePath)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            }.getOrDefault(0L)
            runCatching { retriever.release() }
            RecordingItem(
                file = file,
                date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(file.lastModified())),
                day = recordingDay(file),
                durationMs = durationMs,
                size = formatSize(file.length()),
                analysis = AnalysisStore.load(file)
            )
    }

private fun formatDuration(durationMs: Long): String {
    val seconds = durationMs / 1000
    return "%d:%02d min".format(seconds / 60, seconds % 60)
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
