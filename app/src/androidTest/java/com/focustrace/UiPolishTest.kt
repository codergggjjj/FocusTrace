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
            compose.onNode(hasText(label) and hasClickAction()).performClick()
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

    @Test fun newAndManualDialogsRemainActionable() {
        val app = ApplicationProvider.getApplicationContext<FocusTraceApplication>()
        val settings = app.container.settingsRepository
        val original = runBlocking { settings.settings.first() }
        try {
            runBlocking { settings.update(original.copy(darkMode = ThemeMode.SOFT_BLUE)) }
            compose.onAllNodesWithText("待办").onFirst().performClick()
            compose.onNodeWithContentDescription("创建待办").performClick()
            compose.onNodeWithText("待办名称").performTextInput("算法练习")
            compose.onNodeWithText("保存").assertIsEnabled()
            // Hide IME for the full layout preview without submitting synthetic data.
            compose.runOnIdle { }
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("input keyevent 4").let { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use { fd -> fd.readBytes() } }
            compose.onNodeWithText("待办名称").assertExists()
            capture("new-task")
            compose.onNodeWithText("取消").performClick()
            compose.onAllNodesWithText("统计").onFirst().performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithText("查看专注记录").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("查看专注记录").performClick()
            compose.onNodeWithText("手动添加记录").performClick()
            compose.onNodeWithText("昨天").performClick()
            compose.onNodeWithText("45 分钟").performClick()
            compose.onNodeWithText("结束时间（自动计算）").assertExists()
            capture("manual-record")
            compose.onNodeWithText("取消").performClick()
            compose.onNodeWithText("关闭记录").performClick()
        } finally {
            runBlocking { settings.update(original) }
        }
    }

    @Test fun compactTaskListKeepsSeveralTasksAndActionsVisible() {
        val app = ApplicationProvider.getApplicationContext<FocusTraceApplication>()
        val db = app.container.database
        val repo = app.container.settingsRepository
        val original = runBlocking { repo.settings.first() }
        val taskIds = mutableListOf<Long>()
        try {
            runBlocking {
                val top = (db.taskDao().minimumPendingOrder() ?: 0L) - 10
                val names = listOf("算法练习", "Web 开发", "英语阅读", "计算机网络", "操作系统", "阅读 · 为重要的事情留出专注时间")
                names.forEachIndexed { i, title ->
                    taskIds += db.taskDao().insert(TaskEntity(title = title, targetMinutes = 25,
                        repeatType = if (i == 1) "LONG_TERM" else "NONE", timerType = if (i == 1) 1 else 0,
                        createdAt = System.currentTimeMillis(), updatedAt = 1, sortOrder = top + i))
                }
                repo.update(original.copy(darkMode = ThemeMode.SOFT_BLUE, dailyGoalMinutes = 360, weeklyGoalMinutes = 1200))
            }
            compose.onAllNodesWithText("待办").onFirst().performClick()
            val list = compose.onNodeWithTag("todo-list")
            list.performScrollToIndex(0)
            compose.waitUntil(5000) { compose.onAllNodesWithTag("start-task-${taskIds.first()}").fetchSemanticsNodes().isNotEmpty() }
            val configuration = app.resources.configuration
            val minimum = if (configuration.screenWidthDp >= 360 && configuration.fontScale <= 1.1f) 5 else 4
            taskIds.take(minimum).forEach { id ->
                compose.onNodeWithTag("start-task-$id").assertIsDisplayed().assertHasClickAction()
                compose.onNodeWithTag("task-detail-$id").assertIsDisplayed().assertHasClickAction()
                val start = compose.onNodeWithTag("start-task-$id").getUnclippedBoundsInRoot()
                val detail = compose.onNodeWithTag("task-detail-$id").getUnclippedBoundsInRoot()
                assertTrue((start.right - start.left).value >= 47f && (start.bottom - start.top).value >= 47f)
                assertTrue((detail.right - detail.left).value >= 47f && (detail.bottom - detail.top).value >= 47f)
                assertTrue(detail.right <= start.left)
            }
            compose.waitForIdle()
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            capture("compact-list")
            compose.onNodeWithTag("task-detail-${taskIds[1]}").performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithTag("task-study-total").fetchSemanticsNodes().isNotEmpty() }
        } finally {
            runBlocking {
                repo.update(original)
                taskIds.forEach { db.taskDao().getTask(it)?.let { task -> db.taskDao().delete(task) } }
            }
        }
    }

    @Test fun mainPagesKeepActionsInLightAndDarkThemes() {
        val app = ApplicationProvider.getApplicationContext<FocusTraceApplication>()
        val db = app.container.database
        val repo = app.container.settingsRepository
        val original = runBlocking { repo.settings.first() }
        val taskIds = mutableListOf<Long>()
        var sessionId: Long? = null
        val day = LocalDate.now()
        val zone = ZoneId.systemDefault()
        val baseline = runBlocking {
            app.container.statisticsRepository.focusSeconds(
                com.focustrace.statistics.statisticsRange(day, com.focustrace.statistics.StatisticsPeriod.DAY, zone)
            ).first()
        }
        val expectedToday = com.focustrace.ui.components.learningGoalDuration(baseline + 8100L)
        try {
            runBlocking {
                taskIds += db.taskDao().insert(TaskEntity(title = "学习操作系统", targetMinutes = 25, createdAt = System.currentTimeMillis(), updatedAt = 1))
                taskIds += db.taskDao().insert(TaskEntity(title = "阅读 · 为重要的事情留出专注时间", targetMinutes = 50, timerType = 1, createdAt = System.currentTimeMillis(), updatedAt = 1))
                val start = LocalDate.now().atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                sessionId = db.focusSessionDao().insert(FocusSessionEntity(taskId = taskIds.first(), type = 1, startTime = start,
                    endTime = start + 8100000, plannedSeconds = 0, focusSeconds = 8100, status = 4, source = "TIMER", taskTitleSnapshot = "学习操作系统"))
            }
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.SOFT_BLUE,
                ThemeMode.INK_MINIMAL, ThemeMode.APRICOT_DAWN, ThemeMode.DEEP_SEA,
                ThemeMode.CELADON_MIST, ThemeMode.VIOLET_DUSK)) {
                runBlocking { repo.update(original.copy(darkMode = mode, dailyGoalMinutes = 360, weeklyGoalMinutes = 1200)) }
                compose.onAllNodesWithText("待办").onFirst().performClick()
                compose.onNodeWithTag("todo-list").performScrollToIndex(0)
                compose.onNodeWithText("今日学习目标").assertIsDisplayed()
                compose.waitUntil(5_000) {
                    compose.onAllNodesWithText(expectedToday).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("home-daily-progress").assertTextEquals(expectedToday)
                compose.waitUntil(5_000) { compose.onAllNodesWithText("专注报告").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("专注报告").assertIsDisplayed()
                compose.onNodeWithTag("todo-filter-pending").assertIsSelected()
                compose.onNodeWithContentDescription("创建待办").assertIsDisplayed()
                // The compact overview keeps the first tasks actionable on the initial viewport.
                compose.onNodeWithTag("start-task-${taskIds.first()}").assertIsDisplayed()
                compose.onNodeWithTag("task-today-${taskIds.first()}", useUnmergedTree = true)
                    .assertTextEquals("今日 2 小时 15 分 · 1 次")
                capture("todo-${mode.name}")
                compose.onNodeWithText("学习操作系统").performClick()
                compose.onNodeWithText("添加专注记录").performScrollTo().assertIsDisplayed()
                compose.onNodeWithText("取消").performClick()
                compose.onAllNodesWithText("统计").onFirst().performClick()
                compose.onNodeWithTag("statistics-period-WEEK").performClick()
                compose.onNodeWithTag("statistics-period-WEEK").assertIsSelected()
                compose.onNodeWithTag("statistics-period-DAY").performClick()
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
                compose.onNodeWithTag("study-long-share").assertExists()
                compose.onNodeWithText("更多指标").performClick()
                compose.onNodeWithText("专注分析").assertExists()
                capture("analysis-${mode.name}")
                compose.onNodeWithText("关闭").performClick()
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
