package com.twentyminutes.supervisor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.twentyminutes.supervisor.data.DailyAppUsage
import com.twentyminutes.supervisor.data.loadTodayAppUsage
import kotlinx.coroutines.delay

@Composable
fun UsageStatsScreen(
    contentPadding: PaddingValues,
    onOpenPermissions: () -> Unit,
) {
    val context = LocalContext.current
    val permissions = rememberPermissionUi()
    var refreshGeneration by remember { mutableIntStateOf(0) }
    var usage by remember { mutableStateOf<List<DailyAppUsage>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(permissions.status.usageAccess, refreshGeneration) {
        while (true) {
            usage = if (permissions.status.usageAccess) {
                loadTodayAppUsage(context)
            } else {
                emptyList()
            }
            loaded = true
            delay(5_000)
        }
    }

    val total = usage.sumOf { it.foregroundMillis }
    val largest = usage.maxOfOrNull { it.foregroundMillis }?.coerceAtLeast(1) ?: 1
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(contentPadding),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                ),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "今日应用使用时长",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        formatUsageDuration(total),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        "数据直接来自 Android 使用情况记录，即使明刻被冻结或暂时退出，系统记录的应用时长也不会丢失。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        if (!permissions.status.usageAccess) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("无法读取使用统计", fontWeight = FontWeight.SemiBold)
                        Text("请先允许访问 Android 使用情况记录。")
                        Button(onClick = onOpenPermissions) { Text("检查权限") }
                    }
                }
            }
        } else if (loaded && usage.isEmpty()) {
            item {
                Card {
                    Text(
                        "今天还没有可统计的应用使用记录。打开一个应用几分钟后再回来刷新。",
                        modifier = Modifier.padding(18.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        } else {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "各应用明细",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    OutlinedButton(onClick = { refreshGeneration += 1 }) { Text("立即刷新") }
                }
            }
            items(usage, key = { it.packageName }) { item ->
                UsageRow(item, largest)
            }
        }
    }
}

@Composable
private fun UsageRow(item: DailyAppUsage, largestMillis: Long) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    item.label,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    formatUsageDuration(item.foregroundMillis),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
            }
            LinearProgressIndicator(
                progress = {
                    (item.foregroundMillis.toFloat() / largestMillis.toFloat())
                        .coerceIn(0f, 1f)
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun formatUsageDuration(millis: Long): String {
    val minutes = (millis / 60_000L).coerceAtLeast(0)
    val hours = minutes / 60
    val remainingMinutes = minutes % 60
    return when {
        hours > 0 -> "${hours} 小时 ${remainingMinutes} 分钟"
        minutes > 0 -> "${minutes} 分钟"
        millis > 0 -> "不足 1 分钟"
        else -> "0 分钟"
    }
}
