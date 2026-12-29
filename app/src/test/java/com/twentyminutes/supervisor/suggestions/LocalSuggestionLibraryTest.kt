package com.twentyminutes.supervisor.suggestions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class LocalSuggestionLibraryTest {
    private val library = LocalSuggestionLibrary()

    @Test
    fun `always returns one insight and two bounded actions`() {
        val request = requestAt(9)
        val result = library.suggest(request)

        assertEquals(SuggestionSource.LOCAL, result.source)
        assertEquals(2, result.actions.size)
        assertTrue(result.actions.all { it.durationMinutes in 1..60 })
        assertTrue(result.actions.all { it.title.isNotBlank() && it.detail.isNotBlank() })
    }

    @Test
    fun `variation changes the fallback instead of returning the same suggestion`() {
        val request = requestAt(20)
        val first = library.suggest(request, variation = 0)
        val second = library.suggest(
            request.copy(previous = first),
            variation = 1,
        )

        assertNotEquals(first.insight, second.insight)
    }

    private fun requestAt(hour: Int): SuggestionRequest {
        val epoch = LocalDateTime.of(2026, 12, 24, hour, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        return SuggestionRequest(
            appLabel = "测试应用",
            appCategory = "SOCIAL",
            nowEpochMillis = epoch,
            activeMinutes = 20,
            thresholdMinutes = 20,
            goals = listOf("早点睡"),
        )
    }
}
