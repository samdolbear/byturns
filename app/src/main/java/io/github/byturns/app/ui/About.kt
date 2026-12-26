package io.github.byturns.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.byturns.app.R
import io.github.byturns.app.data.Checklist
import io.github.byturns.app.data.Item
import io.github.byturns.app.data.Outcome
import io.github.byturns.app.data.isSet
import io.github.byturns.app.data.timeIn
import java.time.LocalDate

/** One small line under an item's name. @property status when it is or was due, red if overdue. @property isNote only the start of the note, kept to one line. */
data class AboutLine(val status: String? = null, val text: String? = null, val isNote: Boolean = false)

/** What is shown under an item's name. @property wholeNote true if that includes all of the note, so it needs no button. */
class About(val lines: List<AboutLine>, val wholeNote: Boolean = false) {
    companion object {
        /** [status] and the start of the note share a line. */
        fun line(status: String?, note: String?) = About(if (status == null && note == null) emptyList() else listOf(AboutLine(status, note, note != null)))
    }
}

/** The note's first line with something in it: a prompt, with the rest behind the note button. */
val Item.prompt get() = note.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }

/** On Today and This week: what to do, so the note comes before how often it repeats. */
@Composable
fun aboutDue(row: ItemRow, list: Checklist, day: LocalDate, details: Boolean): About {
    val schedule = row.item.schedule
    val status = status(row, day)
    if (details) return everything(row, list, status)
    val time = (row.occurrence?.dueTime ?: schedule.time)?.takeUnless { list.isRoutine && it == list.schedule.time }
    val note = listOfNotNull(row.stepsInWords(), row.item.prompt).joinToString(" · ").ifEmpty { null }
    return About.line(status ?: if (schedule.anyDay && note == null) schedule.inWords(false) else time?.let { clock(it) }, note)
}

/** In its checklist: how it is set up, so its repeat comes first. */
@Composable
fun aboutInList(row: ItemRow, list: Checklist, today: LocalDate, details: Boolean): About {
    val schedule = row.item.schedule
    val follows = list.isRoutine && schedule.rule == null
    val once = !follows && schedule.pattern(false).repeat == Repeat.ONCE
    if (details) {
        val next = when {
            row.occurrence != null || once -> status(row, today)
            row.nextDue == null -> stringResource(R.string.not_scheduled)
            else -> stringResource(R.string.next_due, shortDate(row.nextDue))
        }
        return everything(row, list, next)
    }
    return About.line(
        when {
            row.overdue || row.isSkipped || row.isNotDone -> status(row, today)
            row.occurrence == null -> when {
                once -> schedule.inWords(false)
                row.nextDue == null -> stringResource(R.string.not_scheduled)
                follows -> stringResource(R.string.next_due, shortDate(row.nextDue))
                else -> stringResource(R.string.rule_and_next_due, schedule.inWords(list.isRoutine), shortDate(row.nextDue))
            }
            follows -> schedule.time?.let { clock(it) }
            else -> schedule.inWords(list.isRoutine)
        },
        row.stepsInWords(),
    )
}

/** "Clean the kitchen · 3 of 8 steps", for an item that opens a procedure. The name is only for a rotation, where it changes. */
@Composable
fun ItemRow.stepsInWords(): String? {
    if (procedure == null) return null
    val count = if (answered > 0) pluralStringResource(R.plurals.steps_answered, steps, answered, steps) else pluralStringResource(R.plurals.step_count, steps, steps)
    return listOfNotNull(procedure.name.takeIf { item.opensRotationId != null }, count).joinToString(" · ")
}

/** Under a step in a procedure: what became of it, and the start of its note. */
@Composable
fun aboutStep(row: ItemRow, details: Boolean): About {
    val status = row.occurrence?.outcome?.takeIf { it == Outcome.SKIPPED || it == Outcome.NOT_DONE }?.let { stringResource(it.label()) }
    val note = row.item.note.trim().ifEmpty { null }
    return if (details) About(listOfNotNull(status?.let { AboutLine(it) }, note?.let { AboutLine(text = it) }), wholeNote = true) else About.line(status, row.item.prompt)
}

/** The same lines in the same order on every screen. */
@Composable
private fun everything(row: ItemRow, list: Checklist, status: String?) = About(
    listOfNotNull(
        status?.let { AboutLine(status = it) },
        row.stepsInWords()?.let { AboutLine(text = it) },
        row.item.note.trim().takeIf { it.isNotEmpty() }?.let { AboutLine(text = it) },
        AboutLine(text = row.item.schedule.inWords(list.isRoutine)),
        if (row.item.reminder.isSet) AboutLine(text = stringResource(R.string.reminder_line, row.item.reminder.inWords(row.item.timeIn(list) != null))) else null,
    ),
    wholeNote = true,
)

@Composable
private fun status(row: ItemRow, day: LocalDate): String? {
    val occurrence = row.occurrence ?: return null
    return when {
        row.overdue -> stringResource(R.string.overdue_since, shortDate(occurrence.dueDate))
        row.isSkipped || row.isNotDone -> stringResource(occurrence.outcome.label())
        occurrence.doneAt != null && occurrence.doneAt.toLocalDate() < occurrence.dueDate -> stringResource(R.string.done_on, shortDate(occurrence.doneAt.toLocalDate()))
        occurrence.dueDate < day && !row.item.schedule.anyDay -> stringResource(R.string.due_since, shortDate(occurrence.dueDate))
        else -> null
    }
}

/** The menu choice for it, the same on every screen that shows items. */
@Composable
fun detailsChoice(model: AppViewModel): Pair<Int, () -> Unit> {
    val on = model.showDetails.collectAsStateWithLifecycle().value == true
    return (if (on) R.string.hide_details else R.string.show_details) to { model.toggleDetails() }
}
