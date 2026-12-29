package com.twentyminutes.supervisor.monitoring

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.content.ContextCompat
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
    private lateinit var detector: ForegroundAppDetector
    private lateinit var notifier: ReminderNotifier
    private lateinit var coordinator: ReminderCoordinator
    private lateinit var alarmScheduler: MonitorAlarmScheduler
    private var loopJob: Job? = null
    private var wasPaused = false
    private var lastDetectedPackage: String? = null
    private var lastMonitorNotificationKey: String? = null
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_SCREEN_OFF) return
            serviceScope.launch {
                handleEffects(engine.onScreenOff(SystemClock.elapsedRealtime()))
                detector.reset()
                lastDetectedPackage = null
                MonitorRuntime.update {
                    it.copy(foregroundPackage = null, foregroundLabel = null, activeMillis = 0)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        detector = ForegroundAppDetector(this)
        notifier = ReminderNotifier(this)
        coordinator = ReminderCoordinator(this, graph, serviceScope, notifier)
        alarmScheduler = MonitorAlarmScheduler(this)
        startAsForeground(notifier.monitorNotification(null, 0, paused = false, null))
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED,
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
        runCatching { unregisterReceiver(screenReceiver) }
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
                detector.reset()
                lastDetectedPackage = null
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
            val effects = mutableListOf<EngineEffect>()
            effects += engine.updateRules(
                nowMillis = nowMonotonic,
                newThresholdMillis = settings.thresholdMinutes * 60_000L,
                monitored = monitored,
            )
            val detected = detector.detect(nowEpoch)
            if (detected != lastDetectedPackage) {
                lastDetectedPackage = detected
                effects += engine.observeForeground(nowMonotonic, detected)
            } else {
                effects += engine.tick(nowMonotonic)
            }
            handleEffects(effects)

            val active = engine.activeSession()
            scheduleWakeUp(active)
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

    private fun scheduleWakeUp(active: com.twentyminutes.supervisor.core.ActiveSessionSnapshot?) {
        if (active == null || active.muted) {
            alarmScheduler.cancel()
            return
        }
        val remainingMillis = (active.nextReminderAtMillis - active.activeMillis).coerceAtLeast(1_000L)
        alarmScheduler.schedule(System.currentTimeMillis() + remainingMillis)
    }

    private fun runtimePermissionError(): String? = when {
        !MonitoringPermissions.hasUsageAccess(this) -> "缺少“使用情况访问”权限"
        !MonitoringPermissions.hasNotificationAccess(this) -> "缺少通知权限"
        !MonitoringPermissions.remindersChannelEnabled(this) -> "时间安排提醒渠道已被关闭"
        else -> null
    }

    private fun refreshMonitorNotification(
        label: String?,
        activeMillis: Long,
        paused: Boolean,
        pausedUntil: Long?,
        force: Boolean,
    ) {
        val key = "$paused|$pausedUntil|${activeMillis / 15_000L}|$label"
        if (!force && key == lastMonitorNotificationKey) return
        lastMonitorNotificationKey = key
        val (notification, type) = notifier.monitorNotification(
            label,
            activeMillis,
            paused,
            pausedUntil,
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

    companion object {
        const val ACTION_STOP = "com.twentyminutes.supervisor.action.STOP"
        const val ACTION_PAUSE_30 = "com.twentyminutes.supervisor.action.PAUSE_30"
        const val ACTION_ALARM_WAKE = "com.twentyminutes.supervisor.action.ALARM_WAKE"
        const val ACTION_REFRESH_REMINDER = "com.twentyminutes.supervisor.action.REFRESH"
        const val ACTION_MUTE_SESSION = "com.twentyminutes.supervisor.action.MUTE"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
    }
}
