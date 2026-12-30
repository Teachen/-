package com.twentyminutes.supervisor.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray

data class AppSettings(
    val thresholdMinutes: Int = 20,
    val monitoringEnabled: Boolean = false,
    val onboardingComplete: Boolean = false,
    val pauseUntilEpochMillis: Long? = null,
    val pauseIndefinitely: Boolean = false,
    val oemBackgroundConfirmed: Boolean = false,
    val excludedPackages: Set<String> = emptySet(),
    val goals: List<String> = emptyList(),
    val providerBaseUrl: String = "",
    val providerModel: String = "",
    val providerValidated: Boolean = false,
) {
    fun isPaused(nowEpochMillis: Long): Boolean =
        pauseIndefinitely || (pauseUntilEpochMillis?.let { it > nowEpochMillis } == true)

    fun isTimedPauseExpired(nowEpochMillis: Long): Boolean =
        !pauseIndefinitely && pauseUntilEpochMillis != null && pauseUntilEpochMillis <= nowEpochMillis
}

private val Context.dataStore by preferencesDataStore(name = "twenty_minutes_settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val threshold = intPreferencesKey("threshold_minutes")
        val monitoringEnabled = booleanPreferencesKey("monitoring_enabled")
        val onboardingComplete = booleanPreferencesKey("onboarding_complete")
        val pauseUntil = longPreferencesKey("pause_until")
        val pauseIndefinitely = booleanPreferencesKey("pause_indefinitely")
        val oemBackgroundConfirmed = booleanPreferencesKey("oem_background_reliability_ack_v2")
        val excludedPackages = stringSetPreferencesKey("excluded_packages")
        val goals = stringPreferencesKey("goals")
        val providerBaseUrl = stringPreferencesKey("provider_base_url")
        val providerModel = stringPreferencesKey("provider_model")
        val providerValidated = booleanPreferencesKey("provider_validated")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            thresholdMinutes = (prefs[Keys.threshold] ?: 20).coerceIn(5, 60),
            monitoringEnabled = prefs[Keys.monitoringEnabled] ?: false,
            onboardingComplete = prefs[Keys.onboardingComplete] ?: false,
            pauseUntilEpochMillis = prefs[Keys.pauseUntil],
            pauseIndefinitely = prefs[Keys.pauseIndefinitely] ?: false,
            oemBackgroundConfirmed = prefs[Keys.oemBackgroundConfirmed] ?: false,
            excludedPackages = prefs[Keys.excludedPackages] ?: emptySet(),
            goals = decodeGoals(prefs[Keys.goals]),
            providerBaseUrl = prefs[Keys.providerBaseUrl].orEmpty(),
            providerModel = prefs[Keys.providerModel].orEmpty(),
            providerValidated = prefs[Keys.providerValidated] ?: false,
        )
    }

    suspend fun setThreshold(minutes: Int) {
        context.dataStore.edit { it[Keys.threshold] = minutes.coerceIn(5, 60) }
    }

    suspend fun setMonitoringEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.monitoringEnabled] = enabled }
    }

    suspend fun completeOnboarding() {
        context.dataStore.edit {
            it[Keys.onboardingComplete] = true
            it[Keys.monitoringEnabled] = true
            it[Keys.pauseIndefinitely] = false
            it.remove(Keys.pauseUntil)
        }
    }

    suspend fun pauseFor(minutes: Int, nowEpochMillis: Long) {
        context.dataStore.edit {
            it[Keys.pauseIndefinitely] = false
            it[Keys.pauseUntil] = nowEpochMillis + minutes * 60_000L
        }
    }

    suspend fun pauseIndefinitely() {
        context.dataStore.edit {
            it[Keys.pauseIndefinitely] = true
            it.remove(Keys.pauseUntil)
        }
    }

    suspend fun clearTimedPause() {
        context.dataStore.edit { it.remove(Keys.pauseUntil) }
    }

    suspend fun resumeMonitoring() {
        context.dataStore.edit {
            it[Keys.pauseIndefinitely] = false
            it.remove(Keys.pauseUntil)
        }
    }

    suspend fun setOemBackgroundConfirmed(confirmed: Boolean) {
        context.dataStore.edit { it[Keys.oemBackgroundConfirmed] = confirmed }
    }

    suspend fun setAppExcluded(packageName: String, excluded: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.excludedPackages].orEmpty().toMutableSet()
            if (excluded) current += packageName else current -= packageName
            prefs[Keys.excludedPackages] = current
        }
    }

    suspend fun setGoals(goals: List<String>) {
        val clean = goals.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(3)
        context.dataStore.edit { it[Keys.goals] = encodeGoals(clean) }
    }

    suspend fun saveValidatedProvider(baseUrl: String, model: String) {
        context.dataStore.edit {
            it[Keys.providerBaseUrl] = baseUrl.trim().trimEnd('/')
            it[Keys.providerModel] = model.trim()
            it[Keys.providerValidated] = true
        }
    }

    private fun encodeGoals(goals: List<String>): String = JSONArray(goals).toString()

    private fun decodeGoals(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    array.optString(index).trim().takeIf { it.isNotEmpty() }?.let(::add)
                }
            }.take(3)
        }.getOrDefault(emptyList())
    }
}
