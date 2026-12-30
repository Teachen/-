package com.twentyminutes.supervisor.notifications

import android.content.Context
import com.twentyminutes.supervisor.AppGraph
import com.twentyminutes.supervisor.core.ReminderDue
import com.twentyminutes.supervisor.data.ReminderRecord
import com.twentyminutes.supervisor.data.AppSettings
import com.twentyminutes.supervisor.monitoring.PresentedReminder
import com.twentyminutes.supervisor.monitoring.ReminderCenter
import com.twentyminutes.supervisor.suggestions.ProviderConfig
import com.twentyminutes.supervisor.suggestions.SuggestionRequest
import com.twentyminutes.supervisor.suggestions.SuggestionSet
import com.twentyminutes.supervisor.suggestions.SuggestionSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.ZonedDateTime
import java.util.UUID

class ReminderCoordinator(
    context: Context,
    private val graph: AppGraph,
    private val scope: CoroutineScope,
    private val notifier: ReminderNotifier,
) {
    private data class ActiveReminder(
        var notificationId: Int,
        val sessionId: Long,
        val packageName: String,
        val appLabel: String,
        val shownAtEpochMillis: Long,
        val baseRequest: SuggestionRequest,
        var suggestion: SuggestionSet,
        var request: SuggestionRequest,
        var refreshCount: Int,
        var aiAttempts: Int,
        val recordId: String,
        var aiJob: Job? = null,
    )

    private val active = linkedMapOf<Long, ActiveReminder>()

    suspend fun onDue(due: ReminderDue) {
        val identity = graph.appIdentity(due.packageName)
        val now = System.currentTimeMillis()
        val configured = providerConfig(graph.settings.value) != null
        val request = SuggestionRequest(
            appLabel = identity.label,
            appCategory = identity.category,
            nowEpochMillis = now,
            activeMinutes = (due.activeMillis / 60_000L).toInt(),
            thresholdMinutes = (due.thresholdMillis / 60_000L).toInt(),
            goals = graph.settings.value.goals,
        )
        val local = graph.localSuggestions.suggest(request)
        val notificationId = ReminderNotifier.reminderIdFor(due.sessionId)
        val record = ReminderRecord(
            id = UUID.randomUUID().toString(),
            sessionId = due.sessionId,
            packageName = due.packageName,
            appLabel = identity.label,
            triggeredAtEpochMillis = now,
            activeMillis = due.activeMillis,
            thresholdMillis = due.thresholdMillis,
            source = SuggestionSource.LOCAL.storageValue,
            aiAttempts = if (configured) 1 else 0,
        )
        val state = ActiveReminder(
            notificationId = notificationId,
            sessionId = due.sessionId,
            packageName = due.packageName,
            appLabel = identity.label,
            shownAtEpochMillis = now,
            baseRequest = request,
            suggestion = local,
            request = request.copy(previous = local),
            refreshCount = 0,
            aiAttempts = record.aiAttempts,
            recordId = record.id,
        )

        active.values.firstOrNull { it.sessionId == due.sessionId }?.let { previous ->
            previous.aiJob?.cancel()
            notifier.cancelReminder(previous.notificationId)
            active.remove(due.sessionId)
        }
        active[due.sessionId] = state
        publish(state, alert = true)
        graph.reminderDao.upsert(record)

        if (configured) {
            launchAi(state, request.copy(previous = local))
        }
    }

    suspend fun refresh(notificationId: Int) {
        val state = active.values.firstOrNull { it.notificationId == notificationId } ?: return
        state.aiJob?.cancel()
        state.refreshCount += 1
        val request = state.baseRequest.copy(
            nowEpochMillis = System.currentTimeMillis(),
            previous = state.suggestion,
        )
        val local = graph.localSuggestions.suggest(request, variation = state.refreshCount)
        state.request = request.copy(previous = local)
        state.suggestion = local
        publish(state, alert = false)
        graph.reminderDao.updateGeneration(
            state.recordId,
            SuggestionSource.LOCAL.storageValue,
            state.refreshCount,
            state.aiAttempts,
        )

        if (state.aiAttempts < MAX_AI_ATTEMPTS && providerConfig(graph.settings.value) != null) {
            state.aiAttempts += 1
            graph.reminderDao.updateGeneration(
                state.recordId,
                SuggestionSource.LOCAL.storageValue,
                state.refreshCount,
                state.aiAttempts,
            )
            launchAi(state, state.request.copy(nowEpochMillis = System.currentTimeMillis()))
        }
    }

    suspend fun mute(notificationId: Int): Long? {
        val state = active.values.firstOrNull { it.notificationId == notificationId } ?: return null
        state.aiJob?.cancel()
        active.remove(state.sessionId)
        notifier.cancelReminder(state.notificationId)
        graph.reminderDao.markMuted(state.recordId)
        return state.sessionId
    }

    fun endSession(sessionId: Long) {
        val state = active.remove(sessionId) ?: return
        state.aiJob?.cancel()
        notifier.cancelReminder(state.notificationId)
    }

    fun cancelAll() {
        active.values.forEach {
            it.aiJob?.cancel()
            notifier.cancelReminder(it.notificationId)
        }
        active.clear()
    }

    private fun launchAi(state: ActiveReminder, request: SuggestionRequest) {
        val config = providerConfig(graph.settings.value) ?: return
        state.aiJob?.cancel()
        state.aiJob = scope.launch {
            val result = try {
                withTimeout(AI_DEADLINE_MILLIS) {
                    graph.suggestionProvider.generate(request, config)
                }
            } catch (_: CancellationException) {
                return@launch
            } catch (_: Exception) {
                return@launch
            }
            if (active[state.sessionId] !== state) return@launch
            state.suggestion = result
            state.request = request.copy(previous = result)
            publish(state, alert = false)
            graph.reminderDao.updateGeneration(
                state.recordId,
                SuggestionSource.AI.storageValue,
                state.refreshCount,
                state.aiAttempts,
            )
        }
    }

    private fun publish(state: ActiveReminder, alert: Boolean) {
        if (alert) {
            notifier.postReminder(
                state.notificationId,
                state.appLabel,
                state.baseRequest.activeMinutes * 60_000L,
                state.baseRequest.thresholdMinutes,
                state.suggestion,
            )
        } else {
            notifier.updateReminder(
                state.notificationId,
                state.appLabel,
                state.baseRequest.activeMinutes * 60_000L,
                state.baseRequest.thresholdMinutes,
                state.suggestion,
            )
        }
        ReminderCenter.set(
            PresentedReminder(
                notificationId = state.notificationId,
                sessionId = state.sessionId,
                packageName = state.packageName,
                appLabel = state.appLabel,
                activeMinutes = state.baseRequest.activeMinutes,
                intervalMinutes = state.baseRequest.thresholdMinutes,
                shownAtEpochMillis = state.shownAtEpochMillis,
                insight = state.suggestion.insight,
                actions = state.suggestion.actions,
                source = state.suggestion.source,
                refreshCount = state.refreshCount,
            ),
        )
    }

    private fun providerConfig(settings: AppSettings): ProviderConfig? {
        if (!settings.providerValidated || settings.providerBaseUrl.isBlank() || settings.providerModel.isBlank()) {
            return null
        }
        val key = graph.secureKeyStore.get()?.takeIf { it.isNotBlank() } ?: return null
        return ProviderConfig(settings.providerBaseUrl, settings.providerModel, key)
    }

    companion object {
        const val MAX_AI_ATTEMPTS = 3
        const val AI_DEADLINE_MILLIS = 8_000L
    }
}
