package com.focustrace.ui.statistics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.focustrace.ui.components.compactFocusDuration
import com.focustrace.statistics.focusShareAngles
import com.focustrace.statistics.focusShareLabel
import com.focustrace.ui.theme.LocalThemeMode
import com.focustrace.data.datastore.ThemeMode
import com.focustrace.ui.theme.LocalTraceLayout
import com.focustrace.ui.theme.LocalSoftBlue
import com.focustrace.ui.theme.LocalWarmJournal
import com.focustrace.ui.theme.TaskCardStyle
import kotlin.math.atan2
import kotlin.math.hypot

internal data class FocusRingPart(val key: String, val title: String, val seconds: Long, val tenths: Int, val color: Color)

@Composable
internal fun focusRingPalette(): List<Color> {
    val colors = MaterialTheme.colorScheme
    return when {
        LocalThemeMode.current == ThemeMode.CELADON_MIST ->
            listOf(colors.primary, Color(0xFF738648), Color(0xFFB37A4A), Color(0xFF597C9D), Color(0xFF916B90))
        LocalThemeMode.current == ThemeMode.VIOLET_DUSK ->
            listOf(colors.primary, colors.secondary, colors.tertiary, Color(0xFF86B9E9), Color(0xFFF0A6C8))
        LocalTraceLayout.current.cardStyle == TaskCardStyle.COMPACT ->
            listOf(Color(0xFF303B43), Color(0xFF626D74), Color(0xFF8A969A), Color(0xFFA9B3AF), Color(0xFF76695D))
        LocalTraceLayout.current.cardStyle == TaskCardStyle.NIGHT ->
            listOf(colors.primary, Color(0xFF77BFFF), Color(0xFFB39BFF), Color(0xFFFFBD72), Color(0xFFD4DFA2))
        LocalTraceLayout.current.cardStyle == TaskCardStyle.SOFT ->
            listOf(colors.primary, Color(0xFFB58526), Color(0xFF548873), Color(0xFF8E6A8F), Color(0xFF6889AA))
        LocalWarmJournal.current ->
            listOf(colors.primary, Color(0xFFA77635), Color(0xFF537D90), Color(0xFF926FA0), Color(0xFFB36E5D))
        LocalSoftBlue.current ->
            listOf(colors.primary, Color(0xFF478D83), Color(0xFF7C69AC), Color(0xFFBF8540), Color(0xFFB66C87))
        else -> listOf(colors.primary, colors.secondary, colors.tertiary,
            if (colors.surface.red < .5f) Color(0xFFFFBA76) else Color(0xFF9B6C31),
            if (colors.surface.red < .5f) Color(0xFF82D1AC) else Color(0xFF528163))
    }
}

/** The arc uses exact time; the matching text rows remain usable without precision tapping. */
@Composable
internal fun FocusShareRing(parts: List<FocusRingPart>, queryKey: Any, modifier: Modifier = Modifier) {
    if (parts.isEmpty() || parts.all { it.seconds <= 0 }) return
    val colors = MaterialTheme.colorScheme
    val angles = remember(parts) { focusShareAngles(parts.map { it.seconds }) }
    var selectedKey by remember(queryKey) { mutableStateOf<String?>(null) }
    val active = parts.firstOrNull { it.key == selectedKey }
    LaunchedEffect(parts.map { it.key }) {
        if (selectedKey != null && parts.none { it.key == selectedKey }) selectedKey = null
    }
    val total = parts.sumOf { it.seconds }
    val description = parts.joinToString("；") { "${it.title} ${focusShareLabel(it.seconds, it.tenths)}" }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(176.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().testTag("focus-share-ring").semantics {
                contentDescription = "专注时长占比：$description"
            }.pointerInput(parts, angles, queryKey) {
                detectTapGestures { position ->
                    val x = position.x - size.width / 2f
                    val y = position.y - size.height / 2f
                    val distance = hypot(x, y)
                    val radius = minOf(size.width, size.height) / 2f
                    if (distance !in (radius - 28.dp.toPx())..radius) return@detectTapGestures
                    val degrees = ((Math.toDegrees(atan2(y.toDouble(), x.toDouble())) + 450.0) % 360).toFloat()
                    var edge = 0f
                    val hit = angles.indexOfFirst { angle ->
                        val inside = degrees >= edge && degrees < edge + angle
                        edge += angle
                        inside
                    }
                    if (hit >= 0) {
                        val key = parts[hit].key
                        selectedKey = if (selectedKey == key) null else key
                    }
                }
            }) {
                val width = 25.dp.toPx()
                val diameter = minOf(size.width, size.height) - width
                var start = -90f
                angles.forEachIndexed { i, sweep ->
                    if (sweep > 0) drawArc(
                        color = parts[i].color.copy(alpha = if (active == null || active.key == parts[i].key) 1f else .36f),
                        startAngle = start, sweepAngle = sweep, useCenter = false,
                        topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f),
                        size = Size(diameter, diameter), style = Stroke(width, cap = StrokeCap.Butt))
                    start += sweep
                }
            }
            // Do not let the center label cover the ring or intercept slice taps.
            Column(Modifier.width(116.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(active?.title ?: "累计专注", Modifier.testTag("focus-share-center-label"),
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                val duration = compactFocusDuration(active?.seconds ?: total, showSubMinuteSeconds = true)
                val density = LocalDensity.current
                val width = with(density) { 116.dp.roundToPx() }
                val measurer = rememberTextMeasurer()
                val typography = MaterialTheme.typography
                val styles = listOf(typography.headlineSmall, typography.titleLarge, typography.titleMedium, typography.bodyMedium)
                    .map { it.copy(fontWeight = FontWeight.Bold) }
                val durationStyle = remember(duration, width, density, typography, measurer) {
                    styles.firstOrNull { style ->
                        !measurer.measure(AnnotatedString(duration), style = style,
                            maxLines = 1, softWrap = false, constraints = Constraints(maxWidth = width)).hasVisualOverflow
                    } ?: styles.last()
                }
                Text(duration, Modifier.testTag("focus-share-center-duration"), style = durationStyle,
                    maxLines = 1, textAlign = TextAlign.Center)
                if (active != null) Text(focusShareLabel(active.seconds, active.tenths),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}
