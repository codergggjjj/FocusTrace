package com.focustrace.ui.statistics

import androidx.compose.foundation.background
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
import com.focustrace.ui.components.highlightMetricDigits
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

@Composable
internal fun StudyOverview(current: StatisticsSummary, previousFocusSeconds: Long,
    onRecords: () -> Unit, onDetails: () -> Unit, period: StatisticsPeriod? = null) {
    val totals = current.totals
    val comparison = remember(totals.focusSeconds, previousFocusSeconds) {
        when {
            totals.focusSeconds == 0L && previousFocusSeconds == 0L -> "本期还没有专注记录"
            previousFocusSeconds == 0L -> "上期暂无记录"
            else -> {
                val change = ((totals.focusSeconds - previousFocusSeconds) * 100.0 / previousFocusSeconds).roundToInt()
                "较上期 ${if (change >= 0) "+" else ""}$change%"
            }
        }
    }
    val averageSession = if (totals.sessions == 0) 0 else totals.focusSeconds / totals.sessions
    val colors = MaterialTheme.colorScheme
    val heading = when (period) {
        StatisticsPeriod.DAY -> "当日专注"
        StatisticsPeriod.WEEK -> "当周专注"
        StatisticsPeriod.MONTH -> "当月专注"
        StatisticsPeriod.YEAR -> "当年专注"
        null -> "本期专注"
    }
    val duration = remember(totals.focusSeconds, colors.primary) {
        highlightMetricDigits(compactDuration(totals.focusSeconds), SpanStyle(
            color = colors.primary, fontSize = 36.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"
        ))
    }
    TraceSurface {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(heading, style = statisticsCardHeading(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(duration,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 44.sp),
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.testTag("study-total").semantics {
                        contentDescription = "$heading：${formatDuration(totals.focusSeconds)}"
                    })
                Text(comparison, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OverviewNumber("${totals.sessions}", "专注次数", Modifier.weight(1f))
                OverviewNumber(compactDuration(averageSession), "单次平均", Modifier.weight(1f))
                OverviewNumber(totals.focusPercent?.let { "$it%" } ?: "—", "专注率", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onRecords, modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                    Text("查看专注记录")
                }
                TextButton(onClick = onDetails, modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                    Text("更多指标")
                }
            }
        }
    }
}

@Composable
private fun OverviewNumber(value: String, label: String, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val metric = remember(value, colors.onSurface) {
        highlightMetricDigits(value, SpanStyle(
            color = colors.onSurface, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"
        ))
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(metric, style = MaterialTheme.typography.bodySmall.copy(lineHeight = 26.sp),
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

private fun trendDuration(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = seconds % 3600 / 60
    return when {
        hours == 0L -> "${minutes}m"
        minutes == 0L -> "${hours}h"
        else -> "${hours}h${minutes.toString().padStart(2, '0')}"
    }
}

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
    onSelect: (Int) -> Unit, testTag: String) {
    Row(Modifier.fillMaxWidth().height(104.dp).testTag(testTag), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        points.forEachIndexed { index, point ->
            val color = when {
                index == selected -> MaterialTheme.colorScheme.primary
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
internal fun TaskDistribution(summary: StatisticsSummary) {
    val total = summary.totals.focusSeconds.coerceAtLeast(1)
    var selected by remember(summary.range.start) { mutableStateOf<TaskFocusDistribution?>(null) }
    var showAll by rememberSaveable(summary.range.start.toString(), summary.range.endExclusive.toString()) { mutableStateOf(false) }
    val items = summary.taskDistribution
    StatisticsSection("专注分布", "按待办") {
        if (items.isEmpty()) EmptyChart("暂无待办分布")
        else items.take(3).forEachIndexed { index, item ->
            DistributionRow(item, index, total) { selected = item }
        }
        if (items.size > 3) {
            TextButton(onClick = { showAll = true }, modifier = Modifier.align(Alignment.End)) {
                Text("查看全部 ${items.size} 项")
            }
        }
    }
    if (showAll) AlertDialog(onDismissRequest = { showAll = false }, title = { Text("全部待办分布") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                itemsIndexed(items) { index, item -> DistributionRow(item, index, total) { selected = item } }
            }
        }, confirmButton = { TextButton(onClick = { showAll = false }) { Text("关闭") } })
    selected?.let { item ->
        val ratio = item.focusSeconds.toDouble() / total
        AlertDialog(onDismissRequest = { selected = null }, title = {
            Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallMetric("专注时长", compactDuration(item.focusSeconds), Modifier.fillMaxWidth())
                SmallMetric("专注次数", "${item.sessions} 次", Modifier.fillMaxWidth())
                SmallMetric("时间占比", "${(ratio * 100).roundToInt()}%", Modifier.fillMaxWidth())
                SmallMetric("单次平均", compactDuration(item.focusSeconds / item.sessions.coerceAtLeast(1)), Modifier.fillMaxWidth())
            }
        }, confirmButton = { TextButton(onClick = { selected = null }) { Text("关闭") } })
    }
}

@Composable
private fun DistributionRow(item: TaskFocusDistribution, index: Int, total: Long, onClick: () -> Unit) {
    val ratio = (item.focusSeconds.toFloat() / total).coerceIn(0f, 1f)
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${(ratio * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
        }
        LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth().height(5.dp)
            .clip(RoundedCornerShape(3.dp)), color = if (index == 0) colors.primary else colors.secondary,
            trackColor = colors.surfaceVariant)
    }
}

@Composable
internal fun FocusRhythm(summary: StatisticsSummary) {
    val values = remember(summary.hours) { summary.hours.map { it.focusSeconds } }
    val max = remember(values) { values.maxOrNull()?.coerceAtLeast(1) ?: 1 }
    val peakHour = remember(values) {
        if (values.all { it == 0L }) null else values.indices.maxByOrNull { values[it] }
    }
    var selectedHour by rememberSaveable(summary.range.start.toString(), summary.range.endExclusive.toString()) {
        mutableIntStateOf(peakHour ?: 0)
    }
    val points = remember(values) {
        values.mapIndexed { hour, seconds ->
            TrendPoint("rhythm-$hour", "$hour", "%02d:00 - %02d:00".format(hour, hour + 1), seconds, false)
        }
    }
    StatisticsSection("专注时间分布", "按实际覆盖时段") {
        if (values.all { it == 0L }) EmptyChart("有记录后，这里会显示你的专注规律")
        else {
            val activeHour = selectedHour.coerceIn(0, 23)
            CompactHourBars(points, max, activeHour, { selectedHour = it }, "focus-rhythm-bars")
            Text("%02d:00 - %02d:00 · %s".format(activeHour, activeHour + 1, compactDuration(values[activeHour])),
                modifier = Modifier.testTag("rhythm-selected-value"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            peakHour?.let {
                Text("专注最多：%02d:00 - %02d:00 · %s".format(it, it + 1, compactDuration(values[it])),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun statisticsCardHeading() = MaterialTheme.typography.titleLarge.copy(
    fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold
)

@Composable
internal fun StatisticsSection(title: String, subtitle: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    TraceSurface(modifier) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
