package com.focustrace

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.focustrace.data.datastore.ThemeMode
import com.focustrace.ui.theme.TaskCardStyle
import com.focustrace.ui.theme.themeColors
import com.focustrace.ui.theme.traceLayout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ThemeVariantsUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val variants = listOf(ThemeMode.INK_MINIMAL, ThemeMode.APRICOT_DAWN, ThemeMode.DEEP_SEA)

    private val allVariants = variants + listOf(ThemeMode.CELADON_MIST, ThemeMode.VIOLET_DUSK)

    @Test fun selectableThemesPersistThroughActivityRecreation() {
        val repo = ApplicationProvider.getApplicationContext<FocusTraceApplication>().container.settingsRepository
        val original = runBlocking { repo.settings.first() }
        try {
            compose.onAllNodesWithText("我的").onFirst().performClick()
            compose.onNodeWithText("主题").performScrollTo().performClick()
            for (mode in allVariants) {
                compose.onNodeWithTag("theme-${mode.name}").performScrollTo().performClick()
                compose.waitUntil(5000) { runBlocking { repo.settings.first().darkMode == mode } }
                compose.onNodeWithTag("theme-${mode.name}").assertIsSelected()
                compose.onNodeWithText("完成").performClick()
                compose.activityRule.scenario.recreate()
                assertEquals(mode, runBlocking { repo.settings.first().darkMode })
                compose.onNodeWithText("主题").performScrollTo().performClick()
                compose.onNodeWithTag("theme-${mode.name}").performScrollTo().assertIsSelected()
            }
            compose.onNodeWithText("完成").performClick()
        } finally {
            runBlocking { repo.update(original) }
        }
    }

    @Test fun palettesAndLayoutTokensAreDistinctAndReadable() {
        fun ratio(a: Color, b: Color): Float {
            val x = a.luminance(); val y = b.luminance()
            return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f)
        }
        val layouts = variants.map(::traceLayout)
        assertEquals(setOf(TaskCardStyle.COMPACT, TaskCardStyle.SOFT, TaskCardStyle.NIGHT),
            layouts.map { it.cardStyle }.toSet())
        assertEquals(3, layouts.map { it.cardRadius }.toSet().size)
        assertEquals(3, layouts.map { it.actionRadius }.toSet().size)
        assertTrue(layouts[0].taskGap < traceLayout(ThemeMode.LIGHT).taskGap)
        assertTrue(layouts[1].taskGap > traceLayout(ThemeMode.LIGHT).taskGap)
        assertTrue(layouts[2].overviewTint)
        for (mode in allVariants) {
            val c = themeColors(mode, false)
            for ((ink, surface) in listOf(c.onBackground to c.background, c.onSurface to c.surface,
                c.onSurfaceVariant to c.surfaceVariant, c.onPrimary to c.primary,
                c.onPrimaryContainer to c.primaryContainer)) {
                assertTrue("$mode text contrast ${ratio(ink, surface)}", ratio(ink, surface) >= 4.5f)
            }
        }
        assertTrue(themeColors(ThemeMode.DEEP_SEA, false).background.luminance() < .1f)
        assertTrue(themeColors(ThemeMode.VIOLET_DUSK, false).background.luminance() < .1f)
        assertNotEquals(traceLayout(ThemeMode.CELADON_MIST), traceLayout(ThemeMode.APRICOT_DAWN))
        assertNotEquals(traceLayout(ThemeMode.VIOLET_DUSK), traceLayout(ThemeMode.DEEP_SEA))
    }
}
