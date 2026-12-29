package com.twentyminutes.supervisor.ui

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.twentyminutes.supervisor.data.AppSettings
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

private data class InstalledApp(
    val packageName: String,
    val label: String,
)

@Composable
fun AppsScreen(
    contentPadding: PaddingValues,
    settings: AppSettings,
) {
    val context = LocalContext.current
    val graph = context.appGraph
    val scope = rememberCoroutineScope()
    val apps = remember { loadLaunchableApps(context) }
    var query by remember { mutableStateOf("") }
    val shown = remember(query, apps) {
        apps.filter { app ->
            query.isBlank() ||
                app.label.contains(query.trim(), ignoreCase = true) ||
                app.packageName.contains(query.trim(), ignoreCase = true)
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(contentPadding)) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "默认纳入所有用户安装且可启动的应用；系统组件、桌面和本 App 自动排除。关闭某应用会立即结束它当前会话。",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("搜索应用") },
            )
            Text(
                "共 ${apps.size} 个可监督应用，已关闭 ${settings.excludedPackages.count { pkg -> apps.any { it.packageName == pkg } }} 个",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (apps.isEmpty()) {
            Text(
                "没有找到可监督的用户应用。请确认系统已授予应用列表访问能力。",
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.error,
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(shown, key = { it.packageName }) { app ->
                    val monitored = app.packageName !in settings.excludedPackages
                    Card {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.label, fontWeight = FontWeight.SemiBold)
                                Text(
                                    app.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = monitored,
                                onCheckedChange = { enabled ->
                                    scope.launch {
                                        graph.settingsRepository.setAppExcluded(
                                            app.packageName,
                                            excluded = !enabled,
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun loadLaunchableApps(context: Context): List<InstalledApp> {
    val manager = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        manager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        manager.queryIntentActivities(intent, 0)
    }
    val collator = Collator.getInstance(Locale.CHINA)
    return resolved
        .asSequence()
        .mapNotNull { info ->
            val appInfo = info.activityInfo?.applicationInfo ?: return@mapNotNull null
            if (
                info.activityInfo.packageName == context.packageName ||
                appInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0
            ) {
                return@mapNotNull null
            }
            InstalledApp(
                packageName = info.activityInfo.packageName,
                label = runCatching { appInfo.loadLabel(manager).toString() }
                    .getOrElse { info.activityInfo.packageName },
            )
        }
        .distinctBy { it.packageName }
        .sortedWith { first, second -> collator.compare(first.label, second.label) }
        .toList()
}
