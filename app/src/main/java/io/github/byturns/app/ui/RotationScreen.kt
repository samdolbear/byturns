package io.github.byturns.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.byturns.app.R
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** In Lists: its name, and whose turn it is. */
@Composable
fun RotationLine(state: RotationState, modifier: Modifier) = Column(modifier) {
    Column(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = sideMargin + 6.dp, vertical = 8.dp), Arrangement.Center) {
        Text(state.rotation.name, style = MaterialTheme.typography.bodyLarge)
        Text(
            state.now?.let { stringResource(R.string.turn_now, it.procedure.name) } ?: stringResource(R.string.rotation_empty_short),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    HorizontalDivider(Modifier.padding(horizontal = sideMargin), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}

/** Whose turn it is, and the order. Procedures are dragged by the handle. */
@Composable
fun RotationScreen(id: String, model: AppViewModel, nav: Navigator, undo: UndoBar) {
    val state = (model.rotations.collectAsStateWithLifecycle().value ?: return).find { it.rotation.id == id } ?: return LaunchedEffect(Unit) { nav.back() }
    val lists = model.checklists.collectAsStateWithLifecycle().value ?: return
    val ids = state.turns.map { it.procedure.id }
    val others = lists.filter { it.isProcedure && it.id !in ids }
    var naming by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    val deleted = stringResource(R.string.deleted)
    fun save(procedures: List<String>) = model.launch { model.store.saveRotation(state.rotation, procedures) }

    Scaffold(
        topBar = {
            BackBar(state.rotation.name, nav::back) {
                UndoButtons(model)
                MoreMenu(R.string.rename to { naming = true }, R.string.delete to { model.launch { model.store.deleteRotation(state.rotation); undo.show(deleted.format(state.rotation.name), model) }; nav.back() })
            }
        },
        snackbarHost = { SnackbarHost(undo.host) },
    ) { padding ->
        val turns = remember(state.turns) { state.turns.toMutableStateList() }
        fun move(from: Int, to: Int): Boolean {
            if (from !in turns.indices || to !in turns.indices) return false
            turns.add(to, turns.removeAt(from)); return true
        }
        val scroll = rememberLazyListState()
        // By key, as the first row of the screen isn't a turn.
        val dragging = rememberReorderableLazyListState(scroll) { from, to -> move(turns.indexOfFirst { it.entry.id == from.key }, turns.indexOfFirst { it.entry.id == to.key }) }
        LazyColumn(Modifier.padding(padding).fillMaxSize(), scroll, contentPadding = listPadding) {
            item("now") {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                    val now = state.now
                    if (now == null) Text(stringResource(if (others.isEmpty()) R.string.rotation_no_procedures else R.string.rotation_empty), style = MaterialTheme.typography.bodyLarge)
                    else {
                        Text(stringResource(R.string.turn_now, now.procedure.name), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.turn_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button({ nav.open("list/${now.procedure.id}") }) { Text(stringResource(R.string.open_steps)) }
                            OutlinedButton({ model.launch { model.store.skipTurn(id) } }) { Text(stringResource(R.string.skip_turn)) }
                        }
                    }
                }
            }
            items(turns, { it.entry.id }) { turn ->
                ReorderableItem(dragging, turn.entry.id) {
                    val up = stringResource(R.string.move_up)
                    val down = stringResource(R.string.move_down)
                    TurnLine(
                        turn, isNow = turn.entry.id == state.now?.entry?.id, { nav.open("list/${turn.procedure.id}") }, { save(ids - turn.procedure.id) },
                        Modifier.semantics {
                            customActions = listOf(up to -1, down to 1).map { (label, by) ->
                                CustomAccessibilityAction(label) { turns.indexOf(turn).let { move(it, it + by) }.also { if (it) save(turns.map { its -> its.procedure.id }) } }
                            }
                        },
                    ) {
                        IconButton({}, Modifier.draggableHandle(onDragStopped = { save(turns.map { it.procedure.id }) })) {
                            Icon(painterResource(R.drawable.ic_drag_indicator), stringResource(R.string.drag), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (others.isNotEmpty()) item("add") { TextButton({ adding = true }, Modifier.padding(horizontal = 6.dp)) { Text(stringResource(R.string.add_procedure)) } }
        }
    }
    if (naming) RotationName(state.rotation.name, { naming = false }) { name -> naming = false; model.launch { model.store.saveRotation(state.rotation.copy(name = name), ids) } }
    if (adding) AlertDialog(
        { adding = false },
        title = { Text(stringResource(R.string.add_procedure)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (list in others) Text(list.name, Modifier.fillMaxWidth().clickable { adding = false; save(ids + list.id) }.padding(vertical = 14.dp), style = MaterialTheme.typography.bodyLarge)
            }
        },
        confirmButton = { TextButton({ adding = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun TurnLine(turn: Turn, isNow: Boolean, onOpen: () -> Unit, onRemove: () -> Unit, modifier: Modifier, handle: @Composable () -> Unit) = Column(modifier) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(onClick = onOpen).padding(vertical = 8.dp)) {
            Text(turn.procedure.name, style = MaterialTheme.typography.bodyLarge, fontWeight = if (isNow) FontWeight.SemiBold else null, color = if (isNow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(
                turn.lastDone?.let { stringResource(R.string.last_done, shortDate(it)) } ?: stringResource(R.string.never_done),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onRemove) { Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.take_out, turn.procedure.name), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        handle()
    }
    HorizontalDivider(Modifier.padding(horizontal = sideMargin), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}

@Composable
fun RotationName(old: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(old) }
    AlertDialog(
        onClose,
        title = { Text(stringResource(if (old.isEmpty()) R.string.new_rotation else R.string.rename)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (old.isEmpty()) Text(stringResource(R.string.rotation_note))
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.rotation_name)) }, singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences))
            }
        },
        confirmButton = { TextButton({ onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
