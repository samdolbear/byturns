package io.github.byturns.app.schedule

import io.github.byturns.app.data.Checklist
import io.github.byturns.app.data.ChecklistKind
import io.github.byturns.app.data.Item
import io.github.byturns.app.data.Occurrence
import io.github.byturns.app.data.Outcome
import io.github.byturns.app.data.Pause
import io.github.byturns.app.data.RowState
import io.github.byturns.app.data.Schedule
import org.dmfs.rfc5545.DateTime
import org.dmfs.rfc5545.Weekday
import org.dmfs.rfc5545.recur.Freq
import org.dmfs.rfc5545.recur.RecurrenceRule
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters.previousOrSame

/** A day, week, month or year starts at [dayStart], so an evening routine finished at 00:30 counts for the evening before. */
data class DaySettings(val dayStart: LocalTime = LocalTime.of(3, 0), val weekStart: DayOfWeek = DayOfWeek.MONDAY)

/** What the engine needs to know of an item's past: the rows that may still change, and the last day filled in. */
data class ItemHistory(val open: List<Occurrence> = emptyList(), val latestDueDate: LocalDate? = null, val doneEarly: Set<LocalDate> = emptySet())

/**
 * Works out what is due and what became of it. It has no clock, database or Android in it: the time is always
 * passed in, as local wall-clock time, so it can be tested on any date and in any time zone.
 *
 * Repeat rules are worked out by lib-recur, never here.
 */
class ScheduleEngine(val settings: DaySettings = DaySettings()) {

    fun dayOf(now: LocalDateTime): LocalDate =
        if (now.toLocalTime() < settings.dayStart) now.toLocalDate().minusDays(1) else now.toLocalDate()

    /** The days something is due, from [from] to [to], both included. An "any day" item is due from the first day of its period. */
    fun dueDates(schedule: Schedule, from: LocalDate, to: LocalDate): List<LocalDate> {
        val start = schedule.start ?: return emptyList()
        if (schedule.rule == null) return listOf(start).filter { it in from..to }

        val given = RecurrenceRule(schedule.rule)
        // An "any day" item needs only how often it comes round, counted from the start of a period. Counting from
        // a date such as the 31st would skip the shorter months.
        val rule = if (schedule.anyDay) RecurrenceRule(given.freq).apply { interval = given.interval } else given
        rule.weekStart = Weekday.valueOf(settings.weekStart.name.take(2))
        val anchor = if (schedule.anyDay) periodStart(given.freq, start) else start

        val dates = rule.iterator(anchor.toAllDay())
        // A rule with a count has to be counted from its first day.
        if (from > anchor && rule.count == null) dates.fastForward(from.toAllDay())
        val found = mutableListOf<LocalDate>()
        while (dates.hasNext()) {
            val date = dates.nextDateTime().let { LocalDate.of(it.year, it.month + 1, it.dayOfMonth) }
            if (date > to) break
            if (date >= from) found += date
        }
        return found
    }

    /**
     * When an occurrence stops being open. A daily item ends with its day, a weekly one with its week, and so on,
     * but always before the next one is due. A routine is run as one unit, so its items end with the day.
     */
    fun periodEnd(schedule: Schedule, due: LocalDate, inRoutine: Boolean = false): LocalDateTime {
        val freq = if (inRoutine) null else schedule.rule?.let { RecurrenceRule(it).freq }
        val nextPeriod = when (freq) {
            Freq.WEEKLY -> periodStart(freq, due).plusWeeks(1)
            Freq.MONTHLY -> periodStart(freq, due).plusMonths(1)
            Freq.YEARLY -> periodStart(freq, due).plusYears(1)
            else -> due.plusDays(1)
        }
        val nextDue = dueDates(schedule, due.plusDays(1), nextPeriod.minusDays(1)).firstOrNull()
        return (nextDue ?: nextPeriod).atTime(settings.dayStart)
    }

    /**
     * Fills in everything that came due since the app last looked, and closes what has ended.
     *
     * The app can't tell "missed" from "didn't use the app", so anything unticked when its period ends is not done.
     *
     * @param turn the procedure the item opens. In a rotation, the one whose turn it is.
     * @return only the rows that are new or changed.
     */
    fun bringUpToDate(
        item: Item, checklist: Checklist, pauses: List<Pause>, history: ItemHistory,
        now: LocalDateTime, savedAt: Instant, turn: String? = null,
    ): List<Occurrence> {
        val itsPauses = pauses.filter { it.checklistId == checklist.id }
        val saved = RowState(savedAt)

        val changed = history.open
            .filter { it.outcome == Outcome.OPEN || (it.outcome == Outcome.PAUSED && now < it.periodEnd) }
            .mapNotNull { row ->
                val settled = settle(row, item, itsPauses, now, turn)
                if (settled == row) null else settled.copy(state = saved)
            }

        val schedule = scheduleOf(item, checklist) ?: return changed
        val first = firstDay(item, schedule) ?: return changed
        // The first day moves on when a rule changes, so the days before the change aren't filled in by the new rule.
        val from = maxOf(first, history.latestDueDate?.plusDays(1) ?: first)
        val added = dueDates(schedule, from, dayOf(now)).filter { it !in history.doneEarly }
            .map { due -> settle(newRow(item, checklist, schedule, due, saved), item, itsPauses, now, turn) }
        return changed + added
    }

    private fun newRow(item: Item, checklist: Checklist, schedule: Schedule, due: LocalDate, state: RowState) = Occurrence(
        id = Occurrence.idFor(item.id, due), itemId = item.id, dueDate = due, dueTime = schedule.time,
        periodEnd = periodEnd(schedule, due, inRoutine = checklist.kind == ChecklistKind.ROUTINE), state = state,
    )

    /**
     * An item done before its day. Its row is made now rather than when it comes due, and the schedule stays as it is.
     *
     * @return null if it isn't due on [due].
     */
    fun doneEarly(item: Item, checklist: Checklist, due: LocalDate, now: LocalDateTime, savedAt: Instant, turn: String? = null): Occurrence? {
        val schedule = scheduleOf(item, checklist) ?: return null
        if (dueBetween(item, checklist, due, due).isEmpty()) return null
        return newRow(item, checklist, schedule, due, RowState(savedAt)).copy(outcome = Outcome.DONE, doneAt = now, procedureId = turn)
    }

    /** The days an item is due, whether from its own repeat or its routine's. */
    fun dueBetween(item: Item, checklist: Checklist, from: LocalDate, to: LocalDate): List<LocalDate> {
        val schedule = scheduleOf(item, checklist) ?: return emptyList()
        return dueDates(schedule, maxOf(from, firstDay(item, schedule) ?: return emptyList()), to)
    }

    /** True if it is due on each of the 7 days from [from], or from its first day if that is later. */
    fun isDaily(item: Item, checklist: Checklist, from: LocalDate): Boolean {
        val schedule = scheduleOf(item, checklist) ?: return false
        val first = maxOf(from, firstDay(item, schedule) ?: return false)
        return first <= from.plusDays(6) && dueDates(schedule, first, first.plusDays(6)).size == 7
    }

    /** The first due day after [after], or null if there is none in the next five years. */
    fun nextDue(item: Item, checklist: Checklist, after: LocalDate): LocalDate? {
        val schedule = scheduleOf(item, checklist) ?: return null
        return firstDue(schedule, maxOf(after.plusDays(1), firstDay(item, schedule) ?: return null))
    }

    /** The first due day on or after [from], or null if there is none in the next five years. */
    fun firstDue(schedule: Schedule, from: LocalDate): LocalDate? =
        listOf(40L, 400L, 1830L).firstNotNullOfOrNull { dueDates(schedule, from, from.plusDays(it)).firstOrNull() }

    fun weekStart(day: LocalDate): LocalDate = periodStart(Freq.WEEKLY, day)

    fun dayStart(day: LocalDate): LocalDateTime = day.atTime(settings.dayStart)

    /** Only a "keep until done" item can be overdue. */
    fun isOverdue(item: Item, occurrence: Occurrence, now: LocalDateTime): Boolean = when {
        !item.keepUntilDone || occurrence.outcome != Outcome.OPEN -> false
        item.schedule.anyDay -> now >= occurrence.periodEnd
        else -> dayOf(now) > occurrence.dueDate
    }

    /** Ticks, skips, unticks or corrects one occurrence. */
    fun mark(occurrence: Occurrence, item: Item, outcome: Outcome, now: LocalDateTime, savedAt: Instant): Occurrence {
        val correction = outcome != Outcome.OPEN && now >= occurrence.periodEnd && !item.keepUntilDone
        return occurrence.copy(
            outcome = outcome,
            // For a past day we know it was done, but not when.
            doneAt = if (outcome == Outcome.DONE && !correction) now else null,
            editedLater = correction,
            // Unticked before its day, it goes, and comes back when it is due.
            state = RowState(savedAt, deletedAt = savedAt.takeIf { outcome == Outcome.OPEN && occurrence.dueDate > dayOf(now) }),
        )
    }

    private fun settle(row: Occurrence, item: Item, pauses: List<Pause>, now: LocalDateTime, turn: String?): Occurrence {
        val ended = now >= row.periodEnd
        // A period that ended during a pause isn't held against the user, but a "keep until done" item stays.
        val lastDay = row.periodEnd.toLocalDate().minusDays(1)
        val paused = pauses.cover(row.dueDate) || (ended && !item.keepUntilDone && pauses.cover(lastDay))
        val outcome = when {
            paused -> Outcome.PAUSED
            ended && !item.keepUntilDone -> Outcome.NOT_DONE
            else -> Outcome.OPEN
        }
        return row.copy(outcome = outcome, procedureId = turn)
    }

    /** Null when nothing makes the item due: a procedure waits until it is opened. */
    private fun scheduleOf(item: Item, checklist: Checklist): Schedule? = when {
        checklist.kind == ChecklistKind.PROCEDURE -> null
        checklist.kind == ChecklistKind.ROUTINE && item.schedule.rule == null ->
            checklist.schedule.copy(time = item.schedule.time ?: checklist.schedule.time)
        else -> item.schedule
    }

    /** An item added to a routine later starts on the day it was added, but keeps the routine's rhythm. */
    private fun firstDay(item: Item, schedule: Schedule): LocalDate? {
        val start = listOfNotNull(schedule.start, item.schedule.start).maxOrNull() ?: return null
        return if (schedule.anyDay && schedule.rule != null) periodStart(RecurrenceRule(schedule.rule).freq, start) else start
    }

    private fun periodStart(freq: Freq, date: LocalDate): LocalDate = when (freq) {
        Freq.WEEKLY -> date.with(previousOrSame(settings.weekStart))
        Freq.MONTHLY -> date.withDayOfMonth(1)
        Freq.YEARLY -> date.withDayOfYear(1)
        else -> date
    }

    private fun List<Pause>.cover(day: LocalDate) = any { day >= it.from && (it.to == null || day <= it.to) }

    /** lib-recur counts months from 0. */
    private fun LocalDate.toAllDay() = DateTime(year, monthValue - 1, dayOfMonth)
}
