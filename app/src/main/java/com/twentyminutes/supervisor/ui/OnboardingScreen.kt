package com.twentyminutes.supervisor.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.twentyminutes.supervisor.appGraph
import com.twentyminutes.supervisor.R
import com.twentyminutes.supervisor.monitoring.MonitorController
import com.twentyminutes.supervisor.monitoring.MonitoringPermissions
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(onFinished: () -> Unit) {
    val context = LocalContext.current
    val graph = context.appGraph
    val settings by graph.settings.collectAsStateWithLifecycle()
    val batteryRequired = remember {
        MonitoringPermissions.requiresBatteryExemption(context)
    }
    val exactAlarmRequired = batteryRequired && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val permissions = rememberPermissionUi()
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableIntStateOf(0) }
    var providerReady by remember { mutableStateOf(settings.providerValidated) }
    var goals by remember {
        mutableStateOf(List(3) { settings.goals.getOrElse(it) { "" } })
    }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { permissions.refresh() }

    BackHandler(enabled = step > 0) { step -= 1 }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            LinearProgressIndicator(
                progress = { (step + 1) / 4f },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = when (step) {
                    0 -> "把自动驾驶的一刻，变成一次有意识的选择。"
                    1 -> "授予监测所需权限"
                    2 -> "连接你的模型服务"
                    else -> "告诉 AI，你最近真正想把时间投向哪里"
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )

            when (step) {
                0 -> WelcomeStep()
                1 -> PermissionStep(
                    permissions = permissions,
                    batteryRequired = batteryRequired,
                    exactAlarmRequired = exactAlarmRequired,
                    oemBackgroundConfirmed = settings.oemBackgroundConfirmed,
                    onConfirmOemBackground = {
                        scope.launch {
                            graph.settingsRepository.setOemBackgroundConfirmed(true)
                        }
                    },
                    onRequestNotification = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            permissions.refresh()
                        }
                    },
                )
                2 -> {
                    Text(
                        "首次开启监督必须完成一次真实请求。这一步验证地址、模型名和 Key 都能返回“一句点拨＋两个安排”。",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    ProviderConfigPanel(
                        initialBaseUrl = settings.providerBaseUrl,
                        initialModel = settings.providerModel,
                        alreadyValidated = providerReady,
                        onValidatedChange = { providerReady = it },
                    )
                }
                else -> {
                    Text(
                        "这些目标可以帮助模型区分“现在能做的事”和你真正重视的方向。它们不是必须填写，也不会自动读取任何待办或日历。",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    GoalEditor(goals, onGoalsChange = { goals = it })
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        ),
                    ) {
                        Text(
                            "开启后会有常驻监督通知。到点立即提醒并先给出本地建议；AI 在 8 秒内返回时会静默更新。提醒内容会直接显示在锁屏。",
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            when (step) {
                0 -> Button(
                    onClick = { step = 1 },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("了解并继续") }
                1 -> Button(
                    onClick = { step = 2 },
                    enabled = permissions.status.canMonitor &&
                        (!batteryRequired || permissions.status.batteryUnrestricted) &&
                        (!batteryRequired || settings.oemBackgroundConfirmed) &&
                        (!exactAlarmRequired || permissions.status.exactAlarms),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        when {
                            !permissions.status.canMonitor -> "请先完成两项必需权限"
                            batteryRequired && !permissions.status.batteryUnrestricted ->
                                "还需允许后台不受电池限制"
                            batteryRequired && !settings.oemBackgroundConfirmed ->
                                "还需在应用设置中允许后台活动与自启动"
                            exactAlarmRequired && !permissions.status.exactAlarms ->
                                "还需允许闹钟和提醒"
                            else -> "权限已就绪，继续"
                        },
                    )
                }
                2 -> Button(
                    onClick = { step = 3 },
                    enabled = providerReady,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (providerReady) "模型服务已就绪，继续" else "请先测试并保存配置")
                }
                else -> Button(
                    onClick = {
                        scope.launch {
                            graph.settingsRepository.setGoals(goals)
                            graph.settingsRepository.completeOnboarding()
                            MonitorController.start(context)
                            onFinished()
                        }
                    },
                    enabled = permissions.status.canMonitor && providerReady,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("开始监督") }
            }
            if (step > 0) {
                OutlinedButton(
                    onClick = { step -= 1 },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("返回上一步") }
            }
        }
    }
}

@Composable
private fun WelcomeStep() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "它会在你连续停留在一个应用达到设定时长时，温和地提醒一次，并提供一句高手视角的点拨和两个可执行安排。",
            style = MaterialTheme.typography.bodyLarge,
        )
        OnboardingFact("只看使用记录", "读取 Android 的前台应用与活跃时长，不读取屏幕内容、通知、键盘、联系人或聊天。")
        OnboardingFact("首次必须验证 AI，之后可自动降级", "模型只收到应用显示名、系统声明的类别、时间、时长和你主动填写的最多 3 条目标；之后网络或服务失败时仍会立即给出本地建议。")
        OnboardingFact("个人自用，本地保存", "没有账号、自建服务器或遥测；提醒记录只在本机保留 30 天。")
        OnboardingFact("软性介入", "不会锁屏或强制关闭应用。你可以换一组，也可以在本次会话中不再被提醒。")
    }
}

@Composable
private fun PermissionStep(
    permissions: PermissionUi,
    batteryRequired: Boolean,
    exactAlarmRequired: Boolean,
    oemBackgroundConfirmed: Boolean,
    onConfirmOemBackground: () -> Unit,
    onRequestNotification: () -> Unit,
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PermissionCard(
            title = "使用情况访问",
            description = "识别当前处于前台的用户应用并累计时长。这是监测的核心权限。",
            granted = permissions.status.usageAccess,
            required = true,
            actionText = if (permissions.status.usageAccess) "已授权" else "打开授权页面",
            onAction = {
                openUsageAccessSettings(context)
            },
        )
        PermissionCard(
            title = "通知",
            description = "显示常驻监督状态、到点建议，并兼容 Android 13 及以上的通知授权。",
            granted = permissions.status.notifications,
            required = true,
            actionText = if (permissions.status.notifications) "已授权" else "允许通知",
            onAction = onRequestNotification,
        )
        PermissionCard(
            title = if (batteryRequired) "后台不受电池限制" else "电池优化（建议）",
            description = if (batteryRequired) {
                "先允许系统电池优化例外，再进入应用详情，在“耗电管理/电池使用”中允许后台活动，并在“自启动”中允许明刻。"
            } else {
                "部分厂商会在后台停止前台服务。允许不受限制后，提醒更准时；当前设备通常可以跳过。"
            },
            granted = permissions.status.batteryUnrestricted,
            required = batteryRequired,
            actionText = if (permissions.status.batteryUnrestricted) "已允许" else "打开系统设置",
            onAction = { openBackgroundReliabilitySettings(context) },
        )
        if (batteryRequired && permissions.status.batteryUnrestricted && !oemBackgroundConfirmed) {
            OutlinedButton(
                onClick = { openBackgroundReliabilitySettings(context) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("打开应用设置，开启后台活动与自启动")
            }
        }
        if (batteryRequired && permissions.status.batteryUnrestricted && !oemBackgroundConfirmed) {
            Button(
                onClick = onConfirmOemBackground,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("我已完成“后台活动/自启动”设置")
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PermissionCard(
                title = "闹钟和提醒",
                description = if (exactAlarmRequired) {
                    "Realme/OPPO 等系统可能冻结后台计时。允许后，到点由系统精确唤醒并触发提醒。"
                } else {
                    "建议允许，作为后台被系统延迟时的到点唤醒保险。"
                },
                granted = permissions.status.exactAlarms,
                required = exactAlarmRequired,
                actionText = if (permissions.status.exactAlarms) "已允许" else "允许闹钟和提醒",
                onAction = { openExactAlarmSettings(context) },
            )
        }
        Text(
            "从系统设置返回时，本页会自动刷新授权状态。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PermissionCard(
    title: String,
    description: String,
    granted: Boolean,
    required: Boolean,
    actionText: String,
    onAction: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (granted) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title + if (required) "（必需）" else "",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(description, style = MaterialTheme.typography.bodyMedium)
            if (!granted) OutlinedButton(onClick = onAction) { Text(actionText) }
            if (granted) Text("✓ 已就绪", color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun OnboardingFact(title: String, body: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
