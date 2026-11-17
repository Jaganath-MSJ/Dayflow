package com.dayflow.app.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * ─────────────────────────────────────────────────────────────────────────────────────────────
 *  DATABASE MIGRATIONS — how to change the database without losing anyone's data
 * ─────────────────────────────────────────────────────────────────────────────────────────────
 *  Every installed copy of Dayflow keeps its data in a SQLite database whose structure is described
 *  by the @Entity classes in Data.kt. When those classes change, existing phones must be upgraded
 *  by a migration "script" (SQL) — otherwise Room refuses to open the old database.
 *
 *  Steps for ANY change (add / rename / delete a column, change a key, add a table):
 *   1. Change the @Entity in Data.kt.
 *   2. Bump `version` in @Database (Data.kt) by 1.
 *   3. Add a `Migration(old, new)` below with the SQL that turns the old table into the new one,
 *      and append it to ALL_MIGRATIONS.
 *   4. Build once (./gradlew assembleDebug). Room writes app/schemas/.../<new version>.json —
 *      commit that file; tests use it.
 *   5. Add a test in androidTest/MigrationTest.kt that creates the old version, runs the migration
 *      and checks the data survived. Run ./gradlew connectedDebugAndroidTest.
 *
 *  SQL patterns (minSdk 31 → SQLite 3.32 on the oldest supported phones):
 *   • Add a column (must have a default if NOT NULL, matching @ColumnInfo(defaultValue = …)):
 *       ALTER TABLE moments ADD COLUMN newCol INTEGER NOT NULL DEFAULT 0
 *   • Rename a column:            ALTER TABLE moments RENAME COLUMN oldName TO newName
 *   • Rename a table:             ALTER TABLE moments RENAME TO routines
 *   • Change data:                UPDATE moments SET showOnHome = 0 WHERE type = 'place'
 *   • Delete a column / change a column's type / change the primary key — SQLite 3.32 can't do these
 *     in place, so rebuild the table:
 *       CREATE TABLE moments_new (...exact definition copied from the new schema JSON...)
 *       INSERT INTO moments_new (colA, colB, …) SELECT colA, colB, … FROM moments
 *       DROP TABLE moments
 *       ALTER TABLE moments_new RENAME TO moments
 *       (re-create any indices listed in the new schema JSON)
 *
 *  Never re-enable fallbackToDestructiveMigration: it deletes all user data on any mismatch.
 * ─────────────────────────────────────────────────────────────────────────────────────────────
 */

/** DB v1 → v2: moments get "show on home" and "checklist is optional" switches. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE moments ADD COLUMN showOnHome INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE moments ADD COLUMN optionalChecklist INTEGER NOT NULL DEFAULT 0")
        // home (Today screen + widget) has only ever shown routines — keep places off it
        db.execSQL("UPDATE moments SET showOnHome = 0 WHERE type = 'place'")
    }
}

/**
 * DB v2 → v3: completion history for tasks (`task_done`, one row per task per day).
 * Existing completions are copied in from `tasks.doneAt` (local date, same yyyy-MM-dd format as the app).
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `task_done` (`taskId` TEXT NOT NULL, `date` TEXT NOT NULL, " +
            "`ts` INTEGER NOT NULL, PRIMARY KEY(`taskId`, `date`))")
        db.execSQL("INSERT OR IGNORE INTO task_done (taskId, date, ts) " +
            "SELECT id, strftime('%Y-%m-%d', doneAt / 1000, 'unixepoch', 'localtime'), doneAt FROM tasks WHERE doneAt IS NOT NULL")
    }
}

/**
 * DB v3 → v4 (data only, no schema change): task dates used to be typed by hand. Readable ones are rewritten
 * as yyyy-MM-dd (16/11/2026 → 2026-11-16); unreadable ones become "no date" so the task shows up again.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val fixes = mutableListOf<Pair<String, String?>>()
        db.query("SELECT id, date FROM tasks WHERE date IS NOT NULL").use { c ->
            while (c.moveToNext()) {
                val raw = c.getString(1); val fixed = com.dayflow.app.normDate(raw)
                if (fixed != raw) fixes += c.getString(0) to fixed
            }
        }
        fixes.forEach { (id, date) -> db.execSQL("UPDATE tasks SET date = ? WHERE id = ?", arrayOf<Any?>(date, id)) }
    }
}

/**
 * DB v4 → v5: moments get weekdays (like habits), so a routine such as "Before office" can skip weekends.
 * Existing moments keep every day — nothing disappears after the update.
 */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE moments ADD COLUMN days TEXT NOT NULL DEFAULT '0|1|2|3|4|5|6'")
    }
}

/** Every migration, oldest first. Room picks the chain it needs for each installed version. */
val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
