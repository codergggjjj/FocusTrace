package com.focustrace

import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.focustrace.data.datastore.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class WarmJournalThemeUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun themeAppliesOnSelectionAndRemainsSelectedAfterRecreation() {
        val repository = ApplicationProvider.getApplicationContext<FocusTraceApplication>().container.settingsRepository
        val original = runBlocking { repository.settings.first() }
        try {
            runBlocking { repository.update(original.copy(darkMode = ThemeMode.LIGHT)) }
            compose.onNodeWithText("我的").performClick()
            compose.onNodeWithText("主题").performScrollTo().performClick()
            compose.onNodeWithTag("theme-WARM_JOURNAL").performClick()
            compose.waitUntil(5000) { runBlocking { repository.settings.first().darkMode.name == "WARM_JOURNAL" } }
            compose.onNodeWithTag("theme-WARM_JOURNAL").assertIsSelected()
            compose.activityRule.scenario.recreate()
            compose.onNodeWithTag("theme-WARM_JOURNAL").assertIsSelected()
            compose.onNodeWithTag("theme-LIGHT").assertIsNotSelected().performClick()
            compose.waitUntil(5000) { runBlocking { repository.settings.first().darkMode == ThemeMode.LIGHT } }
            compose.onNodeWithTag("theme-LIGHT").assertIsSelected()
        } finally {
            runBlocking { repository.update(original) }
        }
    }
}
