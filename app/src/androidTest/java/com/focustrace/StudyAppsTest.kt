package com.focustrace

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.focustrace.lifecycle.hasStudyAppAccess
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class StudyAppsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun settingsHomeSettingsCountsOnlyHome() {
        val app = ApplicationProvider.getApplicationContext<FocusTraceApplication>()
        val c = app.container
        val settings = c.settingsRepository
        val sessions = c.database.focusSessionDao()
        val original = runBlocking { settings.settings.first().distractionThreshold }
        val name = "com.android.settings"
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(
            automation.executeShellCommand(command)).bufferedReader().use { it.readText() }
        fun current() = runBlocking { checkNotNull(sessions.latest()) }
        fun waitFor(label: String, condition: () -> Boolean) {
            val deadline = SystemClock.elapsedRealtime() + 10000
            while (!condition() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
            assertTrue(label, condition())
        }
        val op = "com.focustrace GET_USAGE_STATS"
        val prior = shell("cmd appops get $op")
        val mode = requireNotNull(Regex("(?:GET_USAGE_STATS|Default mode): (allow|ignore|deny|default|foreground)")
            .find(prior)?.groupValues?.get(1)) { prior }
        check(runBlocking { settings.studyApps.first().isEmpty() && sessions.latest()?.status !in 1..3 })
        var id: Long? = null
        try {
            shell("cmd appops set $op allow")
            assertTrue(hasStudyAppAccess(app))
            compose.onNodeWithText("我的").performClick()
            compose.waitUntil(8000) { compose.onAllNodesWithTag("study-apps").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("study-apps").performScrollTo().performClick()
            compose.onNodeWithTag("study-app-search").performTextInput(name)
            compose.waitUntil(8000) { compose.onAllNodesWithTag("study-app-$name").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("study-app-$name").performScrollTo().performClick()
            waitFor("selection saved") { runBlocking { name in settings.studyApps.first() } }
            compose.onNodeWithText("完成").performClick()
            runBlocking {
                settings.setDistractionThreshold(1)
                c.lifecycle.awaitEvents()
                c.pomodoro.startStopwatch(null)
                id = sessions.latest()!!.id
                c.startTimerNotification()
            }
            shell("am start -W -a android.settings.SETTINGS")
            SystemClock.sleep(2800)
            assertNull(current().backgroundWall)
            assertEquals(0, current().distractionCount)
            assertTrue(c.pomodoro.elapsed(current()) >= 2500)
            shell("input keyevent KEYCODE_HOME")
            waitFor("non-listed launcher starts departure") { current().backgroundWall != null }
            SystemClock.sleep(1500)
            shell("am start -W -a android.settings.SETTINGS")
            waitFor("whitelist resumes before returning to FocusTrace") { current().backgroundWall == null }
            assertEquals(1, current().distractionCount)
            val elapsed = c.pomodoro.elapsed(current())
            SystemClock.sleep(1600)
            assertTrue(c.pomodoro.elapsed(current()) >= elapsed + 1400)
            app.startActivity(Intent(app, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            compose.waitForIdle()
            runBlocking { c.lifecycle.awaitEvents() }
            assertEquals(1, current().distractionCount)
        } finally {
            try {
                runBlocking {
                    id?.let { key ->
                        if (sessions.latest()?.id == key) c.pomodoro.finish()
                        sessions.getSession(key)?.let { sessions.delete(it) }
                    }
                    settings.setStudyApp(name, false)
                    settings.setDistractionThreshold(original)
                }
            } finally { shell("cmd appops set $op $mode") }
        }
    }
}
