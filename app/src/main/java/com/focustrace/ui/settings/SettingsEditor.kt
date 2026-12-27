package com.focustrace.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.focustrace.data.datastore.*
import com.focustrace.R
import com.focustrace.ui.theme.SoftBlueBackdrop
import com.focustrace.ui.theme.TaskCardStyle
import com.focustrace.ui.theme.themeColors
import com.focustrace.ui.theme.traceLayout

/** The editor owns text, including temporarily invalid input. Only its explicit save writes settings. */
internal data class TimerSettingsDraft(
    val focus: String, val rest: String, val threshold: String,
    val autoBreak: Boolean, val autoFocus: Boolean, val sound: Boolean
) {
    val valid: Boolean get() = focus.toIntOrNull() in 1..1440 &&
        rest.toIntOrNull() in 1..1440 && threshold.toIntOrNull() in 0..86400

    fun saved(): ArrayList<String> = arrayListOf(focus, rest, threshold, autoBreak.toString(),
        autoFocus.toString(), sound.toString())

    companion object {
        fun from(settings: UserSettings) = TimerSettingsDraft(settings.pomodoroMinutes.toString(),
            settings.breakMinutes.toString(), settings.distractionThreshold.toString(),
            settings.autoStartBreak, settings.autoStartFocus, settings.soundEnabled)

        fun restore(values: List<String>?) = values?.takeIf { it.size == 6 }?.let {
            TimerSettingsDraft(it[0], it[1], it[2], it[3].toBoolean(), it[4].toBoolean(), it[5].toBoolean())
        }
    }
}

@Composable
internal fun SettingsEditor(draft: TimerSettingsDraft, theme: ThemeMode, busy: Boolean, error: String?,
    onDraftChange: (TimerSettingsDraft) -> Unit, onDismiss: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit, onSave: () -> Unit) {
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("编辑设置") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).testTag("settings-editor"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("默认番茄时长用于新建待办；时长与自动轮转设置从下次开始计时生效。", style = MaterialTheme.typography.bodySmall)
                NumberSetting("默认番茄分钟", draft.focus, 1..1440, busy) { onDraftChange(draft.copy(focus = it)) }
                NumberSetting("默认休息分钟", draft.rest, 1..1440, busy) { onDraftChange(draft.copy(rest = it)) }
                NumberSetting("分心阈值秒数", draft.threshold, 0..86400, busy) { onDraftChange(draft.copy(threshold = it)) }
                ToggleSetting("自动开始休息", draft.autoBreak, busy) { onDraftChange(draft.copy(autoBreak = it)) }
                ToggleSetting("自动开始下一轮", draft.autoFocus, busy) { onDraftChange(draft.copy(autoFocus = it)) }
                ToggleSetting("完成提示音", draft.sound, busy) { onDraftChange(draft.copy(sound = it)) }
                Text("外观", style = MaterialTheme.typography.titleMedium)
                ThemeOptions(theme, busy, onThemeChange)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button(enabled = draft.valid && !busy, onClick = onSave) {
            Text(if (busy) "保存中…" else "保存设置")
        } }, dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") } })
}

internal val ThemeMode.label: String
    get() = when (this) {
        ThemeMode.SYSTEM -> "跟随系统"
        ThemeMode.LIGHT -> "浅色"
        ThemeMode.DARK -> "深色"
        ThemeMode.WARM_JOURNAL -> "暖绿手账"
        ThemeMode.SOFT_BLUE -> "柔雾蓝"
        ThemeMode.INK_MINIMAL -> "墨白极简"
        ThemeMode.APRICOT_DAWN -> "晨曦杏色"
        ThemeMode.DEEP_SEA -> "深海夜读"
        ThemeMode.CELADON_MIST -> "青瓷山岚"
        ThemeMode.VIOLET_DUSK -> "暮紫夜读"
    }

@Composable
internal fun ThemePicker(selected: ThemeMode, busy: Boolean, error: String?,
    onSelect: (ThemeMode) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("主题") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ThemeOptions(selected, busy, onSelect)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("完成") } }
    )
}

@Composable
internal fun ThemeOptions(selected: ThemeMode, busy: Boolean, onSelect: (ThemeMode) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        // Use a two-column preview gallery only when titles and radio markers comfortably fit.
        val gallery = maxWidth >= 288.dp && LocalDensity.current.fontScale <= 1.15f
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (gallery) {
                ThemeMode.entries.chunked(2).forEach { modes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        modes.forEach { mode ->
                            ThemeOption(mode, selected == mode, busy, true, Modifier.weight(1f)) { onSelect(mode) }
                        }
                        if (modes.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                ThemeMode.entries.forEach { mode ->
                    ThemeOption(mode, selected == mode, busy, false, Modifier.fillMaxWidth()) { onSelect(mode) }
                }
            }
        }
    }
}

@Composable
private fun ThemeOption(mode: ThemeMode, selected: Boolean, busy: Boolean, gallery: Boolean,
    modifier: Modifier, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Surface(modifier.clip(shape).selectable(selected, enabled = !busy, role = Role.RadioButton, onClick = onSelect)
        .testTag("theme-${mode.name}"), shape = shape,
        color = if (selected) colors.primaryContainer else colors.surface,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant)) {
        if (gallery) Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ThemePreview(mode, Modifier.fillMaxWidth().height(78.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(mode.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                RadioButton(selected = selected, onClick = null, enabled = !busy)
            }
        } else Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemePreview(mode, Modifier.width(102.dp).height(78.dp))
            Text(mode.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            RadioButton(selected = selected, onClick = null, enabled = !busy)
        }
    }
}

/** Miniature of the real overview, task row and start action, using the selected theme's tokens. */
@Composable
private fun ThemePreview(mode: ThemeMode, modifier: Modifier) {
    val colors = themeColors(mode, isSystemInDarkTheme())
    val layout = traceLayout(mode)
    val card = RoundedCornerShape(layout.cardRadius * .46f)
    val action = RoundedCornerShape(layout.actionRadius * .46f)
    val cardBorder = if (layout.surfaceBorder || mode == ThemeMode.WARM_JOURNAL)
        BorderStroke(1.dp, colors.outlineVariant) else null
    val compact = layout.cardStyle == TaskCardStyle.COMPACT
    val bg = RoundedCornerShape(8.dp)
    Box(modifier.clip(bg).background(colors.background).border(1.dp, colors.outlineVariant, bg)
        .clearAndSetSemantics {}) {
        if (mode == ThemeMode.SOFT_BLUE) Box(Modifier.matchParentSize().background(SoftBlueBackdrop))
        Column(Modifier.fillMaxSize().padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.fillMaxWidth(.4f).height(5.dp).background(colors.onBackground, CircleShape))
                Box(Modifier.size(8.dp).background(colors.secondary, CircleShape))
            }
            Surface(Modifier.fillMaxWidth().height(23.dp), shape = card,
                color = if (layout.overviewTint) colors.primaryContainer else colors.surface,
                border = cardBorder) {
                Box {
                    if (mode == ThemeMode.CELADON_MIST) Image(painterResource(R.drawable.theme_celadon_mist), null,
                        Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
                    Column(Modifier.fillMaxSize().padding(horizontal = 5.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.SpaceBetween) {
                        Box(Modifier.fillMaxWidth(.42f).height(5.dp).background(
                            if (layout.overviewTint) colors.onPrimaryContainer else colors.onSurface, CircleShape))
                        Box(Modifier.fillMaxWidth().height(3.dp).background(colors.surfaceVariant, CircleShape)) {
                            Box(Modifier.fillMaxWidth(.58f).fillMaxHeight().background(colors.primary, CircleShape))
                        }
                    }
                }
            }
            Surface(Modifier.fillMaxWidth().weight(1f), shape = card, color = colors.surface, border = cardBorder) {
                Row(Modifier.fillMaxSize().padding(horizontal = 5.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(9.dp).border(1.dp, colors.outline, CircleShape))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(Modifier.fillMaxWidth().height(4.dp).background(colors.onSurface, CircleShape))
                        Box(Modifier.fillMaxWidth(.65f).height(3.dp).background(colors.onSurfaceVariant, CircleShape))
                    }
                    Surface(Modifier.size(17.dp), shape = action,
                        color = if (compact) colors.surface else colors.primaryContainer,
                        border = if (compact) BorderStroke(1.dp, colors.outlineVariant) else null) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(12.dp),
                                tint = if (compact) colors.primary else colors.onPrimaryContainer)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NumberSetting(label: String, value: String, range: IntRange, busy: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = { onChange(it.take(5)) }, label = { Text(label) },
        singleLine = true, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = value.toIntOrNull() !in range, supportingText = { Text("${range.first}–${range.last}") })
}
@Composable
private fun ToggleSetting(label: String, value: Boolean, busy: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange, enabled = !busy, modifier = Modifier.testTag(label))
    }
}
