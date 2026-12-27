package com.focustrace

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.focustrace.statistics.*
import com.focustrace.ui.statistics.TaskDistribution
import com.focustrace.ui.theme.FocusTraceTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class FocusDistributionUiTest {
    @get:Rule val compose = createComposeRule()

    private fun summary(items: List<TaskFocusDistribution>): StatisticsSummary {
        val range = statisticsRange(LocalDate.of(2026, 12, 21), StatisticsPeriod.WEEK, ZoneId.of("UTC"))
        return StatisticsSummary(range, StatisticsTotals(items.sumOf { it.focusSeconds }, items.size, 0, 0, 0, 100, null, null),
            emptyList(), emptyList(), taskDistribution = items)
    }

    @Test fun daysRankingFooterMatchesHiddenRowsAndDetailsSurviveDataUpdates() {
        val items = listOf(3000L, 2500L, 2000L, 1500L, 800L, 200L).mapIndexed { index, time ->
            TaskFocusDistribution(index.toLong(), "任务${index + 1}", time, 1,
                activeDays = if (index == 5) 7 else if (index == 4) 1 else 4, statisticsKey = "task-$index")
        }
        val state = mutableStateOf(summary(items))
        var opened: TaskFocusDistribution? = null
        compose.setContent {
            FocusTraceTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    TaskDistribution(state.value, "same-query") { opened = it }
                }
            }
        }
        compose.onNodeWithText("其他 1 项 · 2%").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("task-rank-days").performScrollTo().performClick()
        compose.onNodeWithText("未列出 1 项 · 8%").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("focus-share-ring").assert(hasContentDescription("其他 1 项 2%", substring = true))
        compose.onNodeWithTag("task-rank-time").performScrollTo().performClick()
        compose.onNodeWithText("其他 1 项 · 2%").performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("任务1") and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("查看该任务记录").assertExists()
        compose.runOnIdle { state.value = summary(items.mapIndexed { i, item -> if (i == 0) item.copy(focusSeconds = 3600) else item }) }
        compose.onNodeWithText("查看该任务记录").assertExists().performClick()
        compose.runOnIdle { assertEquals(3600L, opened?.focusSeconds) }
    }
}