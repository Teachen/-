package com.twentyminutes.supervisor.monitoring

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.twentyminutes.supervisor.MainActivity

/** A system wake-up backup for OEM builds that freeze foreground services. */
class MonitorAlarmScheduler(context: Context) {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private var scheduledAtMillis: Long? = null

    fun schedule(triggerAtEpochMillis: Long) {
        val target = triggerAtEpochMillis.coerceAtLeast(System.currentTimeMillis() + 500L)
        val previous = scheduledAtMillis
        if (previous != null && kotlin.math.abs(previous - target) < RESCHEDULE_TOLERANCE_MILLIS) {
            return
        }
        val operation = pendingIntent()
        if (MonitoringPermissions.canScheduleExactAlarms(appContext)) {
            val showIntent = PendingIntent.getActivity(
                appContext,
                SHOW_REQUEST_CODE,
                Intent(appContext, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(target, showIntent), operation)
        } else {
            // Monitoring remains functional without special access, but OEM
            // battery optimizers may defer this inexact wake-up.
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, operation)
        }
        scheduledAtMillis = target
    }

    fun cancel() {
        alarmManager.cancel(pendingIntent())
        scheduledAtMillis = null
    }

    private fun pendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        appContext,
        REQUEST_CODE,
        Intent(appContext, MonitorAlarmReceiver::class.java)
            .setAction(MonitorAlarmReceiver.ACTION_WAKE_FOR_REMINDER),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val REQUEST_CODE = 4201
        private const val SHOW_REQUEST_CODE = 4202
        private const val RESCHEDULE_TOLERANCE_MILLIS = 5_000L
    }
}
