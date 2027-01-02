package com.focustrace

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.focustrace.data.datastore.ThemeMode
import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.data.local.entity.StatisticsRecord
import com.focustrace.statistics.*
import com.focustrace.ui.statistics.FocusHeatmap
import com.focustrace.ui.statistics.FocusCalendarTimeline
import com.focustrace.ui.components.LoadState
import org.junit.Assert.assertEquals
import com.focustrace.ui.theme.FocusTraceTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class FocusCalendarUiTest {
    @get:Rule val compose = createComposeRule()
    @Test fun hoursInsideAndDateBelowRemainSelectableInBothThemes() {
        val date = LocalDate.of(2024, 6, 12)
        val zone = ZoneId.systemDefault()
        val start = date.atTime(14, 0).atZone(zone).toInstant().toEpochMilli()
        val summary = summarizeStatistics(listOf(StatisticsRecord(FocusSessionEntity(
            id = 1, type = 1, startTime = start, endTime = start + 5400000,
            plannedSeconds = 0, focusSeconds = 5400, status = 4), emptyList())),
            statisticsRange(date, StatisticsPeriod.MONTH, zone))
        var mode by mutableStateOf(ThemeMode.LIGHT)
        var selected by mutableStateOf<LocalDate?>(null)
        compose.setContent { FocusTraceTheme(mode) {
            Box(Modifier.width(328.dp)) { FocusHeatmap(summary, selected) { selected = it } }
        } }
        for (theme in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            compose.runOnIdle { mode = theme }
            compose.onNodeWithTag("heat-day-$date").performClick().assertIsSelected()
            compose.onNodeWithText("少").assertDoesNotExist()
            compose.onNodeWithText("多").assertDoesNotExist()
            compose.onNodeWithText("点击日期切换到当天统计").assertDoesNotExist()
            val hours = compose.onNodeWithText("1.5h", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val day = compose.onNodeWithText("12", useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue("日期应在小时数下方", day.top > hours.bottom)
            val app = ApplicationProvider.getApplicationContext<android.content.Context>()
            java.io.File(app.getExternalFilesDir(null), "calendar-${theme.name.lowercase()}.png").outputStream().use {
                compose.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    @Test fun calendarAndTimelineShareCardAndFollowSelectedDay() {
        val date = LocalDate.of(2024, 6, 12)
        val zone = ZoneId.systemDefault()
        fun record(id: Long, day: LocalDate, hour: Int, source: String): StatisticsRecord {
            val start = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
            return StatisticsRecord(FocusSessionEntity(id = id, type = 1, startTime = start,
                endTime = start + 3600000, plannedSeconds = 0, focusSeconds = 3600,
                status = 4, source = source, taskTitleSnapshot = "记录$id"), emptyList())
        }
        val records = listOf(record(3, date, 8, "TIMER"), record(1, date, 12, "MANUAL"),
            record(2, date.plusDays(1), 9, "TIMER"))
        val month = summarizeStatistics(records, statisticsRange(date, StatisticsPeriod.MONTH, zone))
        var selected by mutableStateOf(date)
        var mode by mutableStateOf(ThemeMode.LIGHT)
        var added = 0
        var opened = 0
        var edited: Long? = null
        var reported: Long? = null
        compose.setContent { FocusTraceTheme(mode) {
            Column(Modifier.width(328.dp).verticalScroll(rememberScrollState())) {
                FocusCalendarTimeline(LoadState.Ready(month),
                    summarizeStatistics(records, statisticsRange(selected, StatisticsPeriod.DAY, zone)),
                    YearMonth.from(date), true, {}, selected, false, onSelectDay = { selected = it }, onRetry = {},
                    onAdd = { added++ }, onAll = { opened++ }, onEdit = { edited = it }, onReport = { reported = it })
            }
        } }
        val card = hasTestTag("calendar-timeline")
        compose.onNode(hasTestTag("focus-heatmap") and hasAnyAncestor(card)).assertExists()
        compose.onNode(hasTestTag("focus-timeline") and hasAnyAncestor(card)).assertExists()
        compose.onNodeWithText("专注记录").assertDoesNotExist()
        val divider = compose.onNodeWithTag("calendar-divider").getUnclippedBoundsInRoot()
        val track = compose.onNodeWithTag("focus-timeline").getUnclippedBoundsInRoot()
        assertTrue("时间轴必须从日历底部横线直接引出", kotlin.math.abs((track.top - divider.bottom).value) <= 1f)
        compose.onNodeWithTag("timeline-add").performScrollTo().assertHasClickAction().performClick()
        compose.onNodeWithTag("timeline-all").performScrollTo().assertHasClickAction().performClick()
        compose.onNodeWithTag("timeline-session-1").performScrollTo().performClick()
        val later = compose.onNodeWithTag("timeline-session-1").getUnclippedBoundsInRoot()
        val earlier = compose.onNodeWithTag("timeline-session-3").getUnclippedBoundsInRoot()
        assertTrue("时间轴必须按开始时间升序", earlier.top < later.top)
        compose.onNodeWithTag("timeline-session-3").performScrollTo().performClick()
        compose.onNodeWithTag("timeline-session-2").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, added); assertEquals(1, opened)
            assertEquals(1L, edited); assertEquals(3L, reported)
            mode = ThemeMode.DARK
        }
        compose.onNodeWithTag("heat-day-${date.plusDays(1)}").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("timeline-session-1").assertDoesNotExist()
        compose.onNodeWithTag("timeline-session-3").assertDoesNotExist()
        compose.onNodeWithTag("timeline-session-2").performScrollTo().assertIsDisplayed()
    }
    @Test fun monthButtonsAndSwipesNavigateAcrossYearsWithoutSelectingADay() {
        val january = YearMonth.of(2024, 1)
        val date = january.atDay(15)
        val zone = ZoneId.systemDefault()
        var month by mutableStateOf(january)
        var selected by mutableStateOf(date)
        compose.setContent { FocusTraceTheme(ThemeMode.LIGHT) {
            Column(Modifier.width(328.dp).verticalScroll(rememberScrollState())) {
                FocusCalendarTimeline(
                    LoadState.Ready(summarizeStatistics(emptyList(), statisticsRange(month.atDay(1), StatisticsPeriod.MONTH, zone))),
                    summarizeStatistics(emptyList(), statisticsRange(selected, StatisticsPeriod.DAY, zone)),
                    month, month < january, { month = month.plusMonths(it.toLong()) }, selected, false,
                    onSelectDay = { selected = it }, onRetry = {}, onAdd = {}, onAll = {}, onEdit = {}, onReport = {}
                )
            }
        } }
        compose.onNodeWithTag("calendar-next-month").assertIsNotEnabled()
        compose.onNodeWithTag("calendar-previous-month").performClick()
        compose.onNodeWithTag("calendar-month").assertTextEquals("2023 年 12 月")
        val december = LocalDate.of(2023, 12, 15)
        compose.onNodeWithTag("heat-day-$date").assertDoesNotExist()
        compose.onNodeWithTag("heat-day-$december").assertIsNotSelected()
        compose.runOnIdle { assertEquals(date, selected) }
        compose.onNodeWithTag("calendar-swipe").performScrollTo().performTouchInput { swipeRight() }
        compose.onNodeWithTag("calendar-month").assertTextEquals("2023 年 11 月")
        compose.onNodeWithTag("calendar-swipe").performScrollTo().performTouchInput { swipeLeft() }
        compose.onNodeWithTag("calendar-month").assertTextEquals("2023 年 12 月")
        compose.onNodeWithTag("heat-day-$december").performScrollTo().performClick().assertIsSelected()
        compose.runOnIdle { assertEquals(december, selected) }
        compose.onNodeWithTag("calendar-next-month").performScrollTo().performClick()
        compose.onNodeWithTag("calendar-month").assertTextEquals("2024 年 1 月")
        compose.onNodeWithTag("calendar-next-month").assertIsNotEnabled()
    }

    @Test fun monthAnimationKeepsGridHeightDuringLoadAndSlidesInFromCorrectSide() {
        val january = YearMonth.of(2024, 1)
        val december = january.minusMonths(1)
        val date = january.atDay(15)
        val zone = ZoneId.systemDefault()
        fun monthSummary(month: YearMonth) =
            summarizeStatistics(emptyList(), statisticsRange(month.atDay(1), StatisticsPeriod.MONTH, zone))
        var month by mutableStateOf(january)
        var calendar by mutableStateOf<LoadState<StatisticsSummary>>(LoadState.Ready(monthSummary(january)))
        var selected by mutableStateOf(date)
        compose.setContent { FocusTraceTheme(ThemeMode.LIGHT) {
            Column(Modifier.width(328.dp).verticalScroll(rememberScrollState())) {
                FocusCalendarTimeline(calendar,
                    summarizeStatistics(emptyList(), statisticsRange(selected, StatisticsPeriod.DAY, zone)),
                    month, month < january, {
                        month = month.plusMonths(it.toLong())
                        calendar = LoadState.Loading
                    }, selected, false, { selected = it }, {}, {}, {}, {}, {})
            }
        } }
        val gridHeight = compose.onNodeWithTag("calendar-swipe").getUnclippedBoundsInRoot().let { it.bottom - it.top }
        compose.onNodeWithTag("calendar-previous-month").performClick()
        compose.onNodeWithTag("calendar-month").assertTextEquals("2024 年 1 月")
        assertEquals(gridHeight, compose.onNodeWithTag("calendar-swipe").getUnclippedBoundsInRoot().let { it.bottom - it.top })
        compose.onAllNodes(hasTestTag("heat-day-$date") and isEnabled()).assertCountEquals(0)
        compose.runOnIdle { assertEquals(date, selected) }
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle { calendar = LoadState.Ready(monthSummary(december)) }
            compose.mainClock.advanceTimeBy(80)
            val newDay = "heat-day-${december.atDay(15)}"
            val movingX = compose.onNodeWithTag(newDay).getUnclippedBoundsInRoot().left
            compose.mainClock.advanceTimeBy(500)
            val settledX = compose.onNodeWithTag(newDay).getUnclippedBoundsInRoot().left
            assertTrue("上个月应由左侧滑入", movingX < settledX)
            compose.onNodeWithTag("calendar-month").assertTextEquals("2023 年 12 月")
        } finally { compose.mainClock.autoAdvance = true }
    }

}
