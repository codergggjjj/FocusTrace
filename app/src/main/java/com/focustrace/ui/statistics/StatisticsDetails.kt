package com.focustrace.ui.statistics

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@Composable
internal fun StudyRecordsDialog(state: LoadState<StatisticsSummary>, onDismiss: () -> Unit, onRetry: () -> Unit,
    onAdd: () -> Unit, onEdit: (Long) -> Unit, busy: Boolean, onDelete: (Long) -> Unit,
    scope: StatisticsRecordScope = StatisticsRecordScope.All, onClearScope: () -> Unit = {},
    exporting: Boolean = false, exportMessage: String? = null, onExport: (StatisticsSummary) -> Unit = {},
    onReport: (Long) -> Unit) {
    val title = when (scope) {
        StatisticsRecordScope.All -> "专注记录"
        StatisticsRecordScope.LongSessions -> "长段专注记录"
        is StatisticsRecordScope.Task -> "${scope.title} · 专注记录"
    }
    DetailWindow(title, "关闭记录", onDismiss) {
        val current = (state as? LoadState.Ready)?.value
        val records = remember(current, scope) { current?.recordsIn(scope).orEmpty() }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (scope == StatisticsRecordScope.All) FilledTonalButton(onClick = onAdd) { Text("手动添加记录") }
            else TextButton(onClick = onClearScope) { Text("查看全部记录") }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { current?.let(onExport) },
                enabled = !busy && !exporting && current != null && records.isNotEmpty(),
                modifier = Modifier.size(48.dp).testTag("statistics-export-csv")) {
                if (exporting) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(Icons.Outlined.FileDownload, "导出 CSV")
            }
        }
        exportMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant) }
        when (state) {
            LoadState.Loading -> CircularProgressIndicator()
            is LoadState.Error -> { Text(state.message); TextButton(onClick = onRetry) { Text("重试") } }
            is LoadState.Ready -> {
                val summary = state.value
                val formatter = remember(summary.range.zone) { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(summary.range.zone) }
                Text("${summary.range.start} · ${records.size} 条记录 · 按开始时间升序", style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.weight(1f).testTag("statistics-records"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (records.isEmpty()) item { Text("暂无专注记录") }
                    items(records, key = { it.id }, contentType = { "session" }) { session ->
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
                            Text(summary.displayRecordTitle(session), style = MaterialTheme.typography.titleMedium)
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
internal fun FocusDetailsDialog(summary: StatisticsSummary, insights: FocusInsights, onLongRecords: () -> Unit, onDismiss: () -> Unit) {
    val totals = summary.totals
    val elapsedDays = insights.elapsedDays.coerceAtLeast(1)
    AlertDialog(onDismissRequest = onDismiss, title = { TraceDialogTitle("本期指标", Icons.Outlined.BarChart) }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
                DetailPair("日均专注" to compactDuration(totals.focusSeconds / elapsedDays),
                    "完成番茄" to "${totals.pomodoros} 个", modifier = Modifier.padding(14.dp), highlighted = true)
            }
            Text("专注分析", style = MaterialTheme.typography.titleMedium)
            DetailPair("有效学习日" to "${insights.activeDays}/${insights.elapsedDays} 天 · ${insights.activePercent?.let { "$it%" } ?: "—"}",
                "最长单次（本期计入）" to compactDuration(insights.longestSeconds))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DetailPair("长段投入（本期 ≥30 分钟）" to "${compactDuration(insights.longSeconds)} · ${insights.longSessionCount} 次",
                    "长段时长占比" to (insights.longPercent?.let { "$it%" } ?: "—"))
                insights.longPercent?.let { percent ->
                    LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth().height(5.dp))
                }
                if (insights.longSessionCount > 0) TextButton(onClick = onLongRecords, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("查看长段记录")
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp))
                }
            }
            if (insights.modes.isNotEmpty()) {
                HorizontalDivider()
                Text("记录方式", style = MaterialTheme.typography.titleMedium)
                insights.modes.forEach { entry ->
                    val ratio = if (totals.focusSeconds > 0L) entry.seconds.toFloat() / totals.focusSeconds else 0f
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(entry.mode.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text("${compactDuration(entry.seconds)} · ${entry.sessions} 次", style = MaterialTheme.typography.bodySmall)
                        }
                        LinearProgressIndicator(progress = { ratio.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(4.dp))
                    }
                }
            }
            HorizontalDivider()
            Text("分心详情", style = MaterialTheme.typography.titleMedium)
            DetailPair("分心次数" to "${totals.distractions} 次", "分心时间" to formatDistractionDuration(totals.distractionSeconds))
            val average = totals.averageDistractionSeconds
            val first = totals.averageFirstDistractionSeconds
            if (average != null && first != null) {
                DetailPair("单次平均分心" to formatDistractionDuration(average),
                    "首次分心平均（开始后）" to formatDistractionDuration(first))
            } else {
                average?.let { DetailMetric("单次平均分心", formatDistractionDuration(it)) }
                first?.let { DetailMetric("首次分心平均（开始后）", formatDistractionDuration(it)) }
            }
            DetailMetric("专注率", totals.focusPercent?.let { "$it%" } ?: "—")
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

private data class CalendarPage(val month: YearMonth, val state: LoadState<StatisticsSummary>)

@Composable
internal fun FocusCalendarTimeline(calendar: LoadState<StatisticsSummary>, summary: StatisticsSummary,
    month: YearMonth, canNextMonth: Boolean, onShiftMonth: (Int) -> Unit,
    selectedDate: LocalDate?, wide: Boolean, onSelectDay: (LocalDate) -> Unit, onRetry: () -> Unit,
    onAdd: () -> Unit, onAll: () -> Unit, onEdit: (Long) -> Unit, onReport: (Long) -> Unit) {
    val shiftMonth by rememberUpdatedState(onShiftMonth)
    val canGoNext by rememberUpdatedState(canNextMonth)
    val requested = CalendarPage(month, calendar)
    var lastReady by remember { mutableStateOf<CalendarPage?>(null) }
    SideEffect { if (calendar is LoadState.Ready) lastReady = requested }
    // Keep the previous grid in place while a different month loads; never let it select stale dates.
    val page = if (calendar == LoadState.Loading && lastReady?.month != month) lastReady ?: requested else requested
    val pendingMonth = page.month != month
    StatisticsSection("专注日历", null,
        modifier = Modifier.testTag("calendar-timeline")) {
        val width = if (wide) Modifier.widthIn(max = 520.dp).align(Alignment.CenterHorizontally) else Modifier
        Column(width.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onShiftMonth(-1) }, modifier = Modifier.testTag("calendar-previous-month")) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "日历上个月")
                }
                AnimatedContent(targetState = page.month, modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) },
                    label = "calendar-month-label") { displayedMonth ->
                    Text("${displayedMonth.year} 年 ${displayedMonth.monthValue} 月",
                        modifier = if (displayedMonth == page.month) Modifier.testTag("calendar-month") else Modifier.clearAndSetSemantics {},
                        style = MaterialTheme.typography.titleSmall)
                }
                IconButton(onClick = { onShiftMonth(1) }, enabled = canNextMonth,
                    modifier = Modifier.testTag("calendar-next-month")) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "日历下个月")
                }
            }
            Box(Modifier.fillMaxWidth().pointerInput(Unit) {
                var distance = 0f
                detectHorizontalDragGestures(
                    onDragStart = { distance = 0f },
                    onHorizontalDrag = { change, amount -> change.consume(); distance += amount },
                    onDragEnd = {
                        if (distance > 40.dp.toPx()) shiftMonth(-1)
                        else if (distance < -40.dp.toPx() && canGoNext) shiftMonth(1)
                    }
                )
            }.testTag("calendar-swipe")) {
                AnimatedContent(
                    targetState = page,
                    modifier = Modifier.fillMaxWidth().clipToBounds(),
                    contentKey = { it.month },
                    transitionSpec = {
                        val direction = if (targetState.month > initialState.month) 1 else -1
                        (slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { direction * it / 3 } +
                            fadeIn(tween(220)) togetherWith
                            slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { -direction * it / 3 } +
                            fadeOut(tween(160))).using(SizeTransform(clip = true) { _, _ -> tween(260) })
                    },
                    label = "calendar-month-transition"
                ) { displayed ->
                    val active = displayed.month == month && displayed.state == calendar
                    Box(if (active) Modifier else Modifier.clearAndSetSemantics {}) {
                        when (val state = displayed.state) {
                            is LoadState.Ready -> FocusHeatmap(state.value, selectedDate, enabled = active, onSelectDay = onSelectDay)
                            is LoadState.Error -> TextButton(onClick = onRetry, enabled = active) { Text("日历加载失败，点击重试") }
                            LoadState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                }
                if (pendingMonth) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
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
                                Text(summary.recordTitles[session.id] ?: session.taskTitleSnapshot ?: "自由专注", style = MaterialTheme.typography.bodyLarge,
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
private fun DetailPair(first: Pair<String, String>, second: Pair<String, String>,
    modifier: Modifier = Modifier, highlighted: Boolean = false) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth < 214.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DetailMetric(first.first, first.second, highlighted)
                DetailMetric(second.first, second.second, highlighted)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) { DetailMetric(first.first, first.second, highlighted) }
                Box(Modifier.weight(1f)) { DetailMetric(second.first, second.second, highlighted) }
            }
        }
    }
}

@Composable
private fun DetailMetric(label: String, value: String, highlighted: Boolean = false) {
    Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium,
            color = if (highlighted) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = if (highlighted) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium)
    }
}
