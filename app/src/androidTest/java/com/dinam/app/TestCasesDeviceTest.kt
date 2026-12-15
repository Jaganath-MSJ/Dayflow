package com.dinam.app

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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

    /** Decided Dec 2026: each routine keeps its own ticks when another one is started (F-PLN-01). */
    @Test fun rtn008_eachRoutineKeepsItsOwnTicksWhenAnotherIsStarted() = runBlocking {
        val o = steps("m-office"); val z = steps("m-sleep")
        RoutineRepo.startRoutine("m-office"); RoutineRepo.toggleStep(o[0].id)
        RoutineRepo.startRoutine("m-sleep"); RoutineRepo.toggleStep(z[0].id); RoutineRepo.toggleStep(z[1].id)
        RoutineRepo.startRoutine("m-office")
        assertEquals("Before office continues with its 1 tick", listOf(o[0].id), uncsv(dao.activeOnce()!!.checked))
        RoutineRepo.startRoutine("m-sleep")
        assertEquals("Going to sleep continues with its 2 ticks", listOf(z[0].id, z[1].id), uncsv(dao.activeOnce()!!.checked))
        assertTrue("nothing was saved as a run", dao.runsOnce().isEmpty())
    }

    @Test fun rtn008b_aRoutineSetAsideOvernightIsSavedOnItsDay() = runBlocking {
        val day = LocalDate.now().minusDays(3)
        atDay(day, 9, 0); RoutineRepo.startRoutine("m-office"); RoutineRepo.toggleStep(steps("m-office")[0].id)
        RoutineRepo.startRoutine("m-home")
        atDay(day.plusDays(1), 9, 0); DayRepo.rollDay()
        assertTrue(dao.runsOnce().any { it.momentId == "m-office" && it.date == day.toString() && it.done == 1 })
        assertTrue(dao.pausedOnce().isEmpty()); assertNull(dao.activeOnce())
    }

    @Test fun rtn008c_deletingARoutineDropsItsSetAsideTicks() = runBlocking {
        RoutineRepo.startRoutine("m-office"); RoutineRepo.toggleStep(steps("m-office")[0].id)
        RoutineRepo.startRoutine("m-home")
        RoutineRepo.delete("m-office")
        assertTrue(dao.pausedOnce().none { it.momentId == "m-office" })
        assertEquals("m-home", dao.activeOnce()!!.momentId)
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

    @Test fun rem074_theWrapUpSkippedForBeforeBedDoesNotComeBackLater() = runBlocking {
        dao.putHabit(habit("h1")); SettingsRepo.store.wrapUp(true, "22:30"); SettingsRepo.store.beforeBed(true, 30)
        val bedTitle = ctx.getString(R.string.n_bed_title)
        fun summary() = nm.activeNotifications.firstOrNull { it.id == SUMMARY_NOTIF_ID }?.notification?.extras?.getString("android.title")
        runReminders(ctx, at(22, 31))
        waitFor("Before bed is posted") { summary() == bedTitle }
        runReminders(ctx, at(22, 46))
        Thread.sleep(500)
        assertEquals("the wrap-up doesn't come back over Before bed", bedTitle, summary())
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

    @Test fun bkp013_aBackupWhoseDatabaseIsDamagedIsRejected() = runBlocking {
        val junk = ByteArray(8192).also { java.util.Random(1).nextBytes(it) }
        val bad = rewrite(exported(), "damaged.zip") { n, b -> n to if (n == "dinam.db") junk else b }
        val check = BackupRepo.inspect(ctx, Uri.fromFile(bad))
        assertEquals("a damaged database must not pass as an empty backup: $check", BackupRepo.Check.Bad, check)
    }

    // ── Fixes of Dec 2026 ──

    /** Decided Dec 2026: a time before 4 am is the end of its app day (TC-REM-044). */
    @Test fun rem044_aDailyTaskAt1amRemindsAt1amAndNotLate() = runBlocking {
        val day = LocalDate.parse(routineDay())
        SettingsRepo.store.quietSleep(false)   // 1:05 is in the default quiet hours, which hold it until the morning
        dao.putTask(Task("n", "Night check", TaskKind.Note, day.toString(), "01:00", null, Repeat.Daily, true, false, null, nowMs(), 0))
        atDay(day.plusDays(1), 1, 5); runReminders(ctx, nowLocal())
        assertTrue("reminded at 1:05: ${keys()}", "t:n:$day:01:00" in keys())
        dao.wipeNotified()
        atDay(day.plusDays(1), 4, 15); runReminders(ctx, nowLocal())
        assertTrue("no late reminder after 4 am: ${keys()}", keys().none { it.startsWith("t:n:") })
    }

    @Test fun tod045_snoozingADoseFromTodayClearsItsNotification() = runBlocking {
        TestData.putMed("m1", "Vit", "10:00"); val key = MedicineRepo.medNotifKey("m1", today(), "10:00")
        runReminders(ctx, at(10, 5))
        waitFor("the dose is posted") { nm.activeNotifications.any { it.id == nid(key) } }
        MedicineRepo.snooze(key, 10)
        waitFor("snoozing from the Today card clears it") { nm.activeNotifications.none { it.id == nid(key) } }
    }

    /** F-DAT-01: a damaged database is kept and opening it fails (the problem screen), never wiped (TC-NAV-016). */
    @Test fun nav016_aDamagedDatabaseIsKeptNotWiped() {
        // random bytes: a file SQLite reads as damaged (a 1-byte file counts as a new empty database)
        val junk = ByteArray(8192).also { java.util.Random(2).nextBytes(it) }
        val f = ctx.getDatabasePath("tc-damaged.db").apply { parentFile!!.mkdirs(); writeBytes(junk) }
        val db = androidx.room.Room.databaseBuilder(ctx, Db::class.java, f.name).openHelperFactory(KeepDamagedFactory()).build()
        val r = runCatching { runBlocking { db.dao().routinesOnce() } }
        db.close()
        assertTrue("opening fails", r.isFailure)
        assertArrayEquals("the file is left as it was", junk, f.readBytes())
        ctx.deleteDatabase(f.name)
    }

    /** A backup's settings with the wrong type for a known setting: the default applies, no crash (TC-BKP-016). */
    @Test fun bkp016_aSettingOfTheWrongTypeReadsAsTheDefault() = runBlocking {
        SettingsRepo.store.fromJson(JSONObject().put("glass_ml", JSONObject().put("t", "s").put("v", "250"))
            .put("name", JSONObject().put("t", "s").put("v", "Asha")))
        val p = SettingsRepo.current()
        assertEquals(250, p.glassMl); assertEquals("Asha", p.name)
    }

    // ── Decided 12 Dec 2026 (observed cases) ──

    /** Your own habit keeps its choice for the kinds both lists have when another suggested list is applied (TC-DTY-012). */
    @Test fun dty012_aSuggestedListKeepsYourOwnHabitsChoices() = runBlocking {
        DayTypesRepo.applyPreset("student")
        dao.putHabit(Habit("g", "Guitar practice", "🎸", "#fff", HabitType.Tick, 1, "", ALL_DAYS, null, false, 9,
            com.dinam.app.rules.storeKinds(setOf("college", "exam"))))   // off on Holiday and Sick
        DayTypesRepo.applyPreset("office")
        assertEquals(setOf("office", "home", "travel"), com.dinam.app.rules.parseKinds(dao.habit("g")!!.kinds))
    }

    /** Medicine reminders respect Do Not Disturb: no alarm category (decided, TC-NOT-008). */
    @Test fun not008_aMedicineReminderIsNotAnAlarm() = runBlocking {
        TestData.putMed("m1", "Vit", "10:00"); val key = MedicineRepo.medNotifKey("m1", today(), "10:00")
        runReminders(ctx, at(10, 5))
        waitFor("the dose is posted") { nm.activeNotifications.any { it.id == nid(key) } }
        assertNotEquals(android.app.Notification.CATEGORY_ALARM, nm.activeNotifications.first { it.id == nid(key) }.notification.category)
    }

    /** Another app opening Dinam with a routine id doesn't start it; Dinam's own way does (TC-SEC-004). */
    @Test fun sec004_onlyDinamItselfCanStartARoutine() {
        val outside = androidx.test.core.app.ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java).putExtra("moment", "m-wake"))
        Thread.sleep(1_500)
        assertNull("not started from outside", runBlocking { dao.activeOnce() })
        outside.close()
        ctx.startActivity(Intent(ctx, com.dinam.app.widget.OpenShortcutActivity::class.java).putExtra("moment", "m-wake")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try { waitFor("started through Dinam's own way") { runBlocking { dao.activeOnce()?.momentId } == "m-wake" } }
        finally {
            // close the screen it opened, so it doesn't sit on top of the next tests' screens
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                androidx.test.runner.lifecycle.Stage.entries.forEach { st ->
                    androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(st).forEach { it.finish() } }
            }
            Thread.sleep(800)
        }
    }

    // ── The background refresh misbehaving (TC-DB-035, TC-DB-036) ──

    /** A refresh that hangs: settle() gives up after SETTLE_TIMEOUT_MS, so a receiver still finishes in time. */
    @Test fun db035_aRefreshThatHangsDoesNotHoldACallerForever() = runBlocking {
        Repo.settle()
        val old = Repo.effects
        Repo.effects = object : SideEffects by old { override suspend fun afterWrite() { kotlinx.coroutines.delay(SETTLE_TIMEOUT_MS + 3_000) } }
        try {
            val t0 = android.os.SystemClock.elapsedRealtime()
            Repo.touch(); Repo.settle()
            val ms = android.os.SystemClock.elapsedRealtime() - t0
            assertTrue("settle waited $ms ms", ms in SETTLE_TIMEOUT_MS until SETTLE_TIMEOUT_MS + 2_000)
        } finally {
            Repo.effects = old
            Thread.sleep(4_000)   // let the hanging refresh end before the next test
            Repo.settle()
        }
    }

    /** A refresh that fails: the write is kept, nothing crashes, and the next write is refreshed again. */
    @Test fun db036_aRefreshThatFailsKeepsTheWriteAndTheNextRefreshRuns() = runBlocking {
        Repo.settle()
        val old = Repo.effects; var calls = 0
        Repo.effects = object : SideEffects by old { override suspend fun afterWrite() { calls++; error("refresh failed on purpose") } }
        try {
            WaterRepo.addMl(250); Repo.settle()
            assertEquals(250, WaterRepo.ml()); assertTrue("the refresh ran", calls >= 1)
            val before = Repo.refreshCount
            WaterRepo.addMl(250); Repo.settle()
            assertEquals(500, WaterRepo.ml()); assertTrue("the next write was refreshed too", Repo.refreshCount > before)
        } finally { Repo.effects = old; Repo.settle() }
    }

    // ── 14 Dec 2026: running notification and finished routines ──

    /** Swiped away, the running notification isn't posted again by the next pass; continuing the routine brings it back. */
    @Test fun run050_aSwipedAwayRunningNotificationStaysAway() = runBlocking {
        RoutineRepo.startRoutine("m-office"); Notifier.updateRunning(ctx)
        waitFor("running notification posted") { nm.activeNotifications.any { it.id == RUNNING_NOTIF_ID } }
        val a = dao.activeOnce()!!
        handleAction(ctx, A.RUN_DISMISSED, "run:${a.startedAt}", today(), "")   // what swiping it away sends
        nm.cancel(RUNNING_NOTIF_ID)
        Notifier.updateRunning(ctx); runReminders(ctx, at(10, 0)); Thread.sleep(500)
        assertTrue("not posted again", nm.activeNotifications.none { it.id == RUNNING_NOTIF_ID })
        RoutineRepo.startRoutine("m-office"); Repo.settle(); Notifier.updateRunning(ctx)
        waitFor("back once the routine is opened again") { nm.activeNotifications.any { it.id == RUNNING_NOTIF_ID } }
    }

    /** Finishing a routine removes its posted "time for …" reminder (it stayed before). */
    @Test fun not023_finishingARoutineRemovesItsReminder() = runBlocking {
        val key = "r:m-office:${today()}:09:00"
        runReminders(ctx, at(9, 5))
        waitFor("routine reminder posted") { nm.activeNotifications.any { it.id == nid(key) } }
        RoutineRepo.startRoutine("m-office"); RoutineRepo.finishRoutine(); Repo.settle()
        waitFor("removed once the routine is finished") { nm.activeNotifications.none { it.id == nid(key) } }
    }

    // ── F-DAT-05: an import changes the data and the settings together, or neither ──

    /** A backup whose settings file is broken: the import fails before anything changes. */
    @Test fun dat05a_aBrokenSettingsFileChangesNothing() = runBlocking {
        dao.putTask(task("backup-task")); SettingsRepo.store.name("Backup name")
        val src = exported()
        val bad = rewrite(src, "tc-badsettings.zip") { n, b -> if (n == "settings.json") n to "{ broken".toByteArray() else n to b }
        dao.delTask("backup-task"); dao.putTask(task("phone-task")); SettingsRepo.store.name("Phone name")
        assertTrue(BackupRepo.inspect(ctx, Uri.fromFile(bad)) is BackupRepo.Check.Ok)
        assertTrue("the import fails", runCatching { BackupRepo.import(ctx) }.let { it.isFailure || it.getOrNull() == false })
        assertNotNull("the phone's data is kept", dao.task("phone-task")); assertNull(dao.task("backup-task"))
        assertEquals("the phone's settings are kept", "Phone name", SettingsRepo.current().name)
    }

    /** A good backup: data and settings both arrive. */
    @Test fun dat05b_aGoodImportBringsDataAndSettingsTogether() = runBlocking {
        dao.putTask(task("backup-task")); SettingsRepo.store.name("Backup name")
        val src = exported()
        dao.delTask("backup-task"); dao.putTask(task("phone-task")); SettingsRepo.store.name("Phone name")
        assertTrue(BackupRepo.inspect(ctx, Uri.fromFile(src)) is BackupRepo.Check.Ok)
        assertTrue(BackupRepo.import(ctx))
        assertNotNull(dao.task("backup-task")); assertNull(dao.task("phone-task"))
        assertEquals("Backup name", SettingsRepo.current().name)
        assertTrue("nothing left pending", dao.notified().none { it.key.startsWith("import:") })
    }

    /** Stopped right after the data was copied: the next start applies the settings that came with it. */
    @Test fun dat05c_anImportStoppedAfterTheCopyIsFinishedAtTheNextStart() = runBlocking {
        SettingsRepo.store.name("Backup name"); val json = SettingsRepo.store.toJson().toString()
        SettingsRepo.store.name("Phone name")
        File(ctx.filesDir, "import-settings.json").writeText(json)
        dao.putNotified(Notified("import:settings-pending", nowMs()))   // what the copy leaves when it commits
        BackupRepo.finishImport(ctx)
        assertEquals("Backup name", SettingsRepo.current().name)
        assertFalse(File(ctx.filesDir, "import-settings.json").exists())
        assertTrue(dao.notified().none { it.key.startsWith("import:") })
    }

    /** Stopped before the copy committed: the settings file is thrown away, the phone's settings stay. */
    @Test fun dat05d_anImportStoppedBeforeTheCopyChangesNoSettings() = runBlocking {
        SettingsRepo.store.name("Backup name"); val json = SettingsRepo.store.toJson().toString()
        SettingsRepo.store.name("Phone name")
        File(ctx.filesDir, "import-settings.json").writeText(json)   // no "pending" row: the copy never committed
        BackupRepo.finishImport(ctx)
        assertEquals("Phone name", SettingsRepo.current().name)
        assertFalse(File(ctx.filesDir, "import-settings.json").exists())
    }

    // ── F-DAT-02: another app can open Dinam but can't make it act ──

    @Test fun dat02_aBadDateFromAnotherAppDoesNotCrash() {
        val outside = androidx.test.core.app.ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java)
            .putExtra("open", "kind").putExtra("arg", "not-a-date"))
        Thread.sleep(1_500)
        assertEquals(androidx.lifecycle.Lifecycle.State.RESUMED, outside.state)
        outside.close()
    }

    // ── 15 Dec 2026: sleep quiet hours, Before bed, Going to sleep, one pass at a time ──

    /** Asleep: quiet until the wake-up time even if "I woke up" isn't finished (F-PLN-02 / F-REM-02). */
    @Test fun rem083_sleepingQuietEndsAtTheWakeUpTime() = runBlocking {
        val day = LocalDate.parse(routineDay())
        val start = day.atTime(23, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        SettingsRepo.store.sleeping(true, start)
        val p = SettingsRepo.current()
        fun ms(h: Int, m: Int) = day.plusDays(1).atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertTrue("02:00 is quiet", isQuiet(p, 120, false, ms(2, 0)))
        assertFalse("06:31 isn't, though I woke up wasn't finished", isQuiet(p, 391, false, ms(6, 31)))
        atDay(day.plusDays(1), 10, 0); DayRepo.rollDay()
        assertFalse("three hours after waking time the night is over", SettingsRepo.current().sleeping)
    }

    /** Without "I woke up", Going to sleep starts no sleep (no sleep hours, decided 15 Dec 2026). */
    @Test fun rem084_withoutIWokeUpGoingToSleepStartsNoSleep() = runBlocking {
        RoutineRepo.delete("m-wake")
        RoutineRepo.startRoutine("m-sleep"); RoutineRepo.finishRoutine(); Repo.settle()
        assertFalse(SettingsRepo.current().sleeping)
    }

    /** Deleting "I woke up" while asleep ends the sleep, so reminders aren't held. */
    @Test fun rem084b_deletingIWokeUpWhileAsleepEndsIt() = runBlocking {
        SettingsRepo.store.sleeping(true, nowMs())
        RoutineRepo.delete("m-wake")
        assertFalse(SettingsRepo.current().sleeping)
    }

    /** "In 15 min" on Before bed comes back even when it lands in quiet hours (F-REM-04). */
    @Test fun rem073_beforeBedPutOffComesBackInQuietHours() = runBlocking {
        dao.putHabit(habit("h1")); SettingsRepo.store.beforeBed(true, 15)   // sleep 23:00, Before bed 22:45
        val d = routineDay(); val key = "bed:$d"
        runReminders(ctx, at(22, 46)); assertTrue("posted at 22:46", key in keys())
        handleAction(ctx, A.BED_LATER, key, d, "", 15)     // In 15 min: back at about 23:01, after the sleep time
        atDay(LocalDate.parse(d), 23, 2); runReminders(ctx, nowLocal())
        assertTrue("back at 23:02 although quiet hours began at 23:00", key in keys())
    }

    /** The "Going to sleep" reminder rings at the sleep time, the first quiet minute (F-REM-05). */
    @Test fun rem059_theGoingToSleepReminderRings() = runBlocking {
        val key = "r:m-sleep:${routineDay()}:23:00"
        runReminders(ctx, at(23, 2))
        assertTrue("posted at 23:02: ${keys()}", key in keys())
        dao.wipeNotified(); runReminders(ctx, at(23, 40))
        assertFalse("not 40 minutes late", key in keys())
    }

    /** Two passes at once post a reminder once (F-REM-07). */
    @Test fun rem006_twoPassesAtOncePostOnce() = runBlocking {
        TestData.putMed("m1", "Vit", "10:00"); val key = MedicineRepo.medNotifKey("m1", today(), "10:00")
        kotlinx.coroutines.coroutineScope {
            val a = async(kotlinx.coroutines.Dispatchers.IO) { runReminders(ctx, at(10, 1)) }
            val b = async(kotlinx.coroutines.Dispatchers.IO) { runReminders(ctx, at(10, 1)) }
            a.await(); b.await()
        }
        assertEquals(1, dao.notified().count { it.key == key })
        assertEquals("a second claim is refused", -1L, dao.claimNotified(Notified(key, nowMs())))
    }
}
