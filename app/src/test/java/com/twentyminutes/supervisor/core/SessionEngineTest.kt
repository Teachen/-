package com.twentyminutes.supervisor.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionEngineTest {
    private val threshold = 20 * 60_000L
    private val monitored = setOf("app.a", "app.b")

    @Test
    fun `reminds exactly after threshold of foreground time`() {
        val engine = SessionEngine()
        engine.updateRules(0, threshold) { it in monitored }
        engine.observeForeground(0, "app.a")

        assertTrue(engine.tick(threshold - 1).isEmpty())
        val effects = engine.tick(threshold)

        val due = effects.filterIsInstance<EngineEffect.Reminder>().single().reminder
        assertEquals("app.a", due.packageName)
        assertEquals(threshold, due.activeMillis)
        assertEquals(1, due.triggerNumber)
    }

    @Test
    fun `repeats every threshold while the same session remains active`() {
        val engine = SessionEngine()
        engine.updateRules(0, threshold) { it in monitored }
        engine.observeForeground(0, "app.a")

        assertEquals(1, engine.tick(threshold).filterIsInstance<EngineEffect.Reminder>().size)
        assertTrue(engine.tick(threshold * 2 - 1).isEmpty())
        val second = engine.tick(threshold * 2)
            .filterIsInstance<EngineEffect.Reminder>()
            .single()
            .reminder
        assertEquals(threshold * 2, second.activeMillis)
        assertEquals(2, second.triggerNumber)
    }

    @Test
    fun `brief departure within grace keeps the same session without counting away time`() {
        val engine = SessionEngine()
        engine.updateRules(0, threshold) { it in monitored }
        engine.observeForeground(0, "app.a")
        engine.tick(10 * 60_000L)
        engine.observeForeground(10 * 60_000L, "not.monitored")
        engine.tick(11 * 60_000L)
        engine.observeForeground(11 * 60_000L, "app.a")
        val first = engine.activeSession()!!

        val beforeDue = engine.tick(20 * 60_000L)
        assertTrue(beforeDue.toString(), beforeDue.filterIsInstance<EngineEffect.Reminder>().isEmpty())
        val reminder = engine.tick(21 * 60_000L).filterIsInstance<EngineEffect.Reminder>().single().reminder
        assertEquals(first.sessionId, reminder.sessionId)
        assertEquals(threshold, reminder.activeMillis)
    }

    @Test
    fun `departure longer than grace ends the old session`() {
        val engine = SessionEngine(graceMillis = 120_000L)
        engine.updateRules(0, threshold) { it in monitored }
        engine.observeForeground(0, "app.a")
        engine.tick(60_000L)
        engine.observeForeground(60_000L, null)
        val ended = engine.tick(180_001L).filterIsInstance<EngineEffect.SessionEnded>().single()
        engine.observeForeground(180_002L, "app.a")
        val newSession = engine.activeSession()!!

        assertEquals(1L, ended.sessionId)
        assertEquals(2L, newSession.sessionId)
        assertEquals(0L, newSession.activeMillis)
    }

    @Test
    fun `screen off resets all accumulated time`() {
        val engine = SessionEngine()
        engine.updateRules(0, threshold) { it in monitored }
        engine.observeForeground(0, "app.a")
        engine.tick(15 * 60_000L)

        assertEquals(1, engine.onScreenOff(15 * 60_000L).size)
        assertTrue(engine.activeSession() == null)
        engine.observeForeground(16 * 60_000L, "app.a")
        assertTrue(engine.tick(35 * 60_000L).filterIsInstance<EngineEffect.Reminder>().isEmpty())
        assertEquals(1, engine.tick(36 * 60_000L).filterIsInstance<EngineEffect.Reminder>().size)
    }

    @Test
    fun `switching monitored apps starts independent sessions`() {
        val engine = SessionEngine()
        engine.updateRules(0, threshold) { it in monitored }
        engine.observeForeground(0, "app.a")
        engine.tick(5 * 60_000L)
        engine.observeForeground(5 * 60_000L, "app.b")
        val b = engine.activeSession()!!

        assertEquals("app.b", b.packageName)
        assertEquals(0L, b.activeMillis)
        assertTrue(engine.tick(24 * 60_000L).filterIsInstance<EngineEffect.Reminder>().isEmpty())
        assertEquals(1, engine.tick(25 * 60_000L).filterIsInstance<EngineEffect.Reminder>().size)
    }

    @Test
    fun `muted session never reminds until it ends`() {
        val engine = SessionEngine()
        engine.updateRules(0, threshold) { it in monitored }
        engine.observeForeground(0, "app.a")
        assertTrue(engine.mute(1L))

        assertTrue(engine.tick(threshold * 3).filterIsInstance<EngineEffect.Reminder>().isEmpty())
    }

    @Test
    fun `lower threshold applies to current session and recurring interval`() {
        val engine = SessionEngine()
        engine.updateRules(0, threshold) { it in monitored }
        engine.observeForeground(0, "app.a")
        engine.tick(18 * 60_000L)
        val lowered = 15 * 60_000L

        val immediate = engine.updateRules(18 * 60_000L, lowered) { it in monitored }
        assertEquals(1, immediate.filterIsInstance<EngineEffect.Reminder>().size)
        assertTrue(engine.tick(32 * 60_000L).filterIsInstance<EngineEffect.Reminder>().isEmpty())
        assertEquals(1, engine.tick(33 * 60_000L).filterIsInstance<EngineEffect.Reminder>().size)
    }

    @Test
    fun `excluding current app ends its session immediately`() {
        val engine = SessionEngine()
        engine.updateRules(0, threshold) { it in monitored }
        engine.observeForeground(0, "app.a")
        engine.tick(5 * 60_000L)

        val effects = engine.updateRules(5 * 60_000L, threshold) { it == "app.b" }

        assertEquals(1, effects.filterIsInstance<EngineEffect.SessionEnded>().size)
        assertTrue(engine.activeSession() == null)
    }

    @Test
    fun `restores a durable foreground snapshot across process restart`() {
        val engine = SessionEngine()
        engine.restore(
            ActiveSessionSnapshot(
                sessionId = 42,
                packageName = "app.a",
                activeMillis = threshold - 1_000L,
                nextReminderAtMillis = threshold,
                triggerNumber = 0,
                muted = false,
            ),
        )
        engine.updateRules(100_000L, threshold) { it == "app.a" }

        val reminder = engine.tick(101_000L)
            .filterIsInstance<EngineEffect.Reminder>()
            .single()
            .reminder

        assertEquals(42L, reminder.sessionId)
        assertEquals(threshold, reminder.activeMillis)
    }
}
