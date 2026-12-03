package de.kriz.sprachassistent

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal data class UsageHour(val date: LocalDate, val hour: Int, val activeMs: Long)

internal fun splitUsage(startMs: Long, elapsedMs: Long, zone: ZoneId): List<UsageHour> = buildList {
    var current = startMs
    val end = startMs + elapsedMs.coerceAtLeast(0)
    while (current < end) {
        val inZone = Instant.ofEpochMilli(current).atZone(zone)
        val nextHour = inZone.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli()
        val boundary = minOf(nextHour, end)
        add(UsageHour(inZone.toLocalDate(), inZone.hour, boundary - current))
        current = boundary
    }
}

internal class UsageStore(context: Context) {
    private val preferences = context.getSharedPreferences("foreground-usage", Context.MODE_PRIVATE)

    fun add(startMs: Long, elapsedMs: Long) = synchronized(lock) {
        val split = splitUsage(startMs, elapsedMs, ZoneId.systemDefault())
        if (split.isEmpty()) return@synchronized
        val editor = preferences.edit()
        split.groupBy { "${it.date}:${it.hour}" }.forEach { (key, hours) ->
            editor.putLong(key, preferences.getLong(key, 0) + hours.sumOf { it.activeMs })
        }
        editor.apply()
    }

    fun recent(days: Int, today: LocalDate): List<UsageHour> {
        val start = today.minusDays(days - 1L)
        return preferences.all.mapNotNull { (key, value) ->
            val colon = key.indexOf(':')
            if (colon < 0 || value !is Long) return@mapNotNull null
            val date = runCatching { LocalDate.parse(key.substring(0, colon)) }.getOrNull() ?: return@mapNotNull null
            val hour = key.substring(colon + 1).toIntOrNull() ?: return@mapNotNull null
            if (date in start..today && hour in 0..23 && value > 0) UsageHour(date, hour, value) else null
        }
    }

    private companion object {
        val lock = Any()
    }
}

/** Counts only time when the activity is resumed, saving periodically and when it pauses. */
internal class UsageTracker(context: Context) {
    private val store = UsageStore(context.applicationContext)
    private val handler = Handler(Looper.getMainLooper())
    private var startedAt = 0L
    private var wallTime = 0L
    private var running = false
    private val checkpoint = object : Runnable {
        override fun run() {
            if (!running) return
            flush()
            handler.postDelayed(this, 30_000)
        }
    }

    fun start() {
        if (running) return
        startedAt = SystemClock.elapsedRealtime()
        wallTime = System.currentTimeMillis()
        running = true
        handler.postDelayed(checkpoint, 30_000)
    }

    fun stop() {
        if (!running) return
        handler.removeCallbacks(checkpoint)
        flush()
        running = false
    }

    private fun flush() {
        val now = SystemClock.elapsedRealtime()
        store.add(wallTime, now - startedAt)
        startedAt = now
        wallTime = System.currentTimeMillis()
    }
}
