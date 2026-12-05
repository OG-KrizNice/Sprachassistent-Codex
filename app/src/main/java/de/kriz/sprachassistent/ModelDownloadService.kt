package de.kriz.sprachassistent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal data class ModelDownloadState(
    val active: Boolean = false,
    val transfer: ModelTransfer? = null,
    val message: String = "",
    val installed: Boolean = false
)

class ModelDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var download: Job? = null
    private var timedOut = false
    private val notifications get() = getSystemService(NotificationManager::class.java)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == PAUSE) {
            if (download?.isCompleted == false) download?.cancel() else stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action != START || download?.isCompleted == false) return START_NOT_STICKY
        timedOut = false
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "KI-Modelldownload", NotificationManager.IMPORTANCE_LOW)
        )
        val downloader = ModelDownloader(this)
        mutableState.value = ModelDownloadState(active = true, message = tr(R.string.ui_download_wird_vorbereitet))
        ServiceCompat.startForeground(this, NOTIFICATION, notification(mutableState.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        download = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var result = ModelDownloadState()
            try {
                downloader.download { progress ->
                    val update = ModelDownloadState(active = true, transfer = progress)
                    mutableState.value = update
                    notifications.notify(NOTIFICATION, notification(update))
                }
                result = ModelDownloadState(installed = true, message = tr(R.string.ui_ki_modell_ist_bereit))
                withContext(Dispatchers.IO) {
                    runCatching { AutomaticAnalysis.resumePending(applicationContext) }
                }
            } catch (error: CancellationException) {
                result = ModelDownloadState(message = if (timedOut) "Android hat den Download pausiert." else tr(R.string.ui_download_pausiert))
                throw error
            } catch (error: Exception) {
                result = ModelDownloadState(message = error.message ?: tr(R.string.ui_download_fehlgeschlagen))
            } finally {
                mutableState.value = result
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        timedOut = true
        download?.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(state: ModelDownloadState): Notification {
        val open = PendingIntent.getActivity(
            this, 4201, Intent(this, MainActivity::class.java).setAction(OPEN_MODELS)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pause = PendingIntent.getService(
            this, 4202, Intent(this, ModelDownloadService::class.java).setAction(PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val transfer = state.transfer
        val detail = transfer?.let { "${it.amount} · ${it.speed}" } ?: state.message
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_voice_notification)
            .setContentTitle(tr(R.string.ui_ki_modell_wird_geladen))
            .setContentText(detail)
            .setStyle(Notification.BigTextStyle().bigText(detail))
            .setProgress(100, ((transfer?.progress ?: 0f) * 100).roundToInt(), transfer?.progress == null)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .apply {
                if (Build.VERSION.SDK_INT >= 31) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_pause), tr(R.string.ui_pausieren), pause).build())
            .build()
    }

    companion object {
        internal const val OPEN_MODELS = "de.kriz.sprachassistent.OPEN_MODELS"
        private const val START = "de.kriz.sprachassistent.START_MODEL_DOWNLOAD"
        private const val PAUSE = "de.kriz.sprachassistent.PAUSE_MODEL_DOWNLOAD"
        private const val CHANNEL = "model_downloads"
        private const val NOTIFICATION = 4201
        private val mutableState = MutableStateFlow(ModelDownloadState())
        internal val state = mutableState.asStateFlow()

        internal fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, ModelDownloadService::class.java).setAction(START))
        }

        internal fun pause(context: Context) {
            context.startService(Intent(context, ModelDownloadService::class.java).setAction(PAUSE))
        }
    }
}
