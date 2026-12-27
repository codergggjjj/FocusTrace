package com.focustrace

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.data.datastore.ThemeMode
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LearningGoalsUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun homeEditsBothGoalsAndShowsActualDurationAfterReachingThem() {
        val app = ApplicationProvider.getApplicationContext<FocusTraceApplication>()
        val container = app.container
        val original = runBlocking { container.settingsRepository.settings.first() }
        val zone = ZoneId.systemDefault()
        val day = LocalDate.now(zone)
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val before = runBlocking { container.statisticsRepository.learningGoals(day, zone, 1, 1).first() }
        val daily = (before.daily.focusSeconds / 60 + 10).toInt()
        val weekly = (before.weekly.focusSeconds / 60 + 20).toInt()
        val dao = container.database.focusSessionDao()
        var recordId: Long? = null
        try {
            runBlocking { container.settingsRepository.setLearningGoals(0, 0) }
            compose.onNodeWithTag("todo-list").performScrollToNode(hasText("编辑目标"))
            compose.onNodeWithText("编辑目标").performClick()
            compose.onNodeWithTag("goal-daily-enabled").performClick()
            chooseDuration("daily", daily)
            compose.onNodeWithTag("goal-weekly-enabled").performScrollTo().performClick()
            chooseDuration("weekly", weekly)
            compose.onNodeWithText("保存目标").performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithTag("home-daily-target").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("今日达成").assertDoesNotExist()
            recordId = runBlocking { dao.insert(FocusSessionEntity(
                type = 1, startTime = start, endTime = start + 1_800_000, plannedSeconds = 0,
                focusSeconds = 1800, status = 4, source = "MANUAL")) }
            compose.waitUntil(5000) { compose.onAllNodesWithText("本周达成").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("今日达成").assertExists()
            val expected = com.focustrace.ui.components.learningGoalDuration(before.daily.focusSeconds + 1800)
            compose.onNodeWithTag("home-daily-progress").assertTextEquals(expected)
            compose.activityRule.scenario.recreate()
            compose.onNodeWithTag("todo-list").performScrollToNode(hasText("编辑目标"))
            compose.onNodeWithText("今日达成").assertExists()
            compose.onNodeWithText("本周达成").assertExists()
        } finally {
            runBlocking {
                container.settingsRepository.setLearningGoals(original.dailyGoalMinutes, original.weeklyGoalMinutes)
                recordId?.let { dao.getSession(it) }?.let { dao.delete(it) }
            }
        }
    }

    @Test fun goalsCanBeConfiguredRestoredAndUpdatedWhenARecordIsDeleted() {
        val app = ApplicationProvider.getApplicationContext<FocusTraceApplication>()
        val container = app.container
        val original = runBlocking { container.settingsRepository.settings.first() }
        runBlocking { container.settingsRepository.setLearningGoals(0, 0) }
        val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val recordId = runBlocking { container.database.focusSessionDao().insert(FocusSessionEntity(
            type = 1, startTime = start, endTime = start + 1800000, plannedSeconds = 0,
            focusSeconds = 1800, source = "MANUAL", status = 4)) }
        try {
            compose.onNodeWithText("我的").performClick()
            compose.onNodeWithText("学习目标").performScrollTo().performClick()
            compose.onNodeWithTag("goal-daily-enabled").performClick()
            chooseDuration("daily", 0)
            compose.onNodeWithText("保存目标").assertIsNotEnabled()
            chooseDuration("daily", 150)
            selectPart("daily", "hour", 24)
            compose.onNodeWithTag("goal-daily-minute").assertTextContains("00").assertIsNotEnabled()
            chooseDuration("daily", 150)
            compose.onNodeWithTag("goal-weekly-enabled").performScrollTo().performClick()
            chooseDuration("weekly", 1215)
            compose.activityRule.scenario.recreate()
            compose.onNodeWithTag("goal-weekly-hour").assertTextContains("20")
            compose.onNodeWithTag("goal-weekly-minute").assertTextContains("15")
            compose.onNodeWithText("保存目标").performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithTag("learning-goals-editor").fetchSemanticsNodes().isEmpty() }
            fun openHomeGoals() {
                compose.onNodeWithText("待办").performClick()
                compose.onNodeWithTag("todo-list").performScrollToNode(hasTestTag("home-learning-goals"))
            }
            openHomeGoals()
            compose.onNodeWithTag("home-daily-target").assertTextEquals("/ 2 小时 30 分")
            compose.onNodeWithTag("home-weekly-target").assertTextEquals("/ 20 小时 15 分")
            fun progressText() = compose.onNodeWithTag("home-daily-progress").fetchSemanticsNode()
                .config[SemanticsProperties.Text].joinToString { it.text }
            val before = progressText()
            compose.onNodeWithText("统计").performClick()
            compose.onNodeWithTag("statistics-list").performScrollToIndex(0)
            compose.onNodeWithTag("statistics-period-MONTH").performClick()
            compose.onNodeWithContentDescription("上一月").performClick()
            openHomeGoals()
            compose.onNodeWithTag("home-daily-progress").assertTextEquals(before)
            val goalsSettings = runBlocking { container.settingsRepository.settings.first() }
            try {
                for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                    runBlocking { container.settingsRepository.update(goalsSettings.copy(darkMode = mode)) }
                    compose.waitForIdle()
                    compose.onNodeWithTag("home-learning-goals").assertIsDisplayed()
                    val image = compose.onRoot().captureToImage().asAndroidBitmap()
                    java.io.File(app.getExternalFilesDir(null), "learning-goals-${mode.name.lowercase()}.png").outputStream().use {
                        image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                    }
                }
            } finally { runBlocking { container.settingsRepository.update(goalsSettings) } }
            runBlocking { container.focusRepository.deleteRecord(recordId) }
            compose.waitUntil(5000) { progressText() != before }
            compose.activityRule.scenario.recreate()
            compose.onNodeWithTag("todo-list").performScrollToNode(hasTestTag("home-learning-goals"))
            compose.onNodeWithTag("home-daily-target").assertTextEquals("/ 2 小时 30 分")
            compose.onNodeWithText("编辑目标").performClick()
            compose.onNodeWithTag("goal-daily-enabled").performClick()
            compose.onNodeWithText("保存目标").performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithTag("learning-goals-editor").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithTag("home-daily-target").assertDoesNotExist()
            compose.onNodeWithText("未设目标").assertExists()
            compose.onNodeWithTag("home-weekly-target").assertTextEquals("/ 20 小时 15 分")
        } finally {
            runBlocking {
                container.settingsRepository.update(original)
                container.database.focusSessionDao().getSession(recordId)?.let { container.database.focusSessionDao().delete(it) }
            }
        }
    }

    private fun chooseDuration(period: String, minutes: Int) {
        selectPart(period, "hour", minutes / 60)
        val maxHours = if (period == "daily") 24 else 168
        if (minutes / 60 < maxHours) selectPart(period, "minute", minutes % 60)
    }

    private fun selectPart(period: String, part: String, value: Int) {
        val tag = "goal-$period-$part"
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.onNodeWithTag("$tag-option-$value").performScrollTo().performClick()
    }
}
