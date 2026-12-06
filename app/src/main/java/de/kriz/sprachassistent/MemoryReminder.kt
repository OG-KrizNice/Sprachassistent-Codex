package de.kriz.sprachassistent

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.CalendarContract
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

internal const val OPEN_MEMORY = "de.kriz.sprachassistent.OPEN_MEMORY"
internal const val COMPLETE_MEMORY = "de.kriz.sprachassistent.COMPLETE_MEMORY"
internal const val MEMORY_ENTRY_ID = "entry"
private const val SNOOZE = "de.kriz.sprachassistent.SNOOZE_MEMORY"
private const val CHANNEL = "memory-reminders"
private const val ENTRY_ID = MEMORY_ENTRY_ID
private const val SLOT = "scheduled-slot"

internal fun memoryReminderSlot(entry: MemoryEntry): Long? {
    val date = entry.due ?: return null
    val time = entry.time ?: return null
    if (!entry.notify || !entry.actionable || entry.status != MemoryStatus.OPEN) return null
    return date.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

internal fun updateMemoryReminder(context: Context, entry: MemoryEntry) {
    val slot = memoryReminderSlot(entry)
    if (slot != null && slot > System.currentTimeMillis()) enqueueReminder(context, entry.id, slot, slot)
    else WorkManager.getInstance(context).cancelUniqueWork("memory-${entry.id}")
    context.getSystemService(NotificationManager::class.java).cancel(CHANNEL + entry.id, 0)
}

private fun enqueueReminder(context: Context, id: String, slot: Long, delivery: Long) {
    val request = OneTimeWorkRequestBuilder<MemoryReminderWorker>()
        .setInputData(workDataOf(ENTRY_ID to id, SLOT to slot))
        .setInitialDelay((delivery - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork("memory-$id", ExistingWorkPolicy.REPLACE, request)
}

class MemoryReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val context = applicationContext
        val id = inputData.getString(ENTRY_ID) ?: return Result.failure()
        val slot = inputData.getLong(SLOT, -1)
        val entry = runCatching { MemoryStore(context).load().entries.firstOrNull { it.id == id } }
            .getOrElse { return Result.retry() } ?: return Result.success()
        if (memoryReminderSlot(entry) != slot) return Result.success()
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED) return Result.success()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Gedächtnis-Erinnerungen", NotificationManager.IMPORTANCE_DEFAULT))
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(context, id.hashCode(),
            Intent(context, MainActivity::class.java).setAction(OPEN_MEMORY)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), flags)
        val snooze = PendingIntent.getBroadcast(context, id.hashCode(),
            Intent(context, MemoryReminderReceiver::class.java).setAction(SNOOZE)
                .putExtra(ENTRY_ID, id).putExtra(SLOT, slot), flags)
        val complete = PendingIntent.getActivity(context, id.hashCode(),
            Intent(context, MainActivity::class.java).setAction(COMPLETE_MEMORY)
                .putExtra(MEMORY_ENTRY_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), flags)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(entry.title)
            .setContentText(entry.category)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, "Erledigt", complete)
            .addAction(0, "In 15 Minuten", snooze)
            .build()
        manager.notify(CHANNEL + id, 0, notification)
        return Result.success()
    }
}

class MemoryReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != SNOOZE) return
        val id = intent.getStringExtra(ENTRY_ID) ?: return
        val slot = intent.getLongExtra(SLOT, -1)
        if (slot < 0) return
        enqueueReminder(context, id, slot, Instant.now().plusSeconds(900).toEpochMilli())
        context.getSystemService(NotificationManager::class.java).cancel(CHANNEL + id, 0)
    }
}

internal fun memoryCalendarIntent(entry: MemoryEntry, includeMimeType: Boolean = true): Intent {
    val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, entry.title)
    if (includeMimeType) intent.setDataAndType(CalendarContract.Events.CONTENT_URI, "vnd.android.cursor.dir/event")
    val day = entry.due ?: return intent
    val time = entry.time
    val start = if (time == null) day.atStartOfDay(ZoneOffset.UTC) else day.atTime(time).atZone(ZoneId.systemDefault())
    val end = if (time == null) start.plusDays(1) else start.plusHours(1)
    return intent.putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, time == null)
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start.toInstant().toEpochMilli())
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end.toInstant().toEpochMilli())
}
