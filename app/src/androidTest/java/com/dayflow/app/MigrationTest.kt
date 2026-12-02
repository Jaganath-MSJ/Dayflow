package com.dayflow.app

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dayflow.app.data.ALL_MIGRATIONS
import com.dayflow.app.data.Db
import com.dayflow.app.data.MIGRATION_1_2
import com.dayflow.app.data.MIGRATION_2_3
import com.dayflow.app.data.MIGRATION_3_4
import com.dayflow.app.data.MIGRATION_4_5
import com.dayflow.app.data.MIGRATION_5_6
import com.dayflow.app.data.MIGRATION_6_7
import com.dayflow.app.data.MIGRATION_7_8
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Upgrades real old-version databases (built from the schema JSON files in app/schemas) and checks no data is lost.
 * Uses its own database file, never the app's.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val name = "migration-test.db"

    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), Db::class.java)

    private fun seedV1() = helper.createDatabase(name, 1).apply {
        execSQL("INSERT INTO moments (id, mkey, type, name, icon, color, aliases, runs, lastRun, sortOrder) " +
            "VALUES ('m-wake','wake','routine','I woke up','🌅','#FFB347','wake',3,NULL,0)")
        execSQL("INSERT INTO moments (id, mkey, type, name, icon, color, aliases, runs, lastRun, sortOrder) " +
            "VALUES ('p1',NULL,'place','Market','🛒','#F472B6','market',0,NULL,1)")
        execSQL("INSERT INTO moment_items (id, momentId, text, sortOrder) VALUES ('i1','m-wake','Drink water',0)")
        execSQL("INSERT INTO habit_logs (date, habitId, value) VALUES ('2026-11-16','water',5)")
        close()
    }

    @Test fun v1ToV2KeepsDataAndAddsSwitches() {
        seedV1()
        // validates the migrated tables against schemas/2.json (column types, defaults, keys)
        val db = helper.runMigrationsAndValidate(name, 2, true, MIGRATION_1_2)
        db.query("SELECT id, name, runs, showOnHome, optionalChecklist FROM moments ORDER BY sortOrder").use { c ->
            assertTrue(c.moveToNext())
            assertEquals("m-wake", c.getString(0)); assertEquals("I woke up", c.getString(1)); assertEquals(3, c.getInt(2))
            assertEquals("routine stays on home", 1, c.getInt(3)); assertEquals(0, c.getInt(4))
            assertTrue(c.moveToNext())
            assertEquals("p1", c.getString(0)); assertEquals("place stays off home", 0, c.getInt(3))
        }
        db.query("SELECT COUNT(*) FROM moment_items").use { c -> c.moveToNext(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT value FROM habit_logs WHERE habitId='water'").use { c -> c.moveToNext(); assertEquals(5, c.getInt(0)) }
    }

    @Test fun v2ToV3CopiesTaskCompletionsIntoHistory() {
        val doneAt = calOf("2026-11-10").apply { set(java.util.Calendar.HOUR_OF_DAY, 21) }.timeInMillis
        helper.createDatabase(name, 2).apply {
            execSQL("INSERT INTO tasks (id, title, kind, date, time, placeId, repeat, notify, done, doneAt, createdAt, sortOrder) " +
                "VALUES ('t1','Call mom','note',NULL,NULL,NULL,'daily',0,1,$doneAt,0,0)")
            execSQL("INSERT INTO tasks (id, title, kind, date, time, placeId, repeat, notify, done, doneAt, createdAt, sortOrder) " +
                "VALUES ('t2','Open task','note',NULL,NULL,NULL,'none',0,0,NULL,0,1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 3, true, MIGRATION_2_3)
        db.query("SELECT taskId, date, ts FROM task_done").use { c ->
            assertEquals("only the completed task", 1, c.count); c.moveToNext()
            assertEquals("t1", c.getString(0)); assertEquals("2026-11-10", c.getString(1)); assertEquals(doneAt, c.getLong(2))
        }
    }

    @Test fun v3ToV4RepairsTypedTaskDates() {
        helper.createDatabase(name, 3).apply {
            listOf("a" to "'16/11/2026'", "b" to "'2026-11-5'", "c" to "'tomorrow'", "d" to "'2026-11-20'", "e" to "NULL").forEach { (id, date) ->
                execSQL("INSERT INTO tasks (id, title, kind, date, time, placeId, repeat, notify, done, doneAt, createdAt, sortOrder) " +
                    "VALUES ('$id','T','note',$date,NULL,NULL,'none',0,0,NULL,0,0)") }
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 4, true, MIGRATION_3_4)
        val got = mutableMapOf<String, String?>()
        db.query("SELECT id, date FROM tasks").use { c -> while (c.moveToNext()) got[c.getString(0)] = c.getString(1) }
        assertEquals(mapOf("a" to "2026-11-16", "b" to "2026-11-05", "c" to null, "d" to "2026-11-20", "e" to null), got)
    }

    @Test fun v4ToV5GivesMomentsEveryWeekday() {
        helper.createDatabase(name, 4).apply {
            execSQL("INSERT INTO moments (id, mkey, type, name, icon, color, aliases, runs, lastRun, sortOrder, showOnHome, optionalChecklist) " +
                "VALUES ('m-office','office','routine','Before office','🏢','#5EA8FF','office',7,NULL,1,1,0)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 5, true, MIGRATION_4_5)
        db.query("SELECT id, runs, showOnHome, days FROM moments").use { c ->
            c.moveToNext(); assertEquals("m-office", c.getString(0)); assertEquals(7, c.getInt(1)); assertEquals(1, c.getInt(2))
            assertEquals("existing moments keep every day", "0|1|2|3|4|5|6", c.getString(3))
        }
    }

    /** The app's real builder (with ALL_MIGRATIONS) must open a v1 file and read it through the DAO. */
    @Test fun appBuilderOpensOldDatabase() = runBlocking {
        seedV1()
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val room = Room.databaseBuilder(ctx, Db::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val ms = room.dao().momentsOnce()
            assertEquals(listOf("m-wake", "p1"), ms.map { it.id })
            assertTrue(ms[0].showOnHome); assertFalse(ms[1].showOnHome); assertFalse(ms[0].optionalChecklist)
            assertEquals("0|1|2|3|4|5|6", ms[0].days)
            assertEquals(1, room.dao().mitemsOnce().size)
            assertTrue("v1 -> v3 chain created the history table", room.dao().taskDoneOnce().isEmpty())
        } finally { room.close(); ctx.deleteDatabase(name) }
    }

    /** v5 → v6 on a schema-built database: water to ml, medicine times and missed steps to rows, routine times. */
    @Test fun v5ToV6MovesListsToRowsAndWaterToMl() {
        helper.createDatabase(name, 5).apply {
            execSQL("INSERT INTO habits VALUES ('water','Drink water','💧','#39D0D8','count',8,'glasses','0|1|2|3|4|5|6',NULL,1,0)")
            execSQL("INSERT INTO habit_logs VALUES ('2026-11-20','water',6)")
            execSQL("INSERT INTO habits VALUES ('walk','Walk','🚶','#4ADE80','tick',1,'','0|1|2|3|4|5|6',NULL,1,1)")
            execSQL("INSERT INTO habit_logs VALUES ('2026-11-20','walk',1)")
            execSQL("INSERT INTO moments (id, mkey, type, name, icon, color, aliases, runs, lastRun, sortOrder, showOnHome, optionalChecklist, days) " +
                "VALUES ('m-office','office','routine','Before office','🏢','#5EA8FF','',2,NULL,1,1,0,'1|2|3|4|5')")
            execSQL("INSERT INTO moments (id, mkey, type, name, icon, color, aliases, runs, lastRun, sortOrder, showOnHome, optionalChecklist, days) " +
                "VALUES ('p1',NULL,'place','Market','🛒','#F472B6','',0,NULL,2,0,1,'0|1|2|3|4|5|6')")
            execSQL("INSERT INTO moment_items VALUES ('i1','m-office','ID card',0)")
            execSQL("INSERT INTO medicines VALUES ('med1','Vitamin D','1 tablet','09:00|21:00|9:5',10,0,1,0)")
            execSQL("INSERT INTO moment_runs VALUES ('r1','m-office','2026-11-20',0,3,5,'ID card|Laptop','late')")
            execSQL("INSERT INTO moment_runs VALUES ('r2','m-office','2026-11-21',0,5,5,'','')")
            execSQL("INSERT INTO active VALUES ('active','m-office',0,'i1','')")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 6, true, MIGRATION_5_6)
        db.query("SELECT goal, unit FROM habits WHERE id = 'water'").use { c -> c.moveToNext(); assertEquals(2000, c.getInt(0)); assertEquals("ml", c.getString(1)) }
        db.query("SELECT value FROM habit_logs WHERE habitId = 'water'").use { c -> c.moveToNext(); assertEquals("6 glasses = 1500 ml", 1500, c.getInt(0)) }
        db.query("SELECT value FROM habit_logs WHERE habitId = 'walk'").use { c -> c.moveToNext(); assertEquals("other habits unchanged", 1, c.getInt(0)) }
        db.query("SELECT kinds FROM habits").use { c -> while (c.moveToNext()) assertTrue("every kind", c.isNull(0)) }
        db.query("SELECT time FROM med_times WHERE medId = 'med1' ORDER BY time").use { c ->
            val t = mutableListOf<String>(); while (c.moveToNext()) t += c.getString(0)
            assertEquals(listOf("09:00", "09:05", "21:00"), t)
        }
        db.query("SELECT name, dose, snoozeMin, enabled FROM medicines").use { c ->
            c.moveToNext(); assertEquals("Vitamin D", c.getString(0)); assertEquals("1 tablet", c.getString(1)); assertEquals(10, c.getInt(2)); assertEquals(1, c.getInt(3))
        }
        db.query("SELECT runId, sortOrder, text FROM run_missed ORDER BY runId, sortOrder").use { c ->
            val t = mutableListOf<String>(); while (c.moveToNext()) t += "${c.getString(0)}:${c.getInt(1)}:${c.getString(2)}"
            assertEquals(listOf("r1:0:ID card", "r1:1:Laptop"), t)
        }
        db.query("SELECT COUNT(*), MAX(note) FROM moment_runs").use { c -> c.moveToNext(); assertEquals(2, c.getInt(0)); assertEquals("late", c.getString(1)) }
        db.query("SELECT id, usualTime, readyBy, kinds, days, showOnHome FROM moments ORDER BY sortOrder").use { c ->
            c.moveToNext(); assertEquals(540, c.getInt(1)); assertTrue(c.isNull(2)); assertTrue(c.isNull(3)); assertEquals("1|2|3|4|5", c.getString(4))
            c.moveToNext(); assertTrue("a place has no time", c.isNull(1)); assertEquals(0, c.getInt(5))
        }
        db.query("SELECT minutes FROM moment_items").use { c -> c.moveToNext(); assertTrue(c.isNull(0)) }
        db.query("SELECT checked, skipped FROM active").use { c -> c.moveToNext(); assertEquals("i1", c.getString(0)); assertEquals("", c.getString(1)) }
    }

    /**
     * A real database file written by Dayflow 1.0.4's own code (androidTest/assets/dayflow-1.0.4.db: water in
     * glasses with a goal of 10, a medicine at "08:00|20:30", a routine run with two steps left, a paused routine,
     * a weekdays routine, tasks with history). Opened with the app's builder, it must come through complete.
     */
    @Test fun realV104DatabaseUpgrades() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val file = ctx.getDatabasePath("real-1.0.4.db").apply { parentFile?.mkdirs(); delete() }
        InstrumentationRegistry.getInstrumentation().context.assets.open("dayflow-1.0.4.db").use { i -> file.outputStream().use { i.copyTo(it) } }
        val room = Room.databaseBuilder(ctx, Db::class.java, file.name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val dao = room.dao()
            val water = dao.habit("water")!!
            assertEquals(2500, water.goal); assertEquals("ml", water.unit)
            assertEquals(listOf(1500, 2500, 750), listOf("2026-11-20", "2026-11-21", "2026-11-22").map { dao.log(it, "water")!!.value })
            assertEquals(20, dao.log("2026-11-22", "h-read")!!.value)
            assertEquals(listOf("08:00", "20:30"), dao.timesOf("med-bp"))
            assertEquals("Amlodipine", dao.medsOnce().single().name)
            assertNotNull(dao.medLog("2026-11-21", "med-bp@08:00")!!.takenAt)
            val missed = dao.missedOnce().filter { it.runId == "r2" }.sortedBy { it.sortOrder }.map { it.text }
            assertEquals(listOf("ID card", "Laptop + charger"), missed)
            assertEquals("late bus", dao.runsOnce().first { it.id == "r2" }.note)
            val ms = dao.momentsOnce().associateBy { it.id }
            assertEquals(390, ms["m-wake"]!!.usualTime); assertEquals(540, ms["m-office"]!!.usualTime)
            assertEquals(1110, ms["m-home"]!!.usualTime); assertEquals(1380, ms["m-sleep"]!!.usualTime)
            assertNull(ms["p-market"]!!.usualTime)
            assertEquals("1|2|3|4|5", ms["m-office"]!!.days)
            assertFalse("still paused", ms["m-home"]!!.showOnHome)
            assertTrue(ms.values.all { it.kinds == null && it.readyBy == null })
            assertEquals(2, dao.mitemsOnce().count { it.momentId == "p-market" })
            assertEquals(2, dao.tasksOnce().size); assertEquals(2, dao.itemsOnce().size)
            assertEquals(1, dao.taskDoneOnce().size); assertEquals(1, dao.sleepsOnce().size)
            assertTrue(dao.kindsOnce().isEmpty() && dao.kindChangesOnce().isEmpty() && dao.skipsOnce().isEmpty())
        } finally { room.close(); ctx.deleteDatabase(file.name) }
    }

    /** 6 → 7 adds plan history and leaves everything else as it was. */
    @Test fun v6ToV7AddsPlanHistory() {
        helper.createDatabase(name, 6).apply {
            execSQL("INSERT INTO habits VALUES ('water','Drink water','💧','#39D0D8','count',1500,'ml','0|1|2|3|4|5|6',NULL,1,0,NULL)")
            execSQL("INSERT INTO habit_logs VALUES ('2026-12-01','water',1500)")
            close()
        }
        helper.runMigrationsAndValidate(name, 7, true, MIGRATION_6_7).apply {
            query("SELECT goal FROM habits WHERE id = 'water'").use { it.moveToFirst(); assertEquals(1500, it.getInt(0)) }
            query("SELECT value FROM habit_logs WHERE habitId = 'water'").use { it.moveToFirst(); assertEquals(1500, it.getInt(0)) }
            execSQL("INSERT INTO plan_versions VALUES ('habit','water','2026-12-01','{}')")
            query("SELECT COUNT(*) FROM plan_versions").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
            close()
        }
    }

    /** 7 → 8: two date indexes; the 1.0 review, saved views and routine aliases go; every routine keeps its data. */
    @Test fun v7ToV8IndexesAndRemovesLegacy() {
        helper.createDatabase(name, 7).apply {
            execSQL("INSERT INTO moments (id, mkey, type, name, icon, color, aliases, runs, lastRun, sortOrder, showOnHome, optionalChecklist, days, usualTime, readyBy, kinds) " +
                "VALUES ('m-office','office','routine','Before office','🏢','#5EA8FF','office|work',4,123,1,0,1,'1|2|3|4|5',540,560,'office')")
            execSQL("INSERT INTO moment_runs VALUES ('r1','m-office','2026-12-01',5,4,5,'')")
            execSQL("INSERT INTO task_done VALUES ('t1','2026-12-01',5)")
            execSQL("INSERT INTO reviews VALUES ('rv','2026-W48','2026-12-01','x',50,1,'1.5',400,3,2,0)")
            execSQL("INSERT INTO saved_views VALUES ('v','Market','all','m-market','','manual')")
            close()
        }
        helper.runMigrationsAndValidate(name, 8, true, MIGRATION_7_8).apply {
            query("SELECT mkey, name, runs, lastRun, showOnHome, optionalChecklist, days, usualTime, readyBy, kinds FROM moments").use {
                assertTrue(it.moveToFirst())
                assertEquals("office", it.getString(0)); assertEquals("Before office", it.getString(1)); assertEquals(4, it.getInt(2))
                assertEquals(123L, it.getLong(3)); assertEquals(0, it.getInt(4)); assertEquals(1, it.getInt(5)); assertEquals("1|2|3|4|5", it.getString(6))
                assertEquals(540, it.getInt(7)); assertEquals(560, it.getInt(8)); assertEquals("office", it.getString(9))
            }
            query("PRAGMA table_info(moments)").use { c -> val cols = buildList { while (c.moveToNext()) add(c.getString(1)) }; assertFalse("aliases" in cols) }
            query("SELECT name FROM sqlite_master WHERE type = 'table' AND name IN ('reviews', 'saved_views')").use { assertEquals(0, it.count) }
            query("SELECT name FROM sqlite_master WHERE type = 'index' AND name IN ('index_moment_runs_date', 'index_task_done_date')").use { assertEquals(2, it.count) }
            query("SELECT COUNT(*) FROM moment_runs").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
            close()
        }
    }
}
