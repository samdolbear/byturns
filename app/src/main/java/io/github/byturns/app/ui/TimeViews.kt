package io.github.byturns.app.ui

import io.github.byturns.app.data.Checklist
import io.github.byturns.app.data.Item
import io.github.byturns.app.data.LastDone
import io.github.byturns.app.data.Occurrence
import io.github.byturns.app.data.Outcome
import io.github.byturns.app.data.Rotation
import io.github.byturns.app.data.RotationEntry
import io.github.byturns.app.data.Run
import io.github.byturns.app.data.RunKeeper
import io.github.byturns.app.data.RunStep
import io.github.byturns.app.data.Section
import io.github.byturns.app.data.StepTime
import io.github.byturns.app.schedule.RotationQueue
import io.github.byturns.app.schedule.ScheduleEngine
import java.time.LocalDate
import java.time.LocalDateTime

/** What is due, gathered from every checklist. Worked out here, away from the screens, so it can be tested on any date. */

data class Day(val engine: ScheduleEngine, val today: LocalDate, val now: LocalDateTime)

data class ListGroup(val checklist: Checklist, val rows: List<ItemRow>) {
    val done get() = rows.count { it.isDone }
}

/**
 * @property due due on this very day.
 * @property stillOpen can be done on any day, or was due earlier this week and is still open.
 */
data class TodayState(
    val today: LocalDate, val overdue: List<ItemRow>, val due: List<ListGroup>, val stillOpen: List<ListGroup>,
    val lists: Map<String, Checklist>, val engine: ScheduleEngine,
) {
    val hasLists get() = lists.isNotEmpty()
    val isEmpty get() = overdue.isEmpty() && due.isEmpty() && stillOpen.isEmpty()
    val shownLists get() = (due + stillOpen).listIds()
}

data class DayGroup(val day: LocalDate, val groups: List<ListGroup>)

/**
 * @property days today and the rest of the week, those with something due.
 * @property everyDay how many items of each checklist are due every day. Seven copies of them would hide the rest.
 */
data class WeekState(
    val start: LocalDate, val today: LocalDate, val overdue: List<ItemRow>, val stillOpen: List<ListGroup>,
    val days: List<DayGroup>, val everyDay: List<Pair<Checklist, Int>>, val lists: Map<String, Checklist>,
) {
    val end: LocalDate get() = start.plusDays(6)
    val hasLists get() = lists.isNotEmpty()
    val isEmpty get() = overdue.isEmpty() && stillOpen.isEmpty() && days.isEmpty() && everyDay.isEmpty()
    /** Each list under each heading, as an arrow collapses only what is under it. */
    val shownLists get() = (stillOpen.listIds().map { weekKey(null, it) } + days.flatMap { (day, groups) -> groups.listIds().map { weekKey(day, it) } }).toSet()
}

private fun List<ListGroup>.listIds() = map { it.checklist.id }.toSet()

/** One checklist under one heading of This week. @param day null for "Any day". */
fun weekKey(day: LocalDate?, listId: String) = "${day ?: ANY_DAY}/$listId"

private const val ANY_DAY = "any"

/** A day that has passed is forgotten, so the same day next week starts open. */
fun String.withoutPastDays(today: LocalDate) = asCollapsed()
    .filter { key -> key.substringBefore('/').let { it == ANY_DAY || (it != key && it >= today.toString()) } }.joinToString(" ")

/** What is collapsed on one tab, kept as a setting: checklist IDs on Today, [weekKey]s on This week, with spaces between. */
fun String?.asCollapsed(): Set<String> = orEmpty().split(' ').filter { it.isNotEmpty() }.toSet()

/** Collapses [lists], or expands them if all of them are collapsed already. Leaves every other checklist as it is. */
fun String.toggled(lists: Set<String>): String {
    val collapsed = asCollapsed()
    return (if (collapsed.containsAll(lists)) collapsed - lists else collapsed + lists).joinToString(" ")
}

/** What items open: every checklist and item, and how many steps have an answer in each run still open. */
class Opens(lists: List<Checklist>, items: List<Item>, private val progress: Map<String, Int> = emptyMap()) {
    private val procedures = lists.filter { it.isProcedure }.associateBy { it.id }
    private val counts = items.filter { it.checklistId in procedures }.groupingBy { it.checklistId }.eachCount()

    /** Whose turn it is in a rotation is only known once an item is due. */
    fun with(row: ItemRow): ItemRow {
        val procedure = procedures[row.occurrence?.procedureId ?: row.item.opensProcedureId] ?: return row
        return row.copy(procedure = procedure, answered = progress[row.occurrence?.id] ?: 0, steps = counts[procedure.id] ?: 0)
    }
}

/**
 * @param items in the order their checklists show them.
 * @param progress how many steps have an answer, by the ID of the occurrence.
 */
fun todayState(day: Day, lists: List<Checklist>, items: List<Item>, rows: List<Occurrence>, progress: Map<String, Int> = emptyMap()): TodayState {
    val opens = Opens(lists, items, progress)
    val byId = items.associateBy { it.id }
    val weekStart = day.engine.weekStart(day.today)
    val nextWeek = day.engine.dayStart(weekStart.plusDays(7))
    val live = lists.map { it.id }.toSet()
    val shown = rows.filter { it.outcome != Outcome.PAUSED && it.outcome != Outcome.SKIPPED }
        .mapNotNull { row -> byId[row.itemId]?.let { opens.with(ItemRow(it, row, day.engine.isOverdue(it, row, day.now))) } }
        // One done ahead of its day belongs to that day, on This week.
        .filter { it.item.checklistId in live && it.occurrence!!.dueDate <= day.today }
        // A monthly item from an earlier week is still open, but only comes back here in the last week it can be done.
        .filter { it.overdue || it.isDone || it.occurrence!!.dueDate >= weekStart || it.occurrence.periodEnd <= nextWeek }
    val (overdue, open) = shown.partition { it.overdue }
    val (due, stillOpen) = open.partition { it.occurrence!!.dueDate == day.today && !it.item.schedule.anyDay }
    return TodayState(day.today, overdue, due.inLists(lists, items), stillOpen.inLists(lists, items), lists.associateBy { it.id }, day.engine)
}

/**
 * Of the days still to come, only the next can be ticked early, and only once nothing before it is open. Items in a
 * routine can't: a routine is done on its day.
 */
fun weekState(day: Day, lists: List<Checklist>, items: List<Item>, rows: List<Occurrence>, today: TodayState): WeekState {
    val saved = rows.associateBy { it.id }
    val opens = Opens(lists, items)
    val open = rows.filter { it.outcome == Outcome.OPEN }.map { it.itemId }.toSet()
    val byList = lists.associateBy { it.id }
    val start = day.engine.weekStart(day.today)
    val daily = items.filter { item -> byList[item.checklistId]?.let { day.engine.isDaily(item, it, day.today) } == true }
    val dailyIds = daily.map { it.id }.toSet()
    val dueToday = today.due.mapNotNull { group -> group.copy(rows = group.rows.filter { it.item.id !in dailyIds }).takeIf { it.rows.isNotEmpty() } }
    val coming = items.filter { it.id !in dailyIds }.flatMap { item ->
        val list = byList[item.checklistId] ?: return@flatMap emptyList()
        day.engine.dueBetween(item, list, day.today.plusDays(1), start.plusDays(6)).let { dates ->
            val next = if (list.isRoutine || item.id in open) null else dates.firstOrNull { saved[Occurrence.idFor(item.id, it)] == null }
            dates.map { it to opens.with(ItemRow(item, saved[Occurrence.idFor(item.id, it)], earlyDue = it.takeIf { it == next })) }
        }
    }.groupBy({ it.first }, { it.second }).toSortedMap()
    val days = listOf(DayGroup(day.today, dueToday)) + coming.map { (date, rows) -> DayGroup(date, rows.inLists(lists, items)) }
    val everyDay = lists.mapNotNull { list -> daily.count { it.checklistId == list.id }.takeIf { it > 0 }?.let { list to it } }
    return WeekState(start, day.today, today.overdue, today.stillOpen, days.filter { it.groups.isNotEmpty() }, everyDay, byList)
}

/** @param recent the latest rows of each of its items. An item due later this week can be ticked early here too. */
fun checklistState(day: Day, list: Checklist, sections: List<Section>, items: List<Item>, recent: List<Occurrence>, opens: Opens? = null): ChecklistState {
    val history = recent.groupBy { it.itemId }
    val weekEnd = day.engine.weekStart(day.today).plusDays(7)
    val rows = items.map { item ->
        val its = history[item.id].orEmpty()
        val current = its.firstOrNull { it.outcome == Outcome.OPEN }
            ?: its.filter { it.periodEnd > day.now }.let { live -> live.lastOrNull { it.dueDate <= day.today } ?: live.firstOrNull() }
        val next = if (current == null) day.engine.nextDue(item, list, day.today) else null
        val row = ItemRow(
            item, current, current != null && day.engine.isOverdue(item, current, day.now),
            nextDue = next,
            lastTimes = its.map { it.outcome }.filter { it != Outcome.OPEN }.takeLast(7),
            earlyDue = next?.takeIf { !list.isRoutine && it < weekEnd },
        )
        opens?.with(row) ?: row
    }
    return ChecklistState(list, day.today, rows.inSections(sections))
}

private fun List<ItemRow>.inSections(sections: List<Section>): List<SectionGroup> {
    val known = sections.map { it.id }.toSet()
    return listOf(SectionGroup(null, filter { it.item.sectionId !in known })) + sections.map { section -> SectionGroup(section, filter { it.item.sectionId == section.id }) }
}

/**
 * One run of a procedure, with its steps as rows. Each row's occurrence stands for the step in this run.
 *
 * @param occurrenceId what it was opened from, or null if from Lists.
 */
fun procedureState(
    day: Day, procedure: Checklist, sections: List<Section>, items: List<Item>, runs: List<Run>, steps: List<RunStep>, occurrences: List<Occurrence>, occurrenceId: String?,
): ChecklistState {
    val occurrence = occurrences.find { it.id == occurrenceId }
    val run = occurrence?.let { RunKeeper.runOf(it, runs) } ?: RunKeeper.runNow(procedure.id, occurrences, runs, day.today)
    val opener = (occurrence ?: occurrences.find { it.id == run.occurrenceId })
    val item = items.find { it.id == opener?.itemId }
    val byRun = steps.groupBy { it.runId }
    val answers = byRun[run.id].orEmpty().associateBy { it.itemId }
    // The days before this run, oldest first. The latest runs come first.
    val before = runs.filter { it.outcome != Outcome.OPEN && it.id != run.id && it.day <= run.day }.take(7).reversed()
    val past = before.map { its -> byRun[its.id].orEmpty().associate { it.itemId to it.outcome } }
    // A finished run shows the steps it had, not those added since.
    val shown = items.filter { it.checklistId == procedure.id && (run.outcome == Outcome.OPEN || answers.isEmpty() || it.id in answers) }
    val end = opener?.periodEnd ?: day.engine.dayStart(run.day.plusDays(1))
    val rows = shown.map { step ->
        val answer = answers[step.id]
        val row = Occurrence(RunStep.idFor(run.id, step.id), step.id, run.day, periodEnd = end, outcome = answer?.outcome ?: Outcome.OPEN, doneAt = answer?.doneAt, state = run.state)
        ItemRow(step, row, lastTimes = past.mapNotNull { it[step.id] })
    }
    val timeIsUp = day.now >= end && item?.keepUntilDone != true
    return ChecklistState(procedure, day.today, rows.inSections(sections), run, item, timeIsUp, RunKeeper.newRun(procedure.id, runs, day.today))
}

/** A step's time in the shape of an item's, so both have the same history screen. Its ID is the run's. */
fun StepTime.asOccurrence(engine: ScheduleEngine) = Occurrence(
    step.runId, step.itemId, day, periodEnd = periodEnd ?: engine.dayStart(day.plusDays(1)), outcome = step.outcome, doneAt = step.doneAt, state = step.state,
)

/** @property lastDone null if it never was. */
data class Turn(val entry: RotationEntry, val procedure: Checklist, val lastDone: LocalDate?)

/** @property turns in order. @property now whose turn it is. */
data class RotationState(val rotation: Rotation, val turns: List<Turn>, val now: Turn?)

fun rotationStates(rotations: List<Rotation>, entries: List<RotationEntry>, lists: List<Checklist>, last: List<LastDone>): List<RotationState> {
    val byId = lists.associateBy { it.id }
    val done = last.associate { it.procedureId to it.day }
    return rotations.map { rotation ->
        val its = entries.filter { it.rotationId == rotation.id }
        val turns = its.filter { it.state.deletedAt == null }.mapNotNull { entry -> byId[entry.procedureId]?.let { Turn(entry, it, done[it.id]) } }
        val now = RotationQueue.current(its, rotation.currentEntryId)
        RotationState(rotation, turns, turns.find { it.entry.id == now?.id })
    }
}

private fun List<ItemRow>.inLists(lists: List<Checklist>, items: List<Item>): List<ListGroup> {
    val place = items.withIndex().associate { (i, item) -> item.id to i }
    val rows = groupBy { it.item.checklistId }
    return lists.mapNotNull { list -> rows[list.id]?.let { ListGroup(list, it.sortedBy { row -> place[row.item.id] }) } }
}
