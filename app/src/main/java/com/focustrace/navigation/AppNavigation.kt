package com.focustrace.navigation
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.*
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.focustrace.data.AppContainer
import com.focustrace.ui.todo.*
import com.focustrace.ui.focus.*
import com.focustrace.ui.statistics.*
import com.focustrace.ui.settings.*
import com.focustrace.ui.studyroom.StudyRoomScreen
import com.focustrace.ui.studyroom.StudyRoomViewModel
import com.focustrace.ui.theme.LocalWarmJournal
import com.focustrace.ui.theme.LocalSoftBlue
import com.focustrace.ui.theme.SoftBlueBackdrop

private const val ROOM_FOCUS_ROUTE = "focus/from-room"
private val CompactPageMaxWidth = 640.dp
private val WidePageMinWidth = 700.dp
private val WidePageMaxWidth = 1040.dp
private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    TODO("todo", "待办", Icons.Outlined.CheckCircle),
    STATISTICS("statistics", "统计", Icons.Outlined.BarChart),
    STUDY_ROOM("study-room", "自习室", Icons.Outlined.Groups),
    PROFILE("profile", "我的", Icons.Outlined.Person)
}
@Composable
fun AppNavigation(container: AppContainer) {
    val controller = rememberNavController()
    val entry by controller.currentBackStackEntryAsState()
    val roomNotice by container.studyRoom.notice.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(roomNotice) {
        roomNotice?.let {
            snackbar.showSnackbar(it)
            container.studyRoom.consumeNotice(it)
        }
    }
    val softBlue = LocalSoftBlue.current
    val colorScheme = MaterialTheme.colorScheme
    Scaffold(modifier = if (softBlue) Modifier.background(SoftBlueBackdrop) else Modifier,
        containerColor = if (softBlue) Color.Transparent else colorScheme.background,
        contentColor = colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) }, bottomBar = {
        if (entry?.destination?.route !in listOf("report/{sessionId}", "focus", ROOM_FOCUS_ROUTE, "task-study/{taskId}")) NavigationBar(
            containerColor = if (LocalWarmJournal.current) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp
        ) {
            Tab.entries.forEach { tab ->
                NavigationBarItem(colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant), selected = entry?.destination?.route == tab.route,
                    onClick = {
                        controller.navigate(tab.route) {
                            popUpTo(controller.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }, icon = { Icon(tab.icon, contentDescription = null) }, label = { Text(tab.label) })
            }
        }
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            NavHost(controller, startDestination = Tab.TODO.route, modifier = Modifier.fillMaxSize(),
                enterTransition = {
                    val betweenTabs = Tab.entries.any { it.route == initialState.destination.route } &&
                        Tab.entries.any { it.route == targetState.destination.route }
                    fadeIn(tween(if (betweenTabs) 160 else 200))
                },
                exitTransition = { fadeOut(tween(120)) },
                popEnterTransition = { fadeIn(tween(160)) },
                popExitTransition = { fadeOut(tween(120)) }) {
                composable(Tab.TODO.route) {
                    AdaptivePageFrame { wide ->
                        TodoScreen(viewModel(factory = viewModelFactory { initializer { TodoViewModel(container) } }),
                            wide = wide, onReport = { id -> controller.navigate("report/$id") },
                            onStudy = { id -> controller.navigate("task-study/$id") { launchSingleTop = true } }) {
                            controller.navigate("focus") {
                                popUpTo(controller.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    }
                }
                composable("focus") {
                    PageFrame {
                        FocusHomeScreen(viewModel(factory = viewModelFactory { initializer { FocusViewModel(container) } }), onExit = { controller.popBackStack("todo", false) }) { id ->
                            controller.navigate("report/$id") { launchSingleTop = true }
                        }
                    }
                }
                composable(ROOM_FOCUS_ROUTE) {
                    PageFrame {
                        FocusHomeScreen(viewModel(factory = viewModelFactory { initializer { FocusViewModel(container) } }),
                            onExit = { controller.popBackStack(Tab.STUDY_ROOM.route, false) }, backLabel = "返回自习室") { id ->
                            controller.navigate("report/$id") { launchSingleTop = true }
                        }
                    }
                }
                composable("report/{sessionId}", arguments = listOf(navArgument("sessionId") { type = NavType.LongType })) { reportEntry ->
                    val sessionId = reportEntry.arguments!!.getLong("sessionId")
                    val fromStatistics = controller.previousBackStackEntry?.destination?.route == Tab.STATISTICS.route
                    val fromRoom = controller.previousBackStackEntry?.destination?.route == ROOM_FOCUS_ROUTE
                    val fromTaskStudy = controller.previousBackStackEntry?.destination?.route == "task-study/{taskId}"
                    PageFrame {
                        FocusResultScreen(viewModel(factory = viewModelFactory { initializer { FocusResultViewModel(container.focusRepository, sessionId) } }),
                            backLabel = if (fromStatistics) "返回统计" else if (fromTaskStudy) "返回学习详情" else if (fromRoom) "返回自习室" else "返回待办") {
                            if (fromStatistics || fromTaskStudy) controller.popBackStack()
                            else controller.popBackStack(if (fromRoom) Tab.STUDY_ROOM.route else Tab.TODO.route, false)
                        }
                    }
                }
                composable("task-study/{taskId}", arguments = listOf(navArgument("taskId") { type = NavType.LongType })) { studyEntry ->
                    val taskId = requireNotNull(studyEntry.arguments).getLong("taskId")
                    PageFrame {
                        TaskStudyScreen(viewModel(factory = viewModelFactory {
                            initializer { TaskStudyViewModel(taskId, container.statisticsRepository, container.taskRepository,
                                container.focusRepository, createSavedStateHandle()) }
                        }), onBack = { controller.popBackStack() }, onReport = { id -> controller.navigate("report/$id") })
                    }
                }
                composable(Tab.STATISTICS.route) {
                    AdaptivePageFrame { wide ->
                        StatisticsScreen(viewModel(factory = viewModelFactory { initializer { StatisticsViewModel(container.statisticsRepository, container.focusRepository, container.taskRepository, createSavedStateHandle()) } }), wide = wide) { id ->
                            controller.navigate("report/$id") { launchSingleTop = true }
                        }
                    }
                }
                composable(Tab.STUDY_ROOM.route) {
                    PageFrame {
                        StudyRoomScreen(viewModel(factory = viewModelFactory { initializer { StudyRoomViewModel(container) } })) {
                            controller.navigate(ROOM_FOCUS_ROUTE) { launchSingleTop = true }
                        }
                    }
                }
                composable(Tab.PROFILE.route) {
                    PageFrame {
                        ProfileScreen(viewModel(factory = viewModelFactory { initializer { SettingsViewModel(container.settingsRepository, container.backupRepository, createSavedStateHandle()) } }),
                            viewModel(factory = viewModelFactory { initializer { MusicLibraryViewModel(container.focusAudioRepository, container.focusAudioPlayer) } }))
                    }
                }
            }
        }
    }
}

@Composable
private fun AdaptivePageFrame(content: @Composable (wide: Boolean) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= WidePageMinWidth
        PageFrame(wide) { content(wide) }
    }
}

@Composable
private fun PageFrame(wide: Boolean = false, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = if (wide) WidePageMaxWidth else CompactPageMaxWidth).fillMaxSize()) {
            content()
        }
    }
}
