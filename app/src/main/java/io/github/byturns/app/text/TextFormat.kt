package io.github.byturns.app.text

import io.github.byturns.app.data.Checklist
import io.github.byturns.app.data.Item
import io.github.byturns.app.data.Reminder
import io.github.byturns.app.data.isSet
import io.github.byturns.app.data.Schedule
import io.github.byturns.app.data.Section
import io.github.byturns.app.schedule.ScheduleEngine
import io.github.byturns.app.ui.LAST
import io.github.byturns.app.ui.Pattern
import io.github.byturns.app.ui.Repeat
import io.github.byturns.app.ui.isProcedure
import io.github.byturns.app.ui.isRoutine
import io.github.byturns.app.ui.pattern
import io.github.byturns.app.ui.with
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.MonthDay

/** Why a line can't be added as it is. */
enum class Problem { NOT_UNDERSTOOD, NEEDS_EVERY, NEEDS_NAME, NEEDS_DAY, NO_SUCH_DATE, DATE_PASSED, NEEDS_TIME, NOTE_ALONE, ROUTINE_NEEDS_DAYS, STEP_HAS_NO_DAYS, NO_SUCH_PROCEDURE }

/** One line of text, as it was read. */
sealed interface Line {
    data object Blank : Line
    /** @property schedule null for a recurring list. A list with a repeat is a routine. */
    data class ListName(val name: String, val schedule: Schedule?, val isProcedure: Boolean = false) : Line
    data class SectionName(val name: String) : Line
    /** @property schedule null when the line gives neither a repeat nor a time. With only a time, its rule is null. @property opens the name of the procedure or rotation it opens. */
    data class Entry(val text: String, val schedule: Schedule? = null, val isKey: Boolean = false, val keep: Boolean = false, val tags: List<String> = emptyList(), val reminder: Reminder = Reminder(), val opens: String? = null, val isProcedure: Boolean = false) : Line
    data class Note(val text: String) : Line
    /** @property word the part that wasn't understood. */
    data class Bad(val problem: Problem, val word: String = "", val isHeading: Boolean = false) : Line
}

/** A checklist to write as text, with its items in the order it shows them. */
class ListContents(val checklist: Checklist, val sections: List<Section>, val items: List<Item>, /** The name of what an item opens, by the item's ID. */ val opens: Map<String, String> = emptyMap())

/**
 * Checklists as plain text, one item to a line. docs/en/reference/text-format.md is its specification.
 *
 * A line is understood in full or reported, never guessed. The words are English in every language of the app, so a
 * file means the same everywhere.
 */
object TextFormat {
    private val DAYS = mapOf(
        "mon" to DayOfWeek.MONDAY, "tue" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY, "wed" to DayOfWeek.WEDNESDAY, "thu" to DayOfWeek.THURSDAY,
        "thur" to DayOfWeek.THURSDAY, "thurs" to DayOfWeek.THURSDAY, "fri" to DayOfWeek.FRIDAY, "sat" to DayOfWeek.SATURDAY, "sun" to DayOfWeek.SUNDAY,
    ) + DayOfWeek.entries.associateBy { it.name.lowercase() }
    private val MONTHS = java.time.Month.entries.flatMap { listOf(it.name.lowercase() to it, it.name.take(3).lowercase() to it) }.toMap() + ("sept" to java.time.Month.SEPTEMBER)
    private val FILLERS = setOf(",", "&", "and", "on", "the")
    private val STARTERS = setOf("every", "daily", "weekdays", "weekly", "monthly", "yearly", "once")

    private val WORD = Regex("[^\\s,&]+|[,&]")
    private val TIME = Regex("([01]?\\d|2[0-3]):([0-5]\\d)")
    private val TIME_12 = Regex("(1[0-2]|0?[1-9])(?::([0-5]\\d))?(am|pm)")
    private val ORDINAL = Regex("(\\d{1,2})(?:st|nd|rd|th)")
    private val TAG = Regex("#\\p{L}[\\p{L}\\p{N}_-]*")
    private val FLAG = Regex("!\\p{L}[^\\s\"“”]*")
    private val REMIND = Regex("!remind(?:-(?:(\\d{1,4})(m|h)|(?:(\\d{1,2})d-)?(\\d{1,2}:\\d{2})))?")
    /** Everything after it is a name, so it comes last on its line. */
    private val OPENS = Regex("(.*?)\\s!opens(?:\\s+(.*))?", RegexOption.IGNORE_CASE)
    private val HEADING = Regex("(#+)(?:\\s+(.*))?")
    /** What other apps and emails put in front of a list's lines. */
    private val BULLET = Regex("^(?:[-*•–]\\s+|\\d{1,3}[.)]\\s+)?(?:\\[[ xX]?]\\s+)?")
    private const val QUOTES = "\"“”"

    fun lines(text: String): List<String> = text.removePrefix("\uFEFF").replace('\u00A0', ' ').lines()

    fun read(line: String, today: LocalDate): Line {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("//")) return Line.Blank
        if (trimmed.startsWith(">")) return Line.Note(trimmed.drop(1).trim())
        HEADING.matchEntire(trimmed)?.let { heading ->
            val name = heading.groupValues[2].trim()
            return when {
                heading.groupValues[1].length > 2 -> Line.Bad(Problem.NOT_UNDERSTOOD, heading.groupValues[1], isHeading = true)
                name.isEmpty() -> Line.Bad(Problem.NEEDS_NAME, isHeading = true)
                heading.groupValues[1].length == 2 -> Line.SectionName(name)
                else -> readListName(name, today)
            }
        }
        val line = trimmed.replace(BULLET, "")
        // In quotes, it is part of the name.
        val quoted = if (line.firstOrNull()?.let { it in QUOTES } == true) line.indexOfLast { it in QUOTES } + 1 else 0
        val opens = OPENS.matchEntire(line.drop(quoted))
        if (opens == null) return readEntry(line, today, isHeading = false).let { if (it is Line.Entry && it.isProcedure) Line.Bad(Problem.NOT_UNDERSTOOD, "!procedure") else it }
        val name = opens.groupValues[2].trim().trim { it in QUOTES }.ifEmpty { return Line.Bad(Problem.NEEDS_NAME) }
        return when (val read = readEntry(line.take(quoted) + opens.groupValues[1], today, isHeading = false)) {
            is Line.Entry -> if (read.isProcedure) Line.Bad(Problem.NOT_UNDERSTOOD, "!procedure") else read.copy(opens = name)
            else -> read
        }
    }

    private fun readListName(name: String, today: LocalDate): Line = when (val read = readEntry(name, today, isHeading = true)) {
        is Line.Entry -> when {
            read.tags.isNotEmpty() -> Line.Bad(Problem.NOT_UNDERSTOOD, "#" + read.tags.first(), isHeading = true)
            read.reminder.isSet -> Line.Bad(Problem.NOT_UNDERSTOOD, "!remind", isHeading = true)
            read.isKey || read.keep -> Line.Bad(Problem.NOT_UNDERSTOOD, if (read.isKey) "!key" else "!keep", isHeading = true)
            read.isProcedure -> if (read.schedule == null) Line.ListName(read.text, null, isProcedure = true) else Line.Bad(Problem.STEP_HAS_NO_DAYS, isHeading = true)
            read.schedule == null -> Line.ListName(read.text, null)
            read.schedule.rule == null || read.schedule.anyDay || read.schedule.pattern(false).repeat == Repeat.ONCE -> Line.Bad(Problem.ROUTINE_NEEDS_DAYS, isHeading = true)
            else -> Line.ListName(read.text, read.schedule)
        }
        is Line.Bad -> read.copy(isHeading = true)
        else -> read
    }

    private fun readEntry(text: String, today: LocalDate, isHeading: Boolean): Line {
        readQuoted(text, today)?.let { return it }
        val marks = Marks()
        var rest = marks.takeFromEnd(text) ?: return marks.bad()
        val words = WORD.findAll(rest).toList()
        val lower = words.map { it.value.lowercase() }

        var schedule: Schedule? = null
        var wrong: Reading.Wrong? = null
        for (i in words.indices) {
            if (lower[i] !in STARTERS && !isTime(lower, i)) continue
            when (val reading = Reader(lower.drop(i), today).read()) {
                is Reading.Right -> {
                    // "Social every firts mon 18:00": the time alone is no reason to forget the rest.
                    if (reading.schedule.rule == null && wrong != null) return Line.Bad(wrong.problem, words.wordAt(wrong, rest))
                    schedule = reading.schedule
                    rest = rest.take(words[i].range.first).trimEnd().trimEnd(',', ':', '-', '–').trimEnd()
                    break
                }
                is Reading.Wrong -> if (reading.isMeant) wrong = reading.copy(at = reading.at + i)
            }
        }
        if (schedule == null && wrong != null) return Line.Bad(wrong.problem, words.wordAt(wrong, rest))
        rest = marks.takeFromEnd(rest) ?: return marks.bad()
        if (rest.isEmpty()) return Line.Bad(Problem.NEEDS_NAME)
        if (schedule?.rule == null) {
            val left = WORD.findAll(rest).map { it.value }.toList()
            left.indices.find { isTime(left.map(String::lowercase), it) }?.let { return Line.Bad(Problem.NOT_UNDERSTOOD, left[it]) }
            if (!isHeading && left.size > 1 && left.last().lowercase() in DAYS) return Line.Bad(Problem.NEEDS_EVERY, left.last())
        }
        return Line.Entry(rest, schedule, marks.isKey, marks.keep, marks.tags, marks.reminder, isProcedure = marks.isProcedure)
    }

    private fun List<MatchResult>.wordAt(wrong: Reading.Wrong, text: String) = getOrNull(wrong.at)?.value ?: lastOrNull()?.value ?: text

    /** "Text in quotes" is the name exactly as it is, whatever words are in it. Null if the line isn't written that way. */
    private fun readQuoted(line: String, today: LocalDate): Line? {
        val end = line.indexOfLast { it in QUOTES }
        if (line.first() !in QUOTES || end < 2) return null
        val name = line.substring(1, end).trim()
        val (marked, words) = WORD.findAll(line.substring(end + 1)).map { it.value }.partition { TAG.matches(it) || FLAG.matches(it) }
        val marks = Marks()
        marks.takeFromEnd(marked.joinToString(" ")) ?: return marks.bad()
        if (name.isEmpty()) return Line.Bad(Problem.NEEDS_NAME)
        if (words.isEmpty()) return Line.Entry(name, null, marks.isKey, marks.keep, marks.tags, marks.reminder, isProcedure = marks.isProcedure)
        return when (val reading = Reader(words.map(String::lowercase), today).read()) {
            is Reading.Right -> Line.Entry(name, reading.schedule, marks.isKey, marks.keep, marks.tags, marks.reminder, isProcedure = marks.isProcedure)
            is Reading.Wrong -> if (reading.isMeant) Line.Bad(reading.problem, words.getOrElse(reading.at) { words.last() }) else null
        }
    }

    /** !remind, !remind-30m, !remind-1h, !remind-08:00 or !remind-1d-19:00. */
    private fun readReminder(mark: String): Reminder? {
        val (count, unit, days, time) = REMIND.matchEntire(mark.lowercase())?.destructured ?: return null
        if (time.isNotEmpty()) {
            val (hour, minute) = TIME.matchEntire(time)?.destructured ?: return null
            return Reminder(daysBefore = days.ifEmpty { "0" }.toInt(), time = LocalTime.of(hour.toInt(), minute.toInt())).takeIf { it.daysBefore!! <= 30 }
        }
        return Reminder(minutesBefore = count.ifEmpty { "0" }.toInt() * if (unit == "h") 60 else 1).takeIf { it.minutesBefore!! <= 24 * 60 }
    }

    private fun write(reminder: Reminder): String? {
        val minutes = reminder.minutesBefore
        return when {
            reminder.time != null -> "!remind-" + (if ((reminder.daysBefore ?: 0) > 0) "${reminder.daysBefore}d-" else "") + write(reminder.time)
            minutes == null -> null
            minutes == 0 -> "!remind"
            else -> "!remind-" + if (minutes % 60 == 0) "${minutes / 60}h" else "${minutes}m"
        }
    }

    private fun write(time: LocalTime) = "%02d:%02d".format(java.util.Locale.ROOT, time.hour, time.minute)

    /** The #tags, !key, !keep, !remind and !procedure at the end of a line. */
    private class Marks {
        var isKey = false
        var keep = false
        var isProcedure = false
        var reminder = Reminder()
        val tags = mutableListOf<String>()
        private var unknown = ""

        /** @return the text without them, or null if one isn't known. */
        fun takeFromEnd(text: String): String? {
            var rest = text.trimEnd()
            while (true) {
                val word = rest.substringAfterLast(' ').substringAfterLast('\t')
                when {
                    word.equals("!key", true) -> isKey = true
                    word.equals("!keep", true) -> keep = true
                    word.equals("!procedure", true) -> isProcedure = true
                    FLAG.matches(word) && readReminder(word) != null -> reminder = readReminder(word)!!
                    TAG.matches(word) -> word.drop(1).lowercase().let { if (it !in tags) tags.add(0, it) }
                    FLAG.matches(word) -> { unknown = word; return null }
                    else -> return rest
                }
                rest = rest.dropLast(word.length).trimEnd()
            }
        }

        fun bad() = Line.Bad(Problem.NOT_UNDERSTOOD, unknown)
    }

    private fun isTime(words: List<String>, at: Int): Boolean = words[at].let {
        TIME.matches(it) || TIME_12.matches(it) || (at + 1 < words.size && TIME_12.matches(it + words[at + 1])) || (it == "at" && at + 1 < words.size && isTime(words, at + 1))
    }

    private sealed interface Reading {
        class Right(val schedule: Schedule) : Reading
        /** @property isMeant false when the words may only be part of the name, as in "Daily walk". */
        data class Wrong(val problem: Problem, val at: Int, val isMeant: Boolean) : Reading
    }

    private class Misread(val problem: Problem) : Exception()

    /** Reads a repeat, a time and a first day, which must use up every word. */
    private class Reader(private val words: List<String>, private val today: LocalDate) {
        private var at = 0
        private val next get() = words.getOrNull(at)

        fun read(): Reading = try {
            var time = takeTime()
            val start: LocalDate?
            val pattern = if (next in STARTERS) takePattern() else null
            var from = if (pattern == null) null else takeFrom()
            time = time ?: takeTime()
            if (pattern != null && from == null) from = takeFrom()
            if (at < words.size) throw Misread(Problem.NOT_UNDERSTOOD)
            start = once ?: from
            val base = Schedule(start = start, time = time)
            Reading.Right(if (pattern == null) base else base.with(pattern))
        } catch (e: Misread) {
            // "Daily walk" and "Phone once" are names. "Every" always starts a repeat, and a number or "at" after one belongs to it.
            val word = next.orEmpty()
            Reading.Wrong(e.problem, at, isMeant = words.first() == "every" || e.problem != Problem.NOT_UNDERSTOOD || word.firstOrNull()?.isDigit() == true || word in setOf("at", "from"))
        }

        private var once: LocalDate? = null

        private fun take(word: String) = (next == word).also { if (it) at++ }
        private fun fail(problem: Problem = Problem.NOT_UNDERSTOOD): Nothing = throw Misread(problem)
        private fun skipFillers() { while (next in FILLERS) at++ }

        private fun takePattern(): Pattern = when (words[at++]) {
            "daily" -> Pattern(Repeat.DAILY)
            "weekdays" -> Pattern(Repeat.WEEKDAYS)
            "weekly" -> weeks(1)
            "monthly" -> months(1)
            "yearly" -> year()
            "once" -> { once = takeOnce(); Pattern(Repeat.ONCE) }
            else -> every()
        }

        private fun every(): Pattern {
            val count = when {
                take("other") -> 2
                next?.toIntOrNull() != null && words.getOrNull(at + 1) !in MONTHS -> words[at].toInt().also { if (it !in 1..99) fail() else at++ }
                else -> null
            }
            val every = count ?: 1
            return when {
                take("day") || (count != null && take("days")) -> if (every == 1) Pattern(Repeat.DAILY) else Pattern(Repeat.EVERY_DAYS, every)
                take("week") || (count != null && take("weeks")) -> weeks(every)
                take("month") || (count != null && take("months")) -> months(every)
                count != null -> fail()
                take("weekday") || take("weekdays") -> Pattern(Repeat.WEEKDAYS)
                take("year") -> year()
                next in DAYS -> weeks(1)
                isDayAndMonth() -> year()
                next == "last" || next?.let(ORDINAL::matches) == true -> months(1)
                else -> fail()
            }
        }

        private fun weeks(every: Int): Pattern {
            val days = takeDays()
            return when {
                days.isNotEmpty() -> if (every == 1 && days.size == 5 && days == DayOfWeek.entries.take(5).toSet()) Pattern(Repeat.WEEKDAYS) else Pattern(Repeat.ON_DAYS, every, days)
                every == 1 -> Pattern(Repeat.ANY_DAY)
                else -> fail(if (next == null || isTimeNext()) Problem.NEEDS_DAY else Problem.NOT_UNDERSTOOD)
            }
        }

        private fun months(every: Int): Pattern {
            val numbers = mutableSetOf<Int>()
            var lastDay = false
            var lastWeek = false
            var firstAt = at
            while (true) {
                val before = at
                skipFillers()
                val ordinal = next?.let(ORDINAL::matchEntire)?.groupValues?.get(1)?.toInt()
                when {
                    next == "last" && words.getOrNull(at + 1) == "day" -> { at += 2; lastDay = true }
                    take("last") -> lastWeek = true
                    ordinal != null -> { if (ordinal !in 1..31) fail(); if (numbers.isEmpty()) firstAt = at; numbers += ordinal; at++ }
                    else -> { at = before; break }
                }
            }
            val days = if (numbers.isEmpty() && !lastWeek) emptySet() else takeDays()
            ofTheMonth()
            return when {
                days.isNotEmpty() -> {
                    if (lastDay || numbers.any { it > 4 }) { at = firstAt; fail() }
                    Pattern(Repeat.MONTHLY, every, days, if (lastWeek) numbers + LAST else numbers)
                }
                lastWeek -> fail(Problem.NEEDS_DAY)
                numbers.any { it > 28 } -> fail(Problem.NO_SUCH_DATE)
                numbers.isNotEmpty() || lastDay -> Pattern(Repeat.MONTH_DATES, every, dates = if (lastDay) numbers + LAST else numbers)
                every == 1 -> Pattern(Repeat.ANY_DAY_MONTH)
                else -> fail(if (next == null || isTimeNext()) Problem.NEEDS_DAY else Problem.NOT_UNDERSTOOD)
            }
        }

        private fun ofTheMonth() {
            if (next == "of" && words.getOrNull(at + 1) in setOf("the", "each", "every") && words.getOrNull(at + 2) == "month") at += 3
        }

        private fun year(): Pattern {
            skipFillers()
            if (!isDayAndMonth()) fail(if (next == null || isTimeNext()) Problem.NEEDS_DAY else Problem.NOT_UNDERSTOOD)
            return Pattern(Repeat.YEARLY, yearly = takeDayAndMonth())
        }

        private fun dayNumber(word: String?) = word?.let { ORDINAL.matchEntire(it)?.groupValues?.get(1) ?: it }?.toIntOrNull()
        private fun isDayAndMonth() = dayNumber(next) != null && words.getOrNull(at + 1) in MONTHS

        private fun takeDayAndMonth(): MonthDay = try {
            MonthDay.of(MONTHS.getValue(words[at + 1]), dayNumber(next)!!).also { at += 2 }
        } catch (_: DateTimeException) { fail(Problem.NO_SUCH_DATE) }

        private fun takeDays(): Set<DayOfWeek> = buildSet {
            while (true) {
                val before = at
                skipFillers()
                val day = DAYS[next] ?: run { at = before; return@buildSet }
                add(day)
                at++
            }
        }

        private fun isTimeNext() = at < words.size && isTime(words, at)

        private fun takeTime(): LocalTime? {
            if (!isTimeNext()) return null
            take("at")
            val word = words[at++]
            TIME.matchEntire(word)?.let { return LocalTime.of(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
            val (hour, minute, half) = (TIME_12.matchEntire(word) ?: TIME_12.matchEntire(word + words[at++])!!).destructured
            return LocalTime.of(hour.toInt() % 12 + if (half == "pm") 12 else 0, minute.ifEmpty { "0" }.toInt())
        }

        private fun takeFrom(): LocalDate? = if (take("from")) takeDate() else null

        private fun takeOnce(): LocalDate {
            take("on")
            return takeDate().also { if (it < today) fail(Problem.DATE_PASSED) }
        }

        /** 2026-12-28 or 28 Dec 2026. The year is always needed. */
        private fun takeDate(): LocalDate {
            val word = next ?: fail()
            if (Regex("\\d{4}-\\d{2}-\\d{2}").matches(word)) {
                try { return LocalDate.parse(word).also { at++ } } catch (_: DateTimeException) { fail(Problem.NO_SUCH_DATE) }
            }
            if (!isDayAndMonth()) fail()
            val year = words.getOrNull(at + 2)?.takeIf { it.length == 4 }?.toIntOrNull() ?: fail()
            val day = takeDayAndMonth()
            at++
            return if (day.isValidYear(year)) day.atYear(year) else fail(Problem.NO_SUCH_DATE)
        }
    }

    // Writing

    /** @param comment a first line that is not part of any list, for whoever reads it. */
    fun write(lists: List<ListContents>, comment: String, today: LocalDate, engine: ScheduleEngine): String = buildString {
        appendLine("// " + comment.oneLine())
        for (list in lists) {
            val routine = list.checklist.isRoutine
            appendLine().appendLine("# " + entry(list.checklist.name, if (routine) words(list.checklist.schedule, false, today, engine) else "", today, isHeading = true) + if (list.checklist.isProcedure) " !procedure" else "")
            fun items(sectionId: String?) = list.items.filter { item -> item.sectionId.takeIf { id -> list.sections.any { it.id == id } } == sectionId }.forEach { item ->
                val marks = item.tagList.map { "#$it" } + listOfNotNull("!key".takeIf { item.isKey }, "!keep".takeIf { item.keepUntilDone }, write(item.reminder), list.opens[item.id]?.let { "!opens ${it.oneLine()}" })
                appendLine((listOf(entry(item.text, words(item.schedule, routine, today, engine), today)) + marks).joinToString(" "))
                if (item.note.isNotEmpty()) item.note.lines().forEach { appendLine("> $it".trimEnd()) }
            }
            items(null)
            for (section in list.sections) {
                appendLine("## " + section.name.oneLine())
                items(section.id)
            }
        }
    }

    private fun String.oneLine() = lines().joinToString(" ") { it.trim() }.trim()

    /** The name is put in quotes if it would be read as something else without them. */
    private fun entry(name: String, words: String, today: LocalDate, isHeading: Boolean = false): String {
        val plain = name.oneLine()
        fun readsAs(line: String) = when (val read = read(if (isHeading) "# $line" else line, today)) {
            is Line.Entry -> read.text == plain && read.tags.isEmpty() && !read.isKey && !read.keep && (read.schedule == null) == words.isEmpty()
            is Line.ListName -> read.name == plain && (read.schedule == null) == words.isEmpty()
            else -> false
        }
        val line = "$plain $words".trim()
        return if (readsAs(line)) line else "\"$plain\" $words".trim()
    }

    private fun words(schedule: Schedule, inRoutine: Boolean, today: LocalDate, engine: ScheduleEngine): String {
        val pattern = schedule.pattern(inRoutine)
        val days = pattern.days.sorted().joinToString(", ") { it.name.take(3).lowercase() }
        fun every(unit: String) = if (pattern.every == 1) "every" else "every ${pattern.every} $unit"
        val ordinals = (pattern.weeks + pattern.dates).sortedBy { if (it == LAST) Int.MAX_VALUE else it }.joinToString(", ") {
            if (it != LAST) ordinal(it) else if (pattern.repeat == Repeat.MONTHLY) "last" else "last day"
        }
        val start = schedule.start
        val words = when (pattern.repeat) {
            // The app makes no rule that ends up as OTHER.
            Repeat.WITH_ROUTINE, Repeat.OTHER -> ""
            Repeat.DAILY -> "every day"
            Repeat.WEEKDAYS -> "every weekday"
            Repeat.ON_DAYS -> "${every("weeks")} $days"
            Repeat.EVERY_DAYS -> "every ${pattern.every} days"
            Repeat.ANY_DAY -> "every week"
            Repeat.ANY_DAY_MONTH -> "every month"
            Repeat.MONTHLY -> "${every("months")} $ordinals $days"
            Repeat.MONTH_DATES -> "${every("months")} $ordinals"
            Repeat.YEARLY -> pattern.yearly!!.let { "every ${it.dayOfMonth} ${it.month.name.take(3).lowercase()}" }
            // Without a date it is due on the day it is added, unless it is in a routine.
            Repeat.ONCE -> if (start != null && start > today) "once $start" else if (inRoutine) "once $today" else ""
        }
        val from = when {
            pattern.repeat == Repeat.ONCE || pattern.repeat == Repeat.WITH_ROUTINE -> null
            // "Every 3 days" needs a day to count from. The next one keeps the rhythm.
            pattern.every > 1 -> engine.firstDue(schedule, today)
            else -> start?.takeIf { it > today }
        }
        return listOfNotNull(words.ifEmpty { null }, schedule.time?.let(::write), from?.let { "from $it" }).joinToString(" ")
    }

    private fun ordinal(number: Int) = "$number" + when { number in 11..13 -> "th"; number % 10 == 1 -> "st"; number % 10 == 2 -> "nd"; number % 10 == 3 -> "rd"; else -> "th" }
}
