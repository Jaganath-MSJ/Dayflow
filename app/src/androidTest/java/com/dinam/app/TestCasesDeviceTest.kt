package com.dinam.app

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.dinam.app.data.*
import com.dinam.app.notify.*
import com.dinam.app.widget.WaterAddReceiver
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Edge and boundary cases from the 1.1.0 test-case document (docs/TEST_CASES_1.1.0.md, Dec 2026) that need the database or Android. Each test
 * name starts with its test-case ID. A test marked @Ignore states the expected behaviour of an open finding
 * (F-…) and is switched on when that finding is fixed.
 */
@RunWith(AndroidJUnit4::class)
class TestCasesDeviceTest {
    @get:Rule val perm: TestRule = if (android.os.Build.VERSION.SDK_INT >= 33)
        GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else TestRule { base, _ -> base }
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dao get() = Repo.dao
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)

    @Before fun reset() = runBlocking { Repo.init(ctx); Repo.resetAll(); Repo.settle(); dao.wipeNotified(); nm.cancelAll() }
    @After fun clock() = TestClock.reset()

    private suspend fun steps(id: String) = dao.stepsOnce().filter { it.momentId == id }.sortedBy { it.sortOrder }
    private fun atDay(d: LocalDate, h: Int, m: Int = 0) { val ms = d.atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(); AppClock.now = { ms } }
    private fun at(h: Int, m: Int = 0) = LocalDateTime.of(appToday(), LocalTime.of(h, m))
    private fun keys() = runBlocking { dao.notified().map { it.key }.toSet() }
    private fun habit(id: String, type: HabitType = HabitType.Tick, goal: Int = 1, remind: String? = null) =
        Habit(id, id, "📖", "#fff", type, goal, "", ALL_DAYS, remind, remind != null, 1)
    private fun task(id: String, kind: TaskKind = TaskKind.Note, repeat: Repeat = Repeat.None, date: String? = null) =
        Task(id, id, kind, date, null, null, repeat, false, false, null, nowMs(), 0)

    // ── Habits and water (TC-HAB, TC-WAT) ──

    @Test fun hab003_aCountHabitStaysBetweenZeroAndItsGoal() = runBlocking {
        HabitRepo.save(habit("read", HabitType.Count, 20)); val d = routineDay()
        repeat(25) { HabitRepo.bumpHabit("read", 1) }
        assertEquals(20, HabitRepo.logVal(d, "read"))
        repeat(25) { HabitRepo.bumpHabit("read", -1) }
        assertEquals(0, HabitRepo.logVal(d, "read"))
    }

    @Test fun hab001_tickingATickHabitTwiceUndoesIt() = runBlocking {
        HabitRepo.save(habit("walk")); val d = routineDay()
        HabitRepo.tickHabit("walk"); assertEquals(1, HabitRepo.logVal(d, "walk"))
        HabitRepo.tickHabit("walk"); assertEquals(0, HabitRepo.logVal(d, "walk"))
    }

    @Test fun wat003_waterStaysBetween0And10Litres() = runBlocking {
        dao.putLog(HabitLog(routineDay(), WATER_ID, 12_500))
        WaterRepo.addMl(250); assertEquals(MAX_WATER_ML, WaterRepo.ml())
        WaterRepo.addMl(-20_000); assertEquals(0, WaterRepo.ml())
    }

    @Test fun wat011_manyQuickAddsAtOnceAreAllCounted() = runBlocking {
        (1..20).map { async(kotlinx.coroutines.Dispatchers.IO) { WaterRepo.addMl(250) } }.awaitAll()
        assertEquals(5000, WaterRepo.ml())
    }

    // ── Water widget + button (TC-WID) ──

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!ok()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(50) }
    }
    private fun plus(ml: Int? = 250, action: String = "com.dinam.app.widget.WATER_ADD") = ctx.sendBroadcast(
        Intent(ctx, WaterAddReceiver::class.java).setAction(action).apply { if (ml != null) putExtra("ml", ml) })

    @Test fun wid014_tenQuickTapsOnPlusAddTenGlasses() {
        repeat(10) { plus() }
        waitFor("2500 ml after 10 taps") { runBlocking { WaterRepo.ml() } == 2500 }
        Thread.sleep(500); assertEquals("no extra glass", 2500, runBlocking { WaterRepo.ml() })
    }

    @Test fun wid069_plusWithoutAnAmountAddsOneGlassOfTheSetSize() {
        runBlocking { SettingsRepo.store.glassMl(300) }
        plus(ml = null)
        waitFor("one 300 ml glass") { runBlocking { WaterRepo.ml() } == 300 }
    }

    @Test fun wid024_theAddReceiverIgnoresOtherActions() {
        plus(action = "com.example.SOMETHING_ELSE"); plus(ml = 250)
        waitFor("only the real tap counts") { runBlocking { WaterRepo.ml() } == 250 }
        Thread.sleep(500); assertEquals(250, runBlocking { WaterRepo.ml() })
    }

    // ── Tasks (TC-PLN) ──

    @Test fun pln062_aChecklistIsDoneWhenEveryItemIsTickedAndReopensWhenOneIsUnticked() = runBlocking {
        dao.putTask(task("c", TaskKind.Checklist))
        dao.putItem(TaskItem("i1", "c", "Shoes", false, 0)); dao.putItem(TaskItem("i2", "c", "Towel", false, 1))
        assertFalse(TaskRepo.toggleItem("i1")); assertFalse(dao.task("c")!!.done)
        assertTrue("the last tick finishes it", TaskRepo.toggleItem("i2")); assertTrue(dao.task("c")!!.done)
        assertEquals(listOf("c"), dao.taskDoneOn(routineDay()).map { it.taskId })
        assertFalse(TaskRepo.toggleItem("i1"))
        assertFalse("unticking reopens it", dao.task("c")!!.done)
        assertTrue("and it no longer counts as done today", dao.taskDoneOn(routineDay()).isEmpty())
    }

    @Test fun pln031_deletingATaskAndUndoKeepsItsItemsAndHistory() = runBlocking {
        dao.putTask(task("x", TaskKind.Checklist))
        dao.putItem(TaskItem("a", "x", "First", false, 0)); dao.putItem(TaskItem("b", "x", "Second", false, 1))
        TaskRepo.completeTask("x")
        val undo = TaskRepo.delete(listOf("x"))
        assertNull(dao.task("x")); assertTrue(dao.itemsOf("x").isEmpty())
        assertTrue("today still counts it as done", dao.taskDoneOn(routineDay()).any { it.taskId == "x" })
        undo()
        assertTrue(dao.task("x")!!.done); assertEquals(listOf("First", "Second"), dao.itemsOf("x").map { it.text })
    }

    @Test fun pln064_aRepeatingChecklistsTicksClearOnANewDay() = runBlocking {
        dao.putTask(task("g", TaskKind.Checklist, Repeat.Daily, routineDay()))
        dao.putItem(TaskItem("a", "g", "Shoes", true, 0)); dao.putItem(TaskItem("b", "g", "Towel", false, 1))
        SettingsRepo.store.lastRollDay("2000-01-01")
        DayRepo.rollDay()
        assertTrue(dao.itemsOf("g").none { it.done }); assertFalse(dao.task("g")!!.done)
    }

    @Test fun pln068_aMissedDailyTaskComesForwardToToday() = runBlocking {
        val y = LocalDate.parse(routineDay()).minusDays(3).toString()
        dao.putTask(task("d", repeat = Repeat.Daily, date = y))
        DayRepo.rollDay()
        assertEquals(routineDay(), dao.task("d")!!.date)
    }

    // ── Routines and the runner (TC-RTN, TC-RUN) ──

    @Test fun run013_skipAndTickRulesAndWhatAFinishedRunRecords() = runBlocking {
        val s = steps("m-office"); RoutineRepo.startRoutine("m-office")
        RoutineRepo.toggleStep(s[0].id); RoutineRepo.skipStep(s[0].id)
        assertTrue("a ticked step can't be skipped", uncsv(dao.activeOnce()!!.skipped).isEmpty())
        RoutineRepo.skipStep(s[1].id); assertTrue(s[1].id in uncsv(dao.activeOnce()!!.skipped))
        RoutineRepo.toggleStep(s[1].id)
        assertTrue("ticking a skipped step un-skips it", s[1].id !in uncsv(dao.activeOnce()!!.skipped))
        RoutineRepo.toggleStep(s[2].id); RoutineRepo.toggleStep(s[3].id); RoutineRepo.skipStep(s[4].id)
        RoutineRepo.finishRoutine()
        val run = dao.runsOnce().single { it.momentId == "m-office" }
        assertEquals(4, run.done); assertEquals(5, run.total)
        assertEquals("a skipped step is listed as not ticked", listOf(s[4].text), dao.missedOf(run.id).map { it.text })
        assertNull(dao.activeOnce())
    }

    @Test fun rtn007_startingTheRunningRoutineAgainContinuesIt() = runBlocking {
        val s = steps("m-home"); RoutineRepo.startRoutine("m-home"); RoutineRepo.toggleStep(s[0].id)
        RoutineRepo.startRoutine("m-home")
        assertEquals(listOf(s[0].id), uncsv(dao.activeOnce()!!.checked))
    }

    @Test fun rtn020_deletingTheRunningRoutineStopsItAndUndoBringsItBack() = runBlocking {
        RoutineRepo.startRoutine("m-home"); RoutineRepo.toggleStep(steps("m-home")[0].id)
        val undo = RoutineRepo.delete("m-home")!!
        assertNull(dao.activeOnce()); assertNull(dao.routine("m-home")); assertTrue(dao.stepsOf("m-home").isEmpty())
        assertTrue("no run saved", dao.runsOnce().none { it.momentId == "m-home" })
        undo()
        assertNotNull(dao.routine("m-home")); assertEquals(5, dao.stepsOf("m-home").size)
    }

    @Test fun run041_goingToSleepStartedAfterMidnightCountsForTheEveningAndStartsSleep() = runBlocking {
        val day = LocalDate.now().minusDays(3)
        atDay(day.plusDays(1), 0, 30); RoutineRepo.startRoutine("m-sleep")
        atDay(day.plusDays(1), 0, 45); RoutineRepo.finishRoutine()
        assertEquals(day.toString(), dao.runsOnce().single { it.momentId == "m-sleep" }.date)
        assertTrue(SettingsRepo.current().sleeping); assertNull(dao.activeOnce())
    }

    @Ignore("Finding F-PLN-01: starting another routine replaces the running one; its ticks are lost and no run is saved")
    @Test fun rtn008_startingAnotherRoutineDoesNotLoseTheRunningOnesTicks() = runBlocking {
        val s = steps("m-office"); RoutineRepo.startRoutine("m-office"); RoutineRepo.toggleStep(s[0].id); RoutineRepo.toggleStep(s[1].id)
        RoutineRepo.startRoutine("m-home")
        val kept = dao.runsOnce().any { it.momentId == "m-office" && it.done == 2 } || dao.activeOnce()?.momentId == "m-office"
        assertTrue("Before office's 2 ticks are kept (saved as a run, or it keeps running)", kept)
    }

    // ── Reminders (TC-REM, TC-NOT) ──

    @Test fun rem033_aHabitReminderIsSentUpTo3HoursLateNotLater() = runBlocking {
        dao.putHabit(habit("h1", remind = "10:00")); val d = today()
        runReminders(ctx, at(13, 1)); assertTrue("3 h 1 min late: not sent", keys().none { it.startsWith("h:h1") })
        runReminders(ctx, at(13, 0)); assertTrue("exactly 3 h late: sent", "h:h1:$d:10:00" in keys())
    }

    @Test fun rem058_aRoutineReminderIsSentUpTo2HoursLateNotLater() = runBlocking {
        val d = today()
        runReminders(ctx, at(11, 1)); assertTrue("2 h 1 min late: not sent", "r:m-office:$d:09:00" !in keys())
        runReminders(ctx, at(11, 0)); assertTrue("exactly 2 h late: sent", "r:m-office:$d:09:00" in keys())
    }

    @Test fun rem095_remindersOffMeansNothingIsPosted() = runBlocking {
        SettingsRepo.store.notifications(false)
        dao.putHabit(habit("h1", remind = "10:00"))
        runReminders(ctx, at(10, 5))
        assertTrue(keys().isEmpty())
    }

    @Ignore("Finding F-REM-03: when Before bed and the wrap-up are due together the wrap-up is skipped but not marked shown, so it replaces Before bed 15 min later")
    @Test fun rem074_theWrapUpSkippedForBeforeBedDoesNotComeBackLater() = runBlocking {
        val d = today()
        dao.putHabit(habit("h1")); SettingsRepo.store.wrapUp(true, "22:30"); SettingsRepo.store.beforeBed(true, 30)
        runReminders(ctx, at(22, 31))
        assertTrue("bed:$d" in keys()); assertTrue("wrap:$d" !in keys())
        runReminders(ctx, at(22, 46))
        assertFalse("the wrap-up doesn't replace Before bed", "wrap:$d" in keys())
    }

    @Test fun not017_takingYesterdaysDoseFromItsNotificationMarksYesterday() = runBlocking {
        TestData.putMed("m1", "Vit", "21:00")
        val y = LocalDate.parse(today()).minusDays(1).toString(); val d = today()
        handleAction(ctx, A.MED, MedicineRepo.medNotifKey("m1", y, "21:00"), y, MedicineRepo.doseKey("m1", "21:00"))
        assertTrue(MedicineRepo.doseTaken("m1", "21:00", y)); assertFalse(MedicineRepo.doseTaken("m1", "21:00", d))
    }

    // ── Backup (TC-BKP) ──

    private fun rewrite(src: File, name: String, change: (String, ByteArray) -> Pair<String, ByteArray>?): File {
        val out = File(ctx.cacheDir, name).apply { delete() }
        ZipInputStream(src.inputStream()).use { zin -> ZipOutputStream(out.outputStream()).use { zout ->
            generateSequence { zin.nextEntry }.forEach { e ->
                change(e.name, zin.readBytes())?.let { (n, b) -> zout.putNextEntry(ZipEntry(n)); zout.write(b); zout.closeEntry() }
            }
        } }
        return out
    }
    private suspend fun exported(): File = File(ctx.cacheDir, "tc.zip").apply { delete() }.also { BackupRepo.export(ctx, Uri.fromFile(it)) }

    @Test fun bkp011_aBackupFromANewerAppIsRefusedAndNothingChanges() = runBlocking {
        dao.putTask(task("t1")); val src = exported()
        val newerDb = rewrite(src, "newer-db.zip") { n, b -> n to if (n == "manifest.json") JSONObject(b.decodeToString()).put("db", 99).toString().toByteArray() else b }
        val newerFmt = rewrite(src, "newer-v.zip") { n, b -> n to if (n == "manifest.json") JSONObject(b.decodeToString()).put("version", 99).toString().toByteArray() else b }
        assertEquals(BackupRepo.Check.Newer, BackupRepo.inspect(ctx, Uri.fromFile(newerDb)))
        assertEquals(BackupRepo.Check.Newer, BackupRepo.inspect(ctx, Uri.fromFile(newerFmt)))
        assertEquals(listOf("t1"), dao.tasksOnce().map { it.id })
    }

    @Test fun bkp009_aBackupWithoutItsDatabaseIsRejected() = runBlocking {
        val noDb = rewrite(exported(), "no-db.zip") { n, b -> if (n == "manifest.json") n to b else null }
        assertEquals(BackupRepo.Check.Bad, BackupRepo.inspect(ctx, Uri.fromFile(noDb)))
    }

    @Test fun bkp008_aBackupOfAnotherFormatIsRejected() = runBlocking {
        val other = rewrite(exported(), "other.zip") { n, b -> n to if (n == "manifest.json") JSONObject(b.decodeToString()).put("format", "notes-backup").toString().toByteArray() else b }
        assertEquals(BackupRepo.Check.Bad, BackupRepo.inspect(ctx, Uri.fromFile(other)))
    }

    @Ignore("Finding F-DAT-01 (P1, reproduced on Android 14, 10 Dec 2026): a backup whose database is damaged passes as an empty backup (all counts 0), so Replace would erase the phone")
    @Test fun bkp013_aBackupWhoseDatabaseIsDamagedIsRejected() = runBlocking {
        val junk = ByteArray(8192).also { java.util.Random(1).nextBytes(it) }
        val bad = rewrite(exported(), "damaged.zip") { n, b -> n to if (n == "dinam.db") junk else b }
        val check = BackupRepo.inspect(ctx, Uri.fromFile(bad))
        assertEquals("a damaged database must not pass as an empty backup: $check", BackupRepo.Check.Bad, check)
    }
}
