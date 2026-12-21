package com.jrs.skannlet.app

import android.content.Context
import android.os.SystemClock

internal const val DEFAULT_INACTIVITY_MINUTES = 5
internal const val MIN_INACTIVITY_MINUTES = 1
internal const val MAX_INACTIVITY_MINUTES = 60
private const val MINUTE_MS = 60_000L

internal data class ActivityTime(val wall: Long, val elapsed: Long)

internal class InactivityTracker(
    var timeoutMinutes: Int,
    private var lastActivity: ActivityTime,
) {
    var selectionRequired: Boolean = false
        private set

    fun remaining(now: ActivityTime): Long {
        val wallDelta = now.wall - lastActivity.wall
        val elapsedDelta = now.elapsed - lastActivity.elapsed
        // Elapsed time can reset after reboot. A backwards wall clock is treated as expired.
        val age = when {
            wallDelta < 0 -> Long.MAX_VALUE
            elapsedDelta < 0 -> wallDelta
            else -> maxOf(wallDelta, elapsedDelta)
        }
        return (timeoutMinutes * MINUTE_MS - age).coerceAtLeast(0)
    }

    fun check(now: ActivityTime): Boolean {
        if (remaining(now) == 0L) selectionRequired = true
        return selectionRequired
    }

    fun activity(now: ActivityTime) {
        if (!check(now)) lastActivity = now
    }

    fun acknowledge(now: ActivityTime) {
        selectionRequired = false
        lastActivity = now
    }
}

internal class InactivitySettings(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("user_inactivity", Context.MODE_PRIVATE)
    fun timeoutMinutes(): Int = preferences.getInt("timeout_minutes", DEFAULT_INACTIVITY_MINUTES)
        .takeIf { it in MIN_INACTIVITY_MINUTES..MAX_INACTIVITY_MINUTES } ?: DEFAULT_INACTIVITY_MINUTES
    fun lastActivity(now: ActivityTime): ActivityTime = if (preferences.contains("wall") && preferences.contains("elapsed")) {
        ActivityTime(preferences.getLong("wall", now.wall), preferences.getLong("elapsed", now.elapsed))
    } else now.also(::saveActivity)
    fun saveTimeout(value: Int) { preferences.edit().putInt("timeout_minutes", value).apply() }
    fun saveActivity(value: ActivityTime) {
        preferences.edit().putLong("wall", value.wall).putLong("elapsed", value.elapsed).apply()
    }
}

internal fun currentActivityTime() = ActivityTime(System.currentTimeMillis(), SystemClock.elapsedRealtime())
