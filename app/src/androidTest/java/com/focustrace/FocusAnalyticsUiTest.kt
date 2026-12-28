package com.focustrace

import androidx.compose.ui.test.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.focustrace.data.datastore.ThemeMode
import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.data.local.entity.TaskEntity
import com.focustrace.statistics.StatisticsPeriod
import com.focustrace.statistics.statisticsRange
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class FocusAnalyticsUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun capture(name: String) {
        compose.waitForIdle()
        if (InstrumentationRegistry.getArguments().getString("capturePolish") == "true") {
            val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("screencap -p /sdcard/Download/FocusTrace-insights-$name.png")
            android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
        }
    }

    @Test fun weeklyAnalysisAndTaskRankUseTheSelectedPeriod() {
        val container = ApplicationProvider.getApplicationContext<FocusTraceApplication>().container
        val db = container.database
        val settings = container.settingsRepository
        val original = runBlocking { settings.settings.first() }
        val taskIds = mutableListOf<Long>()
        val sessionIds = mutableListOf<Long>()
        val nonce = System.nanoTime()
        val zone = ZoneId.systemDefault()
        val currentWeek = statisticsRange(LocalDate.now(zone), StatisticsPeriod.WEEK, zone).start
        // An interrupted previous test can leave synthetic history. Choose an unused week
        // rather than deleting existing rows or assuming the entire database is empty.
        val weeksBack = runBlocking {
            (1L..52L).first { offset ->
                val range = statisticsRange(currentWeek.minusWeeks(offset), StatisticsPeriod.WEEK, zone)
                db.focusSessionDao().observeFocusSeconds(range.startMillis, range.endMillis, null).first() == 0L
            }
        }
        val week = currentWeek.minusWeeks(weeksBack)
        try {
            runBlocking {
                val names = listOf("Web 开发", "算法练习", "英语阅读")
                names.forEachIndexed { i, label ->
                    taskIds += db.taskDao().insert(TaskEntity(title = label, taskGroupId = "preview-$nonce-$i",
                        targetMinutes = 25, repeatType = if (i == 0) "LONG_TERM" else "NONE", timerType = 1,
                        createdAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis()))
                }
                suspend fun add(task: Int, day: Long, hour: Int, minute: Int, duration: Long, source: String = "TIMER") {
                    val start = week.plusDays(day).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
                    sessionIds += db.focusSessionDao().insert(FocusSessionEntity(taskId = taskIds[task],
                        taskGroupId = "preview-$nonce-$task", taskTitleSnapshot = names[task],
                        type = 1, plannedSeconds = 0, status = 4, source = source,
                        startTime = start, endTime = start + duration * 60_000, focusSeconds = duration * 60))
                }
                add(0, 0, 14, 0, 70)
                add(0, 2, 14, 30, 55, "MANUAL")
                add(0, 4, 14, 0, 35)
                add(1, 1, 9, 0, 90)
                add(1, 3, 9, 0, 50)
                add(2, 2, 18, 0, 15, "MANUAL")
                add(2, 4, 18, 0, 25)
                settings.update(original.copy(darkMode = ThemeMode.SOFT_BLUE))
            }
            compose.onAllNodesWithText("统计").onFirst().performClick()
            val list = compose.onNodeWithTag("statistics-list")
            list.performScrollToIndex(0)
            compose.onNodeWithTag("statistics-period-WEEK").performClick()
            repeat(weeksBack.toInt()) { compose.onNodeWithContentDescription("上一周").performClick() }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("学习 5/7 天").fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithText("长段投入 88%").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("长段投入 88%").assertExists()
            capture("week-overview")
            compose.onNodeWithText("更多指标").performClick()
            compose.onNodeWithText("查看长段记录").performScrollTo().performClick()
            compose.onNodeWithText("长段专注记录").assertExists()
            compose.onNodeWithText("5 条记录", substring = true).assertExists()
            compose.onNodeWithText("查看全部记录").performClick()
            compose.onNodeWithText("7 条记录", substring = true).assertExists()
            compose.onNodeWithText("关闭记录").performClick()
            list.performScrollToNode(hasTestTag("focus-share-ring"))
            compose.onNodeWithTag("focus-share-ring").assertIsDisplayed()
            compose.onNodeWithTag("focus-share-center-label").assertTextEquals("累计专注")
            compose.onNodeWithTag("focus-share-ring").performTouchInput {
                click(Offset(center.x + 3f, 12f))
            }
            compose.onNodeWithTag("focus-share-center-label").assertTextEquals("Web 开发")
            // A Room update on another task changes the distribution but must not clear this selection.
            val edited = runBlocking { requireNotNull(db.focusSessionDao().getSession(sessionIds[3])) }
            runBlocking { db.focusSessionDao().update(edited.copy(focusSeconds = edited.focusSeconds - 600)) }
            compose.waitUntil(5000) {
                compose.onAllNodes(hasTestTag("focus-share-ring") and hasContentDescription("算法练习 39.4%", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("focus-share-center-label").assertTextEquals("Web 开发")
            runBlocking { db.focusSessionDao().update(edited) }
            compose.waitUntil(5000) {
                compose.onAllNodes(hasTestTag("focus-share-ring") and hasContentDescription("算法练习 41.2%", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("focus-share-ring").performTouchInput {
                click(Offset(center.x + 3f, 12f))
            }
            compose.onNodeWithTag("focus-share-center-label").assertTextEquals("累计专注")
            list.performScrollToNode(hasTestTag("task-rank-days"))
            compose.onNodeWithTag("task-rank-days").performClick().assertIsSelected()
            compose.onAllNodesWithText("投入 3 天").onFirst().assertExists()
            capture("week-rank")
            compose.onNode(hasText("Web 开发") and hasText("投入 3 天") and hasClickAction()).performClick()
            compose.onNodeWithText("查看该任务记录").performClick()
            compose.onNodeWithText("Web 开发 · 专注记录").assertExists()
            compose.onNodeWithText("3 条记录", substring = true).assertExists()
            compose.onNodeWithText("关闭记录").performClick()
            list.performScrollToNode(hasTestTag("rhythm-tick-12"))
            compose.onNodeWithTag("rhythm-tick-12").performScrollTo().performClick()
            compose.onNodeWithTag("rhythm-tick-16").performClick()
            compose.onNodeWithTag("rhythm-range").assertTextContains("12:00 – 16:00")
            compose.onNodeWithTag("rhythm-selected-value").assertTextEquals("2 小时 40 分")
            capture("week-time")
            list.performScrollToNode(hasTestTag("calendar-timeline"))
            compose.onNodeWithTag("calendar-divider", useUnmergedTree = true).assertExists()
            capture("week-calendar")
        } finally {
            runBlocking {
                sessionIds.forEach { id -> db.focusSessionDao().getSession(id)?.let { db.focusSessionDao().delete(it) } }
                taskIds.forEach { id -> db.taskDao().getTask(id)?.let { db.taskDao().delete(it) } }
                settings.update(original)
            }
        }
    }
}
