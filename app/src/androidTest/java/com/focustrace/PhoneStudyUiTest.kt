package com.focustrace

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.focustrace.data.local.entity.TaskEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PhoneStudyUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun phoneStudyKeepsCountingInAnotherAppOnlyForTheCurrentSession() {
        val app = ApplicationProvider.getApplicationContext<FocusTraceApplication>()
        val container = app.container
        val tasks = container.database.taskDao()
        val sessions = container.database.focusSessionDao()
        val originalThreshold = runBlocking { container.settingsRepository.settings.first().distractionThreshold }
        val task = runBlocking {
            check(sessions.latest()?.status !in listOf(1, 2, 3))
            val draft = TaskEntity(title = "手机学习模式验证", targetMinutes = 25, timerType = 1,
                createdAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis())
            draft.copy(id = tasks.insert(draft))
        }
        val createdSessions = mutableListOf<Long>()
        val mode = compose.onNodeWithTag("phone-study-mode")
        fun expectMode(enabled: Boolean) {
            val state = if (enabled) isOn() else isOff()
            compose.waitUntil(5000) {
                compose.onAllNodes(hasTestTag("phone-study-mode") and state).fetchSemanticsNodes().isNotEmpty()
            }
        }
        fun startTask() {
            val startTag = "start-task-${task.id}"
            compose.waitUntil(5000) { compose.onAllNodesWithTag("todo-list").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("todo-list").performScrollToNode(hasTestTag(startTag))
            compose.onNodeWithTag(startTag).performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithText("正在专注").fetchSemanticsNodes().isNotEmpty() }
            createdSessions += runBlocking { checkNotNull(sessions.latest()).id }
        }
        fun switchToSettings() {
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val result = ParcelFileDescriptor.AutoCloseInputStream(
                automation.executeShellCommand("am start -W -a android.settings.SETTINGS")
            ).bufferedReader().use { it.readText() }
            assertTrue(result, result.contains("Status: ok"))
        }
        fun returnToFocus() {
            app.startActivity(Intent(app, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            compose.waitUntil(10000) {
                runBlocking { sessions.latest()?.backgroundWall == null } &&
                    compose.onAllNodesWithTag("phone-study-mode").fetchSemanticsNodes().isNotEmpty()
            }
        }
        try {
            runBlocking { container.settingsRepository.setDistractionThreshold(2) }
            startTask()
            mode.performScrollTo().assertIsOff().performClick()
            expectMode(true)
            compose.activityRule.scenario.recreate()
            expectMode(true)
            val before = runBlocking { container.pomodoro.elapsed(checkNotNull(container.pomodoro.refresh())) }
            switchToSettings()
            SystemClock.sleep(3500)
            val outside = runBlocking { checkNotNull(container.pomodoro.refresh()) }
            assertNull(outside.backgroundWall)
            assertTrue(container.pomodoro.elapsed(outside) - before >= 3000)
            returnToFocus()
            assertTrue(runBlocking { container.focusRepository.distractionsFor(outside.id).first().isEmpty() })

            mode.performScrollTo().performClick()
            expectMode(false)
            switchToSettings()
            compose.waitUntil(10000) { runBlocking { sessions.latest()?.backgroundWall != null } }
            SystemClock.sleep(2200)
            returnToFocus()
            assertEquals(1, runBlocking { container.focusRepository.distractionsFor(outside.id).first().size })
            // A real return from Settings settles the distraction and updates the
            // on-screen rate without waiting for the first nine-minute checkpoint.
            compose.waitUntil(5000) {
                container.focusRate.sample.value?.let { it.sessionKey == "${outside.id}:${outside.startTime}" &&
                    it.interval == 0L && it.percent < 100 } == true
            }
            val rate = checkNotNull(container.focusRate.sample.value).percent
            compose.onNodeWithTag("focus-rate-value").performScrollTo().assertTextEquals("$rate%")

            mode.performScrollTo().performClick()
            expectMode(true)
            compose.onNodeWithText("结束专注").performScrollTo().performClick()
            compose.onNodeWithText("确认结束").performClick()
            startTask()
            mode.performScrollTo().assertIsOff()
        } finally {
            runBlocking {
                val latest = sessions.latest()
                if (latest?.taskId == task.id) {
                    container.pomodoro.finish()
                    createdSessions += latest.id
                }
                createdSessions.distinct().forEach { id -> sessions.getSession(id)?.let { sessions.delete(it) } }
                tasks.delete(task)
                container.settingsRepository.setDistractionThreshold(originalThreshold)
            }
        }
    }
}
