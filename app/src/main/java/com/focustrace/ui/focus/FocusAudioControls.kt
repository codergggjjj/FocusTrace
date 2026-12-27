package com.focustrace.ui.focus

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focustrace.data.repository.FocusAudioLibrary
import com.focustrace.focus.ExternalMusicState
import com.focustrace.focus.FocusAudioPlayback
import com.focustrace.focus.MusicSource
import kotlinx.coroutines.launch

data class FocusAudioUiState(val library: FocusAudioLibrary = FocusAudioLibrary(),
    val playback: FocusAudioPlayback = FocusAudioPlayback(), val importing: Boolean = false,
    val message: String? = null)

@Composable
internal fun FocusAudioControls(viewModel: FocusViewModel, immersive: Boolean, focusing: Boolean) {
    val state by viewModel.audioState.collectAsStateWithLifecycle()
    val external by viewModel.externalAudioState.collectAsStateWithLifecycle()
    val useLocal = external.source == MusicSource.LOCAL
    var showPlaylist by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshExternalAudio() }
    val title = if (useLocal) state.playback.track?.title ?: "专注音乐"
        else external.title?.takeIf { it.isNotBlank() } ?: external.source.label
    val subtitle = if (useLocal) when {
        state.playback.switching || state.playback.preparing -> "正在加载…"
        state.library.tracks.isEmpty() -> "暂无曲目 · 在设置中导入"
        state.playback.playing -> "列表循环 · 共 ${state.library.tracks.size} 首"
        else -> "已暂停 · 共 ${state.library.tracks.size} 首"
    } else when {
        !external.installed -> "尚未安装${external.source.label}"
        !external.granted -> "在专注音乐设置中开启通知访问"
        !external.connected -> "请先在${external.source.label}中播放歌曲"
        else -> listOfNotNull(external.artist?.takeIf { it.isNotBlank() }, external.source.label).joinToString(" · ")
    }
    val showTransport = if (useLocal) state.library.tracks.isNotEmpty() else external.connected
    val playing = if (useLocal) state.playback.foregroundActive else external.playing
    val localCanPlay = state.playback.canPlay && !state.playback.switching
    val localCanSwitch = localCanPlay && state.library.tracks.size > 1
    val canPrevious = focusing && if (useLocal) localCanSwitch else external.canPrevious
    val canNext = focusing && if (useLocal) localCanSwitch else external.canNext
    val canToggle = focusing && if (useLocal) localCanPlay && state.playback.track != null else external.canToggle
    val foreground = if (immersive) Color.White else MaterialTheme.colorScheme.onSurface
    val secondary = if (immersive) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(shape = MaterialTheme.shapes.large,
        color = if (immersive) Color.Black.copy(alpha = 0.42f) else MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(color = if (immersive) Color.White.copy(alpha = .12f) else MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium) {
                    Icon(Icons.Outlined.MusicNote, null, Modifier.padding(10.dp).size(22.dp),
                        tint = if (immersive) foreground else MaterialTheme.colorScheme.onSecondaryContainer)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, color = foreground,
                        style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, color = secondary, style = MaterialTheme.typography.bodySmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { showPlaylist = true }, modifier = Modifier.testTag("focus-audio-playlist")) {
                    Icon(Icons.AutoMirrored.Outlined.QueueMusic, contentDescription = "播放列表", tint = foreground)
                }
            }
            if (showTransport) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = viewModel::previousAudio, enabled = canPrevious,
                    modifier = Modifier.size(48.dp).testTag("focus-audio-previous")) {
                    Icon(Icons.Outlined.SkipPrevious, contentDescription = "上一首",
                        tint = if (canPrevious) foreground else secondary.copy(alpha = 0.38f))
                }
                FilledTonalIconButton(onClick = viewModel::toggleAudio,
                    enabled = canToggle,
                    colors = if (immersive) IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = Color.White.copy(alpha = .9f), contentColor = Color.Black,
                        disabledContainerColor = Color.White.copy(alpha = .14f), disabledContentColor = Color.White.copy(alpha = .44f))
                    else IconButtonDefaults.filledTonalIconButtonColors(),
                    modifier = Modifier.size(48.dp).testTag("focus-audio-toggle")) {
                    Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = if (playing) "暂停音乐" else "播放音乐")
                }
                IconButton(onClick = viewModel::nextAudio, enabled = canNext,
                    modifier = Modifier.size(48.dp).testTag("focus-audio-next")) {
                    Icon(Icons.Outlined.SkipNext, contentDescription = "下一首",
                        tint = if (canNext) foreground else secondary.copy(alpha = 0.38f))
                }
            }
            if (useLocal) (state.message ?: state.playback.error)?.let { Text(it, color = secondary, style = MaterialTheme.typography.bodySmall) }
        }
    }
    if (showPlaylist) {
        FocusPlaylistDialog(
            state, external, focusing,
            onPlayLocal = viewModel::playLocalTrack,
            onSelectExternal = viewModel::selectExternalTrack,
            onSelectSource = viewModel::selectMusicSource,
            onDismiss = { showPlaylist = false }
        )
    }
}

@Composable
internal fun FocusPlaylistDialog(
    local: FocusAudioUiState,
    external: ExternalMusicState,
    focusing: Boolean,
    onPlayLocal: (String) -> Unit,
    onSelectExternal: (Long) -> Unit,
    onSelectSource: (MusicSource) -> Unit,
    onDismiss: () -> Unit
) {
    val useLocal = external.source == MusicSource.LOCAL
    val message = when {
        useLocal && local.library.tracks.isEmpty() -> "还没有导入音乐"
        !useLocal && !external.installed -> "尚未安装${external.source.label}"
        !useLocal && !external.granted -> "在专注音乐设置中开启通知访问"
        !useLocal && !external.connected -> "请先在${external.source.label}中播放歌曲"
        !useLocal && external.queue.isEmpty() -> "${external.source.label}未共享当前播放列表，可用上一首或下一首切换。"
        !focusing -> "继续专注后可以选歌。"
        !useLocal && !external.canSelectQueueItem -> "当前播放器暂不支持从列表点选。"
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("播放列表") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PlaylistSourceMenu(external.source, onSelectSource)
                message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                key(external.source) {
                    if (useLocal) {
                        val tracks = remember(local.library.tracks) {
                            local.library.tracks.map { PlaylistEntry(it.id, it.title) }
                        }
                        PlaylistTracks(
                            tracks, local.playback.track?.id,
                            canSelect = focusing && local.playback.canPlay && !local.playback.switching,
                            onSelect = onPlayLocal
                        )
                    } else {
                        val tracks = remember(external.queue) {
                            external.queue.map { PlaylistEntry(it.id, it.title, it.subtitle) }
                        }
                        PlaylistTracks(
                            tracks, external.activeQueueItemId,
                            canSelect = focusing && external.canSelectQueueItem,
                            onSelect = onSelectExternal
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

private data class PlaylistEntry<Id : Any>(val id: Id, val title: String, val subtitle: String? = null)

@Composable
private fun <Id : Any> PlaylistTracks(
    tracks: List<PlaylistEntry<Id>>,
    currentId: Id?,
    canSelect: Boolean,
    onSelect: (Id) -> Unit
) {
    if (tracks.isEmpty()) return

    var query by rememberSaveable { mutableStateOf("") }
    var locateRequested by rememberSaveable { mutableStateOf(true) }
    val visibleTracks = remember(tracks, query) {
        val term = query.trim()
        if (term.isEmpty()) tracks else tracks.filter {
            it.title.contains(term, ignoreCase = true) || it.subtitle?.contains(term, ignoreCase = true) == true
        }
    }
    val currentIndex = remember(visibleTracks, currentId) { visibleTracks.indexOfFirst { it.id == currentId } }
    val canLocate = remember(tracks, currentId) { tracks.any { it.id == currentId } }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentIndex.coerceAtLeast(0))
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val updateQuery: (String) -> Unit = { value ->
        locateRequested = false
        query = value
        scope.launch { listState.scrollToItem(0) }
    }

    LaunchedEffect(locateRequested, currentIndex) {
        if (locateRequested && currentIndex >= 0) {
            listState.scrollToItem(currentIndex)
            locateRequested = false
        }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = query,
            onValueChange = updateQuery,
            label = { Text("搜索歌曲") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton(onClick = { updateQuery("") }) {
                    Icon(Icons.Outlined.Close, contentDescription = "清除搜索")
                } }
            } else null,
            modifier = Modifier.weight(1f).testTag("focus-playlist-search")
        )
        TextButton(
            onClick = {
                focusManager.clearFocus()
                if (currentIndex < 0) query = ""
                locateRequested = true
            },
            enabled = canLocate,
            modifier = Modifier.testTag("focus-playlist-locate")
        ) { Text("定位当前") }
    }

    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), state = listState) {
        if (visibleTracks.isEmpty()) {
            item {
                Text("没有找到匹配的曲目", modifier = Modifier.padding(vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        items(visibleTracks, key = { it.id }) { track ->
            PlaylistRow(track.title, track.subtitle, track.id == currentId, canSelect) { onSelect(track.id) }
        }
    }
}

@Composable
private fun PlaylistSourceMenu(current: MusicSource, onSelect: (MusicSource) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth().testTag("focus-audio-source")
        ) {
            Text("播放来源 · ${current.label}", Modifier.weight(1f))
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            MusicSource.entries.forEach { source ->
                DropdownMenuItem(
                    text = { Text(source.label) },
                    onClick = { expanded = false; onSelect(source) },
                    enabled = source != current,
                    modifier = Modifier.testTag("focus-audio-source-${source.name}")
                )
            }
        }
    }
}

@Composable
private fun PlaylistRow(title: String, subtitle: String?, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = subtitle?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        trailingContent = {
            if (selected) {
                Icon(Icons.Outlined.Check, contentDescription = "当前曲目", tint = MaterialTheme.colorScheme.primary)
            }
        },
        modifier = Modifier.selectable(selected = selected, enabled = enabled, onClick = onSelect),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
}
