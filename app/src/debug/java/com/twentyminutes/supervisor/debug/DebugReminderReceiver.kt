package com.twentyminutes.supervisor.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.twentyminutes.supervisor.data.loadTodayAppUsage
import com.twentyminutes.supervisor.monitoring.MonitoringPermissions
import com.twentyminutes.supervisor.notifications.ReminderNotifier

/** Debug-build-only hook used to verify the real device heads-up and alarm sound. */
class DebugReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == ACTION_USAGE_REPORT) {
            val report = loadTodayAppUsage(context)
                .take(20)
                .joinToString("; ") { "${it.label}=${it.foregroundMillis / 60_000L}m" }
            Log.i(
                "ClearMomentDebug",
                "PERMISSIONS exact=${MonitoringPermissions.canScheduleExactAlarms(context)} " +
                    "batteryUnrestricted=${MonitoringPermissions.isIgnoringBatteryOptimizations(context)} " +
                    "requiresExemption=${MonitoringPermissions.requiresBatteryExemption(context)}",
            )
            Log.i("ClearMomentDebug", "TODAY_USAGE $report")
            return
        }
        if (intent?.action != ACTION_TEST_ALARM) return
        ReminderNotifier.createChannels(context)
        val notifier = ReminderNotifier(context)
        notifier.cancelReminder(ReminderNotifier.TEST_NOTIFICATION_ID)
        Handler(Looper.getMainLooper()).postDelayed(
            { notifier.postTestNotification() },
            350,
        )
    }

    companion object {
        const val ACTION_TEST_ALARM = "com.twentyminutes.supervisor.DEBUG_TEST_ALARM"
        const val ACTION_USAGE_REPORT = "com.twentyminutes.supervisor.DEBUG_USAGE_REPORT"
    }
}
