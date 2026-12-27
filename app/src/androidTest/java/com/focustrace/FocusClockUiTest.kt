package com.focustrace

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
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
import com.focustrace.ui.focus.TimerDisplay
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class FocusClockUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun longClockFitsAndOnlyShowsRealProgress() {
        val seconds = mutableStateOf(3599L)
        val progress = mutableStateOf<Float?>(null)
        val mode = mutableStateOf("正向计时")
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                    Box(Modifier.width(280.dp)) {
                        TimerDisplay("学习操作系统的一项较长的任务", seconds.value, mode.value, 1, progress.value, false)
                    }
                }
            }
        }
        val clock = compose.onNodeWithTag("focus-timer-value")
        fun assertFits(expected: String) {
            clock.assertIsDisplayed().assertTextEquals(expected)
            val layouts = mutableListOf<TextLayoutResult>()
            clock.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(layouts) }
            assertTrue(layouts.isNotEmpty())
            val layout = layouts.first()
            assertFalse("$expected overflow width=${layout.didOverflowWidth}, height=${layout.didOverflowHeight}, size=${layout.size}, paragraph=${layout.multiParagraph.width}, input=${layout.layoutInput.constraints}, font=${layout.layoutInput.style.fontSize}", layout.hasVisualOverflow)
        }
        assertFits("59:59")
        compose.onNodeWithTag("focus-timer-progress").assertDoesNotExist()
        compose.runOnIdle { seconds.value = 3600 }
        assertFits("01:00:00")
        compose.runOnIdle { seconds.value = 360000 }
        assertFits("100:00:00")
        compose.runOnIdle { mode.value = "番茄钟"; progress.value = .5f }
        compose.onNodeWithTag("focus-timer-progress").assertIsDisplayed()
        assertFits("100:00:00")
    }
}
