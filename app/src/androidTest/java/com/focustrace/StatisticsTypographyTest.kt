package com.focustrace

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focustrace.data.datastore.ThemeMode
import com.focustrace.statistics.StatisticsPeriod
import com.focustrace.statistics.statisticsRange
import com.focustrace.statistics.summarizeStatistics
import com.focustrace.ui.statistics.StudyOverview
import com.focustrace.ui.theme.FocusTraceTheme
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class StatisticsTypographyTest {
    @get:Rule val compose = createComposeRule()

    @Test fun largeFontKeepsLongDurationVisibleWithOnlyItsDigitsEmphasized() {
        val range = statisticsRange(LocalDate.now(), StatisticsPeriod.YEAR, ZoneId.systemDefault())
        val empty = summarizeStatistics(emptyList(), range)
        val total = empty.copy(totals = empty.totals.copy(focusSeconds = 12_345 * 3600L + 25 * 60))
        compose.setContent {
            val screenDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(screenDensity.density, fontScale = 1.6f)) {
                FocusTraceTheme(ThemeMode.DARK) {
                    Box(Modifier.width(280.dp)) { StudyOverview(total, empty, {}, {}) }
                }
            }
        }

        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag("study-total").performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            it(results)
        }
        val layout = results.single()
        val text = layout.layoutInput.text
        assertEquals("12345 小时 25 分", text.text)
        assertEquals(listOf("12345", "25"), text.spanStyles
            .filter { it.item.fontSize == 36.sp }.map { text.text.substring(it.start, it.end) })
        assertFalse("The complete duration should fit by wrapping", layout.hasVisualOverflow)
    }
}
