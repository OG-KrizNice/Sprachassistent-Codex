package de.kriz.sprachassistent

import android.content.Context
import java.util.concurrent.TimeUnit

internal class AutomaticUpdateCheck(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("app_update_check", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = preferences.getBoolean("enabled", false)
        set(value) { preferences.edit().putBoolean("enabled", value).apply() }

    fun claim(now: Long = System.currentTimeMillis()): Boolean = synchronized(lock) {
        if (!enabled) return@synchronized false
        val last = preferences.getLong("last_check", 0L)
        if (!isDue(last, now)) return@synchronized false
        preferences.edit().putLong("last_check", now).commit()
    }

    private companion object {
        val lock = Any()

        fun isDue(last: Long, now: Long): Boolean =
            last <= 0L || now < last || now - last >= TimeUnit.DAYS.toMillis(1)
    }
}
