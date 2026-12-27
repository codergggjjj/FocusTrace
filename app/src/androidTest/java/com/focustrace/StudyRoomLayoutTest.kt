package com.focustrace

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import com.focustrace.studyroom.*
import com.focustrace.ui.studyroom.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class StudyRoomLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun narrowLobbyRetainsAllActionsWithSavedHostAndGuest() {
        val online = mutableStateOf(true)
        val actions = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                    Box(Modifier.width(280.dp)) {
                        StudyRoomLobbyActions("计算机网络的自习室", true, online.value,
                            { actions += "create" }, { actions += "invite" }, { actions += "return" },
                            { actions += "forget" }, { actions += "dissolve" }, { actions += "nat" })
                    }
                }
            }
        }
        listOf("create", "invite-join", "return", "nat-join", "manage").forEach {
            compose.onNodeWithTag("study-room-$it").assertIsDisplayed().assertHasClickAction()
        }
        compose.onNodeWithTag("study-room-create").performClick()
        compose.onNodeWithTag("study-room-invite-join").performClick()
        compose.onNodeWithTag("study-room-return").performClick()
        compose.onNodeWithTag("study-room-nat-join").performClick()
        compose.onNodeWithTag("study-room-manage").performClick()
        compose.onNodeWithTag("study-room-forget").assertIsDisplayed().performClick()
        compose.onNodeWithTag("study-room-manage").performClick()
        compose.onNodeWithTag("study-room-dissolve").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(listOf("create", "invite", "return", "nat", "forget", "dissolve"), actions)
            online.value = false
        }
        compose.onNodeWithTag("study-room-create").assertIsNotEnabled()
        compose.onNodeWithTag("study-room-return").assertIsNotEnabled()
        compose.onNodeWithTag("study-room-nat-join").assertIsNotEnabled()
        compose.onNodeWithTag("study-room-manage").assertIsEnabled()
    }

    @Test fun narrowJoinedRoomShowsActionsAndDistinguishesTodayFromCurrentFocus() {
        val member = RoomMember(HOST_ID, RoomProfile("正在学习计算机网络的专注同学"),
            RoomFocus(RoomStatus.PAUSED, "复习计算机网络和操作系统核心知识点", 4980, todaySeconds = 86400))
        val todaySeconds = mutableStateOf(member.focus.todaySeconds)
        val roster = RoomRoster("一起学习计算机网络的自习室", HOST_ID, listOf(member))
        val actions = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                    Column(Modifier.width(320.dp)) {
                        StudyRoomHeader(roster, true, "分享邀请，等待对方的答复",
                            { actions += "invite" }, { actions += "leave" }, { actions += "nat" })
                        MemberCard(member.copy(focus = member.focus.copy(todaySeconds = todaySeconds.value)), 1)
                    }
                }
            }
        }
        listOf("invite", "leave", "nat-host").forEach {
            compose.onNodeWithTag("study-room-$it").assertIsDisplayed().performClick()
        }
        compose.runOnIdle { assertEquals(listOf("invite", "leave", "nat"), actions) }
        compose.onNodeWithTag("study-room-nickname").assertIsDisplayed()
        compose.onNodeWithTag("study-room-member-task").assertIsDisplayed()
        fun assertDurationFits(expected: String) {
            val duration = compose.onNodeWithTag("study-room-today-duration").assertIsDisplayed().assertTextEquals(expected)
            val layouts = mutableListOf<TextLayoutResult>()
            duration.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(layouts) }
            val layout = layouts.first()
            assertFalse("$expected overflow: width=" + layout.didOverflowWidth + ", height=" + layout.didOverflowHeight +
                ", measured=" + layout.size + ", constraints=" + layout.layoutInput.constraints, layout.hasVisualOverflow)
        }
        assertDurationFits("24h")
        compose.runOnIdle { todaySeconds.value = 123 * 3600L + 45 * 60L }
        assertDurationFits("123h45")
        compose.onNodeWithText("1时 23分").assertIsDisplayed()
        compose.onNodeWithText("已暂停").assertIsDisplayed()
    }

    @Test fun natDialogRequiresWifiAndValidStageBeforeConnecting() {
        val online = mutableStateOf(false)
        val status = mutableStateOf("")
        val ready = mutableStateOf(false)
        val input = mutableStateOf("")
        var generated = 0
        var connected = 0
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                    NatRoomDialog(true, online.value, status.value, ready.value, input.value, { input.value = it },
                        {}, { generated++ }, { connected++ }, {}, {})
                }
            }
        }
        val confirm = compose.onNodeWithTag("study-room-nat-confirm")
        confirm.assertIsNotEnabled()
        compose.runOnIdle { online.value = true }
        confirm.assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, generated); status.value = "正在获取连接地址…" }
        confirm.assertIsNotEnabled()
        compose.onNodeWithTag("study-room-nat-input").assertDoesNotExist()
        compose.runOnIdle { status.value = "分享邀请，等待对方的答复"; ready.value = true }
        compose.onNodeWithTag("study-room-nat-share").assertExists()
        confirm.assertIsNotEnabled()
        compose.onNodeWithTag("study-room-nat-input").performTextInput("连接答复")
        confirm.assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, connected) }
    }
}