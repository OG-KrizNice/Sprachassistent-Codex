package de.kriz.sprachassistent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class AudioRecordingService : Service() {
    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopRecording()
            ACTION_START -> startRecording()
        }
        return START_NOT_STICKY
    }

    private fun startRecording() {
        if (isRecording) return

        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val directory = File(filesDir, RECORDINGS_DIRECTORY).apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val output = File(directory, "Aufnahme_${stamp}_${UUID.randomUUID()}.m4a.part")

        try {
            recorder = try {
                startRecorder(output, MediaRecorder.AudioSource.VOICE_RECOGNITION)
            } catch (_: IOException) {
                startRecorder(output, MediaRecorder.AudioSource.MIC)
            } catch (_: IllegalStateException) {
                startRecorder(output, MediaRecorder.AudioSource.MIC)
            }
            currentFile = output
            isRecording = true
            sendBroadcast(Intent(ACTION_RECORDING_CHANGED).setPackage(packageName))
        } catch (_: Exception) {
            runCatching { recorder?.release() }
            recorder = null
            output.delete()
            isRecording = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            sendBroadcast(Intent(ACTION_RECORDING_ERROR).setPackage(packageName))
        }
    }

    private fun startRecorder(output: File, source: Int): MediaRecorder {
        val candidate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(this)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        try {
            candidate.setAudioSource(source)
            candidate.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            candidate.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            candidate.setAudioSamplingRate(44_100)
            candidate.setAudioEncodingBitRate(96_000)
            candidate.setAudioChannels(1)
            candidate.setOutputFile(output.absolutePath)
            candidate.prepare()
            candidate.start()
            return candidate
        } catch (error: Exception) {
            runCatching { candidate.release() }
            output.delete()
            throw error
        }
    }

    private fun stopRecording() {
        val oldRecorder = recorder
        if (oldRecorder != null) {
            try {
                oldRecorder.stop()
                currentFile?.let { output ->
                    val savedFile = File(output.parentFile, output.name.removeSuffix(".part"))
                    if (!output.renameTo(savedFile)) {
                        throw IllegalStateException(tr(R.string.ui_aufnahme_konnte_nicht_gespeichert_werden))
                    }
                    runCatching { AutomaticAnalysis.recordingSaved(this, savedFile) }
                        .onFailure { sendBroadcast(Intent(ACTION_AUTOMATION_ERROR).setPackage(packageName)) }
                }
            } catch (_: RuntimeException) {
                currentFile?.delete()
                sendBroadcast(Intent(ACTION_RECORDING_ERROR).setPackage(packageName))
            } finally {
                runCatching { oldRecorder.reset() }
                runCatching { oldRecorder.release() }
            }
        }
        recorder = null
        currentFile = null
        isRecording = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        sendBroadcast(Intent(ACTION_RECORDING_CHANGED).setPackage(packageName))
    }

    private fun buildNotification(): Notification {
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AudioRecordingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_voice_notification)
            .setContentTitle(tr(R.string.ui_sprachassistent_nimmt_auf))
            .setContentText(tr(R.string.ui_tippe_auf_beenden_um_die_aufnahme_zu_speichern))
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_pause,
                    "Beenden",
                    stopIntent
                ).build()
            )
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Audioaufnahme",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Zeigt an, wenn der Sprachassistent aufnimmt."
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (recorder != null) stopRecording()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "de.kriz.sprachassistent.START_RECORDING"
        const val ACTION_STOP = "de.kriz.sprachassistent.STOP_RECORDING"
        const val ACTION_RECORDING_CHANGED = "de.kriz.sprachassistent.RECORDING_CHANGED"
        const val ACTION_AUTOMATION_ERROR = "de.kriz.sprachassistent.AUTOMATION_ERROR"
        const val ACTION_RECORDING_ERROR = "de.kriz.sprachassistent.RECORDING_ERROR"
        const val RECORDINGS_DIRECTORY = "recordings"
        private const val CHANNEL_ID = "recording_channel"
        private const val NOTIFICATION_ID = 4101

        @Volatile
        var isRecording: Boolean = false
            private set
    }
}
