package com.alondra1.app.navigation

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import com.alondra1.app.AppContainer
import com.alondra1.app.auth.CloudAccountSection
import com.alondra1.app.auth.LocalOnlyAccountSection
import com.alondra1.app.data.settings.Settings
import com.alondra1.app.data.settings.Tab
import com.alondra1.app.design.HeyGendaTheme
import com.alondra1.app.domain.SmartView
import com.alondra1.app.features.calendar.CalendarScreen
import com.alondra1.app.features.calendar.CalendarViewModel
import com.alondra1.app.features.calendar.EventEditorScreen
import com.alondra1.app.features.calendar.EventEditorViewModel
import com.alondra1.app.features.notes.NEW_NOTE
import com.alondra1.app.features.notes.NoteEditorScreen
import com.alondra1.app.features.notes.NoteEditorViewModel
import com.alondra1.app.features.notes.NotesScreen
import com.alondra1.app.features.notes.NotesViewModel
import com.alondra1.app.features.onboarding.WelcomeScreen
import com.alondra1.app.features.search.SearchScreen
import com.alondra1.app.features.search.SearchViewModel
import com.alondra1.app.features.settings.SettingsScreen
import com.alondra1.app.features.todo.TaskDetailScreen
import com.alondra1.app.features.todo.TaskDetailViewModel
import com.alondra1.app.features.todo.TodoScreen
import com.alondra1.app.features.todo.TodoSelection
import com.alondra1.app.features.todo.TodoViewModel
import com.alondra1.app.features.todo.ListsScreen
import com.alondra1.app.ui.LocalContainer
import com.alondra1.app.ui.LocalSnackbar
import com.alondra1.app.ui.LocalTimeFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

object Routes {
    const val MY_DAY = "myday"
    const val PLANNED = "planned"
    const val LISTS = "lists"
    const val NOTES = "notes"
    /** A list or smart list opened from Lists: "v-<SmartView>" or "l-<list id>". */
    const val LIST = "list/{key}"
    fun list(selection: TodoSelection) = "list/" + when (selection) {
        is TodoSelection.View -> "v-" + selection.view.name
        is TodoSelection.List -> "l-" + selection.id
    }
    fun selection(key: String?): TodoSelection? = when {
        key == null -> null
        key.startsWith("v-") -> SmartView.entries.firstOrNull { it.name == key.drop(2) }?.let { TodoSelection.View(it) }
        key.startsWith("l-") -> TodoSelection.List(key.drop(2))
        else -> null
    }
    const val TASK = "task/{id}"
    const val NOTE = "note/{id}"
    const val EVENT = "event/{id}"
    const val NEW_EVENT = "event-new?date={date}"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val BACKGROUND = "settings/background"
    const val TAGS = "settings/tags"
    const val TAGGED = "tag/{id}"
    fun tagged(id: String) = "tag/$id"
    const val NOTE_CONFLICT = "note-conflict/{issue}"
    fun noteConflict(issueId: Long) = "note-conflict/$issueId"
    fun task(id: String) = "task/$id"
    fun note(id: String) = "note/$id"
    fun event(id: String) = "event/$id"
    fun newEvent(date: LocalDate) = "event-new?date=$date"
}

private data class TopLevel(val tab: Tab, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

/** Exactly four primary destinations, in this order (Android UI spec §4). Outline icons; filled when selected. */
private val TOP_LEVEL = listOf(
    TopLevel(Tab.MY_DAY, "My Day", Icons.Outlined.WbSunny, Icons.Filled.WbSunny),
    TopLevel(Tab.PLANNED, "Planned", Icons.Outlined.CalendarMonth, Icons.Filled.CalendarMonth),
    TopLevel(Tab.LISTS, "Lists", Icons.AutoMirrored.Outlined.List, Icons.AutoMirrored.Filled.List),
    TopLevel(Tab.NOTES, "Notes", Icons.Outlined.StickyNote2, Icons.Filled.StickyNote2),
)

/** Root composable: theme, first run, adaptive navigation. */
@Composable
fun HeyGendaRoot(
    container: AppContainer,
    newIntents: Flow<Intent> = emptyFlow(),
    accountSection: @Composable () -> Unit = { if (container.cloud != null) CloudAccountSection(container) else LocalOnlyAccountSection() },
) {
    val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
    val loaded = settings ?: return
    HeyGendaTheme(loaded.theme) {
        val snackbar = remember { SnackbarHostState() }
        CompositionLocalProvider(LocalContainer provides container, LocalSnackbar provides snackbar, LocalTimeFormat provides loaded.timeFormat) {
            // The workspace background is drawn on the plain background color, behind every screen.
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                if (loaded.onboardingComplete) com.alondra1.app.design.WorkspaceBackground(loaded.background)
                Surface(Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground) {
                    if (!loaded.onboardingComplete) {
                        val scope = rememberCoroutineScope()
                        WelcomeScreen { examples ->
                            scope.launch {
                                container.todo.ensureDefaultList()
                                if (examples) container.todo.addExamples()
                                container.settings.setOnboardingComplete()
                            }
                        }
                    } else {
                        AppScaffold(container, loaded, snackbar, newIntents, accountSection)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppScaffold(
    container: AppContainer,
    settings: Settings,
    snackbar: SnackbarHostState,
    newIntents: Flow<Intent>,
    accountSection: @Composable () -> Unit,
) {
    val nav = rememberNavController()
    val width = LocalConfiguration.current.screenWidthDp
    val useRail = width >= 600
    val twoPane = width >= 840
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val topLevel = route in TOP_LEVEL.map { it.tab.route }
    val scope = rememberCoroutineScope()
    val startTab = rememberSaveable { settings.lastTab.route }
    // While typing (composer, search), the bottom navigation steps aside so the field stays above the keyboard.
    val imeVisible = WindowInsets.isImeVisible
    val showBar = topLevel && !useRail && !imeVisible

    LaunchedEffect(newIntents) { newIntents.collect { nav.handleDeepLink(it) } }

    fun go(tab: Tab) {
        scope.launch { container.settings.setLastTab(tab) }
        nav.navigate(tab.route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    // An invitation link: the Lists screen, where Shared lists shows it.
    val invite by com.alondra1.app.features.shared.SharedInvites.pending.collectAsState()
    LaunchedEffect(invite) { if (invite != null && route != Routes.LISTS) go(Tab.LISTS) }

    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent, // the root draws the background and picture
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = if (topLevel && !useRail) WindowInsets(0) else WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
        bottomBar = { if (showBar) BottomBar(route) { go(it) } },
    ) { padding ->
        Row(Modifier.padding(padding).fillMaxSize()) {
            if (useRail) {
                NavigationRail(Modifier.testTag("navRail")) {
                    TOP_LEVEL.forEach { item ->
                        val selected = route == item.tab.route || (route != null && belongsTo(route) == item.tab)
                        NavigationRailItem(
                            selected = selected,
                            onClick = { go(item.tab) },
                            icon = { Icon(if (selected) item.selectedIcon else item.icon, contentDescription = null) },
                            label = { Text(item.label) },
                            modifier = Modifier.testTag("tab:${item.label}"),
                        )
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                AppNavHost(nav, container, startTab, twoPane, accountSection)
            }
        }
    }
}

/**
 * The compact bottom navigation (spec §4): four equal tabs with icon and label, a subtle lavender pill behind the
 * selected icon plus a bolder label (not color alone), a stable 64 dp height above the system navigation bar.
 */
@Composable
private fun BottomBar(route: String?, onSelect: (Tab) -> Unit) {
    // The labels grow with the font size up to 1.5× (18 sp), then stop: at 2× four labels no longer fit side by side
    // in a 360 dp phone (found by the UI gate's large-font run). The icons and the tab names for screen readers stay.
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val base = MaterialTheme.typography.labelMedium
    val labelStyle = if (fontScale <= 1.5f) base else base.copy(fontSize = base.fontSize * (1.5f / fontScale), lineHeight = base.lineHeight * (1.5f / fontScale))
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 0.dp, modifier = Modifier.testTag("bottomNav")) {
        Column {
            androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).height(64.dp).selectableGroup()) {
                TOP_LEVEL.forEach { item ->
                    val selected = route == item.tab.route
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                            .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(item.tab) })
                            .testTag("tab:${item.label}"),
                    ) {
                        Box(
                            Modifier.size(width = 56.dp, height = 28.dp).background(
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else androidx.compose.ui.graphics.Color.Transparent,
                                androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(if (selected) item.selectedIcon else item.icon, contentDescription = null, modifier = Modifier.size(22.dp),
                                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(item.label, style = labelStyle, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }
}

private fun belongsTo(route: String): Tab? = when {
    route.startsWith("list") -> Tab.LISTS
    route.startsWith("task") -> Tab.MY_DAY
    route.startsWith("note") -> Tab.NOTES
    route.startsWith("event") -> Tab.PLANNED
    else -> null
}

@Composable
private fun AppNavHost(nav: NavHostController, container: AppContainer, start: String, twoPane: Boolean, accountSection: @Composable () -> Unit) {
    CompositionLocalProvider(com.alondra1.app.features.notes.LocalOpenNoteConflict provides { nav.navigate(Routes.noteConflict(it)) }) {
    NavHost(navController = nav, startDestination = start) {
        composable(Routes.MY_DAY) {
            val vm: TodoViewModel = viewModel(key = "todo-myday") { TodoViewModel(container, TodoSelection.View(SmartView.MY_DAY)) }
            TaskScreenWithPane(nav, container, vm, twoPane)
        }
        composable(Routes.PLANNED) {
            val vm: TodoViewModel = viewModel(key = "todo-planned") { TodoViewModel(container, TodoSelection.View(SmartView.PLANNED)) }
            var mode by rememberSaveable { mutableStateOf(PlannedMode.LIST) }
            val switch: @Composable () -> Unit = { PlannedSwitch(mode) { mode = it } }
            if (mode == PlannedMode.LIST) {
                TaskScreenWithPane(nav, container, vm, twoPane, belowHeader = switch)
            } else {
                val calendar: CalendarViewModel = viewModel { CalendarViewModel(container) }
                Column(Modifier.fillMaxSize()) {
                    com.alondra1.app.design.AppHeader(title = "Planned", icon = Icons.Outlined.CalendarMonth,
                        onSearch = { nav.navigate(Routes.SEARCH) }, onAccount = { nav.navigate(Routes.SETTINGS) })
                    switch()
                    CalendarScreen(
                        calendar,
                        onOpenEvent = { nav.navigate(Routes.event(it)) },
                        onNewEvent = { nav.navigate(Routes.newEvent(it)) },
                        onOpenTask = { nav.navigate(Routes.task(it)) },
                        onSearch = { nav.navigate(Routes.SEARCH) },
                        onSettings = { nav.navigate(Routes.SETTINGS) },
                        embedded = true,
                    )
                }
            }
        }
        composable(Routes.LISTS) {
            val vm: TodoViewModel = viewModel(key = "todo-lists") { TodoViewModel(container, TodoSelection.View(SmartView.ALL)) }
            ListsScreen(vm, onOpen = { nav.navigate(Routes.list(it)) }, onSearch = { nav.navigate(Routes.SEARCH) }, onSettings = { nav.navigate(Routes.SETTINGS) })
        }
        composable(Routes.LIST, arguments = listOf(navArgument("key") { type = NavType.StringType })) { entry ->
            val key = entry.arguments?.getString("key")
            val selection = Routes.selection(key) ?: TodoSelection.View(SmartView.ALL)
            val vm: TodoViewModel = viewModel(key = "todo-$key") { TodoViewModel(container, selection) }
            TaskScreenWithPane(nav, container, vm, twoPane, onBack = { nav.popBackStack() })
        }
        composable(Routes.TASK, arguments = listOf(navArgument("id") { type = NavType.StringType }),
            deepLinks = listOf(navDeepLink { uriPattern = "alondra1://task/{id}" })) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val vm: TaskDetailViewModel = viewModel { TaskDetailViewModel(container, id) }
            TaskDetailScreen(vm, onClose = { nav.popBackStack() })
        }
        composable(Routes.NOTES) {
            val vm: NotesViewModel = viewModel { NotesViewModel(container) }
            if (twoPane) {
                var selected by rememberSaveable { mutableStateOf<String?>(null) }
                var generation by rememberSaveable { mutableStateOf(0) }
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        NotesScreen(vm, onOpen = { selected = it; generation++ }, onSearch = { nav.navigate(Routes.SEARCH) },
                            onSettings = { nav.navigate(Routes.SETTINGS) }, selectedId = selected)
                    }
                    VerticalDivider()
                    Box(Modifier.width(460.dp).fillMaxHeight().testTag("detailPane")) {
                        selected?.let { id ->
                            val editor: NoteEditorViewModel = viewModel(key = "note-$id-$generation") { NoteEditorViewModel(container, createSavedStateHandle(), id) }
                            NoteEditorScreen(editor, onClose = { selected = null }, showBack = false,
                                onOpenTask = { nav.navigate(Routes.task(it)) }, onOpenEvent = { nav.navigate(Routes.event(it)) },
                                // Close the pane first so it cannot show (or save) the version from before the choice.
                                onCompare = { selected = null; nav.navigate(Routes.noteConflict(it)) })
                        } ?: com.alondra1.app.ui.EmptyState(Icons.Outlined.StickyNote2, "No note selected", "Choose a note or start a new one.")
                    }
                }
            } else {
                NotesScreen(vm, onOpen = { nav.navigate(Routes.note(it)) }, onSearch = { nav.navigate(Routes.SEARCH) }, onSettings = { nav.navigate(Routes.SETTINGS) })
            }
        }
        composable(Routes.NOTE, arguments = listOf(navArgument("id") { type = NavType.StringType }),
            deepLinks = listOf(navDeepLink { uriPattern = "alondra1://note/{id}" })) { entry ->
            val id = entry.arguments?.getString("id") ?: NEW_NOTE
            val vm: NoteEditorViewModel = viewModel { NoteEditorViewModel(container, createSavedStateHandle(), id) }
            NoteEditorScreen(vm, onClose = { nav.popBackStack() }, onOpenTask = { nav.navigate(Routes.task(it)) }, onOpenEvent = { nav.navigate(Routes.event(it)) },
                onCompare = { nav.navigate(Routes.noteConflict(it)) })
        }
        composable(Routes.EVENT, arguments = listOf(navArgument("id") { type = NavType.StringType }),
            deepLinks = listOf(navDeepLink { uriPattern = "alondra1://event/{id}" })) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val vm: EventEditorViewModel = viewModel { EventEditorViewModel(container, id, null) }
            EventEditorScreen(vm, onClose = { nav.popBackStack() }, onMeetingNotes = { nav.navigate(Routes.note(it)) })
        }
        composable(Routes.NEW_EVENT, arguments = listOf(navArgument("date") { type = NavType.StringType; nullable = true })) { entry ->
            val date = entry.arguments?.getString("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val vm: EventEditorViewModel = viewModel { EventEditorViewModel(container, null, date) }
            EventEditorScreen(vm, onClose = { nav.popBackStack() })
        }
        composable(Routes.SEARCH) {
            val vm: SearchViewModel = viewModel { SearchViewModel(container) }
            SearchScreen(vm, onBack = { nav.popBackStack() }, onTask = { nav.navigate(Routes.task(it)) },
                onNote = { nav.navigate(Routes.note(it)) }, onEvent = { nav.navigate(Routes.event(it)) })
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = { nav.popBackStack() }, accountSection = accountSection, onBackground = { nav.navigate(Routes.BACKGROUND) },
                onTags = { nav.navigate(Routes.TAGS) })
        }
        composable(Routes.TAGS) {
            com.alondra1.app.features.tags.TagsScreen(onBack = { nav.popBackStack() }, onShowItems = { nav.navigate(Routes.tagged(it)) })
        }
        composable(Routes.TAGGED, arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            com.alondra1.app.features.tags.TaggedItemsScreen(entry.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() },
                onTask = { nav.navigate(Routes.task(it)) }, onNote = { nav.navigate(Routes.note(it)) }, onEvent = { nav.navigate(Routes.event(it)) })
        }
        composable(Routes.BACKGROUND) {
            com.alondra1.app.features.settings.BackgroundScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.NOTE_CONFLICT, arguments = listOf(navArgument("issue") { type = NavType.LongType })) { entry ->
            com.alondra1.app.features.notes.NoteConflictScreen(container, entry.arguments?.getLong("issue") ?: 0L, onClose = { nav.popBackStack() },
                onResolved = { id ->
                    // Leave the compare screen and the note opened before it, then show the result fresh.
                    nav.popBackStack()
                    if (nav.currentDestination?.route == Routes.NOTE) nav.popBackStack()
                    if (id != null) nav.navigate(Routes.note(id))
                })
        }
    }
    }
}

enum class PlannedMode { LIST, CALENDAR }

/** Planned shows tasks by date, or the calendar (events with dated tasks): the calendar lives here (spec §4). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PlannedSwitch(mode: PlannedMode, onChange: (PlannedMode) -> Unit) {
    androidx.compose.material3.SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = com.alondra1.app.design.Space.screen).padding(bottom = 8.dp)) {
        PlannedMode.entries.forEachIndexed { i, m ->
            SegmentedButton(
                selected = mode == m,
                onClick = { onChange(m) },
                shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(i, PlannedMode.entries.size),
                modifier = Modifier.testTag(if (m == PlannedMode.LIST) "plannedList" else "plannedCalendar"),
            ) { Text(if (m == PlannedMode.LIST) "List" else "Calendar") }
        }
    }
}

/** A task screen, with the task detail beside it on wide screens. */
@Composable
private fun TaskScreenWithPane(
    nav: NavHostController, container: AppContainer, vm: TodoViewModel, twoPane: Boolean,
    onBack: (() -> Unit)? = null, belowHeader: @Composable () -> Unit = {},
) {
    if (twoPane) {
        var selected by rememberSaveable { mutableStateOf<String?>(null) }
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                TodoScreen(vm, onOpenTask = { selected = it }, onSearch = { nav.navigate(Routes.SEARCH) },
                    onSettings = { nav.navigate(Routes.SETTINGS) }, selectedTaskId = selected, onBack = onBack, belowHeader = belowHeader)
            }
            VerticalDivider()
            Box(Modifier.width(420.dp).fillMaxHeight().testTag("detailPane")) {
                selected?.let { id ->
                    val detail: TaskDetailViewModel = viewModel(key = "task-$id") { TaskDetailViewModel(container, id) }
                    TaskDetailScreen(detail, onClose = { selected = null }, showBack = false)
                } ?: com.alondra1.app.design.CompactEmptyState(Icons.Outlined.TaskAlt, "No task selected", "Choose a task to see its details.")
            }
        }
    } else {
        TodoScreen(vm, onOpenTask = { nav.navigate(Routes.task(it)) }, onSearch = { nav.navigate(Routes.SEARCH) },
            onSettings = { nav.navigate(Routes.SETTINGS) }, onBack = onBack, belowHeader = belowHeader)
    }
}
