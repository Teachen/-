package com.twentyminutes.supervisor.monitoring

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.twentyminutes.supervisor.appGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (
            intent?.action != Intent.ACTION_BOOT_COMPLETED &&
            intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val settings = context.appGraph.settingsRepository.settings.first()
                if (
                    settings.onboardingComplete &&
                    settings.monitoringEnabled &&
                    !settings.pauseIndefinitely &&
                    MonitoringPermissions.hasUsageAccess(context) &&
                    MonitoringPermissions.hasNotificationAccess(context)
                ) {
                    MonitorController.start(context)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
