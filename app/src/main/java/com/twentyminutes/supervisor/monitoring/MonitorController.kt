package com.twentyminutes.supervisor.monitoring

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

object MonitorController {
    fun start(context: Context): Result<Unit> = runCatching {
        ContextCompat.startForegroundService(
            context,
            Intent(context, MonitorService::class.java),
        )
    }.onFailure { error ->
        MonitorRuntime.update {
            it.copy(
                running = false,
                lastError = "系统暂时不允许启动监督服务：${error.javaClass.simpleName}",
            )
        }
    }

    fun stop(context: Context) {
        UsageEventReconciler(context).reset(System.currentTimeMillis())
        runCatching { context.stopService(Intent(context, MonitorService::class.java)) }
        MonitorRuntime.update { MonitorStatus() }
    }

    fun pause30(context: Context) {
        ContextCompat.startForegroundService(
            context,
            Intent(context, MonitorService::class.java).setAction(MonitorService.ACTION_PAUSE_30),
        )
    }

    fun refreshReminder(context: Context, notificationId: Int) {
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, MonitorService::class.java)
                    .setAction(MonitorService.ACTION_REFRESH_REMINDER)
                    .putExtra(MonitorService.EXTRA_NOTIFICATION_ID, notificationId),
            )
        }
    }

    fun muteCurrentSession(context: Context, notificationId: Int) {
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, MonitorService::class.java)
                    .setAction(MonitorService.ACTION_MUTE_SESSION)
                    .putExtra(MonitorService.EXTRA_NOTIFICATION_ID, notificationId),
            )
        }
    }
}
