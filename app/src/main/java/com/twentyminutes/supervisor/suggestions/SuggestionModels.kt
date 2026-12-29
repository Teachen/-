package com.twentyminutes.supervisor.suggestions

enum class SuggestionSource(val storageValue: String, val displayName: String) {
    LOCAL("local", "本地建议"),
    AI("ai", "AI 建议");

    companion object {
        fun fromStorage(value: String): SuggestionSource =
            entries.firstOrNull { it.storageValue == value } ?: LOCAL
    }
}

data class ActionSuggestion(
    val title: String,
    val detail: String,
    val durationMinutes: Int,
)

data class SuggestionSet(
    val insight: String,
    val actions: List<ActionSuggestion>,
    val source: SuggestionSource,
) {
    init {
        require(actions.size == 2)
    }
}

data class SuggestionRequest(
    val appLabel: String,
    val appCategory: String?,
    val nowEpochMillis: Long,
    val activeMinutes: Int,
    val thresholdMinutes: Int,
    val goals: List<String>,
    val previous: SuggestionSet? = null,
)

data class ProviderConfig(
    val baseUrl: String,
    val model: String,
    val apiKey: String,
)

class ProviderException(message: String) : Exception(message)

fun interface SuggestionProvider {
    suspend fun generate(request: SuggestionRequest, config: ProviderConfig): SuggestionSet
}
