package com.twentyminutes.supervisor.monitoring

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class MonitorAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_WAKE_FOR_REMINDER) return
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, MonitorService::class.java)
                    .setAction(MonitorService.ACTION_ALARM_WAKE),
            )
        }
    }

    companion object {
        const val ACTION_WAKE_FOR_REMINDER = "com.twentyminutes.supervisor.action.ALARM_WAKE"
    }
}
