package com.focustrace.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.Alignment
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.focustrace.data.repository.BackupPreview
import com.focustrace.data.repository.SafetyBackup
import java.text.DateFormat
import java.util.Date

@Composable
fun BackupDialog(
    preview: BackupPreview?,
    busy: Boolean,
    message: String?,
    safetyBackups: List<SafetyBackup>,
    onSafetyBackup: (SafetyBackup) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onRestore: () -> Unit,
    onCancelImport: () -> Unit,
    onDismiss: () -> Unit,
    recoveryPending: Boolean = false,
    onCheckRecovery: () -> Unit = {},
    onExportSafety: (SafetyBackup) -> Unit = {}
) {
    AlertDialog(
        onDismissRequest = { if (!busy) { onCancelImport(); onDismiss() } },
        title = { Text(if (preview == null) "备份与恢复" else "确认恢复备份") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (preview == null) {
                    Text("把待办、专注记录、设置和自定义背景保存到你选择的文件。")
                    Button(onClick = onExport, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("backup-export")) {
                        Text("导出备份")
                    }
                    if (recoveryPending) OutlinedButton(onClick = onCheckRecovery, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("检查上次恢复状态") }
                    OutlinedButton(onClick = onImport, enabled = !busy && !recoveryPending, modifier = Modifier.fillMaxWidth().testTag("backup-import")) {
                        Text("从文件恢复")
                    }
                    if (safetyBackups.isNotEmpty()) {
                        Text("恢复前的安全备份", style = MaterialTheme.typography.titleSmall)
                        safetyBackups.forEach { copy ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                OutlinedButton(onClick = { onSafetyBackup(copy) }, enabled = !busy && !recoveryPending && copy.digest != null,
                                    modifier = Modifier.weight(1f).testTag("backup-safety-${copy.slot}")) {
                                    Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                                        .format(Date(copy.preview.createdAt)) + " · ${copy.preview.sessionCount} 条记录")
                                }
                                IconButton(onClick = { onExportSafety(copy) }, enabled = !busy && copy.digest != null,
                                    modifier = Modifier.size(48.dp).testTag("backup-safety-export-${copy.slot}")) {
                                    Icon(Icons.Outlined.FileDownload, "导出此安全备份")
                                }
                            }
                        }
                    }
                    Text("恢复会替换本机现有数据。恢复前自动在本机保留安全备份，最多保留两份。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text("备份时间：${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(preview.createdAt))}")
                    Text("${preview.taskCount} 个待办 · ${preview.sessionCount} 条专注记录 · ${preview.distractionCount} 条分心记录")
                    Text(if (preview.hasCustomBackground) "包含自定义背景图" else "无自定义背景图")
                    Text("确认后自动备份当前数据，再替换本机全部待办、专注记录和设置。",
                        color = MaterialTheme.colorScheme.error)
                    Button(onClick = onRestore, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("backup-restore")) {
                        Text("确认替换并恢复")
                    }
                }
                if (busy) Text("正在处理…", style = MaterialTheme.typography.bodySmall)
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        confirmButton = { TextButton(onClick = { onCancelImport(); onDismiss() }, enabled = !busy) { Text("关闭") } }
    )
}
