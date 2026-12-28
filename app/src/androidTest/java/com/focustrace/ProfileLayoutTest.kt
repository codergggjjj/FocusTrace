package com.focustrace

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.focustrace.data.datastore.UserSettings
import com.focustrace.data.datastore.ThemeMode
import com.focustrace.ui.settings.ProfileSettingsGroups
import com.focustrace.ui.theme.FocusTraceTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ProfileLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun narrowSettingsKeepMetricsReadableAndEveryActionAccessible() {
        val settings = mutableStateOf(UserSettings(pomodoroMinutes = 1440, breakMinutes = 1440,
            distractionThreshold = 86400, darkMode = ThemeMode.VIOLET_DUSK))
        val busy = mutableStateOf(false)
        val actions = mutableListOf<String>()
        compose.setContent {
            FocusTraceTheme(settings.value.darkMode) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                    // Content width on a 320dp phone after page margins.
                    Box(Modifier.width(288.dp).verticalScroll(rememberScrollState())) {
                        ProfileSettingsGroups(settings.value, busy.value, true,
                            { actions += "edit" }, { actions += "goals" }, { actions += "theme" },
                            { actions += "background" }, { actions += "music" }, { settings.value = it }, { actions += "focus-rate" })
                    }
                }
            }
        }
        val focus = compose.onNodeWithTag("profile-番茄时长")
        val rest = compose.onNodeWithTag("profile-休息时长")
        assertTrue(focus.getUnclippedBoundsInRoot().bottom <= rest.getUnclippedBoundsInRoot().top)
        focus.assertIsDisplayed().performClick()
        rest.assertIsDisplayed().performClick()
        compose.onNodeWithTag("profile-分心判定").performScrollTo().assertIsDisplayed().performClick()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("86400 秒", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(layouts) }
        assertFalse(layouts.first().hasVisualOverflow)
        compose.onNodeWithText("编辑设置").performScrollTo().performClick()
        listOf("goals", "theme", "background", "music", "focus-rate").forEach { name ->
            compose.onNodeWithTag("profile-$name").performScrollTo().assertIsDisplayed().performClick()
        }
        val prior = settings.value
        compose.onNodeWithTag("profile-自动开始休息").performScrollTo().performClick()
        compose.onNodeWithTag("profile-自动开始下一轮").performScrollTo().performClick()
        compose.onNodeWithTag("profile-完成提示音").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf("edit", "edit", "edit", "edit", "goals", "theme", "background", "music", "focus-rate"), actions)
            assertEquals(!prior.autoStartBreak, settings.value.autoStartBreak)
            assertEquals(!prior.autoStartFocus, settings.value.autoStartFocus)
            assertEquals(!prior.soundEnabled, settings.value.soundEnabled)
            busy.value = true
        }
        compose.onNodeWithTag("profile-分心判定").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("profile-主题").assertDoesNotExist() // no duplicate row
        compose.onNodeWithTag("profile-theme").assertIsNotEnabled()
    }

    @Test fun regularWidthUsesOneThreeMetricSummaryAndOptionalMusic() {
        compose.setContent {
            FocusTraceTheme(ThemeMode.LIGHT) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                    Box(Modifier.width(340.dp).verticalScroll(rememberScrollState())) {
                        ProfileSettingsGroups(UserSettings(), false, false, {}, {}, {}, {}, {}, {})
                    }
                }
            }
        }
        val focus = compose.onNodeWithTag("profile-番茄时长").getUnclippedBoundsInRoot()
        val rest = compose.onNodeWithTag("profile-休息时长").getUnclippedBoundsInRoot()
        val distraction = compose.onNodeWithTag("profile-分心判定").getUnclippedBoundsInRoot()
        assertEquals(focus.top, rest.top)
        assertEquals(rest.top, distraction.top)
        assertTrue(focus.right < rest.left)
        assertTrue(rest.right < distraction.left)
        compose.onNodeWithTag("profile-timer-summary").assertIsDisplayed()
        compose.onNodeWithTag("profile-music").assertDoesNotExist()
    }
}