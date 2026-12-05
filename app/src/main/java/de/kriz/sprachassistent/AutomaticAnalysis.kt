package de.kriz.sprachassistent

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.AtomicFile
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.UUID

class AssistantApplication : Application() {
    internal val analysis by lazy { LocalAiViewModel(this) }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        AppLanguage.initialize(this)
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { AutomaticAnalysis.resumePending(this@AssistantApplication) }
        }
    }
}

internal object AutomaticAnalysis {
    private const val DATE = "date"
    private const val RECORDING = "recording"
    private val pendingLock = Any()

    fun recordingSaved(context: Context, file: File) {
        val date = recordingDay(file)
        markPending(context, date)
        enqueue(context, date, file.name)
    }

    fun noteSaved(context: Context, date: LocalDate) {
        markPending(context, date)
        enqueue(context, date, policy = ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    fun resumePending(context: Context) {
        pendingRoot(context).listFiles().orEmpty().filter(File::isFile).forEach { file ->
            val date = runCatching { LocalDate.parse(file.name) }.getOrNull()
            if (date != null) enqueue(context, date)
        }
    }

    fun markPending(context: Context, date: LocalDate) = synchronized(pendingLock) {
        val root = pendingRoot(context)
        if (!root.isDirectory && !root.mkdirs() && !root.isDirectory) {
            throw IOException("Die automatische Auswertung konnte nicht vorgemerkt werden.")
        }
        val marker = AtomicFile(File(root, date.toString()))
        val output = marker.startWrite()
        try {
            output.write(UUID.randomUUID().toString().toByteArray())
            marker.finishWrite(output)
        } catch (error: Exception) {
            marker.failWrite(output)
            throw error
        }
    }

    fun pendingRevision(context: Context, date: LocalDate): String? = synchronized(pendingLock) {
        val marker = AtomicFile(File(pendingRoot(context), date.toString()))
        try {
            marker.readFully().toString(Charsets.UTF_8)
        } catch (_: java.io.FileNotFoundException) {
            null
        }
    }

    fun completed(context: Context, date: LocalDate, revision: String?) = synchronized(pendingLock) {
        if (revision != null && pendingRevision(context, date) == revision) {
            AtomicFile(File(pendingRoot(context), date.toString())).delete()
        }
    }

    private fun pendingRoot(context: Context) = File(context.filesDir, "automatic-analysis")

    private fun enqueue(
        context: Context,
        date: LocalDate,
        recording: String? = null,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP
    ) {
        val request = OneTimeWorkRequestBuilder<AutomaticAnalysisWorker>()
            .setInputData(workDataOf(DATE to date.toString(), RECORDING to recording))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "automatic-day-${recording ?: date}", policy, request
        )
    }

    fun date(params: WorkerParameters) = params.inputData.getString(DATE)?.let(LocalDate::parse)
    fun recording(params: WorkerParameters) = params.inputData.getString(RECORDING)
}

class AutomaticAnalysisWorker(context: Context, private val parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        val date = AutomaticAnalysis.date(parameters) ?: return Result.failure()
        val app = applicationContext as AssistantApplication
        try {
            app.analysis.processAutomaticDay(date, AutomaticAnalysis.recording(parameters)) {
                try {
                    setForeground(getForegroundInfo())
                } catch (_: IllegalStateException) {
                    // WorkManager can still run within its normal execution window.
                }
            }
            return Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (_: IOException) {
            return if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, tr(R.string.ui_automatische_auswertung), NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            applicationContext, 4231, Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = Notification.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_voice_notification)
            .setContentTitle(tr(R.string.ui_tagesinhalte_werden_ausgewertet))
            .setContentText(tr(R.string.ui_die_auswertung_lauft_lokal_auf_diesem_gerat))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        return ForegroundInfo(20_000 + id.hashCode().and(0xffff), notification, type)
    }

    private companion object {
        const val CHANNEL = "automatic_analysis"
    }
}
