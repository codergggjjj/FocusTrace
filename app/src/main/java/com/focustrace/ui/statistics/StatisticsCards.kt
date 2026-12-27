package com.focustrace.ui.statistics

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle as ComposeTextStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focustrace.focus.formatDuration
import com.focustrace.statistics.*
import com.focustrace.ui.components.TraceSurface
import com.focustrace.ui.components.compactFocusDuration
import com.focustrace.ui.components.highlightMetricDigits
import com.focustrace.ui.theme.LocalTraceLayout
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

internal fun compactDuration(seconds: Long): String = when {
    seconds >= 3600 -> "${seconds / 3600} 小时 ${seconds % 3600 / 60} 分"
    seconds >= 60 -> "${seconds / 60} 分钟"
    seconds > 0 -> "不足 1 分钟"
    else -> "0 分钟"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudyOverview(current: StatisticsSummary, previousFocusSeconds: Long,
    onRecords: () -> Unit, onDetails: () -> Unit, period: StatisticsPeriod? = null, insights: FocusInsights? = null) {
    val totals = current.totals
    val analysis = insights ?: remember(current) { focusInsights(current) }
    val comparison = remember(totals.focusSeconds, previousFocusSeconds) {
        when {
            totals.focusSeconds == 0L && previousFocusSeconds == 0L -> "本期还没有专注记录"
            previousFocusSeconds == 0L -> "上期暂无记录"
            else -> {
                val change = ((totals.focusSeconds - previousFocusSeconds) * 100.0 / previousFocusSeconds).roundToInt()
                "较上期总量 ${if (change >= 0) "+" else ""}$change%"
            }
        }
    }
    val averageSession = if (totals.sessions == 0) 0 else totals.focusSeconds / totals.sessions
    val colors = MaterialTheme.colorScheme
    val layout = LocalTraceLayout.current
    val heading = when (period) {
        StatisticsPeriod.DAY -> "当日专注"
        StatisticsPeriod.WEEK -> "当周专注"
        StatisticsPeriod.MONTH -> "当月专注"
        StatisticsPeriod.YEAR -> "当年专注"
        null -> "本期专注"
    }
    val duration = remember(totals.focusSeconds, colors.primary) {
        highlightMetricDigits(compactDuration(totals.focusSeconds), SpanStyle(
            color = colors.primary, fontSize = 32.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"
        ))
    }
    TraceSurface(containerColor = if (layout.overviewTint) colors.surfaceContainer else colors.surface) {
        Column(Modifier.padding(horizontal = layout.sectionPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(heading, style = statisticsCardHeading(), color = colors.onSurface)
                    if (previousFocusSeconds > 0 || totals.focusSeconds == 0L) {
                        Text(comparison, Modifier.align(Alignment.CenterVertically),
                            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                }
                Text(duration,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 38.sp),
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.testTag("study-total").semantics {
                        contentDescription = "$heading：${formatDuration(totals.focusSeconds)}"
                    })

            }
            HorizontalDivider(color = colors.outlineVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OverviewNumber("${totals.sessions}", "专注次数", Modifier.weight(1f))
                OverviewNumber(compactDuration(averageSession), "单次平均", Modifier.weight(1f))
                OverviewNumber(totals.focusPercent?.let { "$it%" } ?: "—", "专注率", Modifier.weight(1f))
            }
            if (period != StatisticsPeriod.DAY || totals.focusSeconds > 0L) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (period != StatisticsPeriod.DAY && analysis.elapsedDays > 0) {
                        InsightTag("学习 ${analysis.activeDays}/${analysis.elapsedDays} 天",
                            Modifier.testTag("study-active-days"))
                    }
                    analysis.longPercent?.let {
                        InsightTag("长段投入 $it%", Modifier.testTag("study-long-share"))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onRecords, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                    Text("查看专注记录", textAlign = TextAlign.Center)
                }
                TextButton(onClick = onDetails, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                    Text("更多指标", textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun InsightTag(value: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Text(value, modifier, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
}

@Composable
private fun OverviewNumber(value: String, label: String, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val metric = remember(value, colors.onSurface) {
        highlightMetricDigits(value, SpanStyle(
            color = colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"
        ))
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(metric, style = MaterialTheme.typography.bodySmall.copy(lineHeight = 22.sp),
            color = colors.onSurfaceVariant)
        Text(label, style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant)
    }
}

private data class TrendPoint(val key: String, val shortLabel: String, val fullLabel: String, val seconds: Long, val current: Boolean)

@Composable
internal fun StudyTrend(summary: StatisticsSummary, period: StatisticsPeriod, wide: Boolean = false) {
    val today = LocalDate.now(summary.range.zone)
    val points = remember(summary, period, today) {
        when (period) {
            StatisticsPeriod.DAY -> summary.hours.mapIndexed { hour, totals ->
                TrendPoint("hour-$hour", "$hour", "%02d:00 - %02d:00".format(hour, hour + 1), totals.focusSeconds,
                    hour == java.time.LocalTime.now(summary.range.zone).hour && summary.range.start == today)
            }
            StatisticsPeriod.YEAR -> (1..12).map { month ->
                val seconds = summary.days.filter { it.date.monthValue == month }.sumOf { it.totals.focusSeconds }
                TrendPoint("month-$month", "$month 月", "${summary.range.start.year} 年 $month 月", seconds,
                    today.year == summary.range.start.year && today.monthValue == month)
            }
            else -> summary.days.map { day ->
                val label = if (period == StatisticsPeriod.WEEK)
                    day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.CHINA) else "${day.date.dayOfMonth}"
                TrendPoint(day.date.toString(), label, day.date.toString(), day.totals.focusSeconds, day.date == today)
            }
        }
    }
    var selected by rememberSaveable(summary.range.start.toString(), period) {
        mutableIntStateOf(points.indexOfFirst { it.current }.takeIf { it >= 0 }
            ?: points.indexOfFirst { it.seconds > 0 }.coerceAtLeast(0))
    }
    val activeIndex = selected.coerceIn(0, (points.size - 1).coerceAtLeast(0))
    val maximum = remember(points) { points.maxOfOrNull { it.seconds }?.coerceAtLeast(1) ?: 1 }
    val average = remember(points, period, today, summary.range) {
        val elapsed = when (period) {
            StatisticsPeriod.DAY -> points.size.coerceAtLeast(1)
            StatisticsPeriod.YEAR -> elapsedStatisticsMonths(summary.range, today)
            else -> elapsedStatisticsDays(summary.range, today)
        }
        points.sumOf { it.seconds } / elapsed
    }
    val peak = remember(points) { points.maxByOrNull { it.seconds } }
    StatisticsSection(if (period == StatisticsPeriod.DAY) "按小时专注" else "专注趋势", null) {
        if (points.all { it.seconds == 0L }) EmptyChart("这个周期还没有有效专注")
        else {
            if (period == StatisticsPeriod.DAY) {
                CompactHourBars(points, maximum, activeIndex, { selected = it }, "trend-bars")
            } else if (period == StatisticsPeriod.WEEK) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val spacing = 2.dp
                    val labelStyle = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum", fontWeight = FontWeight.Medium, letterSpacing = 0.sp)
                    val columnPixels = with(LocalDensity.current) {
                        (maxWidth - spacing * (points.size - 1)).toPx() / points.size
                    }
                    val fittedStyle = fitWeeklyLabelStyle(points, labelStyle, (columnPixels - 2f).toInt().coerceAtLeast(1))
                    Row(Modifier.fillMaxWidth().testTag("trend-bars"), horizontalArrangement = Arrangement.spacedBy(spacing)) {
                        points.forEachIndexed { index, point ->
                            TrendBar(point, maximum, activeIndex == index, Modifier.weight(1f), fittedStyle) { selected = index }
                        }
                    }
                }
            } else {
                val listState = rememberLazyListState()
                LaunchedEffect(summary.range.start, period) {
                    withFrameNanos { }
                    listState.scrollToItem((activeIndex - 2).coerceAtLeast(0))
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val spacing = 6.dp
                    val labelWidth = trendLabelWidth(points, MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum", fontWeight = FontWeight.Medium))
                    val minBarWidth = maxOf(42.dp, with(LocalDensity.current) { labelWidth.toDp() } + 8.dp)
                    val barWidth = if (wide) ((maxWidth - spacing * (points.size - 1)) / points.size)
                        .coerceIn(minBarWidth, maxOf(96.dp, minBarWidth)) else minBarWidth
                    LazyRow(state = listState,
                        horizontalArrangement = Arrangement.spacedBy(spacing, if (wide) Alignment.CenterHorizontally else Alignment.Start),
                        modifier = Modifier.fillMaxWidth().testTag("trend-bars")) {
                        itemsIndexed(points, key = { _, point -> point.key }, contentType = { _, _ -> "bar" }) { index, point ->
                            TrendBar(point, maximum, activeIndex == index, Modifier.width(barWidth)) { selected = index }
                        }
                    }
                }
            }
            Text("${points[activeIndex].fullLabel} · ${compactDuration(points[activeIndex].seconds)}", modifier = Modifier.testTag("trend-selected-value"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                val peakLabel = peak?.let {
                    "${if (period == StatisticsPeriod.DAY) it.fullLabel else it.shortLabel} · ${compactDuration(it.seconds)}"
                } ?: "—"
                SmallMetric(if (period == StatisticsPeriod.DAY) "最高时段" else "最高专注", peakLabel, Modifier.weight(1f))
                SmallMetric("平均", compactDuration(average), Modifier.weight(1f))
            }
        }
    }
}

private fun trendDuration(seconds: Long): String = compactFocusDuration(seconds)

private fun widestTrendLabel(points: List<TrendPoint>, style: ComposeTextStyle, measurer: TextMeasurer): Int =
    points.maxOf { point ->
        listOf(trendDuration(point.seconds), point.shortLabel).maxOf { value ->
            measurer.measure(AnnotatedString(value), style, softWrap = false, maxLines = 1).size.width
        }
    }

@Composable
private fun trendLabelWidth(points: List<TrendPoint>, style: ComposeTextStyle): Int {
    val measurer = rememberTextMeasurer()
    return remember(points, style, measurer) { widestTrendLabel(points, style, measurer) }
}

@Composable
private fun fitWeeklyLabelStyle(points: List<TrendPoint>, style: ComposeTextStyle, availablePixels: Int): ComposeTextStyle {
    val measurer = rememberTextMeasurer()
    return remember(points, style, availablePixels, measurer) {
        if (widestTrendLabel(points, style, measurer) <= availablePixels) style
        else {
            fun scaled(scale: Float) = style.copy(fontSize = style.fontSize * scale, lineHeight = style.lineHeight * scale)
            var low = .01f
            var high = 1f
            repeat(8) {
                val middle = (low + high) / 2f
                if (widestTrendLabel(points, scaled(middle), measurer) <= availablePixels) low = middle
                else high = middle
            }
            scaled(low)
        }
    }
}

@Composable
private fun TrendBar(point: TrendPoint, maximum: Long, selected: Boolean, modifier: Modifier,
    compactStyle: ComposeTextStyle? = null, onClick: () -> Unit) {
    val color = when {
        selected -> MaterialTheme.colorScheme.primary
        point.current -> MaterialTheme.colorScheme.primary.copy(alpha = .58f)
        else -> MaterialTheme.colorScheme.primary.copy(alpha = .28f)
    }
    Column(modifier.testTag("trend-point-${point.key}").clickable(onClick = onClick).semantics {
        contentDescription = "${point.fullLabel}，${formatDuration(point.seconds)}"
        this.selected = selected
    }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val valueStyle = (compactStyle ?: MaterialTheme.typography.labelMedium).copy(
            fontFeatureSettings = "tnum", fontWeight = FontWeight.Medium)
        val minLabelHeight = with(LocalDensity.current) { valueStyle.lineHeight.toDp() } + 1.dp
        val labelSpace = maxOf(with(LocalDensity.current) { 22.sp.toDp() }, minLabelHeight + 1.dp) + 4.dp
        Box(Modifier.height(88.dp + labelSpace).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(trendDuration(point.seconds), modifier = Modifier.fillMaxWidth().heightIn(min = minLabelHeight)
                    .testTag("trend-value-${point.key}"),
                    style = valueStyle, textAlign = TextAlign.Center, softWrap = false,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Box(Modifier.width(if (compactStyle == null) 20.dp else 16.dp)
                    .height((88f * point.seconds.toFloat() / maximum).coerceAtLeast(if (point.seconds > 0) 4f else 0f).dp)
                    .testTag("trend-column-${point.key}")
                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)).background(color))
            }
        }
        val axisStyle = compactStyle ?: MaterialTheme.typography.labelSmall
        ChartLabel(point.shortLabel, Modifier.fillMaxWidth()
            .heightIn(min = with(LocalDensity.current) { axisStyle.lineHeight.toDp() } + 1.dp)
            .testTag("trend-axis-${point.key}"), axisStyle)
    }
}

@Composable
private fun CompactHourBars(points: List<TrendPoint>, maximum: Long, selected: Int,
    onSelect: (Int) -> Unit, testTag: String, highlighted: Set<Int> = emptySet()) {
    Row(Modifier.fillMaxWidth().height(104.dp).testTag(testTag), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        points.forEachIndexed { index, point ->
            val color = when {
                index == selected || index in highlighted -> MaterialTheme.colorScheme.primary
                point.current -> MaterialTheme.colorScheme.primary.copy(alpha = .58f)
                else -> MaterialTheme.colorScheme.primary.copy(alpha = .24f)
            }
            Column(Modifier.weight(1f).fillMaxHeight().clickable { onSelect(index) }.semantics {
                contentDescription = "${point.fullLabel}，${formatDuration(point.seconds)}"
            }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.width(6.dp)
                        .height((80f * point.seconds.toFloat() / maximum).coerceAtLeast(if (point.seconds > 0) 3f else 0f).dp)
                        .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)).background(color))
                }
                if (index % 2 == 0) ChartLabel("$index", Modifier.requiredWidth(24.dp))
                else Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ChartLabel(value: String, modifier: Modifier = Modifier, style: ComposeTextStyle = MaterialTheme.typography.labelSmall) {
    Text(value, modifier, style = style,
        fontWeight = FontWeight.Normal, color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
}

@Composable
internal fun TaskDistribution(summary: StatisticsSummary, queryKey: Any = summary.range, onTaskRecords: (TaskFocusDistribution) -> Unit) {
    val base = summary.taskDistribution.filter { it.focusSeconds > 0 }
    val allocated = remember(base) { groupedFocusShareTenths(base.map { it.focusSeconds }) }
    val palette = focusRingPalette()
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    // Exact sector and legend colors are derived from the time-ranked source, never the selected sort.
    val visibleRingItems = base.take(5)
    val tintByKey = visibleRingItems.sortedBy { it.statisticsKey.orEmpty() }.mapIndexed { index, item ->
        item.statisticsKey to palette[index]
    }.toMap()
    val shareByKey = base.mapIndexed { index, item -> item.statisticsKey to allocated[index] }.toMap()
    val remainder = base.drop(5)
    val ringParts = visibleRingItems.map { item ->
        FocusRingPart(item.statisticsKey?.let { "task:$it" } ?: "free", item.title, item.focusSeconds, shareByKey.getValue(item.statisticsKey), tintByKey.getValue(item.statisticsKey))
    } + if (remainder.isNotEmpty()) listOf(FocusRingPart("other", "其他 ${remainder.size} 项",
        remainder.sumOf { it.focusSeconds }, remainder.sumOf { shareByKey.getValue(it.statisticsKey) }, neutral)) else emptyList()
    var selected by remember(queryKey) { mutableStateOf<TaskFocusDistribution?>(null) }
    val currentSelected = selected?.let { old -> base.firstOrNull { it.statisticsKey == old.statisticsKey } }
    LaunchedEffect(selected, currentSelected) {
        if (selected != null && currentSelected == null) selected = null
    }
    var showAll by rememberSaveable(summary.range.start.toString(), summary.range.endExclusive.toString()) { mutableStateOf(false) }
    val multiDay = summary.range.endExclusive > summary.range.start.plusDays(1)
    var byDays by rememberSaveable(summary.range.start.toString(), summary.range.endExclusive.toString()) { mutableStateOf(false) }
    val items = remember(base, byDays, multiDay) {
        if (multiDay && byDays) base.sortedWith(compareByDescending<TaskFocusDistribution> { it.activeDays }
            .thenByDescending { it.focusSeconds }.thenBy { it.title }) else base
    }
    val colors = MaterialTheme.colorScheme
    StatisticsSection("专注分布", "时长占比") {
        if (items.isEmpty()) EmptyChart("暂无待办分布")
        else {
            FocusShareRing(ringParts, queryKey)
            if (multiDay && items.size > 1) Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = !byDays, onClick = { byDays = false },
                    label = { Text("按时长") }, modifier = Modifier.testTag("task-rank-time"))
                FilterChip(selected = byDays, onClick = { byDays = true },
                    label = { Text("按天数") }, modifier = Modifier.testTag("task-rank-days"))
            }
            Column {
                items.take(5).forEachIndexed { i, item ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 26.dp), color = colors.outlineVariant)
                    DistributionRow(item, tintByKey[item.statisticsKey] ?: neutral, shareByKey.getValue(item.statisticsKey),
                        multiDay) { selected = item }
                }
                if (items.size > 5) {
                    val hidden = items.drop(5)
                    HorizontalDivider(Modifier.padding(start = 26.dp), color = colors.outlineVariant)
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!byDays) {
                            Box(Modifier.size(11.dp).background(neutral, CircleShape))
                            Spacer(Modifier.width(8.dp))
                        }
                        val caption = if (byDays) "未列出" else "其他"
                        Text("$caption ${hidden.size} 项 · ${focusShareLabel(hidden.sumOf { it.focusSeconds }, hidden.sumOf { shareByKey.getValue(it.statisticsKey) })}",
                            Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        TextButton(onClick = { showAll = true }) { Text("查看全部 ${items.size} 项") }
                    }
                }
            }
        }
    }
    if (showAll) AlertDialog(onDismissRequest = { showAll = false }, title = { Text("全部待办分布") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                itemsIndexed(items) { i, item ->
                    if (i > 0) HorizontalDivider(color = colors.outlineVariant)
                    DistributionRow(item, tintByKey[item.statisticsKey] ?: neutral, shareByKey.getValue(item.statisticsKey),
                        multiDay) { selected = item }
                }
            }
        }, confirmButton = { TextButton(onClick = { showAll = false }) { Text("关闭") } })
    currentSelected?.let { item ->
        val share = focusShareLabel(item.focusSeconds, shareByKey[item.statisticsKey] ?: 0)
        AlertDialog(onDismissRequest = { selected = null }, title = {
            Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(color = colors.surfaceVariant.copy(alpha = .45f), shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("专注时长", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        Text(compactDuration(item.focusSeconds), style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold)
                        Text("本期占比 $share", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SmallMetric("专注次数", "${item.sessions} 次", Modifier.weight(1f))
                    SmallMetric("投入天数", "${item.activeDays} 天", Modifier.weight(1f))
                }
                HorizontalDivider(color = colors.outlineVariant)
                SmallMetric("单次平均", compactDuration(item.focusSeconds / item.sessions.coerceAtLeast(1)), Modifier.fillMaxWidth())
            }
        }, confirmButton = {
            TextButton(onClick = { selected = null; showAll = false; onTaskRecords(item) }) { Text("查看该任务记录") }
        }, dismissButton = { TextButton(onClick = { selected = null }) { Text("关闭") } })
    }
}

@Composable
private fun DistributionRow(item: TaskFocusDistribution, tint: Color, tenths: Int, showDays: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().testTag("task-distribution-${item.statisticsKey ?: "free"}")
        .clickable(onClick = onClick).heightIn(min = 48.dp).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(11.dp).background(tint, CircleShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (showDays) Text("投入 ${item.activeDays} 天", style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(focusShareLabel(item.focusSeconds, tenths),
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold, color = colors.onSurface)
            Text(trendDuration(item.focusSeconds), style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = colors.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
internal fun FocusRhythm(summary: StatisticsSummary, insights: FocusInsights? = null) {
    val analysis = insights ?: remember(summary) { focusInsights(summary) }
    val values = remember(summary.hours) { summary.hours.map { it.focusSeconds } }
    val max = remember(values) { values.maxOrNull()?.coerceAtLeast(1) ?: 1 }
    val peakHour = remember(values) {
        if (values.all { it == 0L }) null else values.indices.maxByOrNull { values[it] }
    }
    var selectedHour by rememberSaveable(summary.range.start.toString(), summary.range.endExclusive.toString()) {
        mutableIntStateOf(-1)
    }
    var windowSelected by rememberSaveable(summary.range.start.toString(), summary.range.endExclusive.toString()) {
        mutableStateOf(false)
    }
    val points = remember(values) {
        values.mapIndexed { hour, seconds ->
            TrendPoint("rhythm-$hour", "$hour", "%02d:00 - %02d:00".format(hour, hour + 1), seconds, false)
        }
    }
    StatisticsSection("专注时间分布",
        if (summary.range.endExclusive == summary.range.start.plusDays(1)) "按实际覆盖时段" else "按钟点累计") {
        if (values.all { it == 0L }) EmptyChart("有记录后，这里会显示你的专注规律")
        else {
            val activeHour = selectedHour.takeIf { it in 0..23 } ?: peakHour ?: 0
            val window = analysis.bestWindow
            val highlight = if (windowSelected && window != null) setOf(window.startHour, window.nextHour) else emptySet()
            CompactHourBars(points, max, if (highlight.isEmpty()) activeHour else -1,
                { selectedHour = it; windowSelected = false }, "focus-rhythm-bars", highlight)
            Text(if (windowSelected && window != null) "${window.label} · ${compactDuration(window.seconds)}"
                else "%02d:00 - %02d:00 · %s".format(activeHour, activeHour + 1, compactDuration(values[activeHour])),
                modifier = Modifier.testTag("rhythm-selected-value"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            peakHour?.let {
                Text("专注最多：%02d:00 - %02d:00 · %s".format(it, it + 1, compactDuration(values[it])),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            window?.let {
                TextButton(onClick = { windowSelected = !windowSelected },
                    modifier = Modifier.fillMaxWidth().testTag("rhythm-best-window"),
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp)) {
                    Text("最集中两小时：${it.label} · ${trendDuration(it.seconds)}",
                        Modifier.fillMaxWidth(), textAlign = TextAlign.Start)
                }
            }
        }
    }
}

@Composable
private fun statisticsCardHeading() = MaterialTheme.typography.titleLarge.copy(
    fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold
)

@Composable
internal fun StatisticsSection(title: String, subtitle: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val layout = LocalTraceLayout.current
    TraceSurface(modifier) {
        Column(Modifier.padding(layout.sectionPadding), verticalArrangement =
            Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom) {
                Text(title, style = statisticsCardHeading(),
                    modifier = Modifier.weight(1f))
                subtitle?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 18.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            content()
        }
    }
}

@Composable
private fun SmallMetric(label: String, value: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun EmptyChart(message: String) {
    Box(Modifier.fillMaxWidth().height(96.dp)
        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f), MaterialTheme.shapes.medium),
        contentAlignment = Alignment.Center) {
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
