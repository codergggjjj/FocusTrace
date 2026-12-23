package com.focustrace

import androidx.compose.material3.MaterialTheme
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
        compose.onNodeWithTag("rhythm-selected-value").assertTextEquals("14:00 - 15:00 · 1 小时 0 分")
        compose.onNodeWithContentDescription("15:00 - 16:00，", substring = true).performClick()
        compose.onNodeWithText("15:00 - 16:00 · 10 分钟").assertExists()
        compose.onNodeWithContentDescription("13:00 - 14:00，", substring = true).performClick()
        compose.onNodeWithText("13:00 - 14:00 · 30 分钟").assertExists()
        compose.onNodeWithText("专注最多：14:00 - 15:00 · 1 小时 0 分").assertExists()
        for (hour in listOf("10", "12", "14", "22")) {
            val label = compose.onNodeWithText(hour, useUnmergedTree = true)
            val bounds = label.getUnclippedBoundsInRoot()
            assertTrue("$hour 点的标签不应被压成一位", bounds.right - bounds.left >= 20.dp)
        }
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
}
