package io.github.byturns.app.schedule

import io.github.byturns.app.data.Occurrence
import io.github.byturns.app.data.Outcome
import io.github.byturns.app.data.RotationEntry

/**
 * Whose turn it is. The queue moves on when a turn is done or skipped, and stays put when it isn't, so a room not
 * cleaned this weekend is still the one shown next weekend.
 *
 * Pass in every entry, deleted ones too: a deleted entry's place says who comes after it.
 */
object RotationQueue {

    fun current(entries: List<RotationEntry>, currentEntryId: String?): RotationEntry? {
        val chosen = entries.find { it.id == currentEntryId }
        return when {
            chosen == null -> entries.live().firstOrNull()
            chosen.state.deletedAt == null -> chosen
            else -> next(entries, chosen)
        }
    }

    /**
     * Whose turn it is once [marked] has changed from [before]. Changing an old turn leaves the queue alone:
     * only the current turn moves it on, and only undoing the latest one moves it back.
     */
    fun turnAfter(entries: List<RotationEntry>, currentEntryId: String?, marked: Occurrence, before: Outcome): RotationEntry? {
        val current = current(entries, currentEntryId) ?: return null
        val its = entries.live().find { it.procedureId == marked.procedureId } ?: return current
        return when {
            !before.takesTurn() && marked.outcome.takesTurn() && its.id == current.id -> next(entries, current)
            before.takesTurn() && !marked.outcome.takesTurn() && next(entries, its)?.id == current.id -> its
            else -> current
        }
    }

    /** Who comes after the current turn. */
    fun skip(entries: List<RotationEntry>, currentEntryId: String?): RotationEntry? = current(entries, currentEntryId)?.let { next(entries, it) }

    private fun next(entries: List<RotationEntry>, after: RotationEntry): RotationEntry? =
        entries.live().let { live -> live.firstOrNull { it.position > after.position } ?: live.firstOrNull() }

    private fun List<RotationEntry>.live() = filter { it.state.deletedAt == null }.sortedBy { it.position }

    private fun Outcome.takesTurn() = this == Outcome.DONE || this == Outcome.SKIPPED
}
