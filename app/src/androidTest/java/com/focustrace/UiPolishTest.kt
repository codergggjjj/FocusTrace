package com.focustrace

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.focustrace.data.datastore.ThemeMode
import com.focustrace.data.local.entity.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class UiPolishTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private fun capture(name: String) {
        compose.waitForIdle()
        if (InstrumentationRegistry.getArguments().getString("capturePolish") == "true") {
            val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("screencap -p /sdcard/Download/FocusTrace-polish-$name.png")
            android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
        }
    }

    @Test fun weekAndYearShowTrendWhileDayAndMonthShowOnlyClockDistribution() {
        compose.onAllNodesWithText("统计").onFirst().performClick()
        val list = compose.onNodeWithTag("statistics-list")
        fun choose(label: String) {
            list.performScrollToIndex(0)
            compose.onNodeWithText(label).performClick()
        }
        fun assertAbsent(matcher: SemanticsMatcher, label: String) {
            // Search the entire lazy grid rather than just the composed viewport.
            val missing = runCatching { list.performScrollToNode(matcher) }.exceptionOrNull()
            assertTrue("$label 不应显示：$missing", missing is AssertionError)
        }
        for ((period, hasTrend) in listOf("日" to false, "周" to true, "月" to false, "年" to true)) {
            choose(period)
            list.performScrollToNode(hasText("专注时间分布"))
            if (hasTrend) list.performScrollToNode(hasText("专注趋势"))
            else assertAbsent(hasText("专注趋势"), "$period 专注趋势")
        }
        assertAbsent(hasText("专注习惯"), "专注习惯")
        assertAbsent(hasTestTag("learning-goals-section"), "学习目标")
    }

    @Test fun mainPagesKeepActionsInLightAndDarkThemes() {
        val app = ApplicationProvider.getApplicationContext<FocusTraceApplication>()
        val db = app.container.database
        val repo = app.container.settingsRepository
        val original = runBlocking { repo.settings.first() }
        val taskIds = mutableListOf<Long>()
        var sessionId: Long? = null
        try {
            runBlocking {
                taskIds += db.taskDao().insert(TaskEntity(title = "学习操作系统", targetMinutes = 25, createdAt = System.currentTimeMillis(), updatedAt = 1))
                taskIds += db.taskDao().insert(TaskEntity(title = "阅读 · 为重要的事情留出专注时间", targetMinutes = 50, timerType = 1, createdAt = System.currentTimeMillis(), updatedAt = 1))
                val start = LocalDate.now().atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                sessionId = db.focusSessionDao().insert(FocusSessionEntity(taskId = taskIds.first(), type = 1, startTime = start,
                    endTime = start + 8100000, plannedSeconds = 0, focusSeconds = 8100, status = 4, source = "TIMER", taskTitleSnapshot = "学习操作系统"))
            }
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                runBlocking { repo.update(original.copy(darkMode = mode, dailyGoalMinutes = 360, weeklyGoalMinutes = 1200)) }
                compose.onAllNodesWithText("待办").onFirst().performClick()
                compose.onNodeWithTag("todo-list").performScrollToIndex(0)
                compose.onNodeWithText("今日学习目标").assertIsDisplayed()
                compose.onNodeWithTag("home-daily-progress").assertTextEquals("2 小时 15 分")
                compose.waitUntil(5_000) { compose.onAllNodesWithText("专注报告").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("专注报告").assertIsDisplayed()
                compose.onNodeWithTag("todo-filter-pending").assertIsSelected()
                compose.onNodeWithContentDescription("创建待办").assertIsDisplayed()
                // The compact overview keeps the first tasks actionable on the initial viewport.
                compose.onNodeWithTag("start-task-${taskIds.first()}").assertIsDisplayed()
                capture("todo-${mode.name}")
                compose.onNodeWithText("学习操作系统").performClick()
                compose.onNodeWithText("添加专注记录").performScrollTo().assertIsDisplayed()
                compose.onNodeWithText("取消").performClick()
                compose.onAllNodesWithText("统计").onFirst().performClick()
                compose.onNodeWithText("周").performClick()
                compose.onNodeWithText("周").assertIsSelected()
                compose.onNodeWithText("日").performClick()
                compose.onNodeWithTag("statistics-list").performScrollToIndex(0)
                compose.onNodeWithTag("statistics-filter-menu").performClick()
                compose.onNodeWithTag("statistics-filter-${taskIds.first()}").performClick()
                compose.waitUntil(5_000) { compose.onAllNodesWithText("2 小时 15 分").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("statistics-filter-menu").performClick()
                compose.onNodeWithTag("statistics-filter-${taskIds.last()}").performClick()
                compose.waitUntil(5_000) { compose.onAllNodesWithText("0 分钟").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("statistics-filter-menu").performClick()
                compose.onNodeWithTag("statistics-filter-all").performClick()
                capture("statistics-${mode.name}")
                compose.onNodeWithTag("statistics-range").performClick()
                compose.onNodeWithText("查看").assertIsEnabled()
                capture("datepicker-${mode.name}")
                compose.onNodeWithText("取消").performClick()
                compose.onAllNodesWithText("我的").onFirst().performClick()
                compose.onNodeWithTag("profile-自动开始休息").performScrollTo().assertExists()
                capture("settings-${mode.name}")
            }
            val before = runBlocking { repo.settings.first().autoStartBreak }
            compose.onNodeWithTag("profile-自动开始休息").performClick()
            compose.waitUntil(5000) { runBlocking { repo.settings.first().autoStartBreak != before } }
            compose.activityRule.scenario.recreate()
            assertEquals(!before, runBlocking { repo.settings.first().autoStartBreak })
        } finally {
            runBlocking {
                repo.update(original)
                sessionId?.let { db.focusSessionDao().getSession(it)?.let { s -> db.focusSessionDao().delete(s) } }
                taskIds.forEach { db.taskDao().getTask(it)?.let { t -> db.taskDao().delete(t) } }
            }
        }
    }
}
