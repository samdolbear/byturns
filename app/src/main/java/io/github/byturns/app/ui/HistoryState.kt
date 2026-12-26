package io.github.byturns.app.ui

import io.github.byturns.app.data.Checklist
import io.github.byturns.app.data.Item
import io.github.byturns.app.data.Occurrence
import io.github.byturns.app.data.Outcome
import java.time.LocalDate
import java.time.YearMonth

/** Every time one item was due, by the day it was due. */
data class HistoryState(val item: Item, val checklist: Checklist, val day: Day, val rows: Map<LocalDate, Occurrence>) {
    private val now = YearMonth.from(day.today)
    val firstMonth: YearMonth = rows.keys.minOrNull()?.let { minOf(YearMonth.from(it), now) } ?: now

    /** Later than this month only if something was done ahead of its day. */
    val lastMonth: YearMonth = rows.keys.maxOrNull()?.let { maxOf(YearMonth.from(it), now) } ?: now

    /** Done, out of the times that count. Skipped, paused and still open ones don't. */
    fun tally(month: YearMonth): Pair<Int, Int> {
        val counted = rows.filterKeys { YearMonth.from(it) == month }.values.filter { it.outcome == Outcome.DONE || it.outcome == Outcome.NOT_DONE }
        return counted.count { it.outcome == Outcome.DONE } to counted.size
    }

    /** What a day can be changed to. Until its time is up, it can also be left open. */
    fun choices(row: Occurrence): List<Outcome> = when {
        row.dueDate > day.today -> listOf(Outcome.DONE, Outcome.OPEN)
        day.now < row.periodEnd || item.keepUntilDone -> listOf(Outcome.DONE, Outcome.SKIPPED, Outcome.NOT_DONE, Outcome.OPEN)
        else -> listOf(Outcome.DONE, Outcome.SKIPPED, Outcome.NOT_DONE)
    }

    /** The month as weeks of 7 days, starting on the user's first day of the week. Null is a day of another month. */
    fun weeks(month: YearMonth): List<List<LocalDate?>> {
        val start = day.engine.weekStart(month.atDay(1))
        return generateSequence(start) { it.plusWeeks(1) }.takeWhile { it <= month.atEndOfMonth() }
            .map { week -> (0L..6L).map { week.plusDays(it).takeIf { date -> YearMonth.from(date) == month } } }.toList()
    }
}
