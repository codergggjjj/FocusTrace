package com.focustrace.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimePartDropdown(
    value: Int,
    maxValue: Int,
    label: String,
    unit: String,
    tag: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val isOpen = expanded && enabled
    val density = LocalDensity.current
    val scroll = key(value) {
        rememberScrollState(initial = with(density) { (48.dp * (value - 2).coerceAtLeast(0)).roundToPx() })
    }
    ExposedDropdownMenuBox(expanded = isOpen,
        onExpandedChange = { if (enabled) expanded = it }, modifier = modifier) {
        OutlinedTextField(value = value.toString().padStart(2, '0'), onValueChange = {},
            readOnly = true, enabled = enabled, singleLine = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(isOpen) },
            modifier = Modifier.menuAnchor().fillMaxWidth().testTag(tag))
        ExposedDropdownMenu(expanded = isOpen, onDismissRequest = { expanded = false },
            scrollState = scroll, modifier = Modifier.heightIn(max = 288.dp)) {
            for (option in 0..maxValue) {
                key(option) {
                    DropdownMenuItem(text = { Text(option.toString().padStart(2, '0') + " " + unit) },
                        onClick = { expanded = false; onSelect(option) },
                        trailingIcon = {
                            if (option == value) Icon(Icons.Outlined.Check, contentDescription = "已选择",
                                tint = MaterialTheme.colorScheme.primary)
                        }, modifier = Modifier.heightIn(min = 48.dp).testTag("$tag-option-$option"))
                }
            }
        }
    }
}
