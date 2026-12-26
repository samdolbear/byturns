package io.github.byturns.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.byturns.app.R
import io.github.byturns.app.data.Item
import io.github.byturns.app.data.Outcome
import io.github.byturns.app.data.RowState
import io.github.byturns.app.data.Run
import io.github.byturns.app.data.Section
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.time.Instant

/** A gentle hint past this many items in a section (checklist designers keep to 5 to 9). */
private const val LONG_SECTION = 9

/** The place of a new row that hasn't been saved yet: the store dates it. */
val unsaved = RowState(Instant.EPOCH)

/** @param occurrenceId for a procedure, what it was opened from. Null if from Lists. */
@Composable
fun ChecklistScreen(id: String, occurrenceId: String?, model: AppViewModel, nav: Navigator, undo: UndoBar) {
    val isProcedure = model.checklists.collectAsStateWithLifecycle().value?.find { it.id == id }?.isProcedure ?: return
    val state = remember(id) { if (isProcedure) model.procedure(id, occurrenceId) else model.checklist(id) }.collectAsStateWithLifecycle(null).value ?: return
    var finishing by remember { mutableStateOf(false) }
    val list = state.checklist
    var reordering by rememberSaveable { mutableStateOf(false) }
    var section by remember { mutableStateOf<Section?>(null) }
    val sections = state.groups.mapNotNull { it.section }
    val context = LocalContext.current

    Scaffold(
        topBar = {
            BackBar(if (reordering) stringResource(R.string.reorder) else list.name, { if (reordering) reordering = false else nav.back() }) {
                if (!reordering) UndoButtons(model)
                if (reordering) TextButton({ reordering = false }) { Text(stringResource(R.string.done)) }
                else MoreMenu(
                    *(state.run?.let { run ->
                        val opener = state.opener
                        listOfNotNull(
                            if (run.outcome == Outcome.OPEN || state.next == null) null else R.string.start_again to { model.launch { model.store.start(state.next) }; if (occurrenceId != null) nav.open("list/$id") },
                            R.string.new_step to { nav.open("newItem/$id") },
                            if (opener == null) null else R.string.edit_opener to { nav.open("editItem/${opener.id}") },
                        ).toTypedArray()
                    } ?: emptyArray()),
                    R.string.edit_checklist to { nav.open("editList/$id") },
                    R.string.add_section to { section = Section(checklistId = id, name = "", position = (sections.maxOfOrNull { it.position } ?: -1) + 1, state = unsaved) },
                    R.string.add_several to { nav.open("addText/$id") },
                    R.string.reorder to { reordering = true },
                    R.string.share_as_text to { model.share(context, listOf(list)) },
                    detailsChoice(model),
                )
            }
        },
        floatingActionButton = {
            if (!reordering && !isProcedure) FloatingActionButton({ nav.open("newItem/$id") }) { Icon(painterResource(R.drawable.ic_add), stringResource(R.string.new_item)) }
        },
        bottomBar = {
            if (!reordering && state.run?.outcome == Outcome.OPEN && state.rows.isNotEmpty()) Button(
                { finishing = true }, Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 10.dp),
            ) { Text(stringResource(R.string.finish)) }
        },
        snackbarHost = { SnackbarHost(undo.host) },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when {
            state.rows.isEmpty() && sections.isEmpty() -> EmptyScreen(if (isProcedure) R.string.procedure_empty else R.string.checklist_empty, if (isProcedure) R.string.new_step else R.string.new_item, modifier) { nav.open("newItem/$id") }
            reordering -> Reorder(state, model, modifier)
            else -> Items(state, model, nav, modifier) { section = it }
        }
    }
    section?.let { SectionDialog(it, sections, model) { section = null } }
    if (finishing) FinishDialog(state.rows.filter { it.occurrence?.outcome == Outcome.OPEN }, { finishing = false }) { outcome ->
        finishing = false
        model.markSteps(state, state.rows.filter { it.occurrence?.outcome == Outcome.OPEN }, outcome)
    }
}

/** "Didn't" and "couldn't" mean different things later, so what is left blank is asked about, never guessed. */
@Composable
private fun FinishDialog(blank: List<ItemRow>, onClose: () -> Unit, onAnswer: (Outcome) -> Unit) = AlertDialog(
    onClose,
    title = { Text(pluralStringResource(R.plurals.steps_left, blank.size, blank.size)) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(blank.joinToString { it.item.text }, Modifier.padding(bottom = 12.dp))
            for ((outcome, label, note) in listOf(
                Triple(Outcome.DONE, R.plurals.finish_did, stringResource(R.string.finish_did_note)), Triple(Outcome.NOT_DONE, R.plurals.finish_didnt, stringResource(R.string.finish_didnt_note)),
                Triple(Outcome.SKIPPED, R.plurals.finish_couldnt, pluralStringResource(R.plurals.finish_couldnt_note, blank.size)),
            )) OutlinedButton({ onAnswer(outcome) }, Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.fillMaxWidth()) {
                    Text(pluralStringResource(label, blank.size), style = MaterialTheme.typography.bodyLarge)
                    Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    },
    confirmButton = { TextButton(onClose) { Text(stringResource(R.string.go_back)) } },
)

/** Saves the same answer for some steps, as one change. */
private fun AppViewModel.markSteps(state: ChecklistState, rows: List<ItemRow>, outcome: Outcome) {
    val run = state.run ?: return
    launch { store.markSteps(run, rows.associate { it.item.id to outcome }) }
}

@Composable
private fun StepLine(row: ItemRow, state: ChecklistState, details: Boolean, model: AppViewModel, nav: Navigator) {
    // Once its time is up, a step can't be left open.
    val untick = if (state.timeIsUp) Outcome.NOT_DONE else Outcome.OPEN
    ItemLine(
        row, aboutStep(row, details), { model.markSteps(state, listOf(row), if (row.isDone) untick else Outcome.DONE) }, { nav.open("editItem/${row.item.id}") },
        onSetAside = { model.markSteps(state, listOf(row), it) },
        setAside = listOfNotNull(Outcome.SKIPPED, Outcome.NOT_DONE, Outcome.OPEN.takeUnless { state.timeIsUp }) - row.occurrence!!.outcome,
        onHistory = { nav.open("history/${row.item.id}") },
    )
}

@Composable
private fun Items(state: ChecklistState, model: AppViewModel, nav: Navigator, modifier: Modifier, onSection: (Section) -> Unit) {
    val details = model.showDetails.collectAsStateWithLifecycle().value == true
    LazyColumn(modifier.fillMaxSize(), contentPadding = listPadding) {
        item("progress", "progress") { Progress(state) }
        for ((section, rows) in state.groups) {
            if (section != null) item(section.id, "header") {
                val due = rows.filter { it.occurrence != null && it.occurrence.outcome != Outcome.SKIPPED }
                GroupHeader(section.name, stringResource(R.string.progress, due.count { it.isDone }, due.size), Modifier.clickable { onSection(section) })
            }
            if (rows.size > LONG_SECTION) item("hint" + section?.id, "hint") {
                Text(
                    stringResource(R.string.long_section, rows.size), Modifier.padding(horizontal = sideMargin + 6.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(rows, { it.item.id }, { "item" }) { row ->
                if (state.run != null) StepLine(row, state, details, model, nav)
                else ItemLine(
                    row, aboutInList(row, state.checklist, state.today, details), { model.tick(row) }, { nav.openItem(row) }, onSetAside = { model.setAside(row, it) },
                    onEdit = { nav.open("editItem/${row.item.id}") }.takeIf { row.opensSteps }, onHistory = { nav.open("history/${row.item.id}") },
                )
            }
        }
    }
}

/** The bar fills, then "All done" fades in. */
@Composable
private fun Progress(state: ChecklistState) {
    val share by animateFloatAsState(if (state.total == 0) 0f else state.done.toFloat() / state.total, tween(300), label = "progress")
    Column(Modifier.fillMaxWidth().padding(horizontal = sideMargin + 6.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                state.run?.inWords(state.opener) ?: state.checklist.kindInWords(),
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AnimatedVisibility(state.total > 0 && state.done == state.total, enter = fadeIn(tween(300, 300)), exit = fadeOut(tween(0))) {
                Text(stringResource(R.string.all_done), Modifier.padding(end = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            }
            Text(stringResource(R.string.progress, state.done, state.total), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LinearProgressIndicator({ share }, Modifier.fillMaxWidth().padding(top = 8.dp), drawStopIndicator = {})
    }
}

/** Which time this is, as a procedure can be open for today, for an earlier day, or for no day at all. */
@Composable
private fun Run.inWords(opener: Item?): String {
    val name = opener?.text ?: stringResource(R.string.kind_procedure)
    return when {
        finishedAt != null -> stringResource(R.string.finished_at, shortDate(finishedAt.toLocalDate()), clock(finishedAt.toLocalTime()))
        outcome != Outcome.OPEN -> stringResource(R.string.not_finished, shortDate(day))
        occurrenceId == null -> stringResource(R.string.extra_time)
        else -> name
    }
}

/** Drag by the handle. An item dropped under another section's name joins that section. */
@Composable
private fun Reorder(state: ChecklistState, model: AppViewModel, modifier: Modifier) {
    val rows = remember(state.checklist.id) { state.rows.associateBy { it.item.id } }
    // Section names and items in one list: a Section is a name, an Item is a row.
    val places = remember(state.checklist.id) { mutableStateListOf<Any>().apply { state.groups.forEach { g -> g.section?.let(::add); addAll(g.rows.map { it.item }) } } }
    fun key(place: Any) = if (place is Section) place.id else (place as Item).id
    fun save() {
        var section: String? = null
        val items = places.mapNotNull { if (it is Section) { section = it.id; null } else (it as Item).copy(sectionId = section) }
        model.launch { model.store.reorderItems(items) }
    }
    fun move(from: Int, to: Int): Boolean {
        if (to !in places.indices) return false
        places.add(to, places.removeAt(from)); return true
    }
    val scroll = rememberLazyListState()
    val dragging = rememberReorderableLazyListState(scroll) { from, to -> move(from.index, to.index) }
    LazyColumn(modifier.fillMaxSize(), scroll, contentPadding = listPadding) {
        items(places, ::key) { place ->
            ReorderableItem(dragging, key(place), enabled = place is Item) {
                if (place is Section) GroupHeader(place.name, "")
                else {
                    val up = stringResource(R.string.move_up)
                    val down = stringResource(R.string.move_down)
                    val row = rows[key(place)] ?: return@ReorderableItem
                    ItemLine(
                        row, About(emptyList()), {}, {},
                        Modifier.semantics {
                            customActions = listOf(up to -1, down to 1).map { (label, by) ->
                                CustomAccessibilityAction(label) { places.indexOf(place).let { move(it, it + by) }.also { if (it) save() } }
                            }
                        },
                        handle = {
                            IconButton({}, Modifier.draggableHandle(onDragStopped = { save() })) {
                                Icon(painterResource(R.drawable.ic_drag_indicator), stringResource(R.string.drag), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionDialog(section: Section, all: List<Section>, model: AppViewModel, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(section.name) }
    val at = all.indexOfFirst { it.id == section.id }
    fun moveBy(by: Int) {
        val moved = all.toMutableList().apply { add(at + by, removeAt(at)) }
        model.launch { model.store.reorderSections(moved) }
        onClose()
    }
    AlertDialog(
        onClose,
        title = { Text(stringResource(if (at < 0) R.string.add_section else R.string.edit_section)) },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.section_name)) }, singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences))
                if (at >= 0) {
                    Row {
                        TextButton({ moveBy(-1) }, enabled = at > 0) { Text(stringResource(R.string.move_up)) }
                        TextButton({ moveBy(1) }, enabled = at < all.lastIndex) { Text(stringResource(R.string.move_down)) }
                        TextButton({ model.launch { model.store.deleteSection(section) }; onClose() }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
                    }
                    Text(stringResource(R.string.delete_section_note), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton({ model.launch { model.store.saveSection(section.copy(name = name.trim())) }; onClose() }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
