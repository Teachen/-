package com.twentyminutes.supervisor

import android.content.Context
import android.content.pm.PackageManager
import com.twentyminutes.supervisor.data.ReminderDao
import com.twentyminutes.supervisor.data.ReminderDatabase
import com.twentyminutes.supervisor.data.SecureKeyStore
import com.twentyminutes.supervisor.data.SettingsRepository
import com.twentyminutes.supervisor.data.AppSettings
import com.twentyminutes.supervisor.suggestions.LocalSuggestionLibrary
import com.twentyminutes.supervisor.suggestions.OpenAiCompatibleProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AppGraph(context: Context) {
    private val appContext = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settingsRepository = SettingsRepository(appContext)
    val settings: StateFlow<AppSettings> = settingsRepository.settings.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = AppSettings(),
    )
    val settingsLoaded = MutableStateFlow(false)
    val database: ReminderDatabase = ReminderDatabase.create(appContext)
    val reminderDao: ReminderDao = database.reminderDao()
    val secureKeyStore = SecureKeyStore(appContext)
    val suggestionProvider = OpenAiCompatibleProvider()
    val localSuggestions = LocalSuggestionLibrary()

    init {
        scope.launch {
            settingsRepository.settings.collect { settingsLoaded.value = true }
        }
        scope.launch {
            reminderDao.deleteBefore(System.currentTimeMillis() - HISTORY_RETENTION_MILLIS)
        }
    }

    fun appIdentity(packageName: String): AppIdentity {
        val packageManager = appContext.packageManager
        val appInfo = runCatching { packageManager.getApplicationInfo(packageName, 0) }.getOrNull()
        val label = appInfo?.loadLabel(packageManager)?.toString()?.takeIf { it.isNotBlank() }
            ?: packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        return AppIdentity(label, appInfo?.category?.toAiCategory())
    }

    fun isEligibleForMonitoring(packageName: String, settings: AppSettings): Boolean {
        if (packageName == appContext.packageName || packageName in settings.excludedPackages) return false
        val packageManager = appContext.packageManager
        val appInfo = runCatching { packageManager.getApplicationInfo(packageName, 0) }.getOrNull()
            ?: return false
        if (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0) return false
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
        return launchIntent.action == android.content.Intent.ACTION_MAIN
    }

    private fun Int.toAiCategory(): String? = when (this) {
        android.content.pm.ApplicationInfo.CATEGORY_GAME -> "GAME"
        android.content.pm.ApplicationInfo.CATEGORY_AUDIO -> "AUDIO"
        android.content.pm.ApplicationInfo.CATEGORY_VIDEO -> "VIDEO"
        android.content.pm.ApplicationInfo.CATEGORY_IMAGE -> "IMAGE"
        android.content.pm.ApplicationInfo.CATEGORY_SOCIAL -> "SOCIAL"
        android.content.pm.ApplicationInfo.CATEGORY_NEWS -> "NEWS"
        android.content.pm.ApplicationInfo.CATEGORY_MAPS -> "MAPS"
        android.content.pm.ApplicationInfo.CATEGORY_PRODUCTIVITY -> "PRODUCTIVITY"
        android.content.pm.ApplicationInfo.CATEGORY_ACCESSIBILITY -> "ACCESSIBILITY"
        else -> null
    }

    companion object {
        const val HISTORY_RETENTION_MILLIS = 30L * 24 * 60 * 60 * 1000
    }
}

data class AppIdentity(
    val label: String,
    val category: String?,
)
