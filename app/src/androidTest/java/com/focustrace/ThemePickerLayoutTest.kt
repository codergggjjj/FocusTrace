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
import com.focustrace.data.datastore.ThemeMode
import com.focustrace.ui.settings.ThemeOptions
import com.focustrace.ui.settings.label
import com.focustrace.ui.theme.FocusTraceTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ThemePickerLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun narrowDialogAtLargeFontKeepsEveryThemeReadableAndSelectable() {
        val selected = mutableStateOf(ThemeMode.SYSTEM)
        val busy = mutableStateOf(false)
        compose.setContent {
            FocusTraceTheme(selected.value) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                    // 320dp phone, after the dialog's horizontal outer and content padding.
                    Box(Modifier.width(228.dp).verticalScroll(rememberScrollState())) {
                        ThemeOptions(selected.value, busy.value) { selected.value = it }
                    }
                }
            }
        }
        val first = compose.onNodeWithTag("theme-SYSTEM").getUnclippedBoundsInRoot()
        val second = compose.onNodeWithTag("theme-LIGHT").getUnclippedBoundsInRoot()
        assertEquals(first.left, second.left)
        assertTrue(first.bottom < second.top)
        ThemeMode.entries.forEach { mode ->
            val card = compose.onNodeWithTag("theme-${mode.name}").performScrollTo().assertIsDisplayed()
            card.assertHasClickAction().performClick().assertIsSelected()
            val title = compose.onNodeWithText(mode.label, useUnmergedTree = true)
            val layouts = mutableListOf<TextLayoutResult>()
            title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(layouts) }
            assertFalse(mode.label + " is clipped", layouts.first().hasVisualOverflow)
        }
        compose.runOnIdle { busy.value = true }
        compose.onNodeWithTag("theme-VIOLET_DUSK").assertIsNotEnabled().assertIsSelected()
    }

    @Test fun normalWidthUsesTwoColumnsAndUpdatesSingleSelection() {
        val selected = mutableStateOf(ThemeMode.LIGHT)
        compose.setContent {
            FocusTraceTheme(selected.value) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                    Box(Modifier.width(320.dp).verticalScroll(rememberScrollState())) {
                        ThemeOptions(selected.value, false) { selected.value = it }
                    }
                }
            }
        }
        val system = compose.onNodeWithTag("theme-SYSTEM")
        val light = compose.onNodeWithTag("theme-LIGHT")
        val a = system.getUnclippedBoundsInRoot()
        val b = light.getUnclippedBoundsInRoot()
        assertEquals(a.top, b.top)
        assertTrue(a.right < b.left)
        light.assertIsSelected()
        system.assertIsNotSelected().performClick().assertIsSelected()
        light.assertIsNotSelected()
        compose.onNodeWithTag("theme-CELADON_MIST").performScrollTo().performClick().assertIsSelected()
        system.assertIsNotSelected()
    }
}