package com.twentyminutes.supervisor.suggestions

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SuggestionParsingTest {
    private val provider = OpenAiCompatibleProvider()

    @Test
    fun `accepts strict structured suggestions`() {
        val result = provider.parseSuggestion(response(
            """{"insight":"先决定这一刻要服务什么。","actions":[{"title":"起身","detail":"离开屏幕走动五分钟。","durationMinutes":5},{"title":"专注块","detail":"用三十分钟推进最重要的一步。","durationMinutes":30}]}""",
        ))

        assertEquals(2, result.actions.size)
        assertEquals(SuggestionSource.AI, result.source)
        assertEquals(30, result.actions[1].durationMinutes)
    }

    @Test
    fun `accepts json wrapped in a markdown fence`() {
        val result = provider.parseSuggestion(response(
            "```json\n{\"insight\":\"点拨\",\"actions\":[{\"title\":\"一\",\"detail\":\"做一件事\",\"durationMinutes\":5},{\"title\":\"二\",\"detail\":\"做另一件事\",\"durationMinutes\":15}]}\n```",
        ))

        assertNotNull(result.insight)
    }

    @Test
    fun `rejects fewer than two distinct actions`() {
        assertThrows(ProviderException::class.java) {
            provider.parseSuggestion(response(
                """{"insight":"点拨","actions":[{"title":"一","detail":"做一件事","durationMinutes":5}]}""",
            ))
        }
    }

    @Test
    fun `rejects duplicate actions`() {
        assertThrows(ProviderException::class.java) {
            provider.parseSuggestion(response(
                """{"insight":"点拨","actions":[{"title":"一","detail":"做一件事","durationMinutes":5},{"title":"一","detail":"做一件事","durationMinutes":5}]}""",
            ))
        }
    }

    @Test
    fun `only accepts https endpoints`() {
        assertNull(OpenAiCompatibleProvider.endpointFor("http://example.com/v1"))
        assertEquals(
            "https://example.com/v1/chat/completions",
            OpenAiCompatibleProvider.endpointFor("https://example.com/v1"),
        )
        assertEquals(
            "https://example.com/custom/chat/completions",
            OpenAiCompatibleProvider.endpointFor("https://example.com/custom/chat/completions"),
        )
    }

    private fun response(content: String): String = JSONObject()
        .put(
            "choices",
            org.json.JSONArray().put(
                JSONObject().put("message", JSONObject().put("content", content)),
            ),
        )
        .toString()
}
