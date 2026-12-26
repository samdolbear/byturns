package io.github.byturns.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration

@Database(
    entities = [
        Checklist::class, Section::class, Item::class, Rotation::class, RotationEntry::class,
        Occurrence::class, Run::class, RunStep::class, Pause::class, Setting::class,
    ],
    version = ByturnsDatabase.VERSION,
)
@TypeConverters(Converters::class)
abstract class ByturnsDatabase : RoomDatabase() {
    abstract fun checklists(): ChecklistDao
    abstract fun occurrences(): OccurrenceDao
    abstract fun runs(): RunDao

    companion object {
        const val VERSION = 4
        const val FILE_NAME = "byturns.db"

        /**
         * One entry for each change of [VERSION]. There is no fallback that wipes the data: if a migration is
         * missing, the app stops with an error and the data stays as it was.
         */
        val MIGRATIONS: Array<Migration> = arrayOf(
            Migration(1, 2) { it.execSQL("ALTER TABLE items ADD COLUMN tags TEXT NOT NULL DEFAULT ''") },
            Migration(2, 3) {
                it.execSQL("ALTER TABLE items ADD COLUMN reminder_days_before INTEGER")
                it.execSQL("ALTER TABLE items ADD COLUMN reminder_time TEXT")
            },
            Migration(3, 4) {
                it.execSQL(
                    "CREATE TABLE runs (id TEXT NOT NULL, procedure_id TEXT NOT NULL, occurrence_id TEXT, day TEXT NOT NULL, outcome TEXT NOT NULL, finished_at TEXT, " +
                        "changed_at INTEGER NOT NULL, deleted_at INTEGER, PRIMARY KEY(id), FOREIGN KEY(procedure_id) REFERENCES checklists(id), FOREIGN KEY(occurrence_id) REFERENCES occurrences(id))",
                )
                it.execSQL(
                    "CREATE TABLE run_steps (id TEXT NOT NULL, run_id TEXT NOT NULL, item_id TEXT NOT NULL, outcome TEXT NOT NULL, done_at TEXT, " +
                        "changed_at INTEGER NOT NULL, deleted_at INTEGER, PRIMARY KEY(id), FOREIGN KEY(run_id) REFERENCES runs(id), FOREIGN KEY(item_id) REFERENCES items(id))",
                )
                for (column in listOf("procedure_id", "occurrence_id", "outcome")) it.execSQL("CREATE INDEX index_runs_$column ON runs ($column)")
                it.execSQL("CREATE UNIQUE INDEX index_run_steps_run_id_item_id ON run_steps (run_id, item_id)")
                it.execSQL("CREATE INDEX index_run_steps_item_id ON run_steps (item_id)")
            },
        )

        fun open(context: Context): ByturnsDatabase =
            Room.databaseBuilder(context, ByturnsDatabase::class.java, FILE_NAME)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
