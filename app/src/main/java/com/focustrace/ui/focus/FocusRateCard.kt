package com.focustrace.ui.focus

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.focustrace.focus.FocusRateSample
import com.focustrace.ui.components.TraceDialogTitle

@Composable
internal fun FocusRateCard(sample: FocusRateSample?, threshold: Int, immersive: Boolean,
    enabled: Boolean, onEdit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val low = sample != null && threshold > 0 && sample.percent < threshold
    val content = if (low) colors.onErrorContainer else if (immersive) Color.White else colors.onSurface
    Surface(
        color = if (low) colors.errorContainer else if (immersive) Color.Black.copy(alpha = .42f) else colors.surface,
        contentColor = content, shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().testTag("focus-rate-card")
    ) {
        Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("本轮专注率", style = MaterialTheme.typography.labelMedium)
                Text(sample?.let { "${it.percent}%" } ?: "—", style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.testTag("focus-rate-value"))
                Text(when {
                    low -> "低于目标 · 请保持专注"
                    sample == null -> "9 分钟或分心返回后更新"
                    else -> "每 9 分钟及分心后更新"
                }, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onEdit, enabled = enabled,
                modifier = Modifier.testTag("focus-rate-edit"),
                colors = ButtonDefaults.textButtonColors(contentColor = content)) {
                Text(if (threshold == 0) "提醒已关闭" else "阈值 ${threshold}%")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FocusRateThresholdDialog(current: Int, busy: Boolean, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var text by rememberSaveable(current) { mutableStateOf(current.toString()) }
    val value = text.trim().toIntOrNull()?.takeIf { it in 0..100 }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { TraceDialogTitle("专注率提醒", Icons.Outlined.NotificationsActive) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0, 70, 80, 90).forEach { threshold ->
                        FilterChip(selected = value == threshold, onClick = { text = threshold.toString() },
                            enabled = !busy, label = { Text(if (threshold == 0) "关闭" else "$threshold%") },
                            modifier = Modifier.testTag("focus-rate-preset-$threshold"))
                    }
                }
                OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, enabled = !busy,
                    label = { Text("自定义阈值（%）") }, isError = value == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("focus-rate-threshold-input"),
                    supportingText = { Text(if (value == null) "请输入 0–100 的整数" else "0 表示关闭提醒") })
                Text("每 9 分钟检查并提醒；分心返回时也立即刷新。暂停和休息不计入。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button(enabled = !busy && value != null, onClick = { value?.let(onSave) },
            modifier = Modifier.testTag("focus-rate-save")) { Text("保存") } },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") } }
    )
}
