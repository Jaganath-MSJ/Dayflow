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
}
