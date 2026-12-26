package io.github.byturns.app.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.UUID

/*
 * Three things are in every table to leave room for syncing between devices later. The app does not sync.
 *   1. id: a random unique ID, so two devices can never give different rows the same one.
 *   2. changedAt: when the row last changed, to show which of two edits is newer.
 *   3. deletedAt: a deletion marker. The row is hidden, but stays, so a deleted row can't come back
 *      from another device or an old backup.
 *
 * Dates and times are local wall-clock values with no time zone: 18:00 stays 18:00 when the clocks
 * change and in another country. That includes doneAt, so "on time or late" stays right after a trip abroad.
 * Only changedAt and deletedAt are instants, as they compare edits, not times of day.
 */

fun newId(): String = UUID.randomUUID().toString()

/** Additions 2 and 3 above. Queries for the screens must leave out rows with a deletedAt. */
data class RowState(
    @ColumnInfo(name = "changed_at") val changedAt: Instant,
    @ColumnInfo(name = "deleted_at") val deletedAt: Instant? = null,
)

/** ROUTINE runs as one unit, RECURRING gives each item its own rule, PROCEDURE waits until it is opened. */
enum class ChecklistKind { ROUTINE, RECURRING, PROCEDURE }

/** DO_CONFIRM shows the whole list; READ_DO shows one step at a time. */
enum class ChecklistMode { DO_CONFIRM, READ_DO }

/** Stored as text, not as yes or no, so that another outcome can be added later. */
enum class Outcome { OPEN, DONE, NOT_DONE, SKIPPED, PAUSED }

/**
 * When something repeats.
 *
 * @property rule an iCalendar (RFC 5545) RRULE, such as FREQ=MONTHLY;BYDAY=1MO. Null means no repeat.
 * @property start the first day the rule counts from. For an item that follows its routine, the first day it counts,
 *   so an item added today isn't "not done" for the days before.
 * @property anyDay due at any time in the week, month or year, not on one day.
 */
data class Schedule(
    @ColumnInfo(name = "rule") val rule: String? = null,
    @ColumnInfo(name = "start_date") val start: LocalDate? = null,
    @ColumnInfo(name = "time") val time: LocalTime? = null,
    @ColumnInfo(name = "any_day", defaultValue = "0") val anyDay: Boolean = false,
)

@Entity(tableName = "checklists")
data class Checklist(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val kind: ChecklistKind,
    val mode: ChecklistMode = if (kind == ChecklistKind.PROCEDURE) ChecklistMode.READ_DO else ChecklistMode.DO_CONFIRM,
    /** The name of a list colour in the design spec, not a colour value, so themes can change it. */
    val colour: String,
    val position: Int,
    /** Used by routines. Items follow it unless they have their own rule. */
    @Embedded val schedule: Schedule = Schedule(),
    @Embedded val state: RowState,
)

@Entity(
    tableName = "sections",
    foreignKeys = [ForeignKey(Checklist::class, ["id"], ["checklist_id"])],
    indices = [Index("checklist_id")],
)
data class Section(
    @PrimaryKey val id: String = newId(),
    @ColumnInfo(name = "checklist_id") val checklistId: String,
    val name: String,
    @ColumnInfo(name = "strict_order") val strictOrder: Boolean = false,
    val position: Int,
    @Embedded val state: RowState,
)

/** A queue of procedures that take turns, such as one room each week. */
@Entity(tableName = "rotations")
data class Rotation(
    @PrimaryKey val id: String = newId(),
    val name: String,
    /** The [RotationEntry] whose turn it is. Not a foreign key, as the two tables would then need each other first. */
    @ColumnInfo(name = "current_entry_id") val currentEntryId: String? = null,
    @Embedded val state: RowState,
)

@Entity(
    tableName = "rotation_entries",
    foreignKeys = [
        ForeignKey(Rotation::class, ["id"], ["rotation_id"]),
        ForeignKey(Checklist::class, ["id"], ["procedure_id"]),
    ],
    indices = [Index("rotation_id"), Index("procedure_id")],
)
data class RotationEntry(
    @PrimaryKey val id: String = newId(),
    @ColumnInfo(name = "rotation_id") val rotationId: String,
    @ColumnInfo(name = "procedure_id") val procedureId: String,
    val position: Int,
    @Embedded val state: RowState,
)

/**
 * When to remind: some minutes before the item's time, or at a time of its own on the day or some days before it.
 * With nothing set, there is no reminder.
 *
 * @property minutesBefore 0 is at the item's time.
 * @property time goes with [daysBefore], where 0 is the day itself.
 */
data class Reminder(
    @ColumnInfo(name = "reminder_minutes_before") val minutesBefore: Int? = null,
    @ColumnInfo(name = "reminder_days_before") val daysBefore: Int? = null,
    @ColumnInfo(name = "reminder_time") val time: LocalTime? = null,
)

val Reminder.isSet get() = minutesBefore != null || time != null

/** The item's own time, or its routine's if it follows it. */
fun Item.timeIn(list: Checklist): LocalTime? = schedule.time ?: list.schedule.time.takeIf { list.kind == ChecklistKind.ROUTINE && schedule.rule == null }

@Entity(
    tableName = "items",
    foreignKeys = [
        ForeignKey(Checklist::class, ["id"], ["checklist_id"]),
        ForeignKey(Section::class, ["id"], ["section_id"]),
        ForeignKey(Checklist::class, ["id"], ["opens_procedure_id"]),
        ForeignKey(Rotation::class, ["id"], ["opens_rotation_id"]),
    ],
    indices = [Index("checklist_id"), Index("section_id"), Index("opens_procedure_id"), Index("opens_rotation_id")],
)
data class Item(
    @PrimaryKey val id: String = newId(),
    @ColumnInfo(name = "checklist_id") val checklistId: String,
    @ColumnInfo(name = "section_id") val sectionId: String? = null,
    val text: String,
    val note: String = "",
    val position: Int,
    @Embedded val schedule: Schedule = Schedule(),
    @Embedded val reminder: Reminder = Reminder(),
    @ColumnInfo(name = "is_key") val isKey: Boolean = false,
    @ColumnInfo(name = "keep_until_done") val keepUntilDone: Boolean = false,
    /** An item opens a procedure or a rotation, never both. */
    @ColumnInfo(name = "opens_procedure_id") val opensProcedureId: String? = null,
    @ColumnInfo(name = "opens_rotation_id") val opensRotationId: String? = null,
    /** In small letters, with a space between them. Read from text already; the screens don't use them yet. */
    @ColumnInfo(name = "tags", defaultValue = "") val tags: String = "",
    @Embedded val state: RowState,
) {
    val tagList get() = tags.split(' ').filter { it.isNotEmpty() }

    init {
        require(opensProcedureId == null || opensRotationId == null) { "An item opens a procedure or a rotation, not both" }
    }
}

/** One row for each time an item was due, and what happened. Stats are worked out from these rows, never stored. */
@Entity(
    tableName = "occurrences",
    foreignKeys = [
        ForeignKey(Item::class, ["id"], ["item_id"]),
        ForeignKey(Checklist::class, ["id"], ["procedure_id"]),
    ],
    indices = [Index("item_id", "due_date", unique = true), Index("due_date"), Index("outcome"), Index("procedure_id")],
)
data class Occurrence(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "item_id") val itemId: String,
    /** The day it was due. A day runs from the user's day start, so 00:30 can belong to the day before. */
    @ColumnInfo(name = "due_date") val dueDate: LocalDate,
    /** Kept here as well as on the item, so changing the item's time doesn't rewrite history. */
    @ColumnInfo(name = "due_time") val dueTime: LocalTime? = null,
    /** From this local time on, an unticked occurrence is not done. */
    @ColumnInfo(name = "period_end") val periodEnd: LocalDateTime,
    val outcome: Outcome = Outcome.OPEN,
    @ColumnInfo(name = "done_at") val doneAt: LocalDateTime? = null,
    /** True when the outcome was changed by hand after the period ended. */
    @ColumnInfo(name = "edited_later") val editedLater: Boolean = false,
    /** For an item that opens a procedure or a rotation: the procedure it opened, or whose turn it was. */
    @ColumnInfo(name = "procedure_id") val procedureId: String? = null,
    @Embedded val state: RowState,
) {
    companion object {
        /**
         * The one ID that isn't random. It is worked out from the item and the day, so two devices that
         * each fill in the same day make the same row, not two.
         */
        fun idFor(itemId: String, dueDate: LocalDate): String =
            UUID.nameUUIDFromBytes("$itemId/$dueDate".toByteArray(StandardCharsets.UTF_8)).toString()
    }
}

/**
 * One time a procedure was run. For an item that opens it, this goes with the item's occurrence and has the same ID and
 * outcome. One opened from Lists has no occurrence, and lasts until the day ends.
 */
@Entity(
    tableName = "runs",
    foreignKeys = [
        ForeignKey(Checklist::class, ["id"], ["procedure_id"]),
        ForeignKey(Occurrence::class, ["id"], ["occurrence_id"]),
    ],
    indices = [Index("procedure_id"), Index("occurrence_id"), Index("outcome")],
)
data class Run(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "procedure_id") val procedureId: String,
    @ColumnInfo(name = "occurrence_id") val occurrenceId: String? = null,
    val day: LocalDate,
    val outcome: Outcome = Outcome.OPEN,
    /** Null while it is open, and for one whose time was up before it was finished. */
    @ColumnInfo(name = "finished_at") val finishedAt: LocalDateTime? = null,
    @Embedded val state: RowState,
)

/** What became of one step in one run. A step with no row, or an OPEN one, has no answer yet. */
@Entity(
    tableName = "run_steps",
    foreignKeys = [ForeignKey(Run::class, ["id"], ["run_id"]), ForeignKey(Item::class, ["id"], ["item_id"])],
    indices = [Index("run_id", "item_id", unique = true), Index("item_id")],
)
data class RunStep(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "item_id") val itemId: String,
    val outcome: Outcome,
    @ColumnInfo(name = "done_at") val doneAt: LocalDateTime? = null,
    @Embedded val state: RowState,
) {
    companion object {
        /** Worked out, for the same reason as an occurrence's. */
        fun idFor(runId: String, itemId: String): String = UUID.nameUUIDFromBytes("$runId/$itemId".toByteArray(StandardCharsets.UTF_8)).toString()
    }
}

@Entity(
    tableName = "pauses",
    foreignKeys = [ForeignKey(Checklist::class, ["id"], ["checklist_id"])],
    indices = [Index("checklist_id")],
)
data class Pause(
    @PrimaryKey val id: String = newId(),
    @ColumnInfo(name = "checklist_id") val checklistId: String,
    @ColumnInfo(name = "from_date") val from: LocalDate,
    /** The last paused day. Null means until resumed. */
    @ColumnInfo(name = "to_date") val to: LocalDate? = null,
    @Embedded val state: RowState,
)

/** The setting's name is its ID, so it is the same on every device. */
@Entity(tableName = "settings")
data class Setting(
    @PrimaryKey val name: String,
    val value: String,
    @Embedded val state: RowState,
)
