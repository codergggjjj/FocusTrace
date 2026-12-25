package com.focustrace.ui.statistics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.focustrace.focus.formatDistractionDuration
import com.focustrace.statistics.*
import com.focustrace.ui.components.*
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
internal fun StudyRecordsDialog(state: LoadState<StatisticsSummary>, onDismiss: () -> Unit, onRetry: () -> Unit,
    onAdd: () -> Unit, onEdit: (Long) -> Unit, busy: Boolean, onDelete: (Long) -> Unit, onReport: (Long) -> Unit) {
    DetailWindow("专注记录", "关闭记录", onDismiss) {
        FilledTonalButton(onClick = onAdd) { Text("手动添加记录") }
        when (state) {
            LoadState.Loading -> CircularProgressIndicator()
            is LoadState.Error -> { Text(state.message); TextButton(onClick = onRetry) { Text("重试") } }
            is LoadState.Ready -> {
                val summary = state.value
                val formatter = remember(summary.range.zone) { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(summary.range.zone) }
                Text("${summary.range.start} · ${summary.sessions.size} 条记录 · 按开始时间升序", style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.weight(1f).testTag("statistics-records"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (summary.sessions.isEmpty()) item { Text("暂无专注记录") }
                    items(summary.sessions, key = { it.id }, contentType = { "session" }) { session ->
                        TraceCard(Modifier.testTag("study-session-${session.id}").clickable {
                            if (session.source == "MANUAL") onEdit(session.id) else onReport(session.id)
                        }) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (session.source == "MANUAL") "手动添加" else "计时记录", Modifier.weight(1f),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (session.source == "MANUAL") MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant)
                                DeleteFocusRecordButton(session, !busy) { onDelete(session.id) }
                            }
                            Text(session.taskTitleSnapshot ?: "自由专注 / 原待办不可用", style = MaterialTheme.typography.titleMedium)
                            val portion = session.focusSecondsBetween(summary.range.startMillis, summary.range.endMillis)
                            if (portion != session.focusSeconds) {
                                Text("本期计入 ${compactDuration(portion)} · 以下为整轮记录", style = MaterialTheme.typography.bodySmall)
                            }
                            Text(compactDuration(session.focusSeconds), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge)
                            Text("开始：${formatter.format(Instant.ofEpochMilli(session.startTime))}", style = MaterialTheme.typography.bodySmall)
                            Text("结束：${formatter.format(Instant.ofEpochMilli(session.endTime!!))}", style = MaterialTheme.typography.bodySmall)
                            session.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FocusDetailsDialog(summary: StatisticsSummary, onDismiss: () -> Unit) {
    val totals = summary.totals
    val elapsedDays = elapsedStatisticsDays(summary.range)
    AlertDialog(onDismissRequest = onDismiss, title = { Text("本期指标") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DetailMetric("日均专注", compactDuration(totals.focusSeconds / elapsedDays))
            DetailMetric("完成番茄", "${totals.pomodoros} 个")
            HorizontalDivider()
            Text("分心详情", style = MaterialTheme.typography.titleMedium)
            DetailMetric("分心次数", "${totals.distractions} 次")
            DetailMetric("分心时间", formatDistractionDuration(totals.distractionSeconds))
            DetailMetric("专注率", totals.focusPercent?.let { "$it%" } ?: "—")
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

@Composable
internal fun FocusCalendarTimeline(calendar: LoadState<StatisticsSummary>, summary: StatisticsSummary,
    selectedDate: LocalDate?, wide: Boolean, onSelectDay: (LocalDate) -> Unit, onRetry: () -> Unit,
    onAdd: () -> Unit, onAll: () -> Unit, onEdit: (Long) -> Unit, onReport: (Long) -> Unit) {
    val month = (calendar as? LoadState.Ready)?.value?.range?.start
    StatisticsSection("专注日历", month?.let { "${it.year} 年 ${it.monthValue} 月" },
        modifier = Modifier.testTag("calendar-timeline")) {
        val width = if (wide) Modifier.widthIn(max = 520.dp).align(Alignment.CenterHorizontally) else Modifier
        Column(width.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (calendar) {
                is LoadState.Ready -> FocusHeatmap(calendar.value, selectedDate, onSelectDay = onSelectDay)
                is LoadState.Error -> TextButton(onClick = onRetry) { Text("日历加载失败，点击重试") }
                LoadState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Column {
                HorizontalDivider(Modifier.testTag("calendar-divider"),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .65f))
                FocusTimeline(summary, selectedDate, onAdd, onAll, onEdit, onReport)
            }
        }
    }
}

@Composable
private fun FocusTimeline(summary: StatisticsSummary, selectedDate: LocalDate?, onAdd: () -> Unit,
    onAll: () -> Unit, onEdit: (Long) -> Unit, onReport: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val time = remember(summary.range.zone) { DateTimeFormatter.ofPattern("HH:mm").withZone(summary.range.zone) }
    val records = summary.sessions.take(4)
    val timeWidth = (44 * LocalDensity.current.fontScale.coerceIn(1f, 2f)).dp
    val trackWidth = 14.dp
    val trackColor = colors.outlineVariant.copy(alpha = .65f)
    Column(Modifier.fillMaxWidth().testTag("focus-timeline").drawBehind {
        if (records.isNotEmpty()) {
            val x = (timeWidth + trackWidth / 2).toPx()
            drawLine(trackColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
        }
    }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(timeWidth + trackWidth + 5.dp))
            Column(Modifier.weight(1f)) {
                selectedDate?.let { Text(recordDayLabel(it), style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant) }
                Text("${summary.sessions.size} 条", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            IconButton(onClick = onAdd, modifier = Modifier.size(48.dp).testTag("timeline-add")) {
                Icon(Icons.Outlined.Add, "手动补录", modifier = Modifier.size(23.dp), tint = colors.primary)
            }
            IconButton(onClick = onAll, modifier = Modifier.size(48.dp).testTag("timeline-all")) {
                Icon(Icons.AutoMirrored.Outlined.List, "查看全部", modifier = Modifier.size(22.dp), tint = colors.onSurfaceVariant)
            }
        }
        if (records.isEmpty()) {
            Box(Modifier.fillMaxWidth().heightIn(min = 64.dp), contentAlignment = Alignment.Center) {
                Text("暂无专注记录", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        } else {
            Column {
                var previousDate: LocalDate? = null
                records.forEach { session ->
                    val start = maxOf(session.startTime, summary.range.startMillis)
                    val end = minOf(session.endTime!!, summary.range.endMillis)
                    val seconds = session.focusSecondsBetween(summary.range.startMillis, summary.range.endMillis)
                    val date = Instant.ofEpochMilli(start).atZone(summary.range.zone).toLocalDate()
                    if (selectedDate == null && date != previousDate) {
                        Text(recordDayLabel(date), Modifier.padding(start = timeWidth + trackWidth + 5.dp, top = 8.dp, bottom = 4.dp),
                            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    }
                    previousDate = date
                    val startLabel = time.format(Instant.ofEpochMilli(start))
                    val endLabel = if (end == summary.range.endMillis) "24:00" else time.format(Instant.ofEpochMilli(end))
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.width(timeWidth).padding(end = 4.dp).semantics {
                            contentDescription = "开始 $startLabel，结束 $endLabel"
                        }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(startLabel, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            Text(endLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                color = colors.onSurfaceVariant)
                        }
                        Canvas(Modifier.width(trackWidth).fillMaxHeight()) {
                            drawCircle(colors.primary, radius = 3.dp.toPx(), center = Offset(size.width / 2, size.height / 2))
                        }
                        Surface(
                            onClick = { if (session.source == "MANUAL") onEdit(session.id) else onReport(session.id) },
                            modifier = Modifier.weight(1f).padding(start = 5.dp, top = 4.dp, bottom = 4.dp)
                                .testTag("timeline-session-${session.id}"),
                            color = colors.surfaceVariant.copy(alpha = .55f), shape = RoundedCornerShape(13.dp)
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(session.taskTitleSnapshot ?: "自由专注", style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                session.note?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                                }
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(if (session.source == "MANUAL") "手动" else "计时",
                                        modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                                        color = if (session.source == "MANUAL") colors.primary else colors.onSurfaceVariant)
                                    Text(compactDuration(seconds), style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun recordDayLabel(date: LocalDate): String {
    val today = LocalDate.now()
    return when (date) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> date.toString()
    }
}

@Composable
private fun DetailWindow(title: String, closeLabel: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 640.dp).fillMaxWidth().fillMaxHeight(.9f).padding(16.dp), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onDismiss) { Text(closeLabel) }
                }
                content()
            }
        }
    }
}

@Composable
private fun DetailMetric(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}
