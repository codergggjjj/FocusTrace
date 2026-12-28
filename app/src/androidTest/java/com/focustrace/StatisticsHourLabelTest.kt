package com.focustrace

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.data.local.entity.StatisticsRecord
import com.focustrace.statistics.StatisticsPeriod
import com.focustrace.statistics.statisticsRange
import com.focustrace.statistics.summarizeStatistics
import com.focustrace.ui.statistics.FocusRhythm
import com.focustrace.ui.statistics.StudyTrend
import com.focustrace.data.datastore.ThemeMode
import com.focustrace.ui.theme.FocusTraceTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class StatisticsHourLabelTest {
    @get:Rule val compose = createComposeRule()

    @Test fun twoDigitHoursHaveEnoughRoomForBothDigits() {
        val zone = ZoneId.systemDefault()
        val date = LocalDate.now(zone)
        val start = date.atTime(13, 30).atZone(zone).toInstant().toEpochMilli()
        val summary = summarizeStatistics(listOf(StatisticsRecord(FocusSessionEntity(
            id = 1, type = 1, startTime = start, endTime = start + 100 * 60_000,
            plannedSeconds = 0, focusSeconds = 100 * 60, status = 4), emptyList())),
            statisticsRange(date, StatisticsPeriod.DAY, zone))

        compose.setContent { MaterialTheme { FocusRhythm(summary) } }

        // This one real session overlaps 13:00, 14:00 and 15:00 for 30, 60 and 10 minutes.
        compose.onNodeWithContentDescription("14:00 - 15:00，", substring = true).performClick()
        compose.onNodeWithTag("rhythm-range").assertTextContains("14:00 – 15:00")
        compose.onNodeWithTag("rhythm-selected-value").assertTextEquals("1 小时")
        compose.onNodeWithContentDescription("13:00 - 14:00，", substring = true).performClick()
        compose.onNodeWithTag("rhythm-range").assertTextEquals("13:00 – 14:00")
        compose.onNodeWithTag("rhythm-selected-value").assertTextEquals("30 分钟")
        compose.onNodeWithContentDescription("15:00 - 16:00，", substring = true).performClick()
        compose.onNodeWithTag("rhythm-selected-value").assertTextEquals("10 分钟")
        compose.onNodeWithTag("rhythm-hour-13").performClick()
        compose.onNodeWithTag("rhythm-range").assertTextEquals("13:00 – 15:00")
        compose.onNodeWithTag("rhythm-selected-value").assertTextEquals("1 小时 30 分")
        compose.onNodeWithText("专注最多", substring = true).assertDoesNotExist()
        compose.onNodeWithText("最集中两小时", substring = true).assertDoesNotExist()
        for (hour in listOf("10", "12", "14", "22")) {
            val label = compose.onNodeWithText(hour, useUnmergedTree = true)
            val bounds = label.getUnclippedBoundsInRoot()
            assertTrue("$hour 点的标签不应被压成一位", bounds.right - bounds.left >= 20.dp)
        }
    }

    @Test fun dragEitherDirectionThenTapOneHourOrRestoreAllDay() {
        val date = LocalDate.of(2024, 6, 10)
        val zone = ZoneId.of("Asia/Shanghai")
        val start = date.atTime(11, 30).atZone(zone).toInstant().toEpochMilli()
        val summary = summarizeStatistics(listOf(StatisticsRecord(FocusSessionEntity(
            id = 1, type = 1, startTime = start, endTime = start + 300 * 60_000,
            plannedSeconds = 0, focusSeconds = 300 * 60, status = 4), emptyList())),
            statisticsRange(date, StatisticsPeriod.DAY, zone))
        val restore = StateRestorationTester(compose)
        restore.setContent { FocusTraceTheme(ThemeMode.SOFT_BLUE) { FocusRhythm(summary) } }
        compose.onNodeWithTag("rhythm-selected-value").assertTextEquals("5 小时")
        for ((first, last) in listOf(12 to 16, 16 to 12)) {
            compose.onNodeWithTag("focus-rhythm-bars").performTouchInput {
                swipe(Offset(width * first / 24f, center.y), Offset(width * last / 24f, center.y))
            }
            compose.onNodeWithTag("rhythm-range").assertTextContains("12:00 – 16:00")
            compose.onNodeWithTag("rhythm-selected-value").assertTextEquals("4 小时")
            compose.onNodeWithTag("rhythm-hour-12").assertIsSelected()
            compose.onNodeWithTag("rhythm-hour-15").assertIsSelected()
            compose.onNodeWithTag("rhythm-hour-16").assertIsNotSelected()
            restore.emulateSavedInstanceStateRestore()
            compose.onNodeWithTag("rhythm-range").assertTextContains("12:00 – 16:00")
            compose.onNodeWithTag("rhythm-hour-23").performClick()
            compose.onNodeWithTag("rhythm-range").assertTextContains("23:00 – 24:00")
            compose.onNodeWithTag("rhythm-selected-value").assertTextEquals("0 分钟")
            compose.onNodeWithTag("rhythm-all-day").performClick()
            compose.onNodeWithTag("rhythm-selected-value").assertTextEquals("5 小时")
        }
    }

    @Test fun twoTapsSelectClockBoundariesOnNarrowDarkScreen() {
        val date = LocalDate.of(2024, 6, 10)
        val zone = ZoneId.of("Asia/Shanghai")
        val start = date.atTime(13, 30).atZone(zone).toInstant().toEpochMilli()
        val summary = summarizeStatistics(listOf(StatisticsRecord(FocusSessionEntity(
            id = 1, type = 1, startTime = start, endTime = start + 100 * 60_000,
            plannedSeconds = 0, focusSeconds = 100 * 60, status = 4), emptyList())),
            statisticsRange(date, StatisticsPeriod.WEEK, zone))
        val restore = StateRestorationTester(compose)
        restore.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.4f)) {
                FocusTraceTheme(ThemeMode.DEEP_SEA) {
                    Box(Modifier.width(280.dp)) { FocusRhythm(summary) }
                }
            }
        }
        compose.onNodeWithTag("rhythm-tick-12").performClick()
        compose.onNodeWithTag("rhythm-range").assertTextEquals("12:00 – 13:00")
        compose.onNodeWithTag("rhythm-selected-value").assertTextEquals("0 分钟")
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("rhythm-tick-16").performClick()
        compose.onNodeWithTag("rhythm-range").assertTextEquals("12:00 – 16:00")
        compose.onNodeWithTag("rhythm-selected-value").assertTextEquals("1 小时 40 分")
        compose.onNodeWithText("选择时段").assertDoesNotExist()
        for (text in listOf("12:00 – 16:00", "1 小时 40 分", "12", "20")) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertTrue("$text 不能换行或截断，行数=${layout.lineCount}，尺寸=${layout.size}，" +
                "段落=${layout.multiParagraph.width}x${layout.multiParagraph.height}，约束=${layout.layoutInput.constraints}",
                !layout.hasVisualOverflow && layout.lineCount == 1)
        }
        compose.onNodeWithTag("rhythm-hour-15").performClick()
        compose.onNodeWithTag("rhythm-selected-value").assertTextEquals("10 分钟")
        compose.onNodeWithTag("rhythm-tick-24").performClick()
        compose.onNodeWithTag("rhythm-range").assertTextEquals("15:00 – 24:00")
        compose.onNodeWithTag("rhythm-selected-value").assertTextEquals("10 分钟")
    }

    @Test fun weeklyTrendUsesHoursAndTwoDigitMinutes() {
        val zone = ZoneId.systemDefault()
        val date = LocalDate.of(2024, 6, 10)
        val records = listOf(120L, 83L, 125L, 55L).mapIndexed { index, minutes ->
            val start = date.plusDays(index.toLong()).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
            StatisticsRecord(FocusSessionEntity(id = index + 1L, type = 1, startTime = start,
                endTime = start + minutes * 60_000, plannedSeconds = 0, focusSeconds = minutes * 60, status = 4), emptyList())
        }
        val summary = summarizeStatistics(records, statisticsRange(date, StatisticsPeriod.WEEK, zone))
        compose.setContent { MaterialTheme { StudyTrend(summary, StatisticsPeriod.WEEK) } }
        for ((index, label) in listOf("2h", "1h23", "2h05", "55m").withIndex()) {
            compose.onNodeWithContentDescription("${date.plusDays(index.toLong())}，", substring = true).performClick()
            val number = compose.onNodeWithText(label, useUnmergedTree = true).getUnclippedBoundsInRoot()
            val bar = compose.onNodeWithTag("trend-column-${date.plusDays(index.toLong())}", useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
            val gap = bar.top - number.bottom
            assertTrue("$label 应贴着对应柱顶显示，实际间距 $gap", gap >= 3.dp && gap <= 5.dp)
        }
        compose.onNodeWithTag("trend-selected-value").assertTextEquals("2024-06-13 · 55 分钟")
    }

    @Test fun weeklyTrendShowsEveryValueAndAllSevenDaysAtNarrowWidth() {
        val zone = ZoneId.systemDefault()
        val date = LocalDate.of(2024, 6, 10)
        val durations = listOf(120L, 83L, 125L, 55L, 0L, 725L, 7L)
        val records = durations.mapIndexedNotNull { index, minutes ->
            if (minutes == 0L) return@mapIndexedNotNull null
            val start = date.plusDays(index.toLong()).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
            StatisticsRecord(FocusSessionEntity(id = index + 1L, type = 1, startTime = start,
                endTime = start + minutes * 60_000, plannedSeconds = 0, focusSeconds = minutes * 60, status = 4), emptyList())
        }
        val summary = summarizeStatistics(records, statisticsRange(date, StatisticsPeriod.WEEK, zone))
        val fontScale = mutableStateOf(1f)
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale.value)) {
                MaterialTheme { Box(Modifier.width(280.dp)) { StudyTrend(summary, StatisticsPeriod.WEEK) } }
            }
        }
        for (scale in listOf(1f, 1.6f)) {
            compose.runOnIdle { fontScale.value = scale }
            val chart = compose.onNodeWithTag("trend-bars").getUnclippedBoundsInRoot()
            var previousRight = chart.left
            // Check all labels before touching any bar: no hidden Sunday or clipped text.
            for ((index, expected) in listOf("2h", "1h23", "2h05", "55m", "0m", "12h05", "7m").withIndex()) {
                val day = date.plusDays(index.toLong()).toString()
                val column = compose.onNodeWithTag("trend-point-$day").assertIsDisplayed().getUnclippedBoundsInRoot()
                assertTrue("$day 应完整位于图表内", column.left >= chart.left && column.right <= chart.right)
                assertTrue("各列不应重叠", column.left >= previousRight)
                previousRight = column.right
                val label = compose.onNodeWithTag("trend-value-$day", useUnmergedTree = true)
                    .assertIsDisplayed().assertTextEquals(expected)
                val bounds = label.getUnclippedBoundsInRoot()
                assertTrue("$expected 应完整位于其所在列", bounds.left >= column.left && bounds.right <= column.right)
                val layouts = mutableListOf<TextLayoutResult>()
                label.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.single()
                assertTrue("$expected 不应截断，fontScale=$scale，列=$column，" +
                    "overflowWidth=${layout.didOverflowWidth}，overflowHeight=${layout.didOverflowHeight}，" +
                    "size=${layout.size}，constraints=${layout.layoutInput.constraints}，" +
                    "paragraph=${layout.multiParagraph.width}x${layout.multiParagraph.height}，" +
                    "style=${layout.layoutInput.style.fontSize}/${layout.layoutInput.style.lineHeight}",
                    !layout.hasVisualOverflow)
                val axisLayouts = mutableListOf<TextLayoutResult>()
                compose.onNodeWithTag("trend-axis-$day", useUnmergedTree = true)
                    .assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(axisLayouts) }
                val axisLayout = axisLayouts.single()
                assertTrue("$day 的星期标签必须完整，fontScale=$scale，列=$column，" +
                    "overflowWidth=${axisLayout.didOverflowWidth}，overflowHeight=${axisLayout.didOverflowHeight}，" +
                    "size=${axisLayout.size}，constraints=${axisLayout.layoutInput.constraints}，" +
                    "paragraph=${axisLayout.multiParagraph.width}x${axisLayout.multiParagraph.height}，" +
                    "style=${axisLayout.layoutInput.style.fontSize}/${axisLayout.layoutInput.style.lineHeight}",
                    !axisLayout.hasVisualOverflow)
            }
        }
        compose.onNodeWithTag("trend-point-${date.plusDays(6)}").performClick().assertIsSelected()
        compose.onNodeWithTag("trend-point-$date").assertIsNotSelected()
        compose.onNodeWithTag("trend-selected-value").assertTextEquals("2024-06-16 · 7 分钟")
        compose.onNodeWithTag("trend-value-$date", useUnmergedTree = true).assertIsDisplayed().assertTextEquals("2h")
    }
}
