package com.focustrace.ui.focus

import com.focustrace.focus.TimerInstant

internal fun focusTimerText(totalSeconds: Long): String {
    val seconds = totalSeconds.coerceAtLeast(0L)
    val hours = seconds / 3600
    val minutes = seconds / 60 % 60
    val remainder = seconds % 60
    return buildString {
        if (hours > 0) {
            append(hours.toString().padStart(2, '0'))
            append(':')
        }
        append(minutes.toString().padStart(2, '0'))
        append(':')
        append(remainder.toString().padStart(2, '0'))
    }
}

/** Pause is a display-only value; on the same boot prefer the persisted monotonic anchor. */
internal fun pauseDisplayMillis(anchor: TimerInstant, now: TimerInstant): Long {
    if (anchor.boot >= 0 && anchor.boot == now.boot && anchor.elapsed > 0 && now.elapsed >= anchor.elapsed)
        return now.elapsed - anchor.elapsed
    return if (anchor.wall > 0 && now.wall >= anchor.wall) now.wall - anchor.wall else 0
}
