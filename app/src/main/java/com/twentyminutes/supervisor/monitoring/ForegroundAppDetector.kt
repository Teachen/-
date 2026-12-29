package com.twentyminutes.supervisor.monitoring

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build

/** Finds the package most recently resumed; it never reads screen or content data. */
class ForegroundAppDetector(context: Context) {
    private val usageStats = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    private var lastKnownPackage: String? = null
    private var needsInitialSeed = true

    fun detect(nowEpochMillis: Long = System.currentTimeMillis()): String? {
        val lookback = if (needsInitialSeed) INITIAL_SEED_LOOKBACK_MILLIS else EVENT_LOOKBACK_MILLIS
        val events = usageStats.queryEvents(nowEpochMillis - lookback, nowEpochMillis)
        val event = UsageEvents.Event()
        var latestPackage: String? = null
        var latestTimestamp = Long.MIN_VALUE

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val isResume = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
            } else {
                @Suppress("DEPRECATION")
                event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            }
            if (isResume && event.packageName != null && event.timeStamp >= latestTimestamp) {
                latestPackage = event.packageName
                latestTimestamp = event.timeStamp
            }
        }

        if (latestPackage != null) {
            lastKnownPackage = latestPackage
            needsInitialSeed = false
        }
        return lastKnownPackage
    }

    fun reset() {
        lastKnownPackage = null
        needsInitialSeed = true
    }

    companion object {
        private const val EVENT_LOOKBACK_MILLIS = 15_000L
        private const val INITIAL_SEED_LOOKBACK_MILLIS = 24 * 60 * 60 * 1000L
    }
}
