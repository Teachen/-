package com.twentyminutes.supervisor.monitoring

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import com.twentyminutes.supervisor.core.ActiveSessionSnapshot
import com.twentyminutes.supervisor.core.EngineEffect
import com.twentyminutes.supervisor.core.ReminderDue
import com.twentyminutes.supervisor.core.SessionEngine

/**
 * Replays Android's durable usage event stream from a last checkpoint. This
 * prevents OEM process freezes or restarts from turning hours of app switching
 * into one fictitious continuous session.
 */
class UsageEventReconciler(context: Context) {
    private val appContext = context.applicationContext
    private val usageStats = appContext.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    private val prefs = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun process(
        engine: SessionEngine,
        nowWallMillis: Long,
        nowElapsedMillis: Long,
        thresholdMillis: Long,
        monitored: (String) -> Boolean,
    ): List<EngineEffect> {
        val storedCheckpoint = prefs.getLong(KEY_CHECKPOINT, Long.MIN_VALUE)
        val checkpoint = when {
            storedCheckpoint == Long.MIN_VALUE -> (nowWallMillis - INITIAL_LOOKBACK_MILLIS).coerceAtLeast(0)
            storedCheckpoint > nowWallMillis -> nowWallMillis - INITIAL_LOOKBACK_MILLIS
            nowWallMillis - storedCheckpoint > MAX_REPLAY_WINDOW_MILLIS ->
                nowWallMillis - MAX_REPLAY_WINDOW_MILLIS
            else -> storedCheckpoint
        }

        loadSnapshot()?.let(engine::restore)
        val startElapsed = nowElapsedMillis - (nowWallMillis - checkpoint).coerceAtLeast(0)
        val output = mutableListOf<EngineEffect>()
        var hasFreshReminder = false
        var latestStaleReminder: ReminderDue? = null

        fun append(effects: List<EngineEffect>, eventWallMillis: Long) {
            effects.forEach { effect ->
                when (effect) {
                    is EngineEffect.Reminder -> {
                        if (nowWallMillis - eventWallMillis <= FRESH_REMINDER_WINDOW_MILLIS) {
                            output += effect
                            hasFreshReminder = true
                        } else {
                            latestStaleReminder = effect.reminder
                        }
                    }
                    is EngineEffect.SessionEnded -> output += effect
                }
            }
        }

        append(
            engine.updateRules(
                nowMillis = startElapsed,
                newThresholdMillis = thresholdMillis,
                monitored = monitored,
            ),
            checkpoint,
        )

        val events = readEvents(checkpoint + 1, nowWallMillis)
        events.forEach { event ->
            val mappedElapsed = nowElapsedMillis - (nowWallMillis - event.timestamp).coerceAtLeast(0)
            when (event.type) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    append(engine.observeForeground(mappedElapsed, event.packageName), event.timestamp)
                }
                UsageEvents.Event.ACTIVITY_PAUSED -> {
                    if (
                        event.packageName != null &&
                        engine.activeSession()?.packageName == event.packageName
                    ) {
                        append(engine.observeForeground(mappedElapsed, null), event.timestamp)
                    }
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                    append(engine.onScreenOff(mappedElapsed), event.timestamp)
                }
                UsageEvents.Event.DEVICE_SHUTDOWN -> {
                    append(engine.reset(), event.timestamp)
                }
            }
        }

        append(engine.tick(nowElapsedMillis), nowWallMillis)
        val active = engine.activeSession()
        if (!hasFreshReminder && active != null && latestStaleReminder?.packageName == active.packageName) {
            // The process may have been frozen through several thresholds. The
            // user should receive one current reminder, never a burst of old ones.
            output += EngineEffect.Reminder(
                latestStaleReminder!!.copy(activeMillis = active.activeMillis),
            )
        }

        saveCheckpoint(nowWallMillis, active)
        return output
    }

    fun reset(nowWallMillis: Long) {
        prefs.edit()
            .clear()
            .putLong(KEY_CHECKPOINT, nowWallMillis)
            .apply()
    }

    private data class RawEvent(
        val timestamp: Long,
        val type: Int,
        val packageName: String?,
    )

    private fun readEvents(fromInclusive: Long, toInclusive: Long): List<RawEvent> {
        val events = runCatching { usageStats.queryEvents(fromInclusive, toInclusive) }.getOrNull()
            ?: return emptyList()
        val item = UsageEvents.Event()
        return buildList {
            while (events.hasNextEvent()) {
                events.getNextEvent(item)
                if (item.timeStamp > 0) {
                    add(RawEvent(item.timeStamp, item.eventType, item.packageName))
                }
            }
        }.sortedBy { it.timestamp }
    }

    private fun loadSnapshot(): ActiveSessionSnapshot? {
        val packageName = prefs.getString(KEY_PACKAGE, null) ?: return null
        return ActiveSessionSnapshot(
            sessionId = prefs.getLong(KEY_SESSION_ID, 0),
            packageName = packageName,
            activeMillis = prefs.getLong(KEY_ACTIVE_MILLIS, 0),
            nextReminderAtMillis = prefs.getLong(KEY_NEXT_REMINDER, 0),
            triggerNumber = prefs.getInt(KEY_TRIGGER_NUMBER, 0),
            muted = prefs.getBoolean(KEY_MUTED, false),
        ).takeIf { it.sessionId > 0 && it.nextReminderAtMillis > 0 }
    }

    private fun saveCheckpoint(nowWallMillis: Long, active: ActiveSessionSnapshot?) {
        prefs.edit().apply {
            putLong(KEY_CHECKPOINT, nowWallMillis)
            if (active == null) {
                remove(KEY_PACKAGE)
                remove(KEY_SESSION_ID)
                remove(KEY_ACTIVE_MILLIS)
                remove(KEY_NEXT_REMINDER)
                remove(KEY_TRIGGER_NUMBER)
                remove(KEY_MUTED)
            } else {
                putString(KEY_PACKAGE, active.packageName)
                putLong(KEY_SESSION_ID, active.sessionId)
                putLong(KEY_ACTIVE_MILLIS, active.activeMillis)
                putLong(KEY_NEXT_REMINDER, active.nextReminderAtMillis)
                putInt(KEY_TRIGGER_NUMBER, active.triggerNumber)
                putBoolean(KEY_MUTED, active.muted)
            }
        }.apply()
    }

    companion object {
        private const val PREFERENCES_NAME = "usage_event_reconciler"
        private const val KEY_CHECKPOINT = "checkpoint_wall_millis"
        private const val KEY_PACKAGE = "snapshot_package"
        private const val KEY_SESSION_ID = "snapshot_session_id"
        private const val KEY_ACTIVE_MILLIS = "snapshot_active_millis"
        private const val KEY_NEXT_REMINDER = "snapshot_next_reminder"
        private const val KEY_TRIGGER_NUMBER = "snapshot_trigger_number"
        private const val KEY_MUTED = "snapshot_muted"
        private const val INITIAL_LOOKBACK_MILLIS = 5 * 60_000L
        private const val MAX_REPLAY_WINDOW_MILLIS = 7L * 24 * 60 * 60 * 1000
        private const val FRESH_REMINDER_WINDOW_MILLIS = 120_000L
    }
}
