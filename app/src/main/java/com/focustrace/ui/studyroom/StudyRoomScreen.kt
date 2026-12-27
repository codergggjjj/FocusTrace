package com.focustrace.ui.studyroom

import com.focustrace.ui.components.compactFocusDuration

import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import com.focustrace.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.outlined.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshContainer
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.ui.input.nestedscroll.nestedScroll
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.focustrace.studyroom.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val RoomSearchTime = DateTimeFormatter.ofPattern("HH:mm:ss")
private val RoomNumerals = FontFamily(Font(R.font.barlow_semicondensed_medium, FontWeight.Medium))

private const val SHARE_NOTICE = "同一 Wi-Fi 的用户可直接加入，并看到你的昵称、头像、当前任务、专注状态和今日累计时长。"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StudyRoomScreen(viewModel: StudyRoomViewModel, onFocus: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val discovery by viewModel.discovery.collectAsStateWithLifecycle()
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val activeFocus by viewModel.activeFocus.collectAsStateWithLifecycle(initialValue = false)
    val starting by viewModel.starting.collectAsStateWithLifecycle()
    val startError by viewModel.startError.collectAsStateWithLifecycle()
    var create by rememberSaveable { mutableStateOf(false) }
    var editProfile by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var joinKey by rememberSaveable { mutableStateOf<String?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val rtcStatus by viewModel.rtcStatus.collectAsStateWithLifecycle(initialValue = "")
    val rtcSignal by viewModel.rtcSignal.collectAsStateWithLifecycle(initialValue = "")
    var natDialog by rememberSaveable { mutableStateOf(false) }
    var signalInput by remember { mutableStateOf("") }
    fun shareSignal() {
        val share = android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, rtcSignal)
        context.startActivity(android.content.Intent.createChooser(share, "分享穿透连接信息"))
    }
    val savedRoom by viewModel.savedRoom.collectAsStateWithLifecycle()
    val lastInvite by viewModel.lastInvite.collectAsStateWithLifecycle()
    val invitation by viewModel.invitation.collectAsStateWithLifecycle()
    var enteringInvite by rememberSaveable { mutableStateOf(false) }
    var inviteText by rememberSaveable { mutableStateOf("") }
    var forgetGuest by rememberSaveable { mutableStateOf(false) }
    var forgetRoom by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(viewModel) {
        if (viewModel.state.value == StudyRoomState.Lobby && viewModel.savedRoom.value != null) viewModel.restoreHost()
    }
    var close by rememberSaveable { mutableStateOf(false) }
    var sharingAccepted by rememberSaveable { mutableStateOf(false) }
    val lobby = state == StudyRoomState.Lobby
    fun openFocus(taskId: Long?) = viewModel.start(taskId) { picking = false; onFocus() }

    when (val room = state) {
        StudyRoomState.Lobby -> {
            val pull = rememberPullToRefreshState()
            val owner = LocalLifecycleOwner.current
            var searchRequest by remember { mutableIntStateOf(0) }
            LaunchedEffect(pull.isRefreshing) {
                if (pull.isRefreshing) searchRequest++
            }
            LaunchedEffect(owner, viewModel, searchRequest) {
                owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    viewModel.browse { pull.endRefresh() }
                }
            }
            Box(Modifier.fillMaxSize().nestedScroll(pull.nestedScrollConnection)) {
                LazyColumn(Modifier.fillMaxSize().testTag("study-room-lobby"),
                    contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Text("自习室", style = MaterialTheme.typography.headlineLarge)
                        Spacer(Modifier.height(4.dp))
                        Text("同一 Wi-Fi，一起专注", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    item {
                        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Avatar(profile, 44)
                                Text(profile.nickname, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                TextButton(onClick = { editProfile = true }) { Text("编辑资料") }
                            }
                        }
                    }
                    item {
                        StudyRoomLobbyActions(savedRoom, lastInvite != null, discovery.wifiAvailable,
                            onCreate = { if (savedRoom != null) viewModel.restoreHost() else create = true },
                            onInvite = { inviteText = ""; enteringInvite = true },
                            onReturn = viewModel::returnToRoom,
                            onForget = { forgetGuest = true },
                            onDissolve = { forgetRoom = true },
                            onNat = { signalInput = ""; natDialog = true })
                    }
                    item {
                        Text("附近的自习室", style = MaterialTheme.typography.titleMedium)
                        val started = remember(discovery.startedAt) { discovery.startedAt?.let {
                            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(RoomSearchTime)
                        } }
                        Text(
                            when {
                                !discovery.wifiAvailable -> "连接 Wi-Fi 后即可发现附近的房间。"
                                discovery.failed -> "暂时无法搜索房间，正在重试。"
                                started == null -> "正在启动搜索…"
                                else -> "${started} 开始搜索 · ${if (discovery.rooms.isEmpty()) "暂未发现房间" else "发现 ${discovery.rooms.size} 个房间"} · 下拉刷新"
                            }, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 6.dp))
                    }
                    items(discovery.rooms, key = { it.key }) { listing ->
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(listing.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                TextButton(onClick = { if (sharingAccepted) viewModel.join(listing) else joinKey = listing.key }) { Text("加入") }
                            }
                        }
                    }
                }
                PullToRefreshContainer(state = pull, modifier = Modifier.align(Alignment.TopCenter))
            }
        }
        is StudyRoomState.Connecting -> {
            Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (room.hosting) "正在创建自习室…" else "正在加入自习室…", style = MaterialTheme.typography.titleLarge)
                if (rtcStatus.isNotEmpty()) Text(rtcStatus)
                if (rtcSignal.isNotEmpty()) Button(onClick = ::shareSignal) { Text("分享连接答复给房主") }
                LinearProgressIndicator(Modifier.fillMaxWidth())
                TextButton(onClick = viewModel::leave) { Text("取消") }
            }
        }
        is StudyRoomState.Joined -> {
            val roster = room.roster
            val displayMembers = remember(roster) { roster.members.sortedWith(compareByDescending<RoomMember> { it.focus.todaySeconds }.thenBy { it.id }) }
            Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize().testTag("study-room-joined"),
                contentPadding = PaddingValues(top = 20.dp, bottom = 84.dp)) {
                item {
                    StudyRoomHeader(roster, invitation != null, rtcStatus,
                        onInvite = {
                            invitation?.let { link ->
                                val share = android.content.Intent(android.content.Intent.ACTION_SEND)
                                    .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, link)
                                context.startActivity(android.content.Intent.createChooser(share, "邀请加入自习室"))
                            }
                        }, onLeave = { close = true }, onNat = { signalInput = ""; natDialog = true })
                    Text("今日专注排行", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp), style = MaterialTheme.typography.titleMedium)
                }
                items(displayMembers, key = { it.id }) { member ->
                    val rank = displayMembers.indexOfFirst { it.focus.todaySeconds == member.focus.todaySeconds } + 1
                    MemberCard(member, rank)
                }
            }
            Button(onClick = { if (activeFocus) onFocus() else picking = true }, enabled = !starting,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("study-room-focus")) {
                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
                Text(if (activeFocus) "返回专注" else "开始专注")
            }
            }
        }
    }

    if (natDialog && (lobby || (state as? StudyRoomState.Joined)?.roster?.isHost == true)) {
        val hosting = (state as? StudyRoomState.Joined)?.roster?.isHost == true
        NatRoomDialog(hosting, hosting || discovery.wifiAvailable, rtcStatus, rtcSignal.isNotEmpty(), signalInput,
            onInput = { signalInput = it.take(65536) }, onShare = ::shareSignal, onGenerate = viewModel::startRtc,
            onConnect = { viewModel.acceptSignal(signalInput); signalInput = ""; natDialog = false },
            onStop = { viewModel.stopRtc(); natDialog = false }, onDismiss = { natDialog = false })
    }
    if (forgetGuest && lobby) AlertDialog(onDismissRequest = { forgetGuest = false },
        title = { Text("忘记上次加入的房间？") }, text = { Text("只移除本机保存的邀请，以后仍可通过新邀请加入。") },
        confirmButton = { TextButton(onClick = { viewModel.forgetGuest(); forgetGuest = false }) { Text("忘记") } },
        dismissButton = { TextButton(onClick = { forgetGuest = false }) { Text("取消") } })
    if (forgetRoom && lobby) AlertDialog(onDismissRequest = { forgetRoom = false },
        title = { Text("解散已保存的自习室？") }, text = { Text("旧邀请将失效。") },
        confirmButton = { TextButton(onClick = { viewModel.forgetHost(); forgetRoom = false }) { Text("解散") } },
        dismissButton = { TextButton(onClick = { forgetRoom = false }) { Text("取消") } })
    if (enteringInvite && lobby) {
        val valid = RoomInvite.parse(inviteText) != null
        AlertDialog(onDismissRequest = { enteringInvite = false }, title = { Text("通过邀请加入") },
            text = { Column {
                OutlinedTextField(inviteText, { inviteText = it.take(256) }, singleLine = true,
                    label = { Text("粘贴房主分享的邀请") }, isError = inviteText.isNotBlank() && !valid)
                Text(if (inviteText.isNotBlank() && !valid) "邀请格式不正确，请粘贴完整邀请。" else SHARE_NOTICE)
            } },
            confirmButton = { TextButton(enabled = valid && discovery.wifiAvailable, onClick = {
                enteringInvite = false; viewModel.joinInvite(inviteText)
            }) { Text("加入") } },
            dismissButton = { TextButton(onClick = { enteringInvite = false }) { Text("取消") } })
    }
    if (create && lobby) RoomNameDialog(profile.nickname, onDismiss = { create = false }) { name ->
        sharingAccepted = true; create = false; viewModel.create(name)
    }
    if (editProfile && lobby) ProfileDialog(viewModel, profile) { editProfile = false }
    val pendingRoom = discovery.rooms.firstOrNull { it.key == joinKey }
    if (joinKey != null && lobby) AlertDialog(onDismissRequest = { joinKey = null },
        title = { Text(pendingRoom?.let { "加入「${it.name}」" } ?: "这个自习室已离线") },
        text = { Text(if (pendingRoom != null) SHARE_NOTICE else "可以从附近的房间列表重新选择。") },
        confirmButton = {
            TextButton(onClick = {
                joinKey = null
                if (pendingRoom != null) { sharingAccepted = true; viewModel.join(pendingRoom) }
            }) { Text(if (pendingRoom != null) "加入" else "知道了") }
        }, dismissButton = { if (pendingRoom != null) TextButton(onClick = { joinKey = null }) { Text("取消") } })

    if (close && state !is StudyRoomState.Joined) SideEffect { close = false }
    val isHost = (state as? StudyRoomState.Joined)?.roster?.isHost == true
    if (close && state is StudyRoomState.Joined) AlertDialog(onDismissRequest = { close = false },
        title = { Text(if (isHost) "关闭自习室？" else "离开自习室？") },
        text = { Text(if (isHost) "其他成员会离开房间，所有人的个人计时都会保留。" else "你正在进行的专注会继续。") },
        confirmButton = { TextButton(onClick = { close = false; viewModel.leave() }) { Text(if (isHost) "确认关闭" else "确认离开") } },
        dismissButton = { TextButton(onClick = { close = false }) { Text("取消") } })

    if (picking) {
        val choices by viewModel.choices.collectAsStateWithLifecycle(initialValue = emptyList())
        val minutes by viewModel.defaultMinutes.collectAsStateWithLifecycle(initialValue = 25)
        ModalBottomSheet(onDismissRequest = { if (!starting) picking = false }) {
            LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 20.dp),
                modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item { Text("我的今日待办", Modifier.padding(6.dp), style = MaterialTheme.typography.titleLarge) }
                if (state !is StudyRoomState.Joined) item {
                    Text("房间已断开，你仍然可以开始个人专注。", Modifier.padding(6.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                startError?.let { error -> item { Text(error, Modifier.padding(6.dp), color = MaterialTheme.colorScheme.error) } }
                items(choices, key = { it.id }) { task ->
                    FocusChoice(task.title, if (task.timerType == 1) "正向计时" else "番茄钟 · ${task.targetMinutes} 分钟",
                        !starting, "study-room-task-${task.id}") { openFocus(task.id) }
                }
                item { FocusChoice("自由专注", "番茄钟 · $minutes 分钟", !starting, "study-room-free") { openFocus(null) } }
            }
        }
    }
}

@Composable
internal fun StudyRoomLobbyActions(savedRoom: String?, hasLastInvite: Boolean, wifiAvailable: Boolean,
    onCreate: () -> Unit, onInvite: () -> Unit, onReturn: () -> Unit, onForget: () -> Unit,
    onDissolve: () -> Unit, onNat: () -> Unit) {
    var manage by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Button(onClick = onCreate, enabled = wifiAvailable, modifier = Modifier.fillMaxWidth().testTag("study-room-create")) {
            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(savedRoom?.let { "重新进入「$it」" } ?: "创建自习室", maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        OutlinedButton(onClick = onInvite, modifier = Modifier.fillMaxWidth().testTag("study-room-invite-join")) {
            Text("通过邀请加入")
        }
        if (hasLastInvite) OutlinedButton(onClick = onReturn, enabled = wifiAvailable,
            modifier = Modifier.fillMaxWidth().testTag("study-room-return")) { Text("重返上次房间") }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onNat, enabled = wifiAvailable, modifier = Modifier.weight(1f).testTag("study-room-nat-join")) {
                Text("NAT 穿透加入")
            }
            if (hasLastInvite || savedRoom != null) Box {
                TextButton(onClick = { manage = true }, modifier = Modifier.testTag("study-room-manage")) { Text("房间管理") }
                DropdownMenu(expanded = manage, onDismissRequest = { manage = false }) {
                    if (hasLastInvite) DropdownMenuItem(text = { Text("忘记上次房间") },
                        onClick = { manage = false; onForget() }, modifier = Modifier.testTag("study-room-forget"))
                    if (savedRoom != null) DropdownMenuItem(text = { Text("解散我的房间") },
                        onClick = { manage = false; onDissolve() }, modifier = Modifier.testTag("study-room-dissolve"))
                }
            }
        }
    }
}

@Composable
internal fun StudyRoomHeader(roster: RoomRoster, canInvite: Boolean, rtcStatus: String,
    onInvite: () -> Unit, onLeave: () -> Unit, onNat: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(roster.name, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(roster.members.size.toString() + " / $ROOM_CAPACITY 人在房间",
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (roster.isHost && canInvite) OutlinedButton(onClick = onInvite,
                modifier = Modifier.weight(1f).testTag("study-room-invite")) { Text("邀请") }
            TextButton(onClick = onLeave, modifier = Modifier.testTag("study-room-leave")) {
                Text(if (roster.isHost) "关闭自习室" else "离开自习室")
            }
        }
        if (roster.isHost) {
            TextButton(onClick = onNat, modifier = Modifier.testTag("study-room-nat-host")) { Text("NAT 穿透邀请") }
            if (rtcStatus.isNotEmpty()) Text(rtcStatus, color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
internal fun NatRoomDialog(hosting: Boolean, wifiAvailable: Boolean, status: String, signalReady: Boolean,
    input: String, onInput: (String) -> Unit, onShare: () -> Unit, onGenerate: () -> Unit,
    onConnect: () -> Unit, onStop: () -> Unit, onDismiss: () -> Unit) {
    val generating = hosting && status.isNotEmpty() && !signalReady
    val generatingFirst = hosting && status.isEmpty()
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (hosting) "NAT 穿透邀请" else "NAT 穿透加入") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!wifiAvailable) Text("请先连接 Wi-Fi。", color = MaterialTheme.colorScheme.error)
                Text(when {
                    generatingFirst -> "1. 生成邀请并分享给同伴。"
                    generating -> "正在生成邀请，请稍候。"
                    hosting -> "2. 分享邀请，再粘贴对方的连接答复。"
                    else -> "1. 粘贴房主邀请。\n2. 将生成的答复发回房主。"
                }, style = MaterialTheme.typography.bodyMedium)
                if (status.isNotEmpty()) Surface(shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(status, Modifier.fillMaxWidth().padding(10.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (hosting && signalReady) OutlinedButton(onClick = onShare,
                    modifier = Modifier.fillMaxWidth().testTag("study-room-nat-share")) { Text("分享穿透邀请") }
                if (!hosting || signalReady) OutlinedTextField(input, onInput,
                    modifier = Modifier.fillMaxWidth().testTag("study-room-nat-input"),
                    label = { Text(if (hosting) "对方的连接答复" else "房主的穿透邀请") }, minLines = 2, maxLines = 3)
                if (hosting && status.isNotEmpty()) TextButton(onClick = onStop,
                    modifier = Modifier.fillMaxWidth().testTag("study-room-nat-stop")) { Text("关闭穿透通道") }
                HorizontalDivider()
                Text("Cloudflare STUN 可获知网络地址；邀请和答复只分享给信任的同伴。无 TURN 中继，校园网等可能无法直连。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }, confirmButton = {
            TextButton(enabled = wifiAvailable && (generatingFirst || ((!hosting || signalReady) && input.isNotBlank())),
                onClick = if (generatingFirst) onGenerate else onConnect,
                modifier = Modifier.testTag("study-room-nat-confirm")) {
                Text(if (generatingFirst) "生成邀请" else "连接")
            }
        }, dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

@Composable
private fun FocusChoice(title: String, subtitle: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag(tag),
        shape = MaterialTheme.shapes.medium) {
        ListItem(headlineContent = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            supportingContent = { Text(subtitle) }, trailingContent = { Icon(Icons.Outlined.PlayArrow, null) },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface))
    }
}

@Composable
private fun RoomNameDialog(nickname: String, onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("${nickname.take(10)}的自习室") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("创建自习室") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it.take(ROOM_NAME_LIMIT) }, singleLine = true, label = { Text("房间名称") },
                modifier = Modifier.fillMaxWidth().testTag("study-room-name"))
            Text(SHARE_NOTICE, style = MaterialTheme.typography.bodyMedium)
        }
    }, confirmButton = { TextButton(onClick = { onCreate(name.trim()) }, enabled = name.isNotBlank()) { Text("创建并广播") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
private fun ProfileDialog(viewModel: StudyRoomViewModel, profile: RoomProfile, onDismiss: () -> Unit) {
    var nickname by rememberSaveable { mutableStateOf(profile.nickname) }
    var avatar by rememberSaveable { mutableStateOf(profile.avatar) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true; error = null
            try { avatar = viewModel.importAvatar(uri) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { error = "无法读取这张图片，请换一张。" }
            finally { busy = false }
        }
    }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("自习室资料") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Avatar(RoomProfile(nickname, avatar), 48)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                    TextButton(onClick = { picker.launch("image/*") }, enabled = !busy) { Text("选择头像") }
                    if (avatar.isNotEmpty()) TextButton(onClick = { avatar = "" }, enabled = !busy) { Text("移除") }
                }
            }
            OutlinedTextField(nickname, { nickname = it.take(NICKNAME_LIMIT) }, singleLine = true,
                label = { Text("昵称") }, modifier = Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        TextButton(enabled = !busy && nickname.isNotBlank(), onClick = {
            scope.launch {
                busy = true; error = null
                try { viewModel.saveProfile(nickname, avatar); onDismiss() }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { error = "无法保存资料，请重试。" }
                finally { busy = false }
            }
        }) { Text("保存") }
    }, dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") } })
}

@Composable
private fun Avatar(profile: RoomProfile, size: Int) {
    val image by produceState<ImageBitmap?>(null, profile.avatar) {
        value = withContext(Dispatchers.IO) { decodeRoomAvatar(profile.avatar)?.asImageBitmap() }
    }
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(size.dp)) {
        Box(contentAlignment = Alignment.Center) {
            image?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape)) }
                ?: Text(profile.nickname.take(1), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
internal fun MemberCard(member: RoomMember, rank: Int) {
    val status = member.focus.status
    val colors = MaterialTheme.colorScheme
    val (tone, symbol) = when (status) {
        RoomStatus.FOCUSING -> colors.primary to Icons.Outlined.FiberManualRecord
        RoomStatus.PAUSED -> colors.secondary to Icons.Outlined.Pause
        RoomStatus.RESTING -> colors.tertiary to Icons.Outlined.Bedtime
        RoomStatus.IDLE -> colors.onSurfaceVariant to Icons.Outlined.RadioButtonUnchecked
        RoomStatus.DISTRACTED -> colors.error to Icons.Outlined.Schedule
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(shape = MaterialTheme.shapes.small,
                color = if (rank == 1) colors.primaryContainer else colors.surfaceVariant,
                contentColor = if (rank == 1) colors.onPrimaryContainer else colors.onSurfaceVariant,
                modifier = Modifier.widthIn(min = 24.dp)) {
                Box(Modifier.padding(4.dp), contentAlignment = Alignment.Center) {
                    Text(rank.toString(), style = MaterialTheme.typography.labelMedium)
                }
            }
            Avatar(member.profile, 40)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(member.profile.nickname, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.testTag("study-room-nickname"))
                if (member.id == HOST_ID) Text("房主", style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(symbol, null, Modifier.size(12.dp), tint = tone)
                    Text(status.label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(96.dp)) {
                MemberTodayDuration(member.focus.todaySeconds)
                Text("今日专注", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
        if (status != RoomStatus.IDLE) {
            Row(Modifier.fillMaxWidth().padding(start = 32.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(member.focus.task ?: "自由专注", Modifier.weight(1f).testTag("study-room-member-task"),
                    maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                MemberElapsed(member, Modifier)
            }
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant)
}

/** Keep the complete value in the allocated metric column, even at large font scales. */
@Composable
private fun MemberTodayDuration(seconds: Long) {
    val text = compactFocusDuration(seconds)
    val base = MaterialTheme.typography.titleLarge.copy(fontFamily = RoomNumerals,
        fontFeatureSettings = "tnum", fontWeight = FontWeight.Medium, letterSpacing = 0.sp)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Leave a few device pixels beyond the measured glyph advance to avoid intrinsic rounding clipping.
        val available = (constraints.maxWidth - 4).coerceAtLeast(1)
        val fitted = remember(text, base, measurer, available) {
            ((base.fontSize.value.toInt().coerceAtLeast(1)) downTo 1).firstOrNull { size ->
                !measurer.measure(AnnotatedString(text),
                    style = base.copy(fontSize = size.sp, lineHeight = (size * 1.22f).sp),
                    maxLines = 1, softWrap = false, constraints = Constraints(maxWidth = available)).hasVisualOverflow
            } ?: 1
        }.sp
        Text(text, Modifier.fillMaxWidth().testTag("study-room-today-duration"),
            style = base.copy(fontSize = fitted, lineHeight = fitted * 1.22f),
            color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
    }
}

@Composable
private fun MemberElapsed(member: RoomMember, modifier: Modifier) {
    val seconds = if (!member.focus.ticking) member.focus.seconds else {
        val now by produceState(SystemClock.elapsedRealtime(), member.id) {
            while (true) { delay(1_000); value = SystemClock.elapsedRealtime() }
        }
        member.focus.displaySeconds(member.receivedAt, now)
    }
    val time = if (seconds < 3_600) "${seconds / 60}分 ${seconds % 60}秒"
        else "${seconds / 3_600}时 ${seconds / 60 % 60}分"
    Text(time, modifier, style = MaterialTheme.typography.labelMedium.copy(fontFamily = RoomNumerals, fontWeight = FontWeight.Medium, fontSize = 14.sp, fontFeatureSettings = "tnum", letterSpacing = 0.2.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
