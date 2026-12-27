package com.focustrace.ui.todo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.data.repository.TaskRepeat
import com.focustrace.statistics.LearningGoalProgress
import com.focustrace.ui.components.learningGoalDuration
import com.focustrace.ui.components.compactFocusDuration
import com.focustrace.ui.components.LoadState
import com.focustrace.ui.components.TraceSurface
import com.focustrace.ui.components.DeleteFocusRecordButton
import com.focustrace.ui.components.DeleteFocusRecordDialog
import com.focustrace.ui.statistics.ManualRecordDialog
import java.time.Instant
import java.time.format.DateTimeFormatter

@Composable
fun TaskStudyScreen(viewModel: TaskStudyViewModel, onBack: () -> Unit, onReport: (Long) -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val busy by viewModel.saving.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val overlapWarning by viewModel.manualOverlap.collectAsStateWithLifecycle()
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val data = (state as? LoadState.Ready)?.value
    val sessions = data?.summary?.sessions
    val record = remember(editorOpen, editingId, sessions) {
        if (editorOpen) editingId?.let { id -> sessions?.firstOrNull { it.id == id } } else null
    }
    val deletingRecord = remember(deletingId, sessions) {
        deletingId?.let { id -> sessions?.firstOrNull { it.id == id } }
    }
    val zone = data?.summary?.trend?.range?.zone
    val formatter = remember(zone) {
        DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(zone ?: java.time.ZoneId.systemDefault())
    }
    val clockFormatter = remember(zone) {
        DateTimeFormatter.ofPattern("HH:mm").withZone(zone ?: java.time.ZoneId.systemDefault())
    }
    val openEditor: (Long?) -> Unit = { editingId = it; viewModel.clearError(); editorOpen = true }
    deletingRecord?.let { session ->
        DeleteFocusRecordDialog(session, busy, error, onDismiss = { deletingId = null },
            onConfirm = { viewModel.deleteRecord(session.id) { deletingId = null } })
    }
    if (editorOpen && data != null && (editingId == null || record != null)) {
        ManualRecordDialog(record, LoadState.Ready(data.tasks), busy, error,
            defaultTaskId = viewModel.taskId,
            overlapWarning = overlapWarning, onDismissOverlap = viewModel::clearManualOverlap,
            onDismiss = { editorOpen = false; viewModel.clearError() },
            onSave = { date, start, end, task, note, allowOverlap, clearAssociation ->
                viewModel.saveManual(editingId, date, start, end, task, note, allowOverlap, clearAssociation) { editorOpen = false }
            }, onDelete = { editingId?.let { viewModel.deleteManual(it) { editorOpen = false } } })
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回待办编辑") }
            Text("学习详情", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (data?.task != null) TextButton(onClick = { openEditor(null) }, enabled = !busy) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                Text("补录")
            }
        }
        LazyColumn(Modifier.fillMaxSize().testTag("task-study-list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (val value = state) {
                LoadState.Loading -> item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                is LoadState.Error -> item("error") {
                    Text(value.message)
                    TextButton(onClick = viewModel::retry) { Text("重试") }
                }
                is LoadState.Ready -> {
                    val current = value.value
                    val summary = current.summary
                    val task = current.task
                    if (task == null) {
                        item("missing") { Text("待办已删除，历史专注仍可在统计页查看。") }
                    } else {
                        item("overview", contentType = "overview") {
                            Text(task.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(when { task.repeatType == TaskRepeat.LONG_TERM -> "长期任务"; task.completed -> "已完成"; else -> "待完成" }, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(10.dp))
                            TraceSurface(shape = MaterialTheme.shapes.medium) {
                                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("累计学习", style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(learningGoalDuration(summary.focusSeconds), Modifier.testTag("task-study-total"),
                                        style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                                    if (task.studyGoalMinutes > 0) {
                                        val goal = LearningGoalProgress(task.studyGoalMinutes, summary.focusSeconds)
                                        LinearProgressIndicator(progress = { goal.fraction }, modifier = Modifier.fillMaxWidth())
                                        val status = if (goal.reached) "已达标" else "还差 ${learningGoalDuration(goal.remainingSeconds)}"
                                        Text("目标 ${learningGoalDuration(goal.targetSeconds)} · $status",
                                            style = MaterialTheme.typography.bodyMedium)
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        StudyMetric("专注次数", "${summary.sessions.size} 次", Modifier.weight(1f), "task-study-count")
                                        StudyMetric("学习天数", "${summary.focusedDays} 天", Modifier.weight(1f))
                                        StudyMetric("平均每次", compactFocusDuration(if (summary.sessions.isEmpty()) 0 else summary.focusSeconds / summary.sessions.size, showSubMinuteSeconds = true), Modifier.weight(1.3f))
                                    }
                                }
                            }
                        }
                        item("trend", contentType = "trend") {
                            TraceSurface {
                                Box(Modifier.padding(16.dp)) { TaskStudyTrend(current, viewModel::chooseDays) }
                            }
                        }
                        item("records-heading", contentType = "heading") {
                            Text("学习记录 · ${summary.sessions.size}", style = MaterialTheme.typography.titleMedium)
                        }
                        if (summary.sessions.isEmpty()) item("empty") {
                            Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("还没有学习记录", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                        summary.recordsByDay.forEach { (date, records) ->
                            item("day-$date", contentType = "date") {
                                Text(date.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            items(records, key = { "record-${it.id}" }, contentType = { "record" }) { session ->
                                TaskStudyRecord(session, summary.recordTitles[session.id], task.title, formatter, clockFormatter, !busy,
                                    onDelete = { deletingId = session.id; viewModel.clearError() },
                                    onClick = { if (session.source == "MANUAL") openEditor(session.id) else onReport(session.id) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudyMetric(label: String, value: String, modifier: Modifier, tag: String = "") {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(value, Modifier.testTag(tag), style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface)
        Text(label, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskStudyTrend(data: TaskStudyData, onChoose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val values = data.dailySeconds
    val range = data.summary.trend.range
    var selectedDay by rememberSaveable(data.days, range.start.toString()) { mutableStateOf<Long?>(null) }
    val index = selectedDay?.let { (it - range.start.toEpochDay()).toInt() }?.takeIf { it in values.indices }
        ?: data.bestDayIndex ?: values.lastIndex.coerceAtLeast(0)
    fun select(i: Int) { selectedDay = range.start.plusDays(i.toLong()).toEpochDay() }
    val width = if (data.days == 7) 5.dp else 2.dp
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("近期投入", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(7, 30).forEach { count ->
                FilterChip(selected = data.days == count, onClick = { onChoose(count) },
                    label = { Text("近 $count 天") }, modifier = Modifier.testTag("task-study-days-$count"))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(learningGoalDuration(data.recentSeconds), Modifier.testTag("task-study-recent-total"),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = colors.primary)
            Text("活跃 ${data.activeDays}/${data.days} 天",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.CenterVertically),
                color = colors.onSurfaceVariant)
        }
        if (data.bestSeconds <= 0L || values.isEmpty()) Box(Modifier.fillMaxWidth().height(76.dp),
            contentAlignment = Alignment.Center) {
            Text("这段时间暂无学习记录", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        } else {
            Row(Modifier.fillMaxWidth().height(90.dp).testTag("task-study-bars").semantics {
                contentDescription = "近期每天投入，" + values.mapIndexed { i, seconds ->
                    "${range.start.plusDays(i.toLong())} ${learningGoalDuration(seconds)}"
                }.joinToString("；")
            }.pointerInput(data.days, range.start, values) {
                detectTapGestures { point ->
                    if (size.width > 0) select((point.x / size.width * values.size).toInt().coerceIn(values.indices))
                }
            }, horizontalArrangement = Arrangement.spacedBy(width), verticalAlignment = Alignment.Bottom) {
                values.forEachIndexed { i, seconds ->
                    val fraction = (seconds.toDouble() / data.bestSeconds).toFloat().coerceIn(0f, 1f)
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                        if (fraction > 0f) Box(Modifier.fillMaxWidth(if (data.days == 7) .65f else 1f)
                            .fillMaxHeight(fraction).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                            .background(if (index == i) colors.primary else colors.primary.copy(alpha = .36f)))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${range.start.monthValue}/${range.start.dayOfMonth}", style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant)
                val end = range.endExclusive.minusDays(1)
                Text("${end.monthValue}/${end.dayOfMonth}", style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant)
            }
            val day = range.start.plusDays(index.toLong())
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { select(index - 1) }, enabled = index > 0) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "上一学习日")
                }
                Text((if (index == data.bestDayIndex) "最高日 · " else "") + "${day.monthValue}/${day.dayOfMonth} · ${compactFocusDuration(values[index], showSubMinuteSeconds = true)}",
                    Modifier.weight(1f).testTag("task-study-selected-day"), style = MaterialTheme.typography.bodySmall)
                IconButton(onClick = { select(index + 1) }, enabled = index < values.lastIndex) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "下一学习日")
                }
            }
        }
    }
}

@Composable
private fun TaskStudyRecord(session: FocusSessionEntity, displayTitle: String?, currentTitle: String, formatter: DateTimeFormatter, clockFormatter: DateTimeFormatter, enabled: Boolean,
    onDelete: () -> Unit, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val start = Instant.ofEpochMilli(session.startTime)
    val end = Instant.ofEpochMilli(requireNotNull(session.endTime))
    val sameDay = start.atZone(formatter.zone).toLocalDate() == end.atZone(formatter.zone).toLocalDate()
    val timeLabel = if (sameDay) "${clockFormatter.format(start)} – ${clockFormatter.format(end)}"
        else "${formatter.format(start)} – ${formatter.format(end)}"
    Column(Modifier.fillMaxWidth().testTag("task-study-record-${session.id}")
        .clickable(enabled = enabled, onClick = onClick).padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(timeLabel,
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(if (session.source == "MANUAL") "手动添加" else "计时记录",
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            Text(learningGoalDuration(session.focusSeconds), style = MaterialTheme.typography.titleSmall)
            DeleteFocusRecordButton(session, enabled, onDelete)
        }
        val label = displayTitle ?: session.taskTitleSnapshot
        if (!label.isNullOrBlank() && label != currentTitle) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        session.note?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        HorizontalDivider(color = colors.outlineVariant)
    }
}
