package io.github.byturns.app.text

import io.github.byturns.app.data.Checklist
import io.github.byturns.app.data.ChecklistKind
import io.github.byturns.app.data.Item
import io.github.byturns.app.data.Rotation
import io.github.byturns.app.data.Schedule
import io.github.byturns.app.data.Section
import io.github.byturns.app.data.isSet
import io.github.byturns.app.data.timeIn
import io.github.byturns.app.schedule.ScheduleEngine
import io.github.byturns.app.ui.Pattern
import io.github.byturns.app.ui.Repeat
import io.github.byturns.app.ui.isProcedure
import io.github.byturns.app.ui.isRoutine
import io.github.byturns.app.ui.unsaved
import io.github.byturns.app.ui.with
import java.time.LocalDate

/**
 * @property line where it is in the text.
 * @property item the item as it would be saved. One that is there already keeps its ID, and so its history.
 * @property old the item it changes, or null for a new one.
 * @property opens the name of the procedure or rotation it is to open, if the line gives one.
 */
data class PlannedItem(val line: Int, val item: Item, val old: Item?, val opens: String? = null) {
    /** The list has it already, just as the text says. */
    val isSame get() = item == old
}
class PlannedSection(val section: Section?, val isNew: Boolean) { val items = mutableListOf<PlannedItem>() }
/** @property keepsRepeat the text gives the list another repeat than it has. Only its items are changed. */
class PlannedList(val checklist: Checklist, val isNew: Boolean, val keepsRepeat: Boolean = false) {
    val sections = mutableListOf(PlannedSection(null, isNew = false))
    val items get() = sections.flatMap { it.items }
}
data class BadLine(val line: Int, val text: String, val bad: Line.Bad)

/** What the app has already. */
class Existing(val lists: List<Checklist>, val sections: List<Section>, val items: List<Item>, val rotations: List<Rotation> = emptyList())

/** What adding a text would do, worked out before anything is saved. */
class AddPlan(val lists: List<PlannedList>, val bad: List<BadLine>, /** Some items come before any list's name. */ val hasLoose: Boolean) {
    val items get() = lists.flatMap { it.items }
    /** Without its name, there is nowhere right to put what is under it. */
    val badHeading get() = bad.any { it.bad.isHeading }

    /** The items of a list that no line of the text is about, so a line could be a new name for one of them. */
    fun unmatched(list: Checklist, has: Existing): List<Item> {
        val matched = items.mapNotNull { it.old?.id }.toSet()
        return has.items.filter { it.checklistId == list.id && it.id !in matched }
    }

    /** @param chosen the lines to save. A new list is left out if none of its items are wanted. */
    fun toSave(chosen: Set<Int>): Existing {
        val wanted = lists.map { list -> list to list.items.filter { it.line in chosen } }.filter { (list, items) -> items.isNotEmpty() || (list.isNew && list.items.isEmpty()) }
        val sections = wanted.flatMap { (list, items) ->
            list.sections.filter { s -> s.isNew && (s.items.isEmpty() || s.items.any { it in items }) }.map { it.section!! }
        }
        // An item can't open a new procedure that isn't wanted.
        val unwanted = lists.filter { it.isNew }.map { it.checklist.id } - wanted.map { it.first.checklist.id }.toSet()
        return Existing(wanted.filter { it.first.isNew }.map { it.first.checklist }, sections, wanted.flatMap { (_, items) -> items.map { it.item } }.map { if (it.opensProcedureId in unwanted) it.copy(opensProcedureId = null) else it })
    }

    companion object {
        /**
         * An item is the one with the same name in the same list, and only what its line gives is changed. Nothing is removed.
         *
         * @param target the list for items that come before any list's name, or null for a new one called [newName].
         * @param colour the colour for the next new list, given how many lists there are.
         * @param replaces for a line, the ID of the item it changes whatever its name, or [NEW] to add it even if the name is there.
         */
        fun of(
            lines: List<String>, has: Existing, target: String?, newName: String, today: LocalDate, engine: ScheduleEngine,
            replaces: Map<Int, String> = emptyMap(), colour: (Int) -> String,
        ): AddPlan {
            val lists = mutableListOf<PlannedList>()
            val bad = mutableListOf<BadLine>()
            fun same(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)

            fun open(there: Checklist?, name: String, schedule: Schedule?, isProcedure: Boolean = false): PlannedList {
                lists.find { if (there != null) it.checklist.id == there.id else same(it.checklist.name, name) && it.checklist.isProcedure == isProcedure }?.let { return it }
                val list = there ?: Checklist(
                    name = name, kind = if (isProcedure) ChecklistKind.PROCEDURE else if (schedule == null) ChecklistKind.RECURRING else ChecklistKind.ROUTINE, colour = colour(has.lists.size + lists.count { it.isNew }),
                    position = 0, schedule = schedule?.startingAgain(today, engine) ?: Schedule(), state = unsaved,
                )
                val other = there != null && schedule != null &&
                    (schedule.rule != there.schedule.rule || schedule.time.let { it != null && it != there.schedule.time })
                return PlannedList(list, isNew = there == null, keepsRepeat = other).also { lists += it }
            }
            var list: PlannedList? = null
            var section: PlannedSection? = null
            var item: PlannedItem? = null
            // The lines under one that needs fixing belong to it.
            var afterBad = false
            var hasLoose = false
            var hasNote = false
            // An item is changed by one line at most, and a line the user chose comes first.
            val taken = replaces.values.toMutableSet()
            fun find(line: Int, name: String, into: Checklist): Item? {
                val its = has.items.filter { it.checklistId == into.id }
                replaces[line]?.let { id -> return its.find { it.id == id } }
                val named = its.filter { it.id !in taken && same(it.text, name) }
                return (named.find { it.sectionId == section?.section?.id } ?: named.firstOrNull())?.also { taken += it.id }
            }
            fun current() = list ?: open(has.lists.find { it.id == target }, newName, null).also { list = it; section = it.sections.first(); hasLoose = true }

            lines.forEachIndexed { i, text ->
                val read = TextFormat.read(text, today)
                if (read !is Line.Note && read != Line.Blank) { item = null; afterBad = false; hasNote = false }
                when (read) {
                    Line.Blank -> {}
                    is Line.ListName -> list = open(
                        // A routine can have the same name as the procedure it is being turned into.
                        has.lists.filter { same(it.name, read.name) }.let { named -> named.find { it.isProcedure == read.isProcedure } ?: named.firstOrNull { !read.isProcedure } },
                        read.name, read.schedule, read.isProcedure,
                    ).also { section = it.sections.first() }
                    is Line.SectionName -> {
                        val into = current()
                        val there = has.sections.find { it.checklistId == into.checklist.id && same(it.name, read.name) }
                        section = into.sections.find { it.section != null && same(it.section.name, read.name) }
                            ?: PlannedSection(there ?: Section(checklistId = into.checklist.id, name = read.name, position = 0, state = unsaved), isNew = there == null).also { into.sections += it }
                    }
                    is Line.Entry -> {
                        val into = current().checklist
                        if (into.isRoutine && read.schedule?.anyDay == true) { bad += BadLine(i, text, Line.Bad(Problem.ROUTINE_NEEDS_DAYS)); afterBad = true; return@forEachIndexed }
                        if (into.isProcedure && (read.schedule != null || read.keep || read.reminder.isSet || read.opens != null)) { bad += BadLine(i, text, Line.Bad(Problem.STEP_HAS_NO_DAYS)); afterBad = true; return@forEachIndexed }
                        // With no repeat, it follows its routine. In a recurring list it is a one-off for today, kept until it is done.
                        val oneOff = !into.isRoutine && !into.isProcedure && read.schedule?.rule == null
                        val schedule = (read.schedule ?: Schedule()).let { if (oneOff) it.with(Pattern(Repeat.ONCE)) else it }.startingAgain(today, engine)
                        val old = find(i, read.text, into)
                        val planned = PlannedItem(
                            i, old?.changedBy(read, section?.section?.id, today, engine) ?: Item(checklistId = into.id, sectionId = section?.section?.id, text = read.text, position = 0, schedule = schedule, isKey = read.isKey,
                                keepUntilDone = read.keep || oneOff, reminder = read.reminder, tags = read.tags.joinToString(" "), state = unsaved),
                            old, read.opens,
                        )
                        if (planned.item.reminder.minutesBefore != null && planned.item.timeIn(into) == null) { bad += BadLine(i, text, Line.Bad(Problem.NEEDS_TIME)); afterBad = true; return@forEachIndexed }
                        section!!.items += planned
                        item = planned
                    }
                    is Line.Note -> item?.let { old ->
                        val new = old.copy(item = old.item.copy(note = if (hasNote) old.item.note + "\n" + read.text else read.text))
                        hasNote = true
                        section!!.items[section!!.items.lastIndex] = new
                        item = new
                    } ?: if (!afterBad) bad += BadLine(i, text, Line.Bad(Problem.NOTE_ALONE)) else Unit
                    is Line.Bad -> {
                        bad += BadLine(i, text, read)
                        afterBad = true
                        if (read.isHeading) list = open(null, text.trim(), null).also { section = it.sections.first() }
                    }
                }
            }
            // Last, as a procedure can come after the item that opens it.
            for (into in lists.flatMap { it.sections }) into.items.toList().forEachIndexed { at, planned ->
                val name = planned.opens ?: return@forEachIndexed
                val procedure = has.lists.find { it.isProcedure && same(it.name, name) } ?: lists.map { it.checklist }.find { it.isProcedure && same(it.name, name) }
                val rotation = if (procedure == null) has.rotations.find { same(it.name, name) } else null
                if (procedure == null && rotation == null) bad += BadLine(planned.line, lines[planned.line], Line.Bad(Problem.NO_SUCH_PROCEDURE, name))
                else into.items[at] = planned.copy(item = planned.item.copy(opensProcedureId = procedure?.id, opensRotationId = rotation?.id))
            }
            lists.flatMap { it.sections }.forEach { into -> into.items.removeAll { item -> bad.any { it.line == item.line } } }
            bad.sortBy { it.line }
            // The text doesn't hold the spaces around a note's lines, so they are no change.
            fun String.plain() = lines().map { it.trim() }
            for (into in lists.flatMap { it.sections }) into.items.replaceAll { planned ->
                val old = planned.old
                if (old != null && planned.item.note.plain() == old.note.plain()) planned.copy(item = planned.item.copy(note = old.note)) else planned
            }
            return AddPlan(lists, bad, hasLoose)
        }

        /** Adds a line as a new item, whatever its name. */
        const val NEW = ""

        /** The item with what the line gives. Whatever the line leaves out stays as it was. */
        private fun Item.changedBy(read: Line.Entry, section: String?, today: LocalDate, engine: ScheduleEngine) = copy(
            text = read.text, sectionId = section ?: sectionId, schedule = read.schedule?.let { schedule.changedTo(it, today, engine) } ?: schedule,
            isKey = isKey || read.isKey, keepUntilDone = keepUntilDone || read.keep, reminder = if (read.reminder.isSet) read.reminder else reminder,
            tags = if (read.tags.isEmpty()) tags else read.tags.joinToString(" "),
        )

        private fun Schedule.changedTo(new: Schedule, today: LocalDate, engine: ScheduleEngine): Schedule {
            val time = new.time ?: time
            if (new.rule == null) return copy(time = time)
            val isSameRule = new.rule == rule && new.anyDay == anyDay
            // The text gives the next due day as the first one. If that is when it is due anyway, the rhythm is the same.
            val isSameRhythm = isSameRule && (new.start == null || engine.firstDue(new, today) == engine.firstDue(this, today))
            return if (isSameRhythm) copy(time = time) else new.startingAgain(today, engine).copy(time = time)
        }

        /** A first day in the past would fill the history with days it wasn't there for. The next due day keeps the same rhythm. */
        private fun Schedule.startingAgain(today: LocalDate, engine: ScheduleEngine): Schedule =
            if (rule != null && start != null && start < today) copy(start = engine.firstDue(this, today) ?: today) else copy(start = start ?: today)
    }
}
