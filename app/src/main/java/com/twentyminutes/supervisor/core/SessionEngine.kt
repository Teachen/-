package com.twentyminutes.supervisor.core

data class ReminderDue(
    val sessionId: Long,
    val packageName: String,
    val activeMillis: Long,
    val thresholdMillis: Long,
    val triggerNumber: Int,
)

sealed interface EngineEffect {
    data class Reminder(val reminder: ReminderDue) : EngineEffect
    data class SessionEnded(val sessionId: Long, val packageName: String) : EngineEffect
}

data class ActiveSessionSnapshot(
    val sessionId: Long,
    val packageName: String,
    val activeMillis: Long,
    val nextReminderAtMillis: Long,
    val triggerNumber: Int,
    val muted: Boolean,
)

/**
 * Pure continuous-use state machine. Time is supplied by the caller so the
 * production foreground service and virtual-clock tests share the same rules.
 */
class SessionEngine(
    private val graceMillis: Long = DEFAULT_GRACE_MILLIS,
) {
    private data class Session(
        val id: Long,
        val packageName: String,
        var activeMillis: Long = 0,
        var awaySinceMillis: Long? = null,
        var nextReminderAtMillis: Long,
        var triggerNumber: Int = 0,
        var muted: Boolean = false,
    )

    private val sessions = linkedMapOf<String, Session>()
    private var foregroundPackage: String? = null
    private var lastObservedAtMillis: Long? = null
    private var thresholdMillis: Long = DEFAULT_THRESHOLD_MILLIS
    private var isMonitored: (String) -> Boolean = { false }
    private var nextSessionId = 1L

    fun updateRules(
        nowMillis: Long,
        newThresholdMillis: Long,
        monitored: (String) -> Boolean,
    ): List<EngineEffect> {
        require(newThresholdMillis > 0)
        val effects = mutableListOf<EngineEffect>()
        advanceTo(nowMillis)

        if (newThresholdMillis != thresholdMillis) {
            thresholdMillis = newThresholdMillis
            sessions.values
                .filterNot { it.muted }
                .forEach { it.nextReminderAtMillis = thresholdMillis }
        }
        isMonitored = monitored

        val current = foregroundPackage
        if (current != null && !isMonitored(current)) {
            sessions.remove(current)?.let {
                effects += EngineEffect.SessionEnded(it.id, it.packageName)
            }
            foregroundPackage = null
        }

        effects += expireAwaySessions(nowMillis)
        effects += evaluateDue()
        return effects
    }

    fun observeForeground(nowMillis: Long, packageName: String?): List<EngineEffect> {
        val effects = mutableListOf<EngineEffect>()
        advanceTo(nowMillis)
        val normalized = packageName?.takeIf { it.isNotBlank() }

        if (normalized != foregroundPackage) {
            val previous = foregroundPackage
            if (previous != null) {
                sessions[previous]?.awaySinceMillis = nowMillis
            }

            if (normalized == null || !isMonitored(normalized)) {
                foregroundPackage = null
            } else {
                val existing = sessions[normalized]
                val stillWithinGrace = existing?.awaySinceMillis?.let {
                    nowMillis - it <= graceMillis
                } ?: false

                if (existing != null && stillWithinGrace) {
                    existing.awaySinceMillis = null
                    foregroundPackage = normalized
                } else {
                    existing?.let {
                        sessions.remove(normalized)
                        effects += EngineEffect.SessionEnded(it.id, it.packageName)
                    }
                    val created = Session(
                        id = nextSessionId++,
                        packageName = normalized,
                        nextReminderAtMillis = thresholdMillis,
                    )
                    sessions[normalized] = created
                    foregroundPackage = normalized
                }
            }
        }

        effects += expireAwaySessions(nowMillis)
        effects += evaluateDue()
        return effects
    }

    fun tick(nowMillis: Long): List<EngineEffect> {
        advanceTo(nowMillis)
        val effects = mutableListOf<EngineEffect>()
        effects += expireAwaySessions(nowMillis)
        effects += evaluateDue()
        return effects
    }

    fun onScreenOff(nowMillis: Long): List<EngineEffect> {
        advanceTo(nowMillis)
        return reset()
    }

    fun reset(): List<EngineEffect> {
        val effects = sessions.values.map {
            EngineEffect.SessionEnded(it.id, it.packageName)
        }
        sessions.clear()
        foregroundPackage = null
        return effects
    }

    fun mute(sessionId: Long): Boolean {
        val session = sessions.values.firstOrNull { it.id == sessionId } ?: return false
        session.muted = true
        return true
    }

    fun activeSession(): ActiveSessionSnapshot? {
        val pkg = foregroundPackage ?: return null
        val session = sessions[pkg] ?: return null
        return ActiveSessionSnapshot(
            sessionId = session.id,
            packageName = session.packageName,
            activeMillis = session.activeMillis,
            nextReminderAtMillis = session.nextReminderAtMillis,
            triggerNumber = session.triggerNumber,
            muted = session.muted,
        )
    }

    /** Restores only the currently foreground session saved at a durable checkpoint. */
    fun restore(snapshot: ActiveSessionSnapshot) {
        sessions.clear()
        foregroundPackage = snapshot.packageName
        sessions[snapshot.packageName] = Session(
            id = snapshot.sessionId,
            packageName = snapshot.packageName,
            activeMillis = snapshot.activeMillis,
            nextReminderAtMillis = snapshot.nextReminderAtMillis,
            triggerNumber = snapshot.triggerNumber,
            muted = snapshot.muted,
        )
        nextSessionId = snapshot.sessionId + 1
        lastObservedAtMillis = null
    }

    private fun advanceTo(nowMillis: Long) {
        val previous = lastObservedAtMillis
        if (previous == null) {
            lastObservedAtMillis = nowMillis
            return
        }
        val delta = (nowMillis - previous).coerceAtLeast(0)
        if (delta > 0) {
            foregroundPackage?.let { packageName ->
                sessions[packageName]?.let { it.activeMillis += delta }
            }
        }
        lastObservedAtMillis = maxOf(previous, nowMillis)
    }

    private fun expireAwaySessions(nowMillis: Long): List<EngineEffect> {
        val expired = sessions.values.filter {
            it.packageName != foregroundPackage &&
                it.awaySinceMillis?.let { away -> nowMillis - away > graceMillis } == true
        }
        return expired.map {
            sessions.remove(it.packageName)
            EngineEffect.SessionEnded(it.id, it.packageName)
        }
    }

    private fun evaluateDue(): List<EngineEffect> {
        val pkg = foregroundPackage ?: return emptyList()
        val session = sessions[pkg] ?: return emptyList()
        if (session.muted || session.activeMillis < session.nextReminderAtMillis) {
            return emptyList()
        }

        session.triggerNumber += 1
        val due = ReminderDue(
            sessionId = session.id,
            packageName = session.packageName,
            activeMillis = session.activeMillis,
            thresholdMillis = thresholdMillis,
            triggerNumber = session.triggerNumber,
        )
        session.nextReminderAtMillis = session.activeMillis + thresholdMillis
        return listOf(EngineEffect.Reminder(due))
    }

    companion object {
        const val DEFAULT_THRESHOLD_MILLIS = 20 * 60 * 1000L
        const val DEFAULT_GRACE_MILLIS = 2 * 60 * 1000L
    }
}
