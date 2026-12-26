package io.github.byturns.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.byturns.app.R
import io.github.byturns.app.data.Checklist
import io.github.byturns.app.data.ChecklistKind
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun ListsScreen(model: AppViewModel, nav: Navigator, modifier: Modifier) {
    val lists = model.checklists.collectAsStateWithLifecycle().value ?: return
    val items = model.items.collectAsStateWithLifecycle().value ?: return
    val rotations = model.rotations.collectAsStateWithLifecycle().value ?: return
    val counts = remember(items) { items.groupingBy { it.checklistId }.eachCount() }
    if (lists.isEmpty()) return EmptyScreen(R.string.lists_empty, R.string.new_checklist, modifier, R.string.paste_list to { nav.open("addText/") }) { nav.open("editList") }

    LazyColumn(modifier.fillMaxSize(), contentPadding = listPadding) {
        fun rows(lists: List<Checklist>) = items(lists, { it.id }) { list ->
            val count = counts[list.id] ?: 0
            ListLine(list, Modifier.clickable { nav.open("list/${list.id}") }) {
                Text(pluralStringResource(if (list.isProcedure) R.plurals.step_count else R.plurals.item_count, count, count), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val (procedures, others) = lists.partition { it.isProcedure }
        rows(others)
        if (procedures.isNotEmpty()) sectionHeading("procedures", R.string.procedures)
        rows(procedures)
        if (rotations.isNotEmpty()) sectionHeading("rotations", R.string.rotations)
        items(rotations, { it.rotation.id }) { RotationLine(it, Modifier.clickable { nav.open("rotation/${it.rotation.id}") }) }
    }
}

@Composable
private fun ListLine(list: Checklist, modifier: Modifier = Modifier, end: @Composable () -> Unit) = Column(modifier) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = sideMargin + 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        ColourDot(ListColour.of(list.colour).color, 12)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(list.name, style = MaterialTheme.typography.bodyLarge)
            Text(list.kindInWords(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        end()
    }
    HorizontalDivider(Modifier.padding(horizontal = sideMargin), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}

/** "Routine · Every day at 07:00", or "Recurring list", whose items each have their own repeat. */
@Composable
fun Checklist.kindInWords(): String = when (kind) {
    ChecklistKind.ROUTINE -> stringResource(R.string.routine_and_rule, schedule.inWords(false))
    ChecklistKind.RECURRING -> stringResource(R.string.kind_recurring)
    ChecklistKind.PROCEDURE -> stringResource(R.string.kind_procedure)
}

/** Drag by the handle. Today shows the checklists in the same order. */
@Composable
fun ReorderListsScreen(model: AppViewModel, nav: Navigator) {
    val saved = model.checklists.collectAsStateWithLifecycle().value ?: return
    val places = remember { saved.toMutableStateList() }
    fun save() = model.launch { model.store.reorderChecklists(places.toList()) }
    fun move(from: Int, to: Int): Boolean {
        if (to !in places.indices) return false
        places.add(to, places.removeAt(from)); return true
    }
    Scaffold(topBar = {
        BackBar(stringResource(R.string.reorder_lists), nav::back) { TextButton(nav::back) { Text(stringResource(R.string.done)) } }
    }) { padding ->
        val scroll = rememberLazyListState()
        val dragging = rememberReorderableLazyListState(scroll) { from, to -> move(from.index, to.index) }
        val up = stringResource(R.string.move_up)
        val down = stringResource(R.string.move_down)
        LazyColumn(Modifier.padding(padding).fillMaxSize(), scroll, contentPadding = listPadding) {
            items(places, { it.id }) { list ->
                ReorderableItem(dragging, list.id) {
                    ListLine(list, Modifier.semantics {
                        customActions = listOf(up to -1, down to 1).map { (label, by) ->
                            CustomAccessibilityAction(label) { places.indexOf(list).let { move(it, it + by) }.also { if (it) save() } }
                        }
                    }) {
                        IconButton({}, Modifier.draggableHandle(onDragStopped = { save() })) {
                            Icon(painterResource(R.drawable.ic_drag_indicator), stringResource(R.string.drag), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
