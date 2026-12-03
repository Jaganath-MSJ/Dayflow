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

/** DB v1 → v2: routines get "show on home" and "checklist is optional" switches. */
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
 * DB v4 → v5: routines get weekdays (like habits), so a routine such as "Before office" can skip weekends.
 * Existing routines keep every day — nothing disappears after the update.
 */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE moments ADD COLUMN days TEXT NOT NULL DEFAULT '0|1|2|3|4|5|6'")
    }
}

/** The glass size 1.0.4 water is converted with (glasses × this = ml). It is also the default glass size. */
const val V6_GLASS_ML = 250

/**
 * DB v5 → v6 (1.1.0). Nothing is dropped except text that moves into real rows:
 *  - routines: usual time (seeded routines get theirs; the rest are "any time"), Ready by, kinds of day;
 *  - checklist steps: minutes; habits: kinds of day (null = every kind, so everything stays on);
 *  - water: glasses → ml (× [V6_GLASS_ML]) for every logged day and the goal;
 *  - medicine times and the steps left unticked in finished routines become rows (ISS-26):
 *    `medicines.times` → `med_times`, `moment_runs.unchecked` → `run_missed` (both tables rebuilt);
 *  - new tables: day kinds, day-kind changes, edited days, "Not today" skips; the running routine gets skipped steps.
 * The wake-up and sleep routines' times are copied from the Profile settings after the upgrade (Repo.upgradeV6),
 * because settings live outside the database.
 */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE moments ADD COLUMN usualTime INTEGER")
        db.execSQL("ALTER TABLE moments ADD COLUMN readyBy INTEGER")
        db.execSQL("ALTER TABLE moments ADD COLUMN kinds TEXT")
        db.execSQL("UPDATE moments SET usualTime = 390 WHERE mkey = 'wake'")
        db.execSQL("UPDATE moments SET usualTime = 540 WHERE mkey = 'office'")
        db.execSQL("UPDATE moments SET usualTime = 1110 WHERE mkey = 'home'")
        db.execSQL("UPDATE moments SET usualTime = 1380 WHERE mkey = 'sleep'")
        db.execSQL("ALTER TABLE moment_items ADD COLUMN minutes INTEGER")
        db.execSQL("ALTER TABLE habits ADD COLUMN kinds TEXT")
        db.execSQL("ALTER TABLE active ADD COLUMN skipped TEXT NOT NULL DEFAULT ''")

        db.execSQL("UPDATE habit_logs SET value = value * $V6_GLASS_ML WHERE habitId = 'water'")
        db.execSQL("UPDATE habits SET goal = goal * $V6_GLASS_ML, unit = 'ml' WHERE id = 'water'")

        // medicine times → rows
        db.execSQL("CREATE TABLE IF NOT EXISTS `med_times` (`medId` TEXT NOT NULL, `time` TEXT NOT NULL, PRIMARY KEY(`medId`, `time`))")
        db.query("SELECT id, times FROM medicines").use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                c.getString(1).split('|').mapNotNull { com.dayflow.app.normTime(it) }.distinct().forEach {
                    db.execSQL("INSERT OR IGNORE INTO med_times (medId, time) VALUES (?, ?)", arrayOf<Any?>(id, it))
                }
            }
        }
        db.execSQL("CREATE TABLE IF NOT EXISTS `medicines_new` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `dose` TEXT NOT NULL, " +
            "`snoozeMin` INTEGER NOT NULL, `overrideQuiet` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL("INSERT INTO medicines_new (id, name, dose, snoozeMin, overrideQuiet, enabled, createdAt) " +
            "SELECT id, name, dose, snoozeMin, overrideQuiet, enabled, createdAt FROM medicines")
        db.execSQL("DROP TABLE medicines")
        db.execSQL("ALTER TABLE medicines_new RENAME TO medicines")

        // steps left unticked → rows (text that contained "|" was already split by 1.0.4; the pieces are kept)
        db.execSQL("CREATE TABLE IF NOT EXISTS `run_missed` (`runId` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `text` TEXT NOT NULL, " +
            "PRIMARY KEY(`runId`, `sortOrder`))")
        db.query("SELECT id, unchecked FROM moment_runs WHERE unchecked != ''").use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                c.getString(1).split('|').filter { it.isNotBlank() }.forEachIndexed { i, t ->
                    db.execSQL("INSERT OR IGNORE INTO run_missed (runId, sortOrder, text) VALUES (?, ?, ?)", arrayOf<Any?>(id, i, t))
                }
            }
        }
        db.execSQL("CREATE TABLE IF NOT EXISTS `moment_runs_new` (`id` TEXT NOT NULL, `momentId` TEXT NOT NULL, `date` TEXT NOT NULL, " +
            "`ts` INTEGER NOT NULL, `done` INTEGER NOT NULL, `total` INTEGER NOT NULL, `note` TEXT NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL("INSERT INTO moment_runs_new (id, momentId, date, ts, done, total, note) " +
            "SELECT id, momentId, date, ts, done, total, note FROM moment_runs")
        db.execSQL("DROP TABLE moment_runs")
        db.execSQL("ALTER TABLE moment_runs_new RENAME TO moment_runs")

        db.execSQL("CREATE TABLE IF NOT EXISTS `day_kinds` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `icon` TEXT NOT NULL, " +
            "`sortOrder` INTEGER NOT NULL, `newPaused` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `day_kind_changes` (`date` TEXT NOT NULL, `kindId` TEXT NOT NULL, PRIMARY KEY(`date`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `day_edits` (`date` TEXT NOT NULL, `editedAt` INTEGER NOT NULL, PRIMARY KEY(`date`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `routine_skips` (`momentId` TEXT NOT NULL, `date` TEXT NOT NULL, PRIMARY KEY(`momentId`, `date`))")
    }
}

/** Every migration, oldest first. Room picks the chain it needs for each installed version. */
/**
 * 6 → 7 (1.1.0): plan history, so changing a goal or schedule today doesn't rewrite past days (History.kt).
 * Starts empty: days before the upgrade keep using the plan as it is.
 */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `plan_versions` (`kind` TEXT NOT NULL, `itemId` TEXT NOT NULL, `until` TEXT NOT NULL, " +
            "`data` TEXT, PRIMARY KEY(`kind`, `itemId`, `until`))")
    }
}

/**
 * 7 → 8 (1.1.0, docs/DB_OPTIMIZATION.md): today's routine runs and task completions are looked up by day (two
 * indexes); the 1.0 weekly review, saved task views and routine aliases (the old command bar) are removed.
 * `moments` is rebuilt because SQLite 3.32 (Android 12) can't drop a column.
 */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_moment_runs_date` ON `moment_runs` (`date`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_done_date` ON `task_done` (`date`)")
        db.execSQL("DROP TABLE IF EXISTS `reviews`")
        db.execSQL("DROP TABLE IF EXISTS `saved_views`")
        db.execSQL("CREATE TABLE IF NOT EXISTS `moments_new` (`id` TEXT NOT NULL, `mkey` TEXT, `type` TEXT NOT NULL, `name` TEXT NOT NULL, " +
            "`icon` TEXT NOT NULL, `color` TEXT NOT NULL, `runs` INTEGER NOT NULL, `lastRun` INTEGER, `sortOrder` INTEGER NOT NULL, " +
            "`showOnHome` INTEGER NOT NULL DEFAULT 1, `optionalChecklist` INTEGER NOT NULL DEFAULT 0, `days` TEXT NOT NULL DEFAULT '0|1|2|3|4|5|6', " +
            "`usualTime` INTEGER, `readyBy` INTEGER, `kinds` TEXT, PRIMARY KEY(`id`))")
        db.execSQL("INSERT INTO moments_new (id, mkey, type, name, icon, color, runs, lastRun, sortOrder, showOnHome, optionalChecklist, " +
            "days, usualTime, readyBy, kinds) " +
            "SELECT id, mkey, type, name, icon, color, runs, lastRun, sortOrder, showOnHome, optionalChecklist, days, usualTime, readyBy, kinds FROM moments")
        db.execSQL("DROP TABLE moments")
        db.execSQL("ALTER TABLE moments_new RENAME TO moments")
    }
}

val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
