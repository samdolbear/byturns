package io.github.byturns.app.backup

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.byturns.app.data.ByturnsDatabase
import java.io.IOException
import java.io.Reader
import java.io.Writer
import java.time.DateTimeException
import java.time.Instant
import java.time.ZonedDateTime

/** Why a file can't be restored. */
enum class BadBackup { NOT_A_BACKUP, FROM_A_NEWER_VERSION }

class BadBackupException(val why: BadBackup, cause: Throwable? = null) : Exception(why.name, cause)

/** A backup that has been read and checked, but not restored yet. Each row is its column names and values: text, a whole number or null. */
class Backup(val savedAt: Instant, val tables: Map<String, List<Map<String, Any?>>>) {
    private fun live(table: String) = tables[table].orEmpty().filter { it["deleted_at"] == null }
    private val liveLists = live("checklists").map { it["id"] }.toSet()
    val lists get() = liveLists.size
    val items get() = live("items").count { it["checklist_id"] in liveLists }
    val history get() = live("occurrences").size
}

/**
 * The full backup: every row of every table, as JSON.
 *
 * It is written from the tables, not from the classes, so a new column or table can't be forgotten here.
 */
object BackupFile {
    /** The order to fill them in: a row's parents come first. */
    private val TABLES = listOf("checklists", "sections", "rotations", "rotation_entries", "items", "occurrences", "runs", "run_steps", "pauses", "settings")

    /** Tables that older backups don't have, with the version that brought them. */
    private val ADDED = mapOf("runs" to 4L, "run_steps" to 4L)
    private const val APP = "byturns"
    private const val FORMAT = 1L

    suspend fun write(db: ByturnsDatabase, now: ZonedDateTime, out: Writer) = db.withTransaction {
        val sql = db.openHelper.writableDatabase
        check(tablesIn(sql) == TABLES.toSet()) { "The backup doesn't know every table: ${tablesIn(sql)}" }
        val json = JsonWriter(out)
        json.beginObject()
        json.name("app").value(APP).name("format").value(FORMAT).name("schema").value(ByturnsDatabase.VERSION.toLong())
        json.name("saved_at").value(now.toInstant().toString())
        json.name("tables").beginObject()
        for (table in TABLES) {
            json.name(table).beginArray()
            sql.query("SELECT * FROM $table ORDER BY rowid").use { rows -> while (rows.moveToNext()) json.row(rows) }
            json.endArray()
        }
        json.endObject().endObject()
        json.flush()
    }

    /** Reads and checks the whole file first, so a bad one changes nothing. */
    fun read(file: Reader): Backup {
        try {
            var app: String? = null
            var format = 0L
            var schema = 0L
            var savedAt: Instant? = null
            var tables: Map<String, List<Map<String, Any?>>>? = null
            val json = JsonReader(file)
            json.beginObject()
            while (json.hasNext()) when (json.nextName()) {
                "app" -> app = json.nextString()
                "format" -> format = json.nextLong()
                "schema" -> schema = json.nextLong()
                "saved_at" -> savedAt = Instant.parse(json.nextString())
                "tables" -> {
                    if (app != APP) throw BadBackupException(BadBackup.NOT_A_BACKUP)
                    if (format > FORMAT || schema > ByturnsDatabase.VERSION) throw BadBackupException(BadBackup.FROM_A_NEWER_VERSION)
                    tables = json.fields { json.list { json.fields { json.cell() } } }
                }
                else -> json.skipValue()
            }
            json.endObject()
            if (app != APP || savedAt == null || tables == null || !tables.keys.containsAll(TABLES.filter { schema >= (ADDED[it] ?: 0) })) throw BadBackupException(BadBackup.NOT_A_BACKUP)
            return Backup(savedAt, tables)
        } catch (e: IOException) { // Not JSON, or cut short.
            throw BadBackupException(BadBackup.NOT_A_BACKUP, e)
        } catch (e: IllegalStateException) { // JSON, but not ours.
            throw BadBackupException(BadBackup.NOT_A_BACKUP, e)
        } catch (e: NumberFormatException) {
            throw BadBackupException(BadBackup.NOT_A_BACKUP, e)
        } catch (e: DateTimeException) {
            throw BadBackupException(BadBackup.NOT_A_BACKUP, e)
        }
    }

    /** Replaces everything in the app. If any row doesn't fit, all of it is put back as it was. */
    suspend fun restore(db: ByturnsDatabase, backup: Backup) = db.withTransaction {
        val sql = db.openHelper.writableDatabase
        for (table in TABLES.reversed()) sql.execSQL("DELETE FROM $table")
        for (table in TABLES) for (row in backup.tables[table].orEmpty()) {
            val values = ContentValues()
            for ((column, value) in row) when (value) {
                null -> values.putNull(column)
                is Long -> values.put(column, value)
                else -> values.put(column, value as String)
            }
            sql.insert(table, SQLiteDatabase.CONFLICT_ABORT, values)
        }
    }

    private fun tablesIn(sql: SupportSQLiteDatabase): Set<String> =
        sql.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('android_metadata', 'room_master_table')")
            .use { rows -> buildSet { while (rows.moveToNext()) add(rows.getString(0)) } }

    private fun JsonWriter.row(rows: Cursor) {
        beginObject()
        for (i in 0 until rows.columnCount) {
            name(rows.getColumnName(i))
            when (rows.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> nullValue()
                Cursor.FIELD_TYPE_INTEGER -> value(rows.getLong(i))
                Cursor.FIELD_TYPE_STRING -> value(rows.getString(i))
                else -> error("${rows.getColumnName(i)} is neither text nor a whole number")
            }
        }
        endObject()
    }

    private fun JsonReader.cell(): Any? = when (peek()) {
        JsonToken.NULL -> { nextNull(); null }
        JsonToken.NUMBER -> nextLong()
        else -> nextString()
    }

    private fun <T> JsonReader.fields(value: () -> T): Map<String, T> = buildMap { beginObject(); while (hasNext()) put(nextName(), value()); endObject() }
    private fun <T> JsonReader.list(value: () -> T): List<T> = buildList { beginArray(); while (hasNext()) add(value()); endArray() }
}
