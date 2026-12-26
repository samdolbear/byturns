package io.github.byturns.app.ui

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.byturns.app.R
import io.github.byturns.app.data.Rotation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * Where the user is. Kept as short text, such as "list/<id>#<visit>", so it survives the phone closing the app.
 *
 * Each visit has its own number. A screen remembers what was typed in it, so without one, a second "New item"
 * would open with the first item's text and ID, and save over it.
 */
@Stable
class Navigator(start: List<String>) {
    val stack = start.toMutableStateList()
    val current get() = stack.last()
    fun open(place: String) { if (current.substringBefore('#') != place) stack.add("$place#${UUID.randomUUID()}") }
    /** For something new to show in a screen that may be open already. */
    fun openAgain(place: String) { stack.add("$place#${UUID.randomUUID()}") }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    /** Coming back here starts afresh, from what is saved. */
    fun renew() { stack[stack.lastIndex] = "${current.substringBefore('#')}#${UUID.randomUUID()}" }
    fun tab(place: String) { stack.clear(); stack.add(TODAY); if (place != TODAY) stack.add(place) }

    companion object {
        const val TODAY = "today"
        const val WEEK = "week"
        const val LISTS = "lists"
        const val SETTINGS = "settings"
        const val BACKUPS = "backups"
        const val REMINDERS = "reminders"
        const val REORDER_LISTS = "reorderLists"
        val Saver = listSaver<Navigator, String>({ it.stack.toList() }, ::Navigator)
    }
}

/**
 * Shown only after a deletion, as what was deleted is no longer there to see. It goes after 5 seconds (longer if the
 * phone's accessibility settings ask for it), or at the next change, so its button can only undo that deletion.
 */
class UndoBar(val host: SnackbarHostState, private val scope: CoroutineScope, private val undo: String, private val millis: Long) {
    private var showing: Job? = null

    fun show(message: String, model: AppViewModel) {
        val version = model.store.undoState.value.version
        showing?.cancel()
        scope.launch {
            model.store.undoState.first { it.version != version }
            showing?.cancel()
        }
        showing = scope.launch {
            val result = withTimeoutOrNull(millis) { host.showSnackbar(message, undo, duration = SnackbarDuration.Indefinite) }
            if (result == SnackbarResult.ActionPerformed) model.launch { model.store.undo() }
        }
    }
}

@Composable
private fun rememberUndoBar(): UndoBar {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val undo = stringResource(R.string.undo)
    return remember(undo) {
        val accessibility = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val millis = if (android.os.Build.VERSION.SDK_INT >= 29) {
            accessibility.getRecommendedTimeoutMillis(5_000, AccessibilityManager.FLAG_CONTENT_CONTROLS or AccessibilityManager.FLAG_CONTENT_TEXT)
        } else 5_000
        UndoBar(SnackbarHostState(), scope, undo, millis.toLong())
    }
}

@Composable
fun AppUi(model: AppViewModel) {
    val look = model.look.collectAsStateWithLifecycle().value ?: return
    val dark = isDark(look)
    val activity = LocalActivity.current as ComponentActivity
    // The status bar's icons have to follow the app's dark mode, not the phone's.
    DisposableEffect(dark) {
        val clear = android.graphics.Color.TRANSPARENT
        val style = SystemBarStyle.auto(clear, clear) { dark }
        activity.enableEdgeToEdge(style, style)
        onDispose { }
    }
    ByturnsTheme(look) {
        val nav = rememberSaveable(saver = Navigator.Saver) { Navigator(listOf(Navigator.TODAY)) }
        val undo = rememberUndoBar()
        val saved = rememberSaveableStateHolder()
        BackHandler(nav.stack.size > 1) { nav.back() }
        val openList = model.openList.collectAsStateWithLifecycle().value
        LaunchedEffect(openList) { if (openList != null) { nav.open("list/$openList"); model.openList.value = null } }
        ReminderQuestions(model)
        val incoming = model.incoming.collectAsStateWithLifecycle().value
        LaunchedEffect(incoming) {
            // A paste into a new item opens its own preview, which has taken the text by now.
            if (model.incoming.value != null) nav.openAgain("addText/")
        }
        // Forget what was typed in a screen once it is closed.
        val visited = remember { mutableSetOf<String>() }
        LaunchedEffect(nav.stack.toList()) {
            (visited - nav.stack.toSet()).filter { '#' in it }.forEach { saved.removeState(it); visited -= it }
            visited += nav.stack
        }
        AnimatedContent(nav.current, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { visit ->
            saved.SaveableStateProvider(visit) {
                val place = visit.substringBefore('#')
                val id = place.substringAfter('/', "")
                when (place.substringBefore('/')) {
                    Navigator.TODAY, Navigator.WEEK, Navigator.LISTS -> Tabs(place, model, nav, undo)
                    "list" -> ChecklistScreen(id, null, model, nav, undo)
                    "run" -> ChecklistScreen(id.substringBefore('/'), id.substringAfter('/'), model, nav, undo)
                    "rotation" -> RotationScreen(id, model, nav, undo)
                    "editList" -> EditChecklistScreen(id, model, nav, undo)
                    "editItem" -> EditItemScreen(id, null, model, nav, undo)
                    "history" -> HistoryScreen(id, model, nav)
                    "newItem" -> EditItemScreen(null, id.ifEmpty { null }, model, nav, undo)
                    "addText" -> AddTextScreen(id, model, nav)
                    Navigator.REORDER_LISTS -> ReorderListsScreen(model, nav)
                    Navigator.REMINDERS -> RemindersScreen(model, nav)
                    Navigator.BACKUPS -> BackupScreen(model, nav)
                    Navigator.SETTINGS -> SettingsScreen(look, model, nav)
                }
            }
        }
    }
}

private class Tab(val place: String, @param:StringRes val label: Int, val icon: Int)

private val tabs = listOf(
    Tab(Navigator.TODAY, R.string.today, R.drawable.ic_check_circle),
    Tab(Navigator.WEEK, R.string.this_week, R.drawable.ic_date_range),
    Tab(Navigator.LISTS, R.string.lists, R.drawable.ic_list_alt),
)

/** One choice that switches between the two, and is only there when there is a list to collapse. */
@Composable
private fun collapseAll(model: AppViewModel, setting: String, shown: Set<String>?, collapsed: StateFlow<Set<String>?>): Pair<Int, () -> Unit>? {
    val now = collapsed.collectAsStateWithLifecycle().value.orEmpty()
    if (shown.isNullOrEmpty()) return null
    return (if (now.containsAll(shown)) R.string.expand_all else R.string.collapse_all) to { model.toggleCollapsed(setting, shown) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Tabs(place: String, model: AppViewModel, nav: Navigator, undo: UndoBar) {
    val lists by model.checklists.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var addingRotation by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Scaffold(
        topBar = { 
            val collapse = when (place) {
                Navigator.TODAY -> collapseAll(model, AppViewModel.COLLAPSED_TODAY, model.today.collectAsStateWithLifecycle().value?.shownLists, model.collapsedToday)
                Navigator.WEEK -> collapseAll(model, AppViewModel.COLLAPSED_WEEK, model.week.collectAsStateWithLifecycle().value?.shownLists, model.collapsedWeek)
                else -> if (lists.orEmpty().size < 2) null else R.string.reorder_lists to { nav.open(Navigator.REORDER_LISTS) }
            }
            val share = if (place != Navigator.LISTS || lists.isNullOrEmpty()) null else R.string.share_lists to { model.share(context, lists.orEmpty()) }
            TabBar(tabs.first { it.place == place }.label, model, nav, *listOfNotNull(collapse, share, if (place == Navigator.LISTS) null else detailsChoice(model)).toTypedArray())
        },
        bottomBar = {
            NavigationBar {
                for (tab in tabs) NavigationBarItem(
                    selected = tab.place == place,
                    onClick = { nav.tab(tab.place) },
                    icon = { Icon(painterResource(tab.icon), null) },
                    label = { Text(stringResource(tab.label)) },
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton({ adding = true }) {
                Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add))
            }
        },
        snackbarHost = { SnackbarHost(undo.host) },
    ) { padding ->
        when (place) {
            Navigator.TODAY -> TodayScreen(model, nav, Modifier.padding(padding))
            Navigator.WEEK -> WeekScreen(model, nav, Modifier.padding(padding))
            else -> ListsScreen(model, nav, Modifier.padding(padding))
        }
    }
    if (adding) ModalBottomSheet({ adding = false }) {
        if (lists.orEmpty().any { !it.isProcedure }) SheetRow(R.string.new_item) { adding = false; nav.open("newItem") }
        SheetRow(R.string.paste_list) { adding = false; nav.open("addText/") }
        SheetRow(R.string.new_checklist) { adding = false; nav.open("editList") }
        if (lists.orEmpty().any { it.isProcedure }) SheetRow(R.string.new_rotation) { adding = false; addingRotation = true }
    }
    if (addingRotation) RotationName("", { addingRotation = false }) { name ->
        addingRotation = false
        val rotation = Rotation(name = name, state = unsaved)
        model.launch { model.store.saveRotation(rotation, emptyList()); nav.open("rotation/${rotation.id}") }
    }
}
