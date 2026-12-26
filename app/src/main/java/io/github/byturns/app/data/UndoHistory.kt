package io.github.byturns.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The rows one change can touch, by ID. Deleted rows are here too, so undoing a deletion brings them back. */
data class Snapshot(
    val checklists: Map<String, Checklist>,
    val sections: Map<String, Section>,
    val items: Map<String, Item>,
    val rotations: Map<String, Rotation>,
    val occurrences: Map<String, Occurrence>,
    val entries: Map<String, RotationEntry>,
    val runs: Map<String, Run>,
    val steps: Map<String, RunStep>,
) {
    /** Only the rows that are different in [other], or missing from it. */
    fun minus(other: Snapshot) = Snapshot(
        checklists.filter { other.checklists[it.key] != it.value }, sections.filter { other.sections[it.key] != it.value },
        items.filter { other.items[it.key] != it.value }, rotations.filter { other.rotations[it.key] != it.value },
        occurrences.filter { other.occurrences[it.key] != it.value }, entries.filter { other.entries[it.key] != it.value },
        runs.filter { other.runs[it.key] != it.value }, steps.filter { other.steps[it.key] != it.value },
    )
}

/** One change: its rows as they were, and as they became. */
data class Change(val before: Snapshot, val after: Snapshot)

/** @property version goes up with every change, undo and redo. */
data class UndoState(val canUndo: Boolean = false, val canRedo: Boolean = false, val version: Int = 0)

/** What can be undone and redone, until the app is closed. As in a word processor, a new change clears what could be redone. */
class UndoHistory(private val limit: Int = 100) {
    private val done = ArrayDeque<Change>()
    private val undone = ArrayDeque<Change>()
    private val _state = MutableStateFlow(UndoState())
    val state = _state.asStateFlow()

    fun add(change: Change) {
        done.addLast(change)
        if (done.size > limit) done.removeFirst()
        undone.clear()
        publish()
    }

    fun undo(): Change? = done.removeLastOrNull()?.also { undone.addLast(it); publish() }
    fun redo(): Change? = undone.removeLastOrNull()?.also { done.addLast(it); publish() }

    /** After a restore, as the rows it knew are gone. */
    fun clear() { done.clear(); undone.clear(); publish() }

    private fun publish() { _state.value = UndoState(done.isNotEmpty(), undone.isNotEmpty(), _state.value.version + 1) }
}
