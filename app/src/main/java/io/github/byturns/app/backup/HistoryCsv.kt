package io.github.byturns.app.backup

import io.github.byturns.app.data.ByturnsDatabase
import java.io.Writer

/**
 * The history as a table for a spreadsheet: one row for each time an item was due, and for each step of a procedure that was run.
 *
 * It is the same whatever language the phone is in: fixed column names, ISO dates and times, and fixed words for the
 * outcome. Commas and quotes follow RFC 4180. "value" is empty until items can have a score.
 */
object HistoryCsv {
    val COLUMNS = listOf("checklist", "section", "item", "due_date", "due_time", "outcome", "value", "done_at", "edited_later", "item_id")

    fun write(db: ByturnsDatabase, out: Writer) {
        out.line(COLUMNS)
        db.openHelper.readableDatabase.query(
            "SELECT c.name, s.name, i.text, t.day, t.due_time, LOWER(t.outcome), NULL, t.done_at, " +
                "CASE t.edited_later WHEN 1 THEN 'true' ELSE 'false' END, i.id FROM (" +
                "SELECT item_id, due_date AS day, due_time, outcome, done_at, edited_later FROM occurrences WHERE deleted_at IS NULL " +
                "UNION ALL SELECT p.item_id, r.day, NULL, p.outcome, p.done_at, 0 FROM run_steps p JOIN runs r ON r.id = p.run_id WHERE p.deleted_at IS NULL AND r.deleted_at IS NULL" +
                ") t JOIN items i ON i.id = t.item_id JOIN checklists c ON c.id = i.checklist_id " +
                "LEFT JOIN sections s ON s.id = i.section_id AND s.deleted_at IS NULL " +
                "WHERE i.deleted_at IS NULL AND c.deleted_at IS NULL " +
                "ORDER BY t.day, c.position, i.position",
        ).use { rows -> while (rows.moveToNext()) out.line(COLUMNS.indices.map { rows.getString(it).orEmpty() }) }
        out.flush()
    }

    private fun Writer.line(cells: List<String>) = write(cells.joinToString(",", postfix = "\r\n") { cell ->
        if (cell.any { it in ",\"\r\n" }) "\"${cell.replace("\"", "\"\"")}\"" else cell
    })
}
