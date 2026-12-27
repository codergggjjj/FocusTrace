package com.focustrace.statistics

import kotlin.math.floor

/** Allocate display tenths by largest remainder; geometry always uses true seconds. */
internal fun focusShareTenths(seconds: List<Long>, totalTenths: Int = 1000): List<Int> {
    val total = seconds.sumOf { it.coerceAtLeast(0).toDouble() }
    if (total <= 0.0 || totalTenths <= 0) return List(seconds.size) { 0 }
    val exact = seconds.map { it.coerceAtLeast(0) / total * totalTenths }
    val units = exact.map { floor(it).toInt() }.toMutableList()
    val remainder = (totalTenths - units.sum()).coerceIn(0, units.size)
    exact.indices.sortedWith(compareByDescending<Int> { exact[it] - units[it] }.thenBy { it })
        .take(remainder).forEach { units[it]++ }
    return units
}

/** Preserve one consistent displayed total for the five visible sectors and all members of Other. */
internal fun groupedFocusShareTenths(seconds: List<Long>, visibleCount: Int = 5): List<Int> {
    require(visibleCount > 0)
    if (seconds.size <= visibleCount) return focusShareTenths(seconds)
    val tail = seconds.drop(visibleCount)
    val grouped = focusShareTenths(seconds.take(visibleCount) + tail.sum())
    return grouped.dropLast(1) + focusShareTenths(tail, grouped.last())
}
internal fun focusShareLabel(seconds: Long, tenths: Int): String = when {
    seconds > 0L && tenths == 0 -> "<0.1%"
    tenths % 10 == 0 -> "${tenths / 10}%"
    else -> "${tenths / 10}.${tenths % 10}%"
}

/** Compute contiguous sweeps in true time proportions. Force the final boundary to 360°. */
internal fun focusShareAngles(seconds: List<Long>): List<Float> {
    val total = seconds.sumOf { it.coerceAtLeast(0).toDouble() }
    if (total <= 0) return List(seconds.size) { 0f }
    var accumulated = 0.0
    var previous = 0f
    return seconds.mapIndexed { index, value ->
        accumulated += value.coerceAtLeast(0)
        val next = if (index == seconds.lastIndex) 360f else (360.0 * accumulated / total).toFloat()
        (next - previous).coerceAtLeast(0f).also { previous = next }
    }
}
