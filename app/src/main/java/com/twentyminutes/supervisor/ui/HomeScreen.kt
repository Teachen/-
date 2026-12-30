package com.twentyminutes.supervisor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.twentyminutes.supervisor.appGraph
import com.twentyminutes.supervisor.data.AppSettings
import com.twentyminutes.supervisor.data.ReminderRecord
import com.twentyminutes.supervisor.monitoring.MonitorController
import com.twentyminutes.supervisor.monitoring.MonitorRuntime
import com.twentyminutes.supervisor.monitoring.MonitoringPermissions
import com.twentyminutes.supervisor.monitoring.ReminderCenter
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

@Composable
fun HomeScreen(
    contentPadding: PaddingValues,
    settings: AppSettings,
    history: List<ReminderRecord>,
    onNavigateToSettings: () -> Unit,
) {
    val context = LocalContext.current
    val graph = context.appGraph
    val scope = rememberCoroutineScope()
    val permissions = rememberPermissionUi()
    val runtime by MonitorRuntime.status.collectAsStateWithLifecycle()
    val latest by ReminderCenter.latest.collectAsStateWithLifecycle()
    val todayCount = history.count {
        Instant.ofEpochMilli(it.triggeredAtEpochMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate() == LocalDate.now()
    }
    val paused = settings.isPaused(System.currentTimeMillis())
    val healthError = when {
        !permissions.status.usageAccess -> "缺少“使用情况访问”权限，监督不会可靠工作。"
        !permissions.status.notifications -> "缺少通知权限，到点建议无法显示。"
        settings.monitoringEnabled && !paused && !permissions.status.batteryUnrestricted ->
            "手机系统的省电策略可能冻结后台计时，导致提醒晚于设定时间。请在设置中允许明刻后台不受电池限制。"
        settings.monitoringEnabled &&
            !paused &&
            MonitoringPermissions.requiresBatteryExemption(context) &&
            !permissions.status.exactAlarms ->
            "请允许“闹钟和提醒”，这样即使系统冻结后台，也能在阈值到达时由系统唤醒明刻。"
        settings.monitoringEnabled &&
            !paused &&
            MonitoringPermissions.requiresBatteryExemption(context) &&
            !settings.oemBackgroundConfirmed ->
            "请在系统应用设置中开启“允许后台活动”和“自启动”，否则 Realme 仍会延后唤醒。"
        runtime.lastError != null -> runtime.lastError
        settings.monitoringEnabled && !paused && !runtime.running -> "监督服务当前没有运行。"
        else -> null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (healthError != null) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("需要处理", fontWeight = FontWeight.SemiBold)
                    Text(healthError)
                    if (
                        permissions.status.canMonitor &&
                        settings.monitoringEnabled &&
                        !paused &&
                        !runtime.running
                    ) {
                        Button(onClick = { MonitorController.start(context) }) { Text("重新启动监督") }
                    } else {
                        OutlinedButton(onClick = { onNavigateToSettings() }) { Text("检查权限与设置") }
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (paused) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
            ),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(
                            when {
                                paused -> "监督已暂停"
                                settings.monitoringEnabled && runtime.running -> "正在监督"
                                settings.monitoringEnabled -> "等待服务启动"
                                else -> "监督已关闭"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            when {
                                settings.pauseIndefinitely -> "恢复后会从新会话重新计时"
                                settings.pauseUntilEpochMillis != null ->
                                    "将在 ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(settings.pauseUntilEpochMillis))} 自动恢复"
                                else -> "阈值 ${settings.thresholdMinutes} 分钟"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Switch(
                        checked = settings.monitoringEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                graph.settingsRepository.setMonitoringEnabled(enabled)
                                if (enabled && permissions.status.canMonitor) {
                                    MonitorController.start(context)
                                } else if (!enabled) {
                                    MonitorController.stop(context)
                                }
                            }
                        },
                    )
                }

                runtime.foregroundLabel?.let { label ->
                    Text(
                        "$label · 本次已连续 ${formatDuration(runtime.activeMillis)}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                } ?: Text(
                    if (paused) "暂停期间不会累计时长或发出提醒。" else "打开任何受监督应用后，会在这里显示连续时长。",
                    style = MaterialTheme.typography.bodyMedium,
                )

                if (!paused && settings.monitoringEnabled) {
                    SecondaryActionRow(
                        left = "暂停 30 分钟",
                        onLeft = {
                            scope.launch {
                                graph.settingsRepository.pauseFor(30, System.currentTimeMillis())
                                if (!runtime.running) MonitorController.start(context)
                            }
                        },
                        right = "暂停 60 分钟",
                        onRight = {
                            scope.launch {
                                graph.settingsRepository.pauseFor(60, System.currentTimeMillis())
                                if (!runtime.running) MonitorController.start(context)
                            }
                        },
                    )
                    OutlinedButton(
                        onClick = {
                            scope.launch { graph.settingsRepository.pauseIndefinitely() }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("无限期暂停") }
                } else if (paused) {
                    Button(
                        onClick = {
                            scope.launch {
                                graph.settingsRepository.resumeMonitoring()
                                MonitorController.start(context)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("立即恢复") }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatCard("今天提醒", "$todayCount 次", Modifier.weight(1f))
            StatCard("当前阈值", "${settings.thresholdMinutes} 分钟", Modifier.weight(1f))
        }

        latest?.let { reminder ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "最近一次：${reminder.appLabel}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            reminder.source.displayName,
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    Text(
                        reminder.insight,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    reminder.actions.forEachIndexed { index, action ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "${index + 1}. ${action.title} · ${action.durationMinutes} 分钟",
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(action.detail, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Text(
                        "点通知里的“换一组”或“本次先不再提醒”可以直接处理当前会话。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } ?: Card {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("还没有提醒", fontWeight = FontWeight.SemiBold)
                Text(
                    "当某应用连续使用达到阈值，最新的一条“点拨＋两个安排”也会保留在这里。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun StatCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}

private fun formatDuration(millis: Long): String {
    val seconds = (millis / 1000).coerceAtLeast(0)
    val minutes = seconds / 60
    return if (minutes == 0L) "${seconds} 秒" else "${minutes} 分 ${seconds % 60} 秒"
}
