package com.twentyminutes.supervisor.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.twentyminutes.supervisor.appGraph
import com.twentyminutes.supervisor.monitoring.MonitoringPermissions
import com.twentyminutes.supervisor.monitoring.PermissionStatus
import com.twentyminutes.supervisor.suggestions.ProviderConfig
import com.twentyminutes.supervisor.suggestions.SuggestionRequest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException

data class PermissionUi(
    val status: PermissionStatus,
    val refresh: () -> Unit,
)

@Composable
fun rememberPermissionUi(): PermissionUi {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var generation by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) generation += 1
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val status = remember(generation) { MonitoringPermissions.inspect(context) }
    return PermissionUi(status) { generation += 1 }
}

fun openUsageAccessSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_USAGE_ACCESS_SETTINGS,
        "package:${context.packageName}".toUri(),
    )
    runCatching { context.startActivity(intent) }
        .recoverCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
}

fun openNotificationSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }.recoverCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData("package:${context.packageName}".toUri()),
        )
    }
}

fun requestUnrestrictedBattery(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
}

fun openAppDetailsSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData("package:${context.packageName}".toUri()),
        )
    }
}

fun openBackgroundReliabilitySettings(context: Context) {
    if (MonitoringPermissions.requiresBatteryExemption(context)) {
        openAppDetailsSettings(context)
    } else {
        requestUnrestrictedBattery(context)
    }
}

fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                .setData("package:${context.packageName}".toUri()),
        )
    }.recoverCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData("package:${context.packageName}".toUri()),
        )
    }
}

@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            content()
        }
    }
}

@Composable
fun ProviderConfigPanel(
    initialBaseUrl: String,
    initialModel: String,
    alreadyValidated: Boolean,
    onValidatedChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val graph = context.appGraph
    val scope = rememberCoroutineScope()
    var baseUrl by remember(initialBaseUrl) { mutableStateOf(initialBaseUrl) }
    var model by remember(initialModel) { mutableStateOf(initialModel) }
    var apiKey by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember {
        mutableStateOf(if (alreadyValidated) "当前配置已通过测试，可继续使用已保存的 Key。" else "")
    }
    var success by remember { mutableStateOf(alreadyValidated) }
    val hasSavedKey = remember { graph.secureKeyStore.get()?.isNotBlank() == true }
    val effectiveKey = apiKey.ifBlank { if (hasSavedKey) graph.secureKeyStore.get().orEmpty() else "" }

    fun changed() {
        if (success) onValidatedChange(false)
        success = false
        message = ""
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "使用你自己的 OpenAI 兼容服务。密钥只保存在本机 Android Keystore 中，生成建议时会直接发送到该服务。",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedTextField(
            value = baseUrl,
            onValueChange = {
                baseUrl = it
                changed()
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("HTTPS 服务地址") },
            placeholder = { Text("例如 https://api.deepseek.com/v1") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            enabled = !busy,
        )
        OutlinedTextField(
            value = model,
            onValueChange = {
                model = it
                changed()
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("模型名") },
            placeholder = { Text("例如 deepseek-chat") },
            enabled = !busy,
        )
        OutlinedTextField(
            value = apiKey,
            onValueChange = {
                apiKey = it
                changed()
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(if (hasSavedKey) "API Key（留空则沿用已保存密钥）" else "API Key") },
            visualTransformation = PasswordVisualTransformation(),
            enabled = !busy,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                enabled = !busy && baseUrl.isNotBlank() && model.isNotBlank() && effectiveKey.isNotBlank(),
                onClick = {
                    busy = true
                    message = "正在发送一次结构化测试请求…"
                    scope.launch {
                        val config = ProviderConfig(baseUrl.trim(), model.trim(), effectiveKey)
                        val result = runCatching {
                            withTimeout(CONNECTION_TEST_TIMEOUT_MILLIS) {
                                graph.suggestionProvider.generate(
                                    SuggestionRequest(
                                        appLabel = "连接测试",
                                        appCategory = "TEST",
                                        nowEpochMillis = System.currentTimeMillis(),
                                        activeMinutes = 20,
                                        thresholdMinutes = 20,
                                        goals = listOf("验证服务能否返回合法建议"),
                                    ),
                                    config,
                                )
                            }
                        }
                        result.onSuccess {
                            graph.secureKeyStore.put(config.apiKey)
                            graph.settingsRepository.saveValidatedProvider(config.baseUrl, config.model)
                            success = true
                            message = "连接成功，已保存模型配置。"
                            onValidatedChange(true)
                        }.onFailure { error ->
                            success = false
                            message = if (error is TimeoutCancellationException) {
                                "连接测试在 20 秒内没有完成。请检查服务地址、模型名，以及手机能否直接访问该服务。"
                            } else {
                                "测试失败：${error.message ?: "服务没有返回可用结果"}"
                            }
                            onValidatedChange(false)
                        }
                        busy = false
                    }
                },
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.height(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.height(0.dp))
                } else {
                    Text("测试并保存")
                }
            }
            if (message.isNotBlank()) {
                Text(
                    text = message,
                    color = if (success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Text(
            "每次提醒最多请求 3 次。断网、超时或返回格式错误时仍会立即使用本地建议。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val CONNECTION_TEST_TIMEOUT_MILLIS = 20_000L

@Composable
fun GoalEditor(
    goals: List<String>,
    onGoalsChange: (List<String>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(3) { index ->
            OutlinedTextField(
                value = goals.getOrElse(index) { "" },
                onValueChange = { value ->
                    val next = MutableList(3) { goals.getOrElse(it) { "" } }
                    next[index] = value.take(60)
                    onGoalsChange(next)
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("当前目标 ${index + 1}（可留空）") },
                placeholder = {
                    Text(
                        when (index) {
                            0 -> "例如：准备考试"
                            1 -> "例如：早点睡"
                            else -> "例如：练英语口语"
                        },
                    )
                },
            )
        }
        Text(
            "最多 3 条，只会在生成建议时发送给已配置的模型服务。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun SecondaryActionRow(
    left: String,
    onLeft: () -> Unit,
    right: String,
    onRight: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedButton(onClick = onLeft, modifier = Modifier.weight(1f)) { Text(left) }
        OutlinedButton(onClick = onRight, modifier = Modifier.weight(1f)) { Text(right) }
    }
}
