package com.focustrace.ui.components

import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString

private val metricDigits = Regex("[0-9]+")

internal fun highlightMetricDigits(value: String, digitStyle: SpanStyle) = buildAnnotatedString {
    append(value)
    if (value == "—") addStyle(digitStyle, 0, value.length)
    metricDigits.findAll(value).forEach { addStyle(digitStyle, it.range.first, it.range.last + 1) }
}
