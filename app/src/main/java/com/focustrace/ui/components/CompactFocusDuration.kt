package com.focustrace.ui.components

/** Compact chart/metric label. Full report times still use the second-precise formatter. */
internal fun compactFocusDuration(seconds: Long, showSubMinuteSeconds: Boolean = false): String {
    val safe = seconds.coerceAtLeast(0)
    val hours = safe / 3600
    val minutes = safe % 3600 / 60
    return when {
        hours > 0 && minutes > 0 -> "${hours}h${minutes.toString().padStart(2, '0')}"
        hours > 0 -> "${hours}h"
        showSubMinuteSeconds && safe in 1L..59L -> "${safe}s"
        else -> "${minutes}m"
    }
}
