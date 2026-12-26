package io.github.byturns.app.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import androidx.room.Upsert
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.flow.Flow

/*
 * There is no @Delete here on purpose: deleting sets the deletion marker. Anything saved must carry a new changedAt.
 */

@Dao
interface ChecklistDao {
    @Upsert suspend fun save(checklist: Checklist)
    @Upsert suspend fun save(section: Section)
    @Upsert suspend fun save(item: Item)
    @Upsert suspend fun save(rotation: Rotation)
    @Upsert suspend fun save(entry: RotationEntry)
    @Upsert suspend fun save(pause: Pause)
    @Upsert suspend fun save(setting: Setting)

    @Query("SELECT * FROM checklists WHERE deleted_at IS NULL ORDER BY position")
    suspend fun checklists(): List<Checklist>

    @Query("SELECT * FROM sections WHERE deleted_at IS NULL AND checklist_id = :checklistId ORDER BY position")
    suspend fun sections(checklistId: String): List<Section>

    @Query("SELECT * FROM checklists WHERE deleted_at IS NULL ORDER BY position")
    fun watchChecklists(): Flow<List<Checklist>>

    @Query("SELECT * FROM sections WHERE deleted_at IS NULL AND checklist_id = :checklistId ORDER BY position")
    fun watchSections(checklistId: String): Flow<List<Section>>

    @Query("SELECT * FROM sections WHERE deleted_at IS NULL ORDER BY position")
    fun watchEverySection(): Flow<List<Section>>

    /** In the order a checklist shows them: those outside any section first, then section by section. */
    @Query(
        "SELECT items.* FROM items LEFT JOIN sections ON sections.id = items.section_id AND sections.deleted_at IS NULL " +
            "WHERE items.deleted_at IS NULL ORDER BY COALESCE(sections.position, -1), items.position",
    )
    fun watchItems(): Flow<List<Item>>

    @Query("SELECT * FROM settings WHERE deleted_at IS NULL")
    fun watchSettings(): Flow<List<Setting>>

    @Query("SELECT * FROM checklists WHERE id = :id")
    suspend fun checklist(id: String): Checklist?

    @Upsert suspend fun saveItems(items: List<Item>)
    @Upsert suspend fun saveSections(sections: List<Section>)
    @Upsert suspend fun saveChecklists(checklists: List<Checklist>)

    @Query("SELECT * FROM checklists") suspend fun everyChecklist(): List<Checklist>
    @Query("SELECT * FROM sections") suspend fun everySection(): List<Section>
    @Query("SELECT * FROM items") suspend fun everyItem(): List<Item>
    @Query("SELECT * FROM rotations") suspend fun everyRotation(): List<Rotation>
    @Upsert suspend fun saveRotations(rotations: List<Rotation>)
    @Query("SELECT * FROM rotation_entries") suspend fun everyEntry(): List<RotationEntry>
    @Upsert suspend fun saveEntries(entries: List<RotationEntry>)

    @Query("SELECT id FROM items WHERE deleted_at IS NULL AND checklist_id = :checklistId")
    suspend fun itemIds(checklistId: String): List<String>

    @Query("SELECT * FROM rotations WHERE deleted_at IS NULL ORDER BY name COLLATE NOCASE")
    fun watchRotations(): Flow<List<Rotation>>

    /** Deleted ones too: a deleted entry's place says who comes after it. */
    @Query("SELECT * FROM rotation_entries ORDER BY position")
    fun watchEveryEntry(): Flow<List<RotationEntry>>

    /** Leaves out the items of a deleted checklist too. */
    @Query(
        "SELECT items.* FROM items JOIN checklists ON checklists.id = items.checklist_id " +
            "WHERE items.deleted_at IS NULL AND checklists.deleted_at IS NULL " +
            "ORDER BY checklists.position, items.position",
    )
    suspend fun items(): List<Item>

    /** Deleted ones too, so old history can still be corrected. */
    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun item(id: String): Item?

    @Query("SELECT * FROM rotations WHERE deleted_at IS NULL")
    suspend fun rotations(): List<Rotation>

    @Query("SELECT * FROM rotations WHERE deleted_at IS NULL AND id = :id")
    suspend fun rotation(id: String): Rotation?

    /** Deleted ones too: a deleted entry's place says who comes after it. */
    @Query("SELECT * FROM rotation_entries WHERE rotation_id = :rotationId ORDER BY position")
    suspend fun allEntries(rotationId: String): List<RotationEntry>

    @Query("SELECT * FROM pauses WHERE deleted_at IS NULL")
    suspend fun pauses(): List<Pause>

    @Query("SELECT value FROM settings WHERE deleted_at IS NULL AND name = :name")
    suspend fun setting(name: String): String?

    @Query("UPDATE checklists SET deleted_at = :now, changed_at = :now WHERE id = :id AND deleted_at IS NULL")
    suspend fun deleteChecklist(id: String, now: Instant)

    @Query("UPDATE items SET deleted_at = :now, changed_at = :now WHERE id = :id AND deleted_at IS NULL")
    suspend fun deleteItem(id: String, now: Instant)

    @Query("UPDATE checklists SET deleted_at = NULL, changed_at = :now WHERE id = :id")
    suspend fun restoreChecklist(id: String, now: Instant)

    /** For undo. */
    @Query("UPDATE items SET deleted_at = NULL, changed_at = :now WHERE id = :id")
    suspend fun restoreItem(id: String, now: Instant)
}

@Dao
interface OccurrenceDao {
    @Upsert suspend fun save(occurrences: List<Occurrence>)

    @Query("SELECT * FROM occurrences WHERE deleted_at IS NULL AND item_id = :itemId ORDER BY due_date")
    suspend fun forItem(itemId: String): List<Occurrence>

    @Query("SELECT * FROM occurrences WHERE deleted_at IS NULL AND due_date BETWEEN :from AND :to ORDER BY due_date")
    suspend fun between(from: LocalDate, to: LocalDate): List<Occurrence>

    @Query("SELECT * FROM occurrences WHERE deleted_at IS NULL AND id = :id")
    suspend fun byId(id: String): Occurrence?

    /** Deleted ones too. */
    @Query("SELECT * FROM occurrences WHERE id IN (:ids)")
    suspend fun byIds(ids: List<String>): List<Occurrence>

    /** The rows that can still change by themselves. */
    @Query("SELECT * FROM occurrences WHERE deleted_at IS NULL AND outcome IN ('OPEN', 'PAUSED') ORDER BY due_date")
    suspend fun unsettled(): List<Occurrence>

    /** Changes with every change to the history. */
    @Query("SELECT MAX(changed_at) FROM occurrences")
    fun watchLastChange(): Flow<Instant?>

    /** Everything Today and This week can show: what is open, due today, done today, or done ahead of its day. */
    @Query("SELECT * FROM occurrences WHERE deleted_at IS NULL AND (outcome = 'OPEN' OR due_date >= :today OR done_at >= :dayStart) ORDER BY due_date")
    fun watchToday(today: LocalDate, dayStart: LocalDateTime): Flow<List<Occurrence>>

    @Query("SELECT * FROM occurrences WHERE deleted_at IS NULL AND item_id = :itemId ORDER BY due_date")
    fun watchItem(itemId: String): Flow<List<Occurrence>>

    /** The latest 8 of each item in a checklist: the one now due, and the 7 before it. */
    @Query(
        "SELECT o.* FROM items i JOIN occurrences o ON o.item_id = i.id " +
            "WHERE i.checklist_id = :checklistId AND i.deleted_at IS NULL AND o.deleted_at IS NULL " +
            "AND o.due_date >= COALESCE((SELECT p.due_date FROM occurrences p WHERE p.item_id = i.id AND p.deleted_at IS NULL " +
            "ORDER BY p.due_date DESC LIMIT 1 OFFSET 7), '') ORDER BY o.due_date",
    )
    fun watchRecent(checklistId: String): Flow<List<Occurrence>>

    /**
     * Takes back what is open now, so a changed rule or time can fill it in again. An unfinished "keep until done"
     * occurrence from an earlier day stays, as it still has to be done.
     */
    @Query(
        "UPDATE occurrences SET deleted_at = :now, changed_at = :now WHERE item_id = :itemId AND deleted_at IS NULL " +
            "AND outcome IN ('OPEN', 'PAUSED') AND period_end > :localNow AND (NOT :keepUntilDone OR due_date >= :today)",
    )
    suspend fun takeBackOpen(itemId: String, keepUntilDone: Boolean, today: LocalDate, localNow: LocalDateTime, now: Instant)

    /** How far each item is filled in. One done early says nothing about the days before it, so it doesn't count. */
    @Query("SELECT item_id, MAX(due_date) AS due_date FROM occurrences WHERE deleted_at IS NULL AND (done_at IS NULL OR done_at >= due_date) GROUP BY item_id")
    suspend fun latestDueDates(): List<ItemDueDate>

    @Query("SELECT item_id, due_date FROM occurrences WHERE deleted_at IS NULL AND done_at < due_date")
    suspend fun doneEarly(): List<ItemDueDate>
}

@Dao
interface RunDao {
    @Upsert suspend fun save(runs: List<Run>)
    @Upsert suspend fun saveSteps(steps: List<RunStep>)

    @Query("SELECT * FROM runs WHERE deleted_at IS NULL AND id = :id")
    suspend fun run(id: String): Run?

    @Query("SELECT * FROM run_steps WHERE deleted_at IS NULL AND run_id = :runId")
    suspend fun steps(runId: String): List<RunStep>

    @Query("SELECT * FROM runs WHERE deleted_at IS NULL AND outcome = 'OPEN'")
    suspend fun unfinished(): List<Run>

    /** Deleted ones too. */
    @Query("SELECT * FROM runs WHERE id IN (:ids)")
    suspend fun byIds(ids: List<String>): List<Run>

    /** Deleted ones too. */
    @Query("SELECT * FROM run_steps WHERE run_id IN (:runIds)")
    suspend fun stepsOf(runIds: List<String>): List<RunStep>

    /** The latest runs of a procedure, newest first. */
    @Query("SELECT * FROM runs WHERE deleted_at IS NULL AND procedure_id = :procedureId ORDER BY day DESC, changed_at DESC LIMIT 40")
    fun watchRuns(procedureId: String): Flow<List<Run>>

    @Query(
        "SELECT * FROM run_steps WHERE deleted_at IS NULL AND run_id IN " +
            "(SELECT id FROM runs WHERE deleted_at IS NULL AND procedure_id = :procedureId ORDER BY day DESC, changed_at DESC LIMIT 40)",
    )
    fun watchSteps(procedureId: String): Flow<List<RunStep>>

    /** The occurrences that open a procedure, newest first. */
    @Query("SELECT * FROM occurrences WHERE deleted_at IS NULL AND procedure_id = :procedureId ORDER BY due_date DESC LIMIT 40")
    fun watchOccurrences(procedureId: String): Flow<List<Occurrence>>

    /** How many steps have an answer in each run still open. */
    @Query(
        "SELECT s.run_id, COUNT(*) AS answered FROM run_steps s JOIN runs r ON r.id = s.run_id JOIN items i ON i.id = s.item_id " +
            "WHERE r.outcome = 'OPEN' AND s.outcome != 'OPEN' AND r.deleted_at IS NULL AND s.deleted_at IS NULL AND i.deleted_at IS NULL GROUP BY s.run_id",
    )
    fun watchProgress(): Flow<List<RunProgress>>

    /** Every time a step came up. */
    @Query(
        "SELECT s.*, r.day, o.period_end FROM run_steps s JOIN runs r ON r.id = s.run_id LEFT JOIN occurrences o ON o.id = r.occurrence_id " +
            "WHERE s.item_id = :itemId AND s.deleted_at IS NULL AND r.deleted_at IS NULL ORDER BY r.day, r.changed_at",
    )
    fun watchStep(itemId: String): Flow<List<StepTime>>

    /** The last day each procedure was done. */
    @Query("SELECT procedure_id, MAX(day) AS day FROM runs WHERE deleted_at IS NULL AND outcome = 'DONE' GROUP BY procedure_id")
    fun watchLastDone(): Flow<List<LastDone>>
}

data class RunProgress(@ColumnInfo(name = "run_id") val runId: String, val answered: Int)

data class LastDone(@ColumnInfo(name = "procedure_id") val procedureId: String, val day: LocalDate)

/** @property periodEnd null for a run that was opened from Lists: it ends with its day. */
data class StepTime(@Embedded val step: RunStep, val day: LocalDate, @ColumnInfo(name = "period_end") val periodEnd: LocalDateTime?)

data class ItemDueDate(
    @ColumnInfo(name = "item_id") val itemId: String,
    @ColumnInfo(name = "due_date") val dueDate: LocalDate,
)
