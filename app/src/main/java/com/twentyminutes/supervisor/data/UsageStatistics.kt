package com.twentyminutes.supervisor.data

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import java.time.LocalDate
import java.time.ZoneId

data class DailyAppUsage(
    val packageName: String,
    val label: String,
    val foregroundMillis: Long,
    val lastTimeUsedEpochMillis: Long,
)

/**
 * Reads Android's own daily aggregate, so totals survive this app being frozen,
 * restarted, force-stopped by the user, or absent for part of the day.
 */
fun loadTodayAppUsage(context: Context): List<DailyAppUsage> {
    val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    val start = LocalDate.now()
        .atStartOfDay(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()
    val end = System.currentTimeMillis()
    val aggregates = runCatching {
        manager.queryAndAggregateUsageStats(start, end)
    }.getOrDefault(emptyMap())
    val packageManager = context.packageManager

    return aggregates.values
        .asSequence()
        .filter { it.totalTimeInForeground > 0 }
        .filter { packageManager.getLaunchIntentForPackage(it.packageName) != null }
        .map { stat ->
            val appInfo = runCatching {
                packageManager.getApplicationInfo(stat.packageName, 0)
            }.getOrNull()
            val fallback = stat.packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
            DailyAppUsage(
                packageName = stat.packageName,
                label = appInfo?.loadLabel(packageManager)?.toString()?.takeIf { it.isNotBlank() }
                    ?: fallback,
                foregroundMillis = stat.totalTimeInForeground,
                lastTimeUsedEpochMillis = stat.lastTimeUsed,
            )
        }
        .sortedByDescending { it.foregroundMillis }
        .toList()
}
