package com.focustrace.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.focustrace.data.repository.BackupRecoveryState
import java.text.DateFormat
import java.util.Date

private enum class RecoveryChoice { KEEP, RESTORE }

/** Opening or dismissing this dialog never changes user data. */
@Composable
internal fun BackupRecoveryDialog(state: BackupRecoveryState, busy: Boolean, message: String?,
    onKeep: (String) -> Unit, onRestore: (String) -> Unit, onRetry: () -> Unit, onDismiss: () -> Unit) {
    if (state !is BackupRecoveryState.Pending && state !is BackupRecoveryState.Malformed && state != BackupRecoveryState.ReadFailed) return
    val pending = state as? BackupRecoveryState.Pending
    val malformed = state as? BackupRecoveryState.Malformed
    val keepId = pending?.id ?: malformed?.token
    var choice by rememberSaveable(keepId) { mutableStateOf<RecoveryChoice?>(null) }
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = { Icon(Icons.Outlined.WarningAmber, null, tint = colors.error) },
        title = { Text(when {
            malformed != null -> "恢复凭据损坏"
            pending != null -> "上次恢复尚未确认"
            else -> "无法检查恢复状态"
        }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (choice == RecoveryChoice.KEEP) {
                    Text("保留当前数据库、设置和安全备份，仅清除这次恢复提示。")
                    if (malformed != null || pending?.sourceSlot != null)
                        Text("确认后未来的恢复可能轮换安全备份；请先在「备份与恢复」导出需保留的数据。")
                } else if (malformed != null) {
                    Text("无法识别上次恢复凭据，已禁用恢复。可先检查当前数据并导出安全备份。")
                    Button(onClick = { choice = RecoveryChoice.KEEP }, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().testTag("recovery-keep")) { Text("保留当前数据") }
                } else if (pending == null) {
                    Text("暂无法确认上次恢复结果。不会自动替换当前数据，可先查看或导出后重试。")
                } else if (choice == RecoveryChoice.RESTORE) {
                    Text("将恢复到意外退出前的安全备份，并为当前数据创建新的安全备份（可能轮换另一份）。")
                } else {
                    Text("恢复可能已经成功，也可能在提交前中断。请先检查当前数据。")
                    val checkpoint = pending.checkpoint?.preview
                    if (checkpoint != null) {
                        Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceVariant) {
                            Column(Modifier.fillMaxWidth().testTag("recovery-checkpoint").padding(12.dp)) {
                                Text("恢复前安全备份", style = MaterialTheme.typography.titleSmall)
                                Text(DateFormat.getDateTimeInstance().format(Date(checkpoint.createdAt)),
                                    style = MaterialTheme.typography.bodySmall)
                                Text("${checkpoint.taskCount} 个待办 · ${checkpoint.sessionCount} 条专注记录",
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    } else Text("恢复前的安全备份无法校验，已禁用恢复操作。", color = colors.error)
                    Button(onClick = { choice = RecoveryChoice.KEEP }, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().testTag("recovery-keep")) { Text("保留当前数据") }
                    if (pending.sourceSlot != null)
                        Text("两份安全备份均受保护。可先在「备份与恢复」分别导出，再确认保留当前数据。", color = colors.error)
                    OutlinedButton(onClick = { choice = RecoveryChoice.RESTORE }, enabled = !busy && checkpoint != null && pending.sourceSlot == null,
                        modifier = Modifier.fillMaxWidth().testTag("recovery-restore")) { Text("从安全备份恢复") }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                message?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            when {
                keepId == null -> TextButton(onClick = onRetry, enabled = !busy) { Text("重试") }
                choice != null -> Button(onClick = {
                    if (choice == RecoveryChoice.KEEP) onKeep(keepId)
                    else if (pending != null && pending.sourceSlot == null) onRestore(pending.id)
                }, enabled = !busy, modifier = Modifier.testTag("recovery-confirm")) { Text("确认") }
                else -> TextButton(onClick = onDismiss, enabled = !busy) { Text("检查当前数据") }
            }
        },
        dismissButton = {
            if (choice != null) TextButton(onClick = { choice = null }, enabled = !busy) { Text("返回") }
            else if (keepId == null) TextButton(onClick = onDismiss, enabled = !busy) { Text("关闭") }
        }
    )
}