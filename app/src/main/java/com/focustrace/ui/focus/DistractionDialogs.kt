package com.focustrace.ui.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.focustrace.data.local.entity.DistractionEventEntity
import com.focustrace.focus.formatDistractionDuration
import com.focustrace.ui.components.TraceDialogTitle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun rememberFocusTimeFormatter(): DateTimeFormatter {
    val zone = ZoneId.systemDefault()
    return remember(zone) { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone) }
}

@Composable
internal fun FocusTimeRange(start: Long, end: Long?, formatter: DateTimeFormatter, startLabel: String, endLabel: String) {
    val colors = MaterialTheme.colorScheme
    val points = listOf(startLabel to start, endLabel to end)
    Column(Modifier.fillMaxWidth().drawBehind {
        val x = 5.dp.toPx()
        drawLine(colors.outlineVariant, Offset(x, 16.dp.toPx()), Offset(x, size.height - 16.dp.toPx()),
            strokeWidth = 1.5.dp.toPx())
    }) {
        points.forEachIndexed { index, (label, time) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(10.dp).background(if (index == 0) colors.primary else colors.outline, CircleShape))
                Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                Text(time?.let { formatter.format(Instant.ofEpochMilli(it)) } ?: "—", Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurface)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DistractionThresholdDialog(current: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var seconds by rememberSaveable(current) { mutableStateOf(current.toString()) }
    val parsed = seconds.trim().toIntOrNull()?.takeIf { it in 0..86400 }
    val colors = MaterialTheme.colorScheme
    AlertDialog(onDismissRequest = onDismiss, title = { TraceDialogTitle("分心判定", Icons.Outlined.Shield) }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("严格" to 0, "普通" to 3, "宽松" to 10).forEach { (name, value) ->
                    FilterChip(selected = parsed == value, onClick = { seconds = value.toString() },
                        label = { Text("$name · $value 秒") }, modifier = Modifier.testTag("distraction-preset-$value"))
                }
            }
            OutlinedTextField(value = seconds, onValueChange = { seconds = it }, label = { Text("自定义秒数") },
                modifier = Modifier.fillMaxWidth().testTag("distraction-threshold-input"),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                isError = parsed == null, supportingText = {
                    Text(when (parsed) {
                        null -> "请输入 0–86400 之间的整数"
                        0 -> "切出应用后不设宽限时间"
                        else -> "切出应用达到 $parsed 秒后计为分心"
                    })
                })
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = colors.surfaceVariant.copy(alpha = .6f)) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.CheckCircleOutline, null, Modifier.size(18.dp), tint = colors.primary)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("不计分心", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
                        Text("锁屏、息屏、暂停、休息和已授权的白名单应用。开启「用手机学习」后，本轮所有应用均免分心。",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }, confirmButton = { Button(enabled = parsed != null, onClick = { parsed?.let(onSave) }) { Text("保存判定时间") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
fun DistractionHistoryDialog(events: List<DistractionEventEntity>, onDismiss: () -> Unit) {
    val formatter = rememberFocusTimeFormatter()
    val colors = MaterialTheme.colorScheme
    // IDs describe actual event sequence even when the device wall clock is corrected.
    val ordered = remember(events) { events.sortedBy { it.id } }
    AlertDialog(onDismissRequest = onDismiss, title = { TraceDialogTitle("本轮分心记录", Icons.Outlined.History) }, text = {
        if (ordered.isEmpty()) Text("本轮暂无分心记录。", color = colors.onSurfaceVariant)
        else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).testTag("distraction-history-list"),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item("summary") {
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = colors.surfaceVariant.copy(alpha = .55f)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("共 ${ordered.size} 次", style = MaterialTheme.typography.labelLarge)
                        Text(formatDistractionDuration(ordered.sumOf { it.durationSeconds.coerceAtLeast(0) }),
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            itemsIndexed(ordered, key = { _, event -> event.id }) { index, event ->
                Column(Modifier.fillMaxWidth().testTag("distraction-event-${event.id}"),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("第 ${index + 1} 次", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant)
                        Text(formatDistractionDuration(event.durationSeconds), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold, color = colors.primary)
                    }
                    FocusTimeRange(event.backgroundTime, event.foregroundTime, formatter, "离开", "返回")
                    if (index < ordered.lastIndex) HorizontalDivider(color = colors.outlineVariant)
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}
