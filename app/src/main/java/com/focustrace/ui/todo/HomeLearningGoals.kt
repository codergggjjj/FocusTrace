package com.focustrace.ui.todo

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focustrace.statistics.LearningGoalProgress
import com.focustrace.statistics.LearningGoalsSummary
import com.focustrace.statistics.StatisticsPeriod
import com.focustrace.ui.components.LoadState
import com.focustrace.ui.components.TraceSurface
import com.focustrace.ui.components.highlightMetricDigits
import com.focustrace.ui.components.learningGoalDuration
import com.focustrace.ui.theme.LocalWarmJournal
import java.time.LocalDate
import kotlinx.coroutines.launch

@Composable
internal fun HomeLearningGoals(
    state: LoadState<LearningGoalsSummary>,
    todayFocusSeconds: Long,
    visible: Boolean,
    onEdit: () -> Unit,
    claimCelebration: suspend (StatisticsPeriod, LocalDate, Int) -> Boolean
) {
    val colors = MaterialTheme.colorScheme
    val warm = LocalWarmJournal.current
    val goals = (state as? LoadState.Ready)?.value
    TraceSurface(Modifier.testTag("home-learning-goals"), shape = MaterialTheme.shapes.medium) {
        Column(if (warm) Modifier.warmGoalPaper() else Modifier) {
            val horizontalPadding = if (warm) 20.dp else 16.dp
            val dailyBackground = if (warm) Modifier else Modifier.background(colors.primaryContainer)
            Column(Modifier.fillMaxWidth().then(dailyBackground)
                .padding(start = horizontalPadding, end = horizontalPadding,
                    top = if (warm) 10.dp else 2.dp, bottom = if (warm) 19.dp else 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (warm) Box(Modifier.size(32.dp).background(colors.primaryContainer, CircleShape),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.TrackChanges, null, Modifier.size(18.dp), tint = colors.primary)
                    } else Icon(Icons.Outlined.TrackChanges, null, Modifier.size(18.dp), tint = colors.onPrimaryContainer)
                    Text("今日学习目标", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                        color = if (warm) colors.onSurface else colors.onPrimaryContainer)
                    TextButton(onClick = onEdit, enabled = goals != null,
                        colors = ButtonDefaults.textButtonColors(contentColor = if (warm) colors.onSurfaceVariant else colors.onPrimaryContainer)) {
                        Text("编辑目标")
                        if (warm) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(16.dp))
                    }
                }
                if (warm) Spacer(Modifier.height(8.dp))
                when (state) {
                    LoadState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    is LoadState.Error -> Text(state.message, style = MaterialTheme.typography.bodySmall, color = colors.error)
                    is LoadState.Ready -> {
                        val readyGoals = state.value
                        val daily = readyGoals.daily
                        val progress = if (daily.enabled) daily else daily.copy(focusSeconds = todayFocusSeconds)
                        key(readyGoals.today, daily.targetMinutes) {
                            HomeGoalRow("今日", "daily", progress, colors.primary,
                                if (warm) colors.surfaceVariant else colors.primary.copy(alpha = .20f),
                                visible, prominent = true) {
                                claimCelebration(StatisticsPeriod.DAY, readyGoals.today, daily.targetMinutes)
                            }
                        }
                    }
                }
            }
            if (goals != null) {
                if (warm) Canvas(Modifier.fillMaxWidth().padding(horizontal = horizontalPadding).height(1.dp)) {
                    drawLine(color = colors.outlineVariant, start = Offset(0f, center.y),
                        end = Offset(size.width, center.y), strokeWidth = size.height,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
                }
                Column(Modifier.fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = if (warm) 18.dp else 10.dp)) {
                    key(goals.weekStart, goals.weekly.targetMinutes) {
                        HomeGoalRow("本周", "weekly", goals.weekly, colors.secondary,
                            if (warm) colors.surfaceVariant else colors.secondaryContainer, visible) {
                            claimCelebration(StatisticsPeriod.WEEK, goals.weekStart, goals.weekly.targetMinutes)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeGoalRow(
    label: String,
    tag: String,
    progress: LearningGoalProgress,
    accent: Color,
    track: Color,
    visible: Boolean,
    prominent: Boolean = false,
    claimCelebration: suspend () -> Boolean
) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val warm = LocalWarmJournal.current
    var lastShownSeconds by rememberSaveable { mutableLongStateOf(progress.focusSeconds) }
    val fill = remember { Animatable(LearningGoalProgress(progress.targetMinutes, lastShownSeconds).fraction) }
    val numberScale = remember { Animatable(1f) }
    val sparkle = remember { Animatable(1f) }

    LaunchedEffect(visible, progress.focusSeconds) {
        if (!visible) return@LaunchedEffect
        val grew = progress.focusSeconds > lastShownSeconds
        lastShownSeconds = progress.focusSeconds
        launch { fill.animateTo(progress.fraction, tween(320)) }
        numberScale.snapTo(1f)
        if (grew && progress.enabled) {
            numberScale.animateTo(1f, keyframes {
                durationMillis = 300
                1.045f at 110
            })
        }
    }
    LaunchedEffect(visible, progress.reached) {
        sparkle.snapTo(1f)
        if (visible && progress.reached && claimCelebration()) {
            sparkle.snapTo(0f)
            sparkle.animateTo(1f, tween(640, easing = LinearEasing))
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(if (warm) 10.dp else 6.dp)) {
        if (prominent) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val formatted = learningGoalDuration(progress.focusSeconds)
                val duration = remember(formatted, warm, colors.onSurface) {
                    if (warm) highlightMetricDigits(formatted, SpanStyle(fontSize = 32.sp, color = colors.onSurface,
                        fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")) else AnnotatedString(formatted)
                }
                Text(duration,
                    Modifier.alignByBaseline().testTag("home-$tag-progress").graphicsLayer {
                        scaleX = numberScale.value
                        scaleY = numberScale.value
                    }, style = if (warm) typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 40.sp)
                    else typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                    color = if (warm) colors.onSurfaceVariant else colors.onPrimaryContainer)
                Text(if (progress.enabled) "/ ${learningGoalDuration(progress.targetSeconds)}" else "未设目标",
                    Modifier.alignByBaseline().then(if (progress.enabled) Modifier.testTag("home-$tag-target") else Modifier),
                    style = typography.bodySmall,
                    color = if (warm) colors.onSurfaceVariant else colors.onPrimaryContainer)
                if (progress.reached) GoalStatus("${label}达成", colors.onPrimaryContainer, Modifier.align(Alignment.CenterVertically)) { sparkle.value }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (progress.reached) GoalStatus("${label}达成", colors.tertiary) { sparkle.value }
                else if (warm) Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(6.dp).background(colors.secondary, CircleShape))
                    Text("本周累计", style = typography.labelLarge, color = colors.onSurfaceVariant)
                } else Text(label, style = typography.labelLarge, color = colors.onSurfaceVariant)
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.End)) {
                    if (progress.enabled) {
                        Text(learningGoalDuration(progress.focusSeconds),
                            Modifier.alignByBaseline().testTag("home-$tag-progress").graphicsLayer {
                                scaleX = numberScale.value
                                scaleY = numberScale.value
                            }, style = (if (warm) typography.titleMedium else typography.labelLarge)
                                .copy(fontFeatureSettings = "tnum"))
                        Text("/ ${learningGoalDuration(progress.targetSeconds)}",
                            Modifier.alignByBaseline().testTag("home-$tag-target"),
                            style = typography.bodySmall, color = colors.onSurfaceVariant)
                    } else {
                        Text("未设目标", style = typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
        if (progress.enabled) LinearProgressIndicator(
            progress = { fill.value },
            modifier = Modifier.fillMaxWidth().height(when {
                warm && prominent -> 8.dp
                prominent || warm -> 6.dp
                else -> 3.dp
            })
                .then(if (warm) Modifier.clip(CircleShape) else Modifier),
            color = if (!progress.reached) accent else if (warm) colors.primary else colors.tertiary,
            trackColor = track
        )
    }
}

private fun Modifier.warmGoalPaper() = drawWithCache {
    val paper = Brush.verticalGradient(listOf(Color.White, Color(0xFFF7F4EC)))
    val mint = Brush.radialGradient(listOf(Color(0xFFECFDF5), Color.Transparent),
        center = Offset(size.width * .86f, 0f), radius = size.width * .45f)
    onDrawBehind {
        drawRect(paper)
        drawRect(mint)
    }
}

@Composable
private fun GoalStatus(label: String, color: Color, modifier: Modifier = Modifier, phase: () -> Float) {
    val badge = if (LocalWarmJournal.current) Modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
        .padding(horizontal = 8.dp, vertical = 2.dp) else Modifier
    Row(modifier.then(badge).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box {
            Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = color)
            GoalSparkles(color, phase)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

@Composable
private fun GoalSparkles(color: Color, phase: () -> Float) {
    Canvas(Modifier.size(18.dp)) {
        val time = phase()
        if (time >= 1f) return@Canvas
        val alpha = (time * 6f).coerceAtMost(1f) * (1f - time)
        val quarter = size.width / 4
        val rise = 13.dp.toPx() * time
        for (index in 0..2) {
            val point = Offset(quarter * (index + 1) + (index - 1) * rise / 2, -rise + (index % 2) * quarter)
            val radius = (if (index == 1) 3.dp else 2.dp).toPx() * (1f - time / 2)
            drawLine(color, point - Offset(radius, 0f), point + Offset(radius, 0f), 1.dp.toPx(), alpha = alpha)
            drawLine(color, point - Offset(0f, radius), point + Offset(0f, radius), 1.dp.toPx(), alpha = alpha)
        }
    }
}
