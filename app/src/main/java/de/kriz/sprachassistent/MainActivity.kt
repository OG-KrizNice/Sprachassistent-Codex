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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import androidx.compose.ui.graphics.luminance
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
    private var openMemoryRequest by mutableStateOf(0)
    private var memoryCompletionId by mutableStateOf<String?>(null)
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

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openModelsFrom(intent)
        val preferences = getSharedPreferences("appearance", MODE_PRIVATE)
        val bundledTheme = resources.openRawResource(R.raw.default_appearance)
            .bufferedReader().use { parseSharedTheme(it.readText()) }
        val stored = Appearance.entries.firstOrNull { it.name == preferences.getString("theme", null) } ?: bundledTheme.mode
        setContent {
            val ui = remember { AssistantUiPreferences(preferences) }
            val baseDensity = androidx.compose.ui.platform.LocalDensity.current
            var defaultAppearance by remember { mutableStateOf(stored) }
            val themes = rememberThemeControls()
            val catalogTheme = themes.catalog[themes.library.selectedId]
            val imported = themes.library.selected?.theme ?: catalogTheme
            val appearance = if (imported == null) defaultAppearance else themes.library.modeOverride ?: imported.mode
            val dark = when (appearance) {
                Appearance.SYSTEM -> isSystemInDarkTheme()
                Appearance.LIGHT -> false
                Appearance.DARK -> true
            }
            val palette = (if (catalogTheme != null && appearance == Appearance.SYSTEM) bundledTheme
                else imported ?: bundledTheme).palette(dark)
            LaunchedEffect(dark, palette) {
                val transparent = android.graphics.Color.TRANSPARENT
                val statusColor = palette["statusBar"]
                val navColor = palette["navigationBar"]
                val lightStatusIcons = palette["onStatusBar"]?.let { it.luminance() > 0.5f } ?: dark
                val lightNavIcons = palette["onNavigationBar"]?.let { it.luminance() > 0.5f } ?: dark
                enableEdgeToEdge(
                    statusBarStyle = if (lightStatusIcons) SystemBarStyle.dark(transparent)
                        else SystemBarStyle.light(transparent, statusColor?.toArgb() ?: android.graphics.Color.BLACK),
                    navigationBarStyle = if (navColor != null) {
                        if (lightNavIcons) SystemBarStyle.dark(transparent)
                        else SystemBarStyle.light(transparent, navColor.toArgb())
                    } else if (dark) SystemBarStyle.dark(Graphite.toArgb())
                        else SystemBarStyle.light(Paper.toArgb(), Graphite.toArgb())
                )
                if (Build.VERSION.SDK_INT >= 29) {
                    window.isNavigationBarContrastEnforced = false
                    @Suppress("DEPRECATION")
                    window.isStatusBarContrastEnforced = false
                }
            }
            AssistantTheme(dark, palette) {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalAssistantUi provides ui,
                    androidx.compose.ui.platform.LocalDensity provides
                        androidx.compose.ui.unit.Density(baseDensity.density * 0.9f * ui.scale, baseDensity.fontScale),
                    androidx.compose.ui.platform.LocalLayoutDirection provides
                        if (AppLanguage.locale.language == "ar") androidx.compose.ui.unit.LayoutDirection.Rtl
                        else androidx.compose.ui.unit.LayoutDirection.Ltr
                ) {
                    Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Box(Modifier.fillMaxSize()) {
                        SharedSystemBars(palette, Modifier.matchParentSize())
                        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                            HomeScreen(recordingChanged, recordingErrorSignal, openModelsRequest, openMemoryRequest,
                                memoryCompletionId, { memoryCompletionId = null }, appearance, themes) { theme ->
                                if (imported != null) themes.onMode(theme)
                                else {
                                    preferences.edit().putString("theme", theme.name).apply()
                                    defaultAppearance = theme
                                }
                            }
                        }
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
        if (intent.action == OPEN_MEMORY || intent.action == COMPLETE_MEMORY) {
            memoryCompletionId = if (intent.action == COMPLETE_MEMORY) intent.getStringExtra(MEMORY_ENTRY_ID) else null
            openMemoryRequest++
            intent.action = null
        }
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
    openMemoryRequest: Int,
    memoryCompletionId: String?,
    onMemoryActionHandled: () -> Unit,
    appearance: Appearance,
    themes: ThemeControls,
    onAppearance: (Appearance) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val aiViewModel = (context.applicationContext as AssistantApplication).analysis
    val updateCheck = remember(context.applicationContext) { AutomaticUpdateCheck(context) }
    var startupUpdate by remember { mutableStateOf<AvailableUpdate?>(null) }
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
    var showMemory by rememberSaveable { mutableStateOf(false) }
    val memory = rememberMemoryController()
    val memoryNavigationState = rememberSaveableStateHolder()
    LaunchedEffect(showMemory) { if (showMemory) memory.load() }
    val homeListState = rememberLazyListState()
    var selectedDay by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(openMemoryRequest) {
        if (openMemoryRequest > 0) {
            showModels = false
            showUsage = false
            selectedDay = null
            showMemory = true
        }
    }
    var manualTextDay by rememberSaveable { mutableStateOf<String?>(null) }
    var editingTranscript by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf("") }
    val completionEntries = memory.archive?.entries
    val completion = completionEntries?.firstOrNull {
        it.id == memoryCompletionId && it.actionable && it.status == MemoryStatus.OPEN
    }
    LaunchedEffect(memoryCompletionId, completionEntries) {
        if (memoryCompletionId != null && completionEntries != null && completion == null) onMemoryActionHandled()
    }
    if (completion != null) {
        AlertDialog(
            onDismissRequest = onMemoryActionHandled,
            title = { Text("Als erledigt markieren?") },
            text = { Text(completion.title) },
            confirmButton = {
                TextButton(onClick = {
                    memory.edit(completion.copy(status = MemoryStatus.DONE))
                    onMemoryActionHandled()
                }, enabled = memory.progress == null) { Text("Erledigt") }
            },
            dismissButton = { TextButton(onClick = onMemoryActionHandled) { Text("Abbrechen") } }
        )
    }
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
        else errorMessage = tr(R.string.ui_bitte_erlaube_benachrichtigungen_damit_die_lauf)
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
        else errorMessage = tr(R.string.ui_ohne_mikrofonberechtigung_kann_die_app_nicht_au)
    }

    LaunchedEffect(updateCheck) {
        try {
            if (withContext(Dispatchers.IO) { updateCheck.claim() }) {
                val update = AppUpdates.check()
                if (updateCheck.enabled) startupUpdate = update
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The manual update screen displays failures on request.
        }
    }

    startupUpdate?.let { update ->
        AlertDialog(
            onDismissRequest = { startupUpdate = null },
            title = { Text(tr(R.string.ui_app_updates)) },
            text = { Text(tr(R.string.ui_version_1_s_ist_verfugbar, update.version)) },
            confirmButton = {
                TextButton(onClick = { startupUpdate = null; showModels = true }) {
                    Text(tr(R.string.ui_einstellungen_offnen))
                }
            },
            dismissButton = {
                TextButton(onClick = { startupUpdate = null }) { Text(tr(R.string.ui_schliessen)) }
            }
        )
    }

    LaunchedEffect(recordingChanged, aiState.dayRevision) {
        delay(150)
        refresh()
    }

    LaunchedEffect(recordingErrorSignal) {
        if (recordingErrorSignal > 0) {
            isRecording = false
            errorMessage = tr(R.string.ui_die_aufnahme_konnte_nicht_gestartet_oder_gespei)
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
                    errorMessage = tr(R.string.ui_diese_aufnahme_konnte_nicht_abgespielt_werden)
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

    manualTextDay?.let(LocalDate::parse)?.let { targetDay ->
        ManualTextDialog(
            date = targetDay,
            onDismiss = { manualTextDay = null },
            onSaved = { warning ->
                manualTextDay = null
                selectedDay = targetDay.toString()
                if (warning != null) errorMessage = warning
            }
        )
    }

    val today = LocalDate.now()
    val availableDays = remember(recordings, aiState.dayRevision, selectedDay, today) {
        (recordings.map { it.day } + dayStore.dates() + today).distinct().sortedDescending()
    }
    val date = selectedDay?.let(LocalDate::parse)
    val rightToLeft = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    if (showModels) {
        ModelsScreen(aiState, appearance, onAppearance, themes, onPrepareSpeech = aiViewModel::prepareGermanSpeech, onBack = { showModels = false })
    } else if (showUsage) {
        UsageScreen(recordings, onBack = { showUsage = false })
    } else if (date != null) {
        val oldest = minOf(availableDays.last(), date)
        val previous = { selectedDay = date.minusDays(1).toString() }
        val next = { selectedDay = date.plusDays(1).toString() }
        Column(Modifier.fillMaxSize().assistantSwipe(
            rightToLeft, onPrevious = previous.takeIf { date > oldest }, onNext = next.takeIf { date < today }
        )) {
            Header()
            AssistantTabs(0, { tab ->
                if (tab != 0) { selectedDay = null; showMemory = tab == 2 }
            }, onSettings = { showModels = true })
            key(date) { DayScreen(
                date = date,
                recordings = recordings.filter { it.day == date }.asReversed(),
                aiState = aiState,
                onSummarize = { aiViewModel.summarizeDay(date, it) },
                onClose = { selectedDay = null },
                onSettings = { showModels = true },
                onError = { errorMessage = it },
                recordingCard = recordingCard,
                heading = {
                    Text(if (date == today) "Heute · ${date.format(dayDateFormat)}" else date.format(dayDateFormat),
                        style = MaterialTheme.typography.headlineSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = previous, enabled = date > oldest) { Text("‹ Älter") }
                        TextButton(onClick = { selectedDay = today.toString() }, enabled = date != today) { Text("Heute") }
                        TextButton(onClick = next, enabled = date < today) { Text("Neuer ›") }
                    }
                }
            ) }
        }
    } else if (showMemory) {
        Column(Modifier.fillMaxSize().assistantSwipe(rightToLeft, onPrevious = { showMemory = false })) {
            Header()
            AssistantTabs(2, { tab ->
                if (tab == 0) selectedDay = today.toString()
                if (tab == 1) showMemory = false
            }, onSettings = { showModels = true })
            memoryNavigationState.SaveableStateProvider("memory") {
                MemoryScreen(
                    memory = memory,
                    ai = aiViewModel,
                    modelInstalled = aiState.modelInstalled,
                    onDay = { selectedDay = it.toString() },
                    onSettings = { showModels = true },
                    onBack = { showMemory = false }
                )
            }
        }
    } else {
        Column(Modifier.fillMaxSize().assistantSwipe(rightToLeft,
            onPrevious = { selectedDay = today.toString() }, onNext = { showMemory = true })) {
            Header()
            AssistantTabs(1, { tab ->
                if (tab == 0) selectedDay = today.toString()
                if (tab == 2) showMemory = true
            }, onSettings = { showModels = true })
            HomeDays(
                recordings, availableDays, today, homeListState,
                onOpen = { selectedDay = it.toString() },
                onUsage = { showUsage = true },
                footer = { PrivacyNote() }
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

                item {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { manualTextDay = today.toString() }
                    ) { Text(tr(R.string.ui_text_eingeben)) }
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
            }
        }
    }

    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(tr(R.string.ui_aufnahme_loschen)) },
            text = { Text(tr(R.string.ui_die_audiodatei_wird_dauerhaft_von_diesem_gerat_)) },
            confirmButton = {
                TextButton(onClick = {
                    val target = deleteTarget?.file
                    if (target != null && target.delete()) AnalysisStore.delete(target)
                    else if (target?.isFile == true) errorMessage = tr(R.string.ui_die_aufnahme_konnte_nicht_geloscht_werden)
                    if (preparedPath == target?.absolutePath) {
                        runCatching { mediaPlayer.reset() }
                        preparedPath = null
                        playingPath = null
                    }
                    deleteTarget = null
                    scope.launch { refresh() }
                }) { Text(tr(R.string.ui_loschen), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(tr(R.string.ui_abbrechen)) } }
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
            title = { Text(tr(R.string.ui_gesprachsauswertung)) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().height(440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(tr(R.string.ui_zusammenfassung), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        aiState.summary.ifBlank { tr(R.string.ui_die_transkription_ist_gespeichert_eine_zusammen) },
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.sp
                    )
                    Text(tr(R.string.ui_deutsches_transkript), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(aiState.transcript, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = {
                            aiViewModel.clearSuggestion()
                            editingTranscript = true
                        }, enabled = !busy && aiState.transcript.isNotBlank()) { Text(tr(R.string.ui_transkript_korrigieren)) }
                        if (aiState.summary.isBlank() && aiState.modelInstalled) {
                            TextButton(onClick = { aiViewModel.analyze(dialogTarget.file) }, enabled = !busy) {
                                Text(tr(R.string.ui_zusammenfassung_erstellen))
                            }
                        }
                    }
                    OutlinedTextField(
                        value = question,
                        onValueChange = { question = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(tr(R.string.ui_frage_zu_diesem_gesprach)) },
                        minLines = 2
                    )
                    if (aiState.answering) {
                        Text(tr(R.string.ui_die_lokale_ki_formuliert_eine_antwort), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    } else if (aiState.questionAnswer.isNotBlank()) {
                        Text(tr(R.string.ui_antwort), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        Text(aiState.questionAnswer, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { aiViewModel.askQuestion(dialogTarget.file, question) },
                    enabled = aiState.modelInstalled && question.isNotBlank() && !busy
                ) { Text(tr(R.string.ui_fragen)) }
            },
            dismissButton = { TextButton(onClick = { analysisTarget = null }) { Text(tr(R.string.ui_schliessen)) } }
        )
    }

    if (errorMessage != null) {
        AlertDialog(
            onDismissRequest = { errorMessage = null; aiViewModel.clearError() },
            title = { Text(tr(R.string.ui_hinweis)) },
            text = { Text(errorMessage.orEmpty()) },
            confirmButton = { TextButton(onClick = { errorMessage = null; aiViewModel.clearError() }) { Text("OK") } }
        )
    }
}

@Composable
private fun AssistantTabs(selectedTab: Int, onSelect: (Int) -> Unit, onSettings: () -> Unit) {
    val palette = LocalSharedPalette.current
    val inactive = palette?.get("inactiveTab")
    val inactiveText = palette?.get("onInactiveTab")
    androidx.compose.material3.SecondaryTabRow(selectedTabIndex = selectedTab) {
        listOf("Tage", "Übersicht", "Gedächtnis").forEachIndexed { index, label ->
            val selected = index == selectedTab
            androidx.compose.material3.Tab(
                selected = selected,
                onClick = { onSelect(index) },
                modifier = if (!selected && inactive != null) Modifier.background(inactive) else Modifier,
                unselectedContentColor = inactiveText ?: androidx.compose.material3.LocalContentColor.current,
                text = { Text(label) }
            )
        }
        androidx.compose.material3.Tab(
            selected = false, onClick = onSettings,
            modifier = if (inactive != null) Modifier.background(inactive) else Modifier,
            unselectedContentColor = inactiveText ?: androidx.compose.material3.LocalContentColor.current,
            icon = {
                androidx.compose.material3.Icon(
                    androidx.compose.ui.res.painterResource(R.drawable.ic_shelby_settings),
                    contentDescription = tr(R.string.ui_einstellungen)
                )
            }
        )
    }
}

@Composable
private fun Header() {
    val gradient = LocalSharedPalette.current?.gradient
    Text("Shelby", style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.fillMaxWidth().sharedHeader().padding(horizontal = 20.dp, vertical = 14.dp),
        color = gradient?.stops?.firstOrNull()?.second?.let(::contrastForeground) ?: Color.Unspecified)
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

private val SignalBars = listOf(5, 10, 7, 18, 30, 21, 43, 61, 43, 28, 54, 72, 50, 23, 38, 64, 82, 57, 34, 49, 74, 58, 31, 25, 45, 28, 14, 23, 14, 8, 11, 6)

@Composable
private fun RecordCard(isRecording: Boolean, onClick: () -> Unit) {
    val palette = LocalSharedPalette.current
    val signal = if (isRecording) palette?.get("error") ?: Color(0xFFFFACA3) else palette?.get("primary") ?: Accent
    val signalText = if (palette == null) Ink else if (isRecording) contrastForeground(signal)
        else palette["onPrimary"] ?: contrastForeground(signal)
    val cardText = palette?.get("text") ?: Color.White
    val cardBrush = Brush.linearGradient(listOf(
        palette?.get("surface") ?: Color(0xFF191D19),
        palette?.get("raised") ?: Color(0xFF353D2D)
    ))
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = palette?.get("surface") ?: Graphite,
        contentColor = cardText,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.background(cardBrush)
                .padding(start = 22.dp, top = 22.dp, end = 22.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                if (isRecording) tr(R.string.ui_aufnahme_lauft) else tr(R.string.ui_sprachaufnahme),
                style = MaterialTheme.typography.headlineLarge,
                color = cardText,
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
                colors = ButtonDefaults.buttonColors(containerColor = signal, contentColor = signalText),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.size(10.dp)
                            .clip(if (isRecording) RoundedCornerShape(2.dp) else CircleShape)
                            .background(signalText)
                    )
                    Text(if (isRecording) tr(R.string.ui_aufnahme_beenden) else tr(R.string.ui_aufnahme_starten))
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
            Header()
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
                Text(if (isPlaying) tr(R.string.ui_pause) else tr(R.string.ui_anhoren))
            }
            TextButton(
                onClick = if (item.analysis != null) onShowAnalysis else onAnalyze,
                enabled = !busy
            ) {
                Text(when {
                    item.analysis != null -> tr(R.string.ui_auswertung_ansehen)
                    isProcessing -> tr(R.string.ui_wird_ausgewertet)
                    else -> tr(R.string.ui_deutsch_transkribieren)
                })
            }
            TextButton(onClick = onDelete, enabled = !busy, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(tr(R.string.ui_loschen))
            }
        }
    }
}

@Composable
private fun PrivacyNote() {
    Text(
        tr(R.string.ui_deine_aufnahmen_bleiben_zunachst_auf_diesem_ger),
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
