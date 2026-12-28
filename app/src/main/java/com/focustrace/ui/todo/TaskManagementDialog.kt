package com.focustrace.ui.todo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.focustrace.data.local.entity.TaskEntity
import com.focustrace.data.repository.TaskRepeat
import com.focustrace.ui.components.TraceDialogTitle

@Composable
internal fun TaskManagementDialog(tasks: List<TaskEntity>, busy: Boolean,
    onEdit: (Long) -> Unit, onDelete: (Long) -> Unit, onDismiss: () -> Unit) {
    val (rules, others) = remember(tasks) {
        val visible = tasks.filterNot { it.archived }
        val templates = visible.filter { it.repeatParentId == null && TaskRepeat.isRecurring(it.repeatType) }
        val groups = TaskRepeat.groups(templates).map { group -> group.minBy { it.id } to group.size }
        groups to visible.filter { !it.completed && !TaskRepeat.isRecurring(it.repeatType) }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { TraceDialogTitle("管理任务", Icons.Outlined.Repeat) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp).testTag("manage-task-list")) {
                item(key = "repeat-heading") {
                    Text("重复待办", style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 4.dp))
                }
                if (rules.isEmpty()) item(key = "empty-rules") {
                    Text("暂无重复待办", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp))
                }
                items(rules, key = { "rule-${it.first.id}" }) { (task, count) ->
                    ManagementRow(task, TaskRepeat.label(task.repeatType) +
                        if (count > 1) " · $count 条同规则" else "", busy,
                        onEdit = { onEdit(task.id) }, onDelete = { onDelete(task.id) }, recurring = true)
                }
                if (others.isNotEmpty()) item(key = "other-heading") {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text("其他待办", style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 4.dp))
                }
                items(others, key = { "task-${it.id}" }) { task ->
                    ManagementRow(task, task.repeatDate?.let { "本次 · $it" } ?:
                        if (task.repeatType == TaskRepeat.LONG_TERM) "长期任务" else "单次待办", busy,
                        onEdit = { onEdit(task.id) }, onDelete = { onDelete(task.id) }, recurring = false)
                }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun ManagementRow(task: TaskEntity, detail: String, busy: Boolean,
    onEdit: () -> Unit, onDelete: () -> Unit, recurring: Boolean) {
    ListItem(
        headlineContent = { Text(task.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(detail, style = MaterialTheme.typography.bodySmall) },
        trailingContent = {
            IconButton(onClick = onDelete, enabled = !busy,
                modifier = Modifier.testTag(if (recurring) "manage-stop-repeat-${task.id}" else "manage-delete-${task.id}")) {
                Icon(Icons.Outlined.DeleteOutline,
                    contentDescription = if (recurring) "停止重复：${task.title}" else "删除：${task.title}",
                    tint = MaterialTheme.colorScheme.error)
            }
        },
        modifier = Modifier.clickable(enabled = !busy, onClick = onEdit)
    )
}

/** The rule and an individual occurrence have intentionally different deletion scopes. */
@Composable
internal fun TaskDeletionDialog(task: TaskEntity, repeatSource: TaskEntity?, busy: Boolean,
    onDeleteOnce: () -> Unit, onStopRepeat: () -> Unit, onDismiss: () -> Unit) {
    val recurring = repeatSource != null
    val occurrence = recurring && task.repeatParentId != null
    val deleteColors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (recurring) "删除重复待办？" else "删除待办？") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (recurring) "停止“${repeatSource!!.title}”的重复规则，将不再自动生成，并移除未完成副本。已完成待办及专注记录保留。"
                    else "将删除“${task.title}”，已有专注记录会保留。")
                if (occurrence) OutlinedButton(onClick = onDeleteOnce, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().testTag("delete-occurrence")) {
                    Text("仅删除本次待办")
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = if (recurring) onStopRepeat else onDeleteOnce,
                colors = deleteColors, modifier = Modifier.testTag(if (recurring) "stop-repeat-confirm" else "delete-task-confirm")) {
                Text(if (recurring) "停止重复" else "确认删除")
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") } }
    )
}
