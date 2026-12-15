package com.dinam.app

import android.Manifest
import android.util.Log
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.dinam.app.data.*
import com.dinam.app.ui.HISTORY_DAYS
import com.dinam.app.ui.Vm
import com.dinam.app.ui.appDate
import com.dinam.app.ui.scoreOn
import com.dinam.app.ui.habitStats
import com.dinam.app.ui.streakOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * DB v8 (docs/DB_OPTIMIZATION.md): with 5 years of history, day lookups use the date indexes, the screens hold only a
 * window, older history and finished tasks load when asked for, and a write's refresh stays quick.
 */
@RunWith(AndroidJUnit4::class)
class PerformanceTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain
        .outerRule(if (android.os.Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
            else org.junit.rules.TestRule { base, _ -> base })
        .around(compose)
    private val vm: Vm get() = ViewModelProvider(compose.activity)[Vm::class.java]
    private val today = LocalDate.parse(routineDay())
    private val years = 5

    /** 5 years of a typical user (the same profile as the review's simulation), written straight with SQL. */
    @Before fun seed() = runBlocking {
        Repo.init(androidx.test.core.app.ApplicationProvider.getApplicationContext()); Repo.resetAll()
        val db = Repo.db.openHelper.writableDatabase
        val r = java.util.Random(7)
        db.beginTransaction()
        try {
            db.execSQL("INSERT INTO habits VALUES ('read','Read','📖','#fff','count',20,'pages','0|1|2|3|4|5|6',NULL,0,1,NULL)")
            for (n in 1..365 * years) {
                val d = today.minusDays(n.toLong()).toString(); val ms = nowMs() - n * 86_400_000L
                db.execSQL("INSERT INTO habit_logs VALUES (?, 'water', ?)", arrayOf<Any>(d, 1500 + r.nextInt(800)))
                if (r.nextInt(4) > 0) db.execSQL("INSERT INTO habit_logs VALUES (?, 'read', ?)", arrayOf<Any>(d, r.nextInt(25)))
                listOf("m-wake", "m-office", "m-home", "m-sleep").forEach { m ->
                    if (r.nextInt(10) < 7) db.execSQL("INSERT INTO moment_runs VALUES (?, ?, ?, ?, 4, 5, '')", arrayOf<Any>("r$n$m", m, d, ms))
                }
                repeat(2) { k ->
                    val done = r.nextInt(4) > 0
                    db.execSQL("INSERT INTO tasks VALUES (?, 'Pay the bill', 'note', ?, NULL, NULL, 'none', 0, ?, ?, ?, ?)",
                        arrayOf<Any?>("t$n-$k", d, if (done) 1 else 0, if (done) ms else null, ms, n * 2 + k))
                    if (done) db.execSQL("INSERT INTO task_done VALUES (?, ?, ?)", arrayOf<Any>("t$n-$k", d, ms))
                }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        // fresh query statistics for the grown tables, as the daily PRAGMA optimize gives a real phone (statistics
        // from an earlier test's near-empty tables would otherwise stay with the in-memory database)
        db.execSQL("ANALYZE")
        Repo.db.invalidationTracker.refreshVersionsAsync()   // raw SQL: tell the screens' queries
        Repo.touch(); Repo.settle()
    }

    private fun plan(sql: String, vararg args: Any) = Repo.db.openHelper.writableDatabase.query("EXPLAIN QUERY PLAN $sql", args).use { c ->
        buildList { while (c.moveToNext()) add(c.getString(3)) }.joinToString(" | ") }

    @Test fun dayLookupsUseTheDateIndexes() {
        val d = today.minusDays(3).toString()
        assertTrue(plan("SELECT * FROM moment_runs WHERE date = ?", d), plan("SELECT * FROM moment_runs WHERE date = ?", d).contains("index_moment_runs_date"))
        assertTrue(plan("SELECT * FROM task_done WHERE date = ?", d), plan("SELECT * FROM task_done WHERE date = ?", d).contains("index_task_done_date"))
        assertTrue("habit_logs is found by its key", plan("SELECT * FROM habit_logs WHERE date = ?", d).contains("sqlite_autoindex_habit_logs_1"))
    }

    private fun <T> read(f: Vm.() -> T): T { compose.waitForIdle(); Thread.sleep(500); compose.waitForIdle(); var v: T? = null; compose.runOnUiThread { v = vm.f() }; return v!! }

    @Test fun theScreensHoldAWindowAndLoadMoreWhenAsked() {
        val from = today.minusDays(HISTORY_DAYS).toString()
        val logs = read { logs.value }
        assertTrue("only the window: ${logs.size} logs", logs.all { it.date >= from })
        assertTrue(logs.size < 2 * HISTORY_DAYS + 10)
        val windowMs = today.minusDays(HISTORY_DAYS).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val tasks = read { tasks.value }
        assertTrue("open tasks are loaded", tasks.any { !it.done })
        assertTrue("no task finished before the window is loaded", tasks.none { it.done && (it.doneAt ?: Long.MAX_VALUE) < windowMs })
        assertTrue("fewer than all ${2 * 365 * years}", tasks.size < 2 * 365 * years)
        assertEquals("Progress can still go back to the first day", today.minusDays(365L * years).toString(), read { firstDay.value })
        // looking at a day 3 years back loads its history
        val old = today.minusDays(3 * 365L)
        compose.runOnUiThread { vm.needHistoryFrom(old) }
        compose.waitUntil(UI_WAIT_MS) { var ok = false; compose.runOnUiThread { ok = vm.logs.value.any { it.date == old.toString() } }; ok }
        // Plan's Done list loads every task
        compose.runOnUiThread { vm.needAllTasks(true) }
        compose.waitUntil(UI_WAIT_MS) { var n = 0; compose.runOnUiThread { n = vm.tasks.value.size }; n == 2 * 365 * years }
    }

    @Test fun aWritesRefreshStaysQuick() = runBlocking {
        val runs = 5; var total = 0L
        repeat(runs) {
            val t0 = System.nanoTime()
            WaterRepo.addMl(250); Repo.settle()
            total += (System.nanoTime() - t0) / 1_000_000 - REFRESH_DELAY_MS
        }
        val avg = total / runs
        Log.i("DinamPerf", "write + widgets + reminders with $years years of history: $avg ms (after the ${REFRESH_DELAY_MS} ms wait)")
        assertTrue("refresh took $avg ms", avg < 1_500)
    }

    /**
     * One redraw's derived work (P1–P3) for 10 habits with a goal change in plan history: every streak (Today and
     * Progress), a habit page, a month of day scores and a week against the week before. Logged as DinamPerf.
     */
    @Test fun aRedrawsWorkIsQuick() {
        runBlocking {
            val db = Repo.db.openHelper.writableDatabase; val r = java.util.Random(3)
            db.beginTransaction()
            try {
                for (k in 1..8) {
                    db.execSQL("INSERT INTO habits VALUES ('h$k','Habit $k','✨','#fff','tick',1,'','0|1|2|3|4|5|6',NULL,0,${k + 1},NULL)")
                    for (n in 1..400) if (r.nextInt(10) < 8)
                        db.execSQL("INSERT INTO habit_logs VALUES (?, 'h$k', 1)", arrayOf<Any>(today.minusDays(n.toLong()).toString()))
                }
                // every habit changed its plan 30 days ago: past days read the old version from plan history
                (listOf("read") + (1..8).map { "h$it" }).forEach { id ->
                    val old = Habit(id, id, "✨", "#fff", HabitType.Count, 10, "", ALL_DAYS, null, false, 1)
                    db.execSQL("INSERT INTO plan_versions VALUES ('habit', ?, ?, ?)", arrayOf<Any>(id, today.minusDays(30).toString(), old.toJson()))
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
            Repo.db.invalidationTracker.refreshVersionsAsync()
        }
        read { habits.value.size }; Thread.sleep(1_000)
        assertEquals(10, read { habits.value.size })
        val runs = (1..5).map {
            read {
                val t0 = System.nanoTime()
                habits.value.forEach { streakOf(it) }                                  // Today's rows and Progress' list
                habitStats(habits.value.first { it.id == "read" })                    // a habit page
                (0..30).forEach { scoreOn(appDate().minusDays(it.toLong())) }        // Month
                (0..13).forEach { scoreOn(appDate().minusDays(it.toLong())) }        // Week and the week before
                (System.nanoTime() - t0) / 1_000_000
            }
        }
        Log.i("DinamPerf", "redraw work, 10 habits, 5 runs: $runs ms")
        assertTrue("redraw work took ${runs.min()} ms", runs.min() < 2_000)
    }

    @Test fun aBurstOfWritesRefreshesOnce() = runBlocking {
        Repo.settle()
        val changes = Repo.changes.value; val refreshes = Repo.refreshCount; val ml = WaterRepo.ml()
        val t0 = android.os.SystemClock.elapsedRealtime()
        repeat(10) { WaterRepo.addMl(100) }
        val took = android.os.SystemClock.elapsedRealtime() - t0
        Repo.settle()
        assertEquals("the screens saw every write", changes + 10, Repo.changes.value)
        // one refresh for the burst; a second only if the writes themselves outlasted the refresh wait (a slow CI
        // emulator took longer than REFRESH_DELAY_MS for 10 writes). Never one per write
        val most = if (took < REFRESH_DELAY_MS) 1 else 2
        val n = Repo.refreshCount - refreshes
        assertTrue("widgets and reminders refreshed $n times for 10 writes in $took ms", n in 1..most)
        assertEquals(ml + 1000, WaterRepo.ml())
    }
}
