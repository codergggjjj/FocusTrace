package com.focustrace.ui.statistics

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.focustrace.ui.components.TimePartDropdown

@Composable
internal fun ManualTimeSelector(hour: Int, minute: Int, enabled: Boolean, onChange: (Int, Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("开始时间", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TimePartDropdown(hour, 23, "小时", "时", "manual-start-hour", enabled,
                Modifier.weight(1f)) { onChange(it, minute) }
            TimePartDropdown(minute, 59, "分钟", "分", "manual-start-minute", enabled,
                Modifier.weight(1f)) { onChange(hour, it) }
        }
    }
}
