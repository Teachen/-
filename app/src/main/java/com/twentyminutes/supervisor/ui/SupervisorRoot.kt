package com.twentyminutes.supervisor.ui

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.twentyminutes.supervisor.appGraph
import com.twentyminutes.supervisor.monitoring.MonitorController
import com.twentyminutes.supervisor.monitoring.MonitoringPermissions
import com.twentyminutes.supervisor.monitoring.ReminderCenter
import kotlinx.coroutines.launch

private enum class AppTab(val title: String, val shortLabel: String) {
    HOME("今天", "今天"),
    USAGE("应用使用时长", "时长"),
    APPS("受监督应用", "应用"),
    HISTORY("提醒记录", "历史"),
    SETTINGS("设置", "设置"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupervisorRoot(
    openLatestReminder: Boolean = false,
    onReminderOpenHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val graph = context.appGraph
    val loaded by graph.settingsLoaded.collectAsStateWithLifecycle()

    if (!loaded) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val settings by graph.settings.collectAsStateWithLifecycle()
    if (!settings.onboardingComplete) {
        OnboardingScreen(onFinished = {})
        return
    }

    val latestReminder by ReminderCenter.latest.collectAsStateWithLifecycle()
    if (openLatestReminder) {
        ReminderDetailScreen(
            reminder = latestReminder,
            onClose = onReminderOpenHandled,
        )
        return
    }

    var selectedTab by rememberSaveable { mutableStateOf(AppTab.HOME) }
    val permissions = rememberPermissionUi()
    val scope = rememberCoroutineScope()
    val exactAlarmMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        MonitoringPermissions.requiresBatteryExemption(context) &&
        !permissions.status.exactAlarms
    val oemBackgroundMissing = MonitoringPermissions.requiresBatteryExemption(context) &&
        !settings.oemBackgroundConfirmed
    val history by remember {
        graph.reminderDao.observeSince(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    LaunchedEffect(
        settings.monitoringEnabled,
        settings.pauseIndefinitely,
        settings.pauseUntilEpochMillis,
        settings.onboardingComplete,
    ) {
        if (
            settings.monitoringEnabled &&
            !settings.pauseIndefinitely &&
            MonitoringPermissions.inspect(context).canMonitor
        ) {
            MonitorController.start(context)
        }
    }

    if (
        !openLatestReminder &&
        (exactAlarmMissing || oemBackgroundMissing)
    ) {
        AlertDialog(
            onDismissRequest = {},
            title = {
                Text(if (exactAlarmMissing) "提醒尚未生效" else "完成系统后台设置")
            },
            text = {
                Text(
                    if (exactAlarmMissing) {
                        "你的手机系统会冻结普通后台计时，并把未授权的唤醒推迟数天。必须允许明刻使用“闹钟和提醒”，5 分钟阈值和后续重复提醒才能准点触发。"
                    } else {
                        "Realme/ColorOS 还需要单独允许后台活动。请打开应用设置，在“耗电管理/电池使用”中开启“允许后台活动”，并在“自启动”中允许明刻，然后返回点击“我已开启”。"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (exactAlarmMissing) {
                            openExactAlarmSettings(context)
                        } else {
                            scope.launch {
                                graph.settingsRepository.setOemBackgroundConfirmed(true)
                            }
                        }
                    },
                ) { Text(if (exactAlarmMissing) "去允许" else "我已开启") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (exactAlarmMissing) {
                            scope.launch {
                                graph.settingsRepository.setMonitoringEnabled(false)
                                MonitorController.stop(context)
                            }
                        } else {
                            openAppDetailsSettings(context)
                        }
                    },
                ) { Text(if (exactAlarmMissing) "先关闭监督" else "打开应用设置") }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(selectedTab.title) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            NavigationBar {
                AppTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Text(tab.shortLabel.take(1)) },
                        label = { Text(tab.shortLabel) },
                    )
                }
            }
        },
    ) { padding ->
        when (selectedTab) {
            AppTab.HOME -> HomeScreen(
                contentPadding = padding,
                settings = settings,
                history = history,
                onNavigateToSettings = { selectedTab = AppTab.SETTINGS },
            )
            AppTab.USAGE -> UsageStatsScreen(
                contentPadding = padding,
                onOpenPermissions = { selectedTab = AppTab.SETTINGS },
            )
            AppTab.APPS -> AppsScreen(contentPadding = padding, settings = settings)
            AppTab.HISTORY -> HistoryScreen(contentPadding = padding, history = history)
            AppTab.SETTINGS -> SettingsScreen(contentPadding = padding, settings = settings)
        }
    }
}
