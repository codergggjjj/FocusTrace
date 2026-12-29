package com.focustrace

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.focustrace.focus.FocusRateSample
import com.focustrace.ui.focus.FocusRateCard
import com.focustrace.ui.focus.FocusRateThresholdDialog
import com.focustrace.ui.theme.FocusTraceTheme
import com.focustrace.data.datastore.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FocusRateUiTest {
    @get:Rule val compose = createComposeRule()
    @Test fun valueAndWarningAppearOnlyForSampleAndThresholdCanBeEdited() {
        val sample = mutableStateOf<FocusRateSample?>(null)
        val threshold = mutableIntStateOf(80)
        val show = mutableStateOf(false)
        compose.setContent {
            FocusTraceTheme(ThemeMode.SOFT_BLUE) {
                FocusRateCard(sample.value, threshold.intValue, false, true) { show.value = true }
                if (show.value) FocusRateThresholdDialog(threshold.intValue, false, { show.value = false }) {
                    threshold.intValue = it
                    show.value = false
                }
            }
        }
        compose.onNodeWithText("9 分钟或分心返回后更新").assertIsDisplayed()
        compose.runOnIdle { sample.value = FocusRateSample("7:1000", 0, 75) }
        compose.onNodeWithTag("focus-rate-value").assertTextEquals("75%")
        compose.onNodeWithText("低于目标 · 请保持专注").assertIsDisplayed()
        compose.onNodeWithTag("focus-rate-edit").performClick()
        compose.onNodeWithTag("focus-rate-threshold-input").performTextReplacement("101")
        compose.onNodeWithTag("focus-rate-save").assertIsNotEnabled()
        compose.onNodeWithTag("focus-rate-preset-70").performClick()
        compose.onNodeWithTag("focus-rate-save").performClick()
        compose.runOnIdle { assertEquals(70, threshold.intValue) }
        compose.onNodeWithText("低于目标 · 请保持专注").assertDoesNotExist()
        compose.onNodeWithTag("focus-rate-edit").performClick()
        compose.onNodeWithTag("focus-rate-preset-0").performClick()
        compose.onNodeWithTag("focus-rate-save").performClick()
        compose.onNodeWithText("提醒已关闭").assertIsDisplayed()
    }
}
