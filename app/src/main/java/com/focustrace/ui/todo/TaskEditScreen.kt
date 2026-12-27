package com.focustrace.ui.todo

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.focustrace.data.local.entity.TaskEntity
import com.focustrace.data.repository.TaskRepeat
import com.focustrace.ui.components.TraceDialogTitle

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun TaskEditScreen(task: TaskEntity?, busy: Boolean, defaultMinutes: Int,
    onDelete: () -> Unit, onDismiss: () -> Unit, onSave: (String, Int, Int, String, Int) -> Unit,
    onAddRecord: () -> Unit, onStudy: () -> Unit) {
    var title by rememberSaveable(task?.id) { mutableStateOf(task?.title ?: "") }
    var minutes by rememberSaveable(task?.id) { mutableStateOf(task?.targetMinutes?.toString() ?: defaultMinutes.toString()) }
    var timerType by rememberSaveable(task?.id) { mutableIntStateOf(task?.timerType ?: 0) }
    var repeatType by rememberSaveable(task?.id) { mutableStateOf(task?.repeatType ?: "NONE") }
    val duration = minutes.toIntOrNull()
    val rules = if (task?.repeatParentId != null) listOf("NONE", TaskRepeat.LONG_TERM)
        else listOf("NONE", TaskRepeat.LONG_TERM, "DAILY", "WEEKDAYS", "DAYS:")
    var goalInput by rememberSaveable(task?.id) { mutableStateOf(task?.studyGoalMinutes?.takeIf { it > 0 }?.toString().orEmpty()) }
    val goal = if (goalInput.isEmpty()) 0 else goalInput.toIntOrNull()?.takeIf { it > 0 }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = {
            TraceDialogTitle(if (task == null) "创建待办" else "编辑待办", if (task == null) Icons.Outlined.Add else Icons.Outlined.Edit)
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it.take(100) },
                    modifier = Modifier.fillMaxWidth(), label = { Text("待办名称") }, singleLine = true, enabled = !busy)

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("任务类型", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        rules.forEach { rule ->
                            FilterChip(selected = if (rule == "DAYS:") repeatType.startsWith(rule) else repeatType == rule,
                                onClick = { repeatType = rule }, enabled = !busy,
                                modifier = Modifier.testTag("repeat-$rule"),
                                label = { Text(when {
                                    rule == "NONE" -> if (task?.repeatParentId != null) "本次待办" else "单次"
                                    rule == "DAYS:" -> "指定星期"
                                    rule == "WEEKDAYS" -> "工作日"
                                    else -> TaskRepeat.label(rule)
                                }) })
                        }
                    }
                    if (repeatType.startsWith("DAYS:")) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            (1..7).forEach { day ->
                                val selected = day.toString() in repeatType.removePrefix("DAYS:")
                                FilterChip(selected = selected, enabled = !busy,
                                    onClick = {
                                        val values = repeatType.removePrefix("DAYS:").toCharArray().toMutableSet()
                                        if (selected) values.remove('0' + day) else values.add('0' + day)
                                        repeatType = "DAYS:" + values.sorted().joinToString("")
                                    }, modifier = Modifier.testTag("repeat-day-$day"),
                                    label = { Text("一二三四五六日"[day - 1].toString()) })
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("计时方式", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = timerType == 0, onClick = { timerType = 0 }, enabled = !busy,
                            modifier = Modifier.testTag("timer-type-pomodoro"), label = { Text("番茄钟") },
                            leadingIcon = { Icon(Icons.Outlined.Timer, null, Modifier.size(17.dp)) })
                        FilterChip(selected = timerType == 1, onClick = { timerType = 1 }, enabled = !busy,
                            modifier = Modifier.testTag("timer-type-stopwatch"), label = { Text("正向计时") },
                            leadingIcon = { Icon(Icons.Outlined.Schedule, null, Modifier.size(17.dp)) })
                    }
                }
                if (timerType == 0) OutlinedTextField(value = minutes, onValueChange = { minutes = it.take(5) },
                    modifier = Modifier.fillMaxWidth(), label = { Text("目标分钟数") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), enabled = !busy,
                    isError = duration == null || duration !in 1..1440,
                    supportingText = if (duration == null || duration !in 1..1440) {
                        { Text("请输入 1–1440 分钟") }
                    } else null)
                OutlinedTextField(value = goalInput, onValueChange = { goalInput = it.take(9) },
                    modifier = Modifier.fillMaxWidth().testTag("task-study-goal-input"), label = { Text("累计学习目标（分钟）") },
                    placeholder = { Text("选填") }, singleLine = true, enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = goal == null,
                    supportingText = if (goal == null) { { Text("请输入有效的正整数分钟数") } } else null)
                if (task != null) {
                    HorizontalDivider()
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onStudy, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.BarChart, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("学习详情")
                        }
                        TextButton(onClick = onAddRecord, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("添加专注记录")
                        }
                    }
                    TextButton(onClick = onDelete, enabled = !busy,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("delete-task-${task.id}"),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                        Text("删除待办")
                    }
                }
            }
        },
        confirmButton = { Button(enabled = !busy && goal != null && TaskRepeat.valid(repeatType) && title.isNotBlank() && (timerType == 1 || (duration != null && duration in 1..1440)),
            onClick = { goal?.let { onSave(title, duration?.takeIf { it in 1..1440 } ?: 25, timerType, repeatType, it) } }) { Text(if (busy) "保存中…" else "保存") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") } })
}
