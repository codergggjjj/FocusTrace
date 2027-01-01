package com.focustrace.ui.components

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focustrace.lifecycle.hasStudyAppAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

@Composable
internal fun StudyAppsRow(apps: Flow<Set<String>>, busy: Boolean, error: String?,
    onChange: (String, Boolean) -> Unit) {
    val context = LocalContext.current
    val selected by apps.collectAsStateWithLifecycle(emptySet())
    var open by rememberSaveable { mutableStateOf(false) }
    var access by remember { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        access = hasStudyAppAccess(context)
        onPauseOrDispose { }
    }
    Row(Modifier.fillMaxWidth().testTag("study-apps").clickable(enabled = !busy) { open = true }
        .heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.Shield, null, Modifier.size(20.dp))
        Text("应用白名单", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Text(when {
            selected.isEmpty() -> "未设置"
            !access -> "待授权"
            else -> "已选 ${selected.size} 个"
        }, style = MaterialTheme.typography.bodySmall)
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp))
    }
    if (!open) return
    var query by rememberSaveable { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var unavailable by remember { mutableStateOf(false) }
    val labels by produceState<Map<String, String>?>(null, context) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            try {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcher, 0).filter { it.activityInfo.packageName != context.packageName }
                    .associate { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            } catch (_: RuntimeException) { null }
        }
        failed = value == null
    }
    val available = labels.orEmpty()
    // Keep rows stationary while the user selects several apps.
    val initial = remember { selected }
    val packages = remember(labels, selected, query) {
        (available.keys + selected).filter { name ->
            name.contains(query.trim(), true) || available[name]?.contains(query.trim(), true) == true
        }.sortedWith(compareByDescending<String> { it in initial }.thenBy { available[it] ?: it })
    }
    AlertDialog(onDismissRequest = { open = false }, title = { Text("应用白名单 · ${selected.size}") },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("搜索应用或包名") },
                    modifier = Modifier.fillMaxWidth().testTag("study-app-search"))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                    item {
                        Text("使用勾选的应用时继续专注。其他应用按分心阈值判定。仅在本机识别切换，不保存使用历史。",
                            Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
                        if (!access) {
                            Text("需在系统中允许专迹访问使用情况，授权前白名单不生效。",
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            FilledTonalButton(onClick = {
                                val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                                try {
                                    context.startActivity(intent.setData(Uri.parse("package:${context.packageName}")))
                                } catch (_: RuntimeException) {
                                    try { context.startActivity(intent.setData(null)) }
                                    catch (_: RuntimeException) { unavailable = true }
                                }
                            }) { Text("去授权") }
                            if (unavailable) Text("请在系统设置中搜索「使用情况访问权限」。")
                        }
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        when {
                            failed -> Text("无法读取应用列表，请重新打开。")
                            labels == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                            packages.isEmpty() -> Text("没有匹配的应用")
                        }
                    }
                    items(packages, key = { it }) { name ->
                        val checked = name in selected
                        Row(Modifier.fillMaxWidth().testTag("study-app-$name")
                            .toggleable(checked, enabled = !busy, role = Role.Checkbox,
                                onValueChange = { onChange(name, it) })
                            .heightIn(min = 52.dp).padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(available[name] ?: "应用不可用", style = MaterialTheme.typography.titleSmall)
                                Text(name, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Checkbox(checked, null, enabled = !busy)
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { open = false }) { Text("完成") } })
}
