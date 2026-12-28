package com.focustrace.ui.statistics

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focustrace.focus.formatDuration
import com.focustrace.statistics.StatisticsSummary
import com.focustrace.statistics.focusSecondsInHours
import com.focustrace.ui.components.highlightMetricDigits
import kotlin.math.roundToInt

private val clockLabels = (0..24).map { it.toString().padStart(2, '0') + ":00" }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FocusRhythm(summary: StatisticsSummary) {
    // A single tap immediately shows an hour. A second tap supplies the other
    // boundary. Keep the interval while comparing different dates or tasks.
    var first by rememberSaveable { mutableIntStateOf(-1) }
    var second by rememberSaveable { mutableIntStateOf(-1) }
    val allDay = first == -1
    val waitingForEnd = !allDay && second == -1
    val other = if (waitingForEnd) first else second
    val start = if (allDay) 0 else minOf(first, other, 23)
    val end = if (allDay) 24 else maxOf(first, other, start + 1)
    val multiDay = summary.range.endExclusive > summary.range.start.plusDays(1)
    val colors = MaterialTheme.colorScheme
    StatisticsSection("专注时间分布", if (multiDay) "按钟点累计" else null) {
        if (summary.hours.none { it.focusSeconds > 0 }) {
            EmptyChart("本期暂无专注记录")
            return@StatisticsSection
        }
        val seconds = summary.focusSecondsInHours(start, end)
        val duration = when {
            seconds in 1..59 -> "$seconds 秒"
            seconds >= 3600 && seconds % 3600 == 0L -> "${seconds / 3600} 小时"
            else -> compactDuration(seconds)
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${clockLabels[start]} – ${clockLabels[end]}",
                Modifier.align(Alignment.CenterVertically).padding(end = 8.dp)
                    .width(IntrinsicSize.Max).testTag("rhythm-range"),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                color = colors.onSurface)
            Text(highlightMetricDigits(duration, SpanStyle(color = colors.primary, fontSize = 26.sp,
                fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")),
                Modifier.align(Alignment.CenterVertically).width(IntrinsicSize.Max)
                    .testTag("rhythm-selected-value")
                    .semantics { contentDescription = "专注时长 ${formatDuration(seconds)}" },
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 32.sp))
        }
        HourBars(summary, start, end, allDay,
            onTap = { hour ->
                if (waitingForEnd) second = hour
                else {
                    first = hour
                    second = -1
                }
            },
            onDrag = { from, to ->
                first = from
                second = to
            })
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(when {
                waitingForEnd -> "再点一个钟点查看区间"
                allDay -> "点选小时，再点选区间"
                else -> "点选小时，或横滑选区间"
            }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                color = if (waitingForEnd) colors.primary else colors.onSurfaceVariant)
            TextButton(onClick = { first = -1; second = -1 }, enabled = !allDay,
                modifier = Modifier.testTag("rhythm-all-day"), contentPadding = PaddingValues(horizontal = 6.dp)) {
                Icon(Icons.Outlined.RestartAlt, null, Modifier.size(17.dp))
                Spacer(Modifier.width(3.dp))
                Text("全天")
            }
        }
    }
}

@Composable
private fun HourBars(summary: StatisticsSummary, start: Int, end: Int, allDay: Boolean,
    onTap: (Int) -> Unit, onDrag: (Int, Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val maximum = summary.hours.maxOf { it.focusSeconds }
    val dragRange by rememberUpdatedState(onDrag)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val step = when {
            maxWidth / 13 >= with(LocalDensity.current) { 17.sp.toDp() } -> 2
            maxWidth / 7 >= with(LocalDensity.current) { 17.sp.toDp() } -> 4
            else -> 6
        }
        // The tick centres are hour boundaries. Each bar sits between them.
        val inset = maxWidth / (24 / step + 1) / 2
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = inset).height(86.dp)
                .testTag("focus-rhythm-bars").pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                            change.consume()
                        } ?: return@awaitEachGesture
                        fun boundary(x: Float) = (x * 24 / size.width).roundToInt().coerceIn(0, 24)
                        val anchor = boundary(down.position.x)
                        dragRange(anchor, boundary(drag.position.x))
                        horizontalDrag(drag.id) { change ->
                            change.consume()
                            dragRange(anchor, boundary(change.position.x))
                        }
                    }
                }) {
                summary.hours.forEachIndexed { hour, totals ->
                    val active = hour in start until end
                    val selectedHour = active && !allDay
                    Box(Modifier.weight(1f).fillMaxHeight().testTag("rhythm-hour-$hour")
                        .clickable { onTap(hour) }
                        .semantics {
                            contentDescription = "${clockLabels[hour]} - ${clockLabels[hour + 1]}，${formatDuration(totals.focusSeconds)}"
                            selected = selectedHour
                        }.drawBehind {
                            if (selectedHour) drawRect(colors.primary.copy(alpha = .10f))
                            drawLine(if (selectedHour) colors.primary else colors.outlineVariant,
                                Offset(0f, size.height), Offset(size.width, size.height),
                                if (selectedHour) 2.dp.toPx() else 1.dp.toPx())
                        }, contentAlignment = Alignment.BottomCenter) {
                        if (totals.focusSeconds > 0) {
                            Box(Modifier.widthIn(max = 16.dp).fillMaxWidth(.6f)
                                .height((80f * totals.focusSeconds / maximum).coerceAtLeast(3f).dp)
                                .background(if (active) colors.primary else colors.primary.copy(alpha = .24f),
                                    RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth()) {
                for (hour in 0..24 step step) {
                    val endpoint = !allDay && (hour == start || hour == end)
                    Box(Modifier.weight(1f).heightIn(min = 40.dp).testTag("rhythm-tick-$hour")
                        .clickable { onTap(hour) }.semantics { contentDescription = "$hour 点" },
                        contentAlignment = Alignment.Center) {
                        Text("$hour", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp,
                                fontFeatureSettings = "tnum", letterSpacing = 0.sp),
                            fontWeight = if (endpoint) FontWeight.Bold else FontWeight.Medium,
                            color = if (endpoint) colors.primary else colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
