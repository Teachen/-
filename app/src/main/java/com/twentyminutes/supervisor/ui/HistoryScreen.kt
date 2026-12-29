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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.twentyminutes.supervisor.appGraph
import com.twentyminutes.supervisor.data.ReminderRecord
import com.twentyminutes.supervisor.suggestions.SuggestionSource
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun HistoryScreen(
    contentPadding: PaddingValues,
    history: List<ReminderRecord>,
) {
    val context = LocalContext.current
    val graph = context.appGraph
    val scope = rememberCoroutineScope()
    var confirmClear by remember { mutableStateOf(false) }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空提醒记录？") },
            text = { Text("只删除本机的提醒元数据，不影响应用开关、目标、模型配置或 API Key。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        scope.launch { graph.reminderDao.clear() }
                    },
                ) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(contentPadding),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "本机只保留最近 30 天的提醒元数据，不保存提示词、个人目标副本或生成正文。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (history.isNotEmpty()) {
                    OutlinedButton(onClick = { confirmClear = true }) { Text("清空全部记录") }
                }
            }
        }
        if (history.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("最近 30 天还没有提醒", fontWeight = FontWeight.SemiBold)
                        Text(
                            "达到阈值后，这里会记录应用、时间、最终是 AI 还是本地建议，以及刷新和暂静操作。",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        } else {
            items(history, key = { it.id }) { record ->
                HistoryCard(record)
            }
        }
    }
}

@Composable
private fun HistoryCard(record: ReminderRecord) {
    val formatter = remember {
        DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)
            .withZone(ZoneId.systemDefault())
    }
    val source = SuggestionSource.fromStorage(record.source)
    val threshold = (record.thresholdMillis / 60_000L).coerceAtLeast(1)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    record.appLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    source.displayName,
                    color = if (source == SuggestionSource.AI) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondary
                    },
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Text(
                "${formatter.format(Instant.ofEpochMilli(record.triggeredAtEpochMillis))} · 连续达到 $threshold 分钟",
                style = MaterialTheme.typography.bodyMedium,
            )
            val details = buildList {
                add("换一组 ${record.refreshCount} 次")
                if (record.aiAttempts > 0) add("模型尝试 ${record.aiAttempts} 次")
                if (record.muted) add("本轮已暂静")
            }.joinToString(" · ")
            Text(
                details,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
