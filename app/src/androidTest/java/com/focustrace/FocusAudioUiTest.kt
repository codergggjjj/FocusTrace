package com.focustrace

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import com.focustrace.data.repository.FocusAudioLibrary
import com.focustrace.data.repository.FocusAudioTrack
import com.focustrace.focus.ExternalMusicState
import com.focustrace.focus.FocusAudioPlayback
import com.focustrace.focus.MusicSource
import com.focustrace.ui.focus.FocusAudioUiState
import com.focustrace.ui.focus.FocusHomeScreen
import com.focustrace.ui.focus.FocusPlaylistDialog
import com.focustrace.ui.focus.FocusViewModel
import com.focustrace.ui.theme.FocusTraceTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FocusAudioUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun settingsOffersBatchImport() {
        val container = ApplicationProvider.getApplicationContext<FocusTraceApplication>().container
        compose.setContent {
            FocusTraceTheme {
                com.focustrace.ui.settings.ProfileScreen(
                    viewModel(factory = viewModelFactory { initializer { com.focustrace.ui.settings.SettingsViewModel(container.settingsRepository, container.backupRepository) } }),
                    viewModel(factory = viewModelFactory { initializer { com.focustrace.ui.settings.MusicLibraryViewModel(container.focusAudioRepository, container.focusAudioPlayer) } }))
            }
        }
        compose.waitUntil(5000) { compose.onAllNodesWithText("专注音乐").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("专注音乐").performScrollTo().performClick()
        compose.onNodeWithTag("focus-audio-import").assertIsDisplayed()
        compose.onNodeWithText("批量导入").assertIsDisplayed()
    }

    @Test fun playlistSearchAndLocateCurrentTrack() {
        val tracks = (1..40).map { FocusAudioTrack("track-$it", "测试曲目 $it", durationSeconds = 30) }
        val current = tracks[31]
        var selectedId: String? = null
        compose.setContent {
            FocusTraceTheme {
                FocusPlaylistDialog(
                    local = FocusAudioUiState(
                        library = FocusAudioLibrary(tracks, current.id),
                        playback = FocusAudioPlayback(track = current, canPlay = true)
                    ),
                    external = ExternalMusicState(),
                    focusing = true,
                    onPlayLocal = { selectedId = it },
                    onSelectExternal = {},
                    onSelectSource = {},
                    onDismiss = {}
                )
            }
        }
        compose.onNodeWithText(current.title).assertIsDisplayed().assertIsSelected()

        val search = compose.onNodeWithTag("focus-playlist-search")
        search.performTextReplacement("17")
        compose.onNodeWithText(current.title).assertDoesNotExist()
        compose.onNodeWithText("测试曲目 17").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("track-17", selectedId) }

        compose.onNodeWithTag("focus-playlist-locate").performClick()
        compose.onNodeWithText(current.title).assertIsDisplayed().assertIsSelected()
        search.performTextReplacement("不存在的歌曲")
        compose.onNodeWithText("没有找到匹配的曲目").assertIsDisplayed()
    }

    @Test fun focusScreenShowsCompactPlayerWithoutSlogans() {
        val container = ApplicationProvider.getApplicationContext<FocusTraceApplication>().container
        val originalSource = container.externalMusic.state.value.source
        runBlocking {
            container.lifecycle.awaitEvents()
            container.pomodoro.finish()
            container.pomodoro.startStopwatch(null)
        }
        try {
            compose.setContent {
                FocusTraceTheme {
                    FocusHomeScreen(viewModel(factory = viewModelFactory {
                        initializer { FocusViewModel(container) }
                    }), onExit = {}, onReport = {})
                }
            }
            compose.waitUntil(5000) { compose.onAllNodesWithText("正在专注").fetchSemanticsNodes().isNotEmpty() }
            // An unconfigured source has no usable transport controls; its card still opens the source picker.
            compose.onNodeWithTag("focus-audio-playlist").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("一次只做一件事").assertDoesNotExist()
            compose.onNodeWithTag("focus-audio-import").assertDoesNotExist()
            compose.onNodeWithTag("focus-audio-playlist").performScrollTo().performClick()
            val sourcePicker = compose.onNodeWithTag("focus-audio-source")
            sourcePicker.performClick()
            if (originalSource != MusicSource.KUGOU_CONCEPT) {
                compose.onNodeWithTag("focus-audio-source-KUGOU_CONCEPT").performClick()
                sourcePicker.assertTextContains("酷狗概念版", substring = true)
                sourcePicker.performClick()
            }
            compose.onNodeWithTag("focus-audio-source-LOCAL").performClick()
            sourcePicker.assertTextContains("本地音乐", substring = true)
            compose.onNodeWithText("关闭").assertIsDisplayed().performClick()
            if (runBlocking { container.focusAudioRepository.library.first().tracks.isEmpty() }) {
                compose.waitUntil(5000) { compose.onAllNodesWithTag("focus-audio-toggle").fetchSemanticsNodes().isEmpty() }
                compose.onNodeWithTag("focus-audio-previous").assertDoesNotExist()
                compose.onNodeWithTag("focus-audio-next").assertDoesNotExist()
                compose.onNodeWithTag("focus-audio-playlist").assertIsDisplayed()
            } else {
                compose.onNodeWithTag("focus-audio-toggle").performScrollTo().assertIsDisplayed()
                compose.onNodeWithTag("focus-audio-previous").assertIsDisplayed()
                compose.onNodeWithTag("focus-audio-next").assertIsDisplayed()
            }
            compose.onNodeWithText("正在专注").assertExists()
        } finally {
            compose.runOnIdle { container.externalMusic.select(originalSource) }
            runBlocking { container.pomodoro.finish() }
        }
    }
}
