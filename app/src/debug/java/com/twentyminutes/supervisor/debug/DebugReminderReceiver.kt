package com.twentyminutes.supervisor.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.twentyminutes.supervisor.notifications.ReminderNotifier

/** Debug-build-only hook used to verify the real device heads-up and alarm sound. */
class DebugReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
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
    }
}
