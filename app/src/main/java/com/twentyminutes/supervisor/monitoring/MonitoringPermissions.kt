package com.twentyminutes.supervisor.monitoring

import android.Manifest
import android.app.AppOpsManager
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process

data class PermissionStatus(
    val usageAccess: Boolean,
    val notifications: Boolean,
    val batteryUnrestricted: Boolean,
    val exactAlarms: Boolean,
) {
    val canMonitor: Boolean get() = usageAccess && notifications
}

object MonitoringPermissions {
    fun inspect(context: Context): PermissionStatus = PermissionStatus(
        usageAccess = hasUsageAccess(context),
        notifications = hasNotificationAccess(context),
        batteryUnrestricted = isIgnoringBatteryOptimizations(context),
        exactAlarms = canScheduleExactAlarms(context),
    )

    fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun hasNotificationAccess(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return power.isIgnoringBatteryOptimizations(context.packageName)
    }

    /**
     * Several Chinese OEM skins proxy alarms and can freeze even a foreground
     * service unless the app is exempt from battery optimization.
     */
    fun requiresBatteryExemption(context: Context): Boolean {
        val identity = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        return OEM_BATTERY_RESTRICTIVE.any(identity::contains)
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return alarms.canScheduleExactAlarms()
    }

    fun remindersChannelEnabled(context: Context): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = manager.getNotificationChannel(ReminderNotifierChannels.REMINDERS) ?: return false
        return channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    private val OEM_BATTERY_RESTRICTIVE = listOf(
        "oppo",
        "realme",
        "oneplus",
        "vivo",
        "xiaomi",
        "redmi",
        "huawei",
        "honor",
        "meizu",
    )
}

object ReminderNotifierChannels {
    const val MONITOR = "monitor_status"
    const val REMINDERS = "wellbeing_reminders_v4"
}
