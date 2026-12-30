package com.twentyminutes.supervisor.monitoring

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import com.twentyminutes.supervisor.appGraph
import com.twentyminutes.supervisor.core.EngineEffect
import com.twentyminutes.supervisor.core.SessionEngine
import com.twentyminutes.supervisor.notifications.ReminderCoordinator
import com.twentyminutes.supervisor.notifications.ReminderNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MonitorService : Service() {
    private val graph by lazy { appGraph }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val engine = SessionEngine()
    private lateinit var reconciler: UsageEventReconciler
    private lateinit var notifier: ReminderNotifier
    private lateinit var coordinator: ReminderCoordinator
    private lateinit var alarmScheduler: MonitorAlarmScheduler
    private var loopJob: Job? = null
    private var wasPaused = false
    private var lastMonitorNotificationKey: String? = null

    override fun onCreate() {
        super.onCreate()
        reconciler = UsageEventReconciler(this)
        notifier = ReminderNotifier(this)
        coordinator = ReminderCoordinator(this, graph, serviceScope, notifier)
        alarmScheduler = MonitorAlarmScheduler(this)
        startAsForeground(
            notifier.monitorNotification(
                activeLabel = null,
                activeMillis = 0,
                paused = false,
                pausedUntilEpochMillis = null,
                oemSetupRequired = oemBackgroundSetupRequired(),
            ),
        )
        MonitorRuntime.update { it.copy(running = true, lastError = null) }
        loopJob = serviceScope.launch { monitoringLoop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE_30 -> serviceScope.launch {
                graph.settingsRepository.pauseFor(30, System.currentTimeMillis())
            }
            ACTION_ALARM_WAKE -> Unit
            ACTION_REFRESH_REMINDER -> {
                val id = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
                serviceScope.launch { coordinator.refresh(id) }
            }
            ACTION_MUTE_SESSION -> {
                val id = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
                serviceScope.launch {
                    coordinator.mute(id)?.let { engine.mute(it) }
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        coordinator.cancelAll()
        alarmScheduler.cancel()
        serviceScope.cancel()
        MonitorRuntime.update { MonitorStatus() }
        super.onDestroy()
    }

    private suspend fun monitoringLoop() {
        while (serviceScope.isActive) {
            if (!graph.settingsLoaded.value) {
                delay(100)
                continue
            }
            val nowEpoch = System.currentTimeMillis()
            var settings = graph.settings.value
            if (!settings.onboardingComplete || !settings.monitoringEnabled) {
                reconciler.reset(nowEpoch)
                stopSelf()
                return
            }

            if (settings.isTimedPauseExpired(nowEpoch)) {
                graph.settingsRepository.clearTimedPause()
                settings = settings.copy(pauseUntilEpochMillis = null)
            }
            val paused = settings.isPaused(nowEpoch)
            if (paused != wasPaused) {
                handleEffects(engine.reset())
                coordinator.cancelAll()
                reconciler.reset(nowEpoch)
                wasPaused = paused
            }

            if (paused) {
                alarmScheduler.cancel()
                MonitorRuntime.update {
                    it.copy(
                        running = true,
                        paused = true,
                        pausedUntilEpochMillis = settings.pauseUntilEpochMillis,
                        foregroundPackage = null,
                        foregroundLabel = null,
                        activeMillis = 0,
                        lastError = runtimePermissionError(),
                    )
                }
                refreshMonitorNotification(
                    label = null,
                    activeMillis = 0,
                    paused = true,
                    pausedUntil = settings.pauseUntilEpochMillis,
                    force = false,
                )
                delay(1_000)
                continue
            }

            val nowMonotonic = SystemClock.elapsedRealtime()
            val monitored: (String) -> Boolean = { pkg ->
                graph.isEligibleForMonitoring(pkg, settings)
            }
            val effects = reconciler.process(
                engine = engine,
                nowWallMillis = nowEpoch,
                nowElapsedMillis = nowMonotonic,
                thresholdMillis = settings.thresholdMinutes * 60_000L,
                monitored = monitored,
            )
            handleEffects(effects)

            val active = engine.activeSession()
            scheduleWakeUp(active, nowEpoch)
            val label = active?.let { graph.appIdentity(it.packageName).label }
            MonitorRuntime.update {
                it.copy(
                    running = true,
                    paused = false,
                    pausedUntilEpochMillis = null,
                    foregroundPackage = active?.packageName,
                    foregroundLabel = label,
                    activeMillis = active?.activeMillis ?: 0,
                    lastError = runtimePermissionError(),
                )
            }
            refreshMonitorNotification(
                label = label,
                activeMillis = active?.activeMillis ?: 0,
                paused = false,
                pausedUntil = null,
                force = false,
            )
            delay(1_000)
        }
    }

    private suspend fun handleEffects(effects: List<EngineEffect>) {
        effects.forEach { effect ->
            when (effect) {
                is EngineEffect.Reminder -> coordinator.onDue(effect.reminder)
                is EngineEffect.SessionEnded -> coordinator.endSession(effect.sessionId)
            }
        }
    }

    private fun scheduleWakeUp(
        active: com.twentyminutes.supervisor.core.ActiveSessionSnapshot?,
        nowEpochMillis: Long,
    ) {
        val watchdogAt = nowEpochMillis + WATCHDOG_INTERVAL_MILLIS
        val reminderAt = if (active == null || active.muted) {
            Long.MAX_VALUE
        } else {
            nowEpochMillis +
                (active.nextReminderAtMillis - active.activeMillis).coerceAtLeast(1_000L)
        }
        alarmScheduler.schedule(minOf(watchdogAt, reminderAt))
    }

    private fun runtimePermissionError(): String? = when {
        !MonitoringPermissions.hasUsageAccess(this) -> "缺少“使用情况访问”权限"
        !MonitoringPermissions.hasNotificationAccess(this) -> "缺少通知权限"
        !MonitoringPermissions.remindersChannelEnabled(this) -> "时间安排提醒渠道已被关闭"
        MonitoringPermissions.requiresBatteryExemption(this) &&
            !MonitoringPermissions.canScheduleExactAlarms(this) ->
            "尚未允许“闹钟和提醒”，系统会延迟后台触发"
        oemBackgroundSetupRequired() ->
            "还需在应用详情中开启“后台运行”和“自启动”，否则 Realme 会延后唤醒"
        else -> null
    }

    private fun refreshMonitorNotification(
        label: String?,
        activeMillis: Long,
        paused: Boolean,
        pausedUntil: Long?,
        force: Boolean,
    ) {
        val oemSetupRequired = oemBackgroundSetupRequired()
        val key = "$paused|$pausedUntil|$oemSetupRequired|${activeMillis / 15_000L}|$label"
        if (!force && key == lastMonitorNotificationKey) return
        lastMonitorNotificationKey = key
        val (notification, type) = notifier.monitorNotification(
            label,
            activeMillis,
            paused,
            pausedUntil,
            oemSetupRequired = oemSetupRequired,
        ) to if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(ReminderNotifier.MONITOR_NOTIFICATION_ID, notification, type)
        } else {
            startForeground(ReminderNotifier.MONITOR_NOTIFICATION_ID, notification)
        }
    }

    private fun startAsForeground(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                ReminderNotifier.MONITOR_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(ReminderNotifier.MONITOR_NOTIFICATION_ID, notification)
        }
    }

    private fun oemBackgroundSetupRequired(): Boolean =
        MonitoringPermissions.requiresBatteryExemption(this) &&
            !graph.settings.value.oemBackgroundConfirmed

    companion object {
        const val ACTION_STOP = "com.twentyminutes.supervisor.action.STOP"
        const val ACTION_PAUSE_30 = "com.twentyminutes.supervisor.action.PAUSE_30"
        const val ACTION_ALARM_WAKE = "com.twentyminutes.supervisor.action.ALARM_WAKE"
        const val ACTION_REFRESH_REMINDER = "com.twentyminutes.supervisor.action.REFRESH"
        const val ACTION_MUTE_SESSION = "com.twentyminutes.supervisor.action.MUTE"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
        private const val WATCHDOG_INTERVAL_MILLIS = 60_000L
    }
}
