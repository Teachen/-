package com.twentyminutes.supervisor.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.twentyminutes.supervisor.appGraph
import com.twentyminutes.supervisor.data.AppSettings
import com.twentyminutes.supervisor.monitoring.MonitorRuntime
import com.twentyminutes.supervisor.monitoring.MonitoringPermissions
import com.twentyminutes.supervisor.notifications.ReminderNotifier
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    contentPadding: PaddingValues,
    settings: AppSettings,
) {
    val context = LocalContext.current
    val graph = context.appGraph
    val scope = rememberCoroutineScope()
    val permissions = rememberPermissionUi()
    val runtime by MonitorRuntime.status.collectAsStateWithLifecycle()
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { permissions.refresh() }
    var threshold by remember(settings.thresholdMinutes) {
        mutableFloatStateOf(settings.thresholdMinutes.toFloat())
    }
    var goals by remember(settings.goals) {
        mutableStateOf(List(3) { settings.goals.getOrElse(it) { "" } })
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionCard("监督权限与健康状态") {
            PermissionLine(
                name = "使用情况访问",
                ready = permissions.status.usageAccess,
                action = {
                    OutlinedButton(onClick = { openUsageAccessSettings(context) }) {
                        Text(if (permissions.status.usageAccess) "已授权" else "去授权")
                    }
                },
            )
            PermissionLine(
                name = "通知权限",
                ready = permissions.status.notifications,
                action = {
                    OutlinedButton(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                openNotificationSettings(context)
                            }
                        },
                    ) { Text(if (permissions.status.notifications) "查看设置" else "允许通知") }
                },
            )
            PermissionLine(
                name = "后台不受电池限制",
                ready = permissions.status.batteryUnrestricted,
                action = {
                    OutlinedButton(onClick = { openBackgroundReliabilitySettings(context) }) {
                        Text(if (permissions.status.batteryUnrestricted) "已允许" else "去设置")
                    }
                },
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PermissionLine(
                    name = "闹钟和提醒",
                    ready = permissions.status.exactAlarms,
                    action = {
                        OutlinedButton(onClick = { openExactAlarmSettings(context) }) {
                            Text(if (permissions.status.exactAlarms) "已允许" else "去允许")
                        }
                    },
                )
            }
            if (MonitoringPermissions.requiresBatteryExemption(context)) {
                PermissionLine(
                    name = "厂商后台活动与自启动",
                    ready = settings.oemBackgroundConfirmed,
                    action = {
                        OutlinedButton(onClick = { openAppDetailsSettings(context) }) {
                            Text(if (settings.oemBackgroundConfirmed) "查看设置" else "打开应用设置")
                        }
                    },
                )
                if (!settings.oemBackgroundConfirmed) {
                    Button(
                        onClick = {
                            scope.launch {
                                graph.settingsRepository.setOemBackgroundConfirmed(true)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("我已完成“后台活动/自启动”设置")
                    }
                    Text(
                        "ColorOS/Realme UI 需要进入“耗电管理/电池使用”开启允许后台活动，并在“自启动”中允许明刻。完成后点击上方确认。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                when {
                    runtime.lastError != null -> "当前警告：${runtime.lastError}"
                    runtime.running && runtime.paused -> "监督服务正在运行，但当前处于暂停状态。"
                    runtime.running -> "监督服务正在运行。"
                    else -> "监督服务当前没有运行；开启并恢复监督后会重新启动。"
                },
                color = if (runtime.lastError == null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        SectionCard("提醒阈值") {
            Text(
                "当前为 ${threshold.roundToInt()} 分钟。修改后立即作用于正在累计的会话，重复提醒也使用这个间隔。",
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = threshold,
                onValueChange = { threshold = it },
                valueRange = 5f..60f,
                steps = 54,
                onValueChangeFinished = {
                    scope.launch {
                        graph.settingsRepository.setThreshold(threshold.roundToInt())
                    }
                },
            )
        }

        SectionCard("个人目标") {
            GoalEditor(goals, onGoalsChange = { goals = it })
            Button(
                onClick = { scope.launch { graph.settingsRepository.setGoals(goals) } },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("保存目标") }
        }

        SectionCard("模型服务") {
            ProviderConfigPanel(
                initialBaseUrl = settings.providerBaseUrl,
                initialModel = settings.providerModel,
                alreadyValidated = settings.providerValidated,
                onValidatedChange = {},
            )
        }

        SectionCard("通知与数据") {
            Button(
                onClick = {
                    ReminderNotifier(context).postTestNotification()
                },
                enabled = permissions.status.notifications,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("在屏幕顶部测试提醒") }
            Text(
                "到点会使用系统闹钟音量播放提示音并显示顶部横幅；静音通知不会压掉闹钟音，但勿扰、闹钟音量为 0 或厂商“悬浮通知”设置仍会影响提醒。点击横幅会直达两个时间安排。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PermissionLine(
    name: String,
    ready: Boolean,
    action: @Composable () -> Unit,
) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Text(
            name + if (ready) " · 已就绪" else " · 未就绪",
            fontWeight = FontWeight.SemiBold,
        )
        action()
    }
}

