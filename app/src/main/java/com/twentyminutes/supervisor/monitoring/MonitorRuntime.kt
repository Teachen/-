package com.twentyminutes.supervisor.monitoring

import com.twentyminutes.supervisor.suggestions.SuggestionSet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class MonitorStatus(
    val running: Boolean = false,
    val paused: Boolean = false,
    val pausedUntilEpochMillis: Long? = null,
    val foregroundPackage: String? = null,
    val foregroundLabel: String? = null,
    val activeMillis: Long = 0,
    val lastError: String? = null,
)

object MonitorRuntime {
    private val mutableStatus = MutableStateFlow(MonitorStatus())
    val status: StateFlow<MonitorStatus> = mutableStatus.asStateFlow()

    fun update(transform: (MonitorStatus) -> MonitorStatus) {
        mutableStatus.value = transform(mutableStatus.value)
    }
}

data class PresentedReminder(
    val notificationId: Int,
    val sessionId: Long,
    val packageName: String,
    val appLabel: String,
    val activeMinutes: Int,
    val intervalMinutes: Int,
    val shownAtEpochMillis: Long,
    val insight: String,
    val actions: List<com.twentyminutes.supervisor.suggestions.ActionSuggestion>,
    val source: com.twentyminutes.supervisor.suggestions.SuggestionSource,
    val refreshCount: Int,
)

object ReminderCenter {
    private val mutableLatest = MutableStateFlow<PresentedReminder?>(null)
    val latest: StateFlow<PresentedReminder?> = mutableLatest.asStateFlow()

    fun set(reminder: PresentedReminder) {
        mutableLatest.value = reminder
    }
}
