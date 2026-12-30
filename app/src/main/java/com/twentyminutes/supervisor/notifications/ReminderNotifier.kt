package com.twentyminutes.supervisor.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.twentyminutes.supervisor.MainActivity
import com.twentyminutes.supervisor.R
import com.twentyminutes.supervisor.monitoring.MonitorService
import com.twentyminutes.supervisor.monitoring.PresentedReminder
import com.twentyminutes.supervisor.monitoring.ReminderCenter
import com.twentyminutes.supervisor.monitoring.ReminderNotifierChannels
import com.twentyminutes.supervisor.monitoring.MonitoringPermissions
import com.twentyminutes.supervisor.suggestions.ActionSuggestion
import com.twentyminutes.supervisor.suggestions.SuggestionSet
import com.twentyminutes.supervisor.suggestions.SuggestionSource

class ReminderNotifier(private val context: Context) {
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val alarmSoundPlayer = AlarmSoundPlayer(context)

    fun monitorNotification(
        activeLabel: String?,
        activeMillis: Long,
        paused: Boolean,
        pausedUntilEpochMillis: Long?,
        oemSetupRequired: Boolean = false,
    ): Notification {
        val exactAlarmMissing =
            MonitoringPermissions.requiresBatteryExemption(context) &&
                !MonitoringPermissions.canScheduleExactAlarms(context)
        val setupRequired = exactAlarmMissing || oemSetupRequired
        val text = when {
            exactAlarmMissing -> "点此允许“闹钟和提醒”，否则系统会延迟后台提醒"
            oemSetupRequired -> "点此进入应用设置，开启后台运行和自启动"
            paused && pausedUntilEpochMillis != null ->
                "已暂停，将在 ${java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(pausedUntilEpochMillis)} 自动恢复"
            paused -> "已暂停监督，会从恢复后的新会话重新计时"
            activeLabel != null -> "$activeLabel 已连续使用 ${formatDuration(activeMillis)}"
            else -> "正在等待受监督应用进入前台"
        }
        val openIntentTarget = when {
            exactAlarmMissing -> Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                .setData(Uri.parse("package:${context.packageName}"))
            oemSetupRequired -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.parse("package:${context.packageName}"))
            else -> Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val openIntent = PendingIntent.getActivity(
            context,
            100,
            openIntentTarget,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pauseIntent = PendingIntent.getService(
            context,
            101,
            Intent(context, MonitorService::class.java).setAction(MonitorService.ACTION_PAUSE_30),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, ReminderNotifierChannels.MONITOR)
            .setSmallIcon(R.drawable.ic_notice)
            .setContentTitle(if (setupRequired) "明刻尚未生效" else "明刻正在监督")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                if (setupRequired) {
                    addAction(0, if (exactAlarmMissing) "去允许" else "去设置", openIntent)
                } else if (!paused) {
                    addAction(0, "暂停 30 分钟", pauseIntent)
                }
            }
            .build()
    }

    fun postReminder(
        notificationId: Int,
        label: String,
        activeMillis: Long,
        intervalMinutes: Int,
        suggestion: SuggestionSet,
    ) {
        alarmSoundPlayer.play()
        manager.notify(
            notificationId,
            reminderNotification(
                notificationId,
                label,
                activeMillis,
                intervalMinutes,
                suggestion,
                alert = true,
            ),
        )
    }

    fun updateReminder(
        notificationId: Int,
        label: String,
        activeMillis: Long,
        intervalMinutes: Int,
        suggestion: SuggestionSet,
    ) {
        manager.notify(
            notificationId,
            reminderNotification(
                notificationId,
                label,
                activeMillis,
                intervalMinutes,
                suggestion,
                alert = false,
            ),
        )
    }

    fun cancelReminder(notificationId: Int) {
        alarmSoundPlayer.stop()
        manager.cancel(notificationId)
    }

    fun postTestNotification() {
        val suggestion = SuggestionSet(
            insight = "高手会先决定这一刻属于什么，再让手机配合。",
            actions = listOf(
                ActionSuggestion(
                    "离开屏幕一分钟",
                    "站起来走动，确认你现在真正想推进的一件事。",
                    1,
                ),
                ActionSuggestion(
                    "完成一个小步骤",
                    "关掉这个提醒，用十分钟开始刚才写下的那件事。",
                    10,
                ),
            ),
            source = SuggestionSource.LOCAL,
        )
        ReminderCenter.set(
            PresentedReminder(
                notificationId = TEST_NOTIFICATION_ID,
                sessionId = 0,
                packageName = "notification.test",
                appLabel = "通知测试",
                activeMinutes = 20,
                intervalMinutes = 20,
                shownAtEpochMillis = System.currentTimeMillis(),
                insight = suggestion.insight,
                actions = suggestion.actions,
                source = suggestion.source,
                refreshCount = 0,
            ),
        )
        postReminder(TEST_NOTIFICATION_ID, "通知测试", 20 * 60_000L, 20, suggestion)
    }

    private fun reminderNotification(
        notificationId: Int,
        label: String,
        activeMillis: Long,
        intervalMinutes: Int,
        suggestion: SuggestionSet,
        alert: Boolean,
    ): Notification {
        val first = suggestion.actions[0]
        val second = suggestion.actions[1]
        val body = buildString {
            append(suggestion.insight)
            append("\n\n")
            append("① ${first.title}（${first.durationMinutes} 分钟）\n${first.detail}")
            append("\n\n")
            append("② ${second.title}（${second.durationMinutes} 分钟）\n${second.detail}")
            append("\n\n提醒后已重新开始倒计时：继续停留满 $intervalMinutes 分钟会再次提醒，离开应用则本轮结束。")
        }
        val openIntent = PendingIntent.getActivity(
            context,
            notificationId,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_LATEST_REMINDER, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openAction = PendingIntent.getActivity(
            context,
            notificationId * 10,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_LATEST_REMINDER, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val refreshIntent = serviceAction(
            MonitorService.ACTION_REFRESH_REMINDER,
            notificationId,
            notificationId * 10 + 1,
        )
        return NotificationCompat.Builder(context, ReminderNotifierChannels.REMINDERS)
            .setSmallIcon(R.drawable.ic_notice)
            .setColor(Color.rgb(29, 92, 74))
            .setContentTitle("$label 已连续 ${formatDuration(activeMillis)}")
            .setContentText("先抬头一下，明刻给你留了两个安排")
            .setTicker("到时间了，点开看看接下来做什么")
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(!alert)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(0, "查看安排", openAction)
            .addAction(0, "换一组", refreshIntent)
            .build()
    }

    private fun serviceAction(action: String, notificationId: Int, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            context,
            requestCode,
            Intent(context, MonitorService::class.java)
                .setAction(action)
                .putExtra(MonitorService.EXTRA_NOTIFICATION_ID, notificationId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    companion object {
        const val MONITOR_NOTIFICATION_ID = 1001
        const val TEST_NOTIFICATION_ID = 1099

        fun reminderIdFor(sessionId: Long): Int =
            3000 + Math.floorMod(sessionId, 50_000L).toInt()

        fun createChannels(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(
                    ReminderNotifierChannels.MONITOR,
                    "监督状态",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "显示明刻正在运行及当前连续使用时间"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    ReminderNotifierChannels.REMINDERS,
                    "到点闹钟提醒",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "到点后播放系统闹钟音并显示顶部横幅，点开即可查看两个时间安排"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 160, 90, 220)
                    // Sound is played explicitly by AlarmSoundPlayer on USAGE_ALARM.
                    setSound(null, null)
                },
            )
            manager.deleteNotificationChannel("wellbeing_reminders_v3")
            manager.deleteNotificationChannel("wellbeing_reminders_v2")
            manager.deleteNotificationChannel(LEGACY_REMINDERS_CHANNEL)
        }

        private fun formatDuration(millis: Long): String {
            val totalSeconds = (millis / 1000).coerceAtLeast(0)
            val minutes = totalSeconds / 60
            return if (minutes < 1) "${totalSeconds} 秒" else "$minutes 分钟"
        }

        private const val LEGACY_REMINDERS_CHANNEL = "wellbeing_reminders"
    }
}
