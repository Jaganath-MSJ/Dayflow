package com.dayflow.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dayflow.app.data.*
import com.dayflow.app.notify.runReminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Runs against the app's real Room DB. Each test starts from a reset app plus the TestData fixture. */
@RunWith(AndroidJUnit4::class)
class RepoTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Before fun reset() = runBlocking { Repo.init(ctx); Repo.resetAll(); TestData.legacySeed() }

    // ---- fixture sanity ----
    @Test fun fixtureCreatesExpectedData() = runBlocking {
        assertEquals(6, Repo.dao.habitsOnce().size)
        assertEquals(7, Repo.dao.momentsOnce().size)
        assertEquals(5, Repo.dao.tasksOnce().size)
        assertEquals(750, WaterRepo.ml())
    }

    // ---- water / habits ----
    @Test fun waterIsKeptBetweenZeroAndTenLitres() = runBlocking {
        WaterRepo.addMl(50_000); assertEquals(MAX_WATER_ML, WaterRepo.ml())
        WaterRepo.addMl(-60_000); assertEquals(0, WaterRepo.ml())
    }

    @Test fun aGlassUsesTheGlassSize() = runBlocking {
        val before = WaterRepo.ml()
        SettingsRepo.store.glassMl(300); WaterRepo.addGlasses(2)
        assertEquals(before + 600, WaterRepo.ml())
    }

    @Test fun tickHabitToggles() = runBlocking {
        Repo.dao.putLog(HabitLog(today(), "gym", 0))
        HabitRepo.tickHabit("gym"); assertEquals(1, HabitRepo.logVal(today(), "gym"))
        HabitRepo.tickHabit("gym"); assertEquals(0, HabitRepo.logVal(today(), "gym"))
    }

    @Test fun streakCountsConsecutiveDaysAndSkipsUnfinishedToday() = runBlocking {
        val h = Habit("t1", "T", "✨", "#FFB347", HabitType.Tick, 1, "", "0|1|2|3|4|5|6", null, false, 99)
        Repo.dao.putHabit(h)
        Repo.dao.putLog(HabitLog(dstr(addDays(-1)), "t1", 1))
        Repo.dao.putLog(HabitLog(dstr(addDays(-2)), "t1", 1))
        assertEquals(2, HabitRepo.streak(h))
        Repo.dao.putLog(HabitLog(today(), "t1", 1))
        assertEquals(3, HabitRepo.streak(h))
    }

    // ---- tasks / rollDay ----
    @Test fun rollDayKeepsDailyTaskCompletedToday() = runBlocking {
        val call = Repo.dao.tasksOnce().first { it.repeat == Repeat.Daily }
        TaskRepo.toggleTask(call.id)
        DayRepo.rollDay()   // runs on every app start and every reminder tick
        assertTrue("daily task completed today must stay done", Repo.dao.task(call.id)!!.done)
    }

    @Test fun rollDayResetsDailyTaskCompletedYesterday() = runBlocking {
        val call = Repo.dao.tasksOnce().first { it.repeat == Repeat.Daily }
        Repo.dao.putTask(call.copy(done = true, doneAt = addDays(-1).timeInMillis))
        DayRepo.rollDay()
        val t = Repo.dao.task(call.id)!!
        assertFalse(t.done); assertNull(t.doneAt); assertEquals(today(), t.date)
    }

    @Test fun rollDayDoesNotTouchNonRepeatingTasks() = runBlocking {
        val x = Repo.dao.tasksOnce().first { it.repeat == Repeat.None }
        Repo.dao.putTask(x.copy(done = true, doneAt = addDays(-3).timeInMillis))
        DayRepo.rollDay()
        assertTrue(Repo.dao.task(x.id)!!.done)
    }

    // ---- snoozes (query fixed during build repair) ----
    @Test fun snoozeRoundTrip() = runBlocking {
        MedicineRepo.snooze("k1", 10)
        val s = Repo.dao.snoozes().single { it.key == "k1" }
        assertTrue(s.until > nowMs() + 9 * 60_000L)
    }

    // ---- medicine ----
    @Test fun medDueSkipsTakenAndToleratesMalformedTimes() = runBlocking {
        TestData.putMed("m1", "Vit", "00:00")
        Repo.dao.putMedTime(MedTime("m1", "9am")); Repo.dao.putMedTime(MedTime("m1", "7"))   // bad rows written behind the editor's back
        val due = MedicineRepo.medDue()   // must not throw
        assertEquals(listOf("00:00"), due.filter { it.first.id == "m1" }.map { it.second })
        MedicineRepo.markTaken("m1", "00:00")
        assertTrue(MedicineRepo.medDue().none { it.first.id == "m1" })
    }

    @Test fun runRemindersToleratesMalformedTimes() = runBlocking {
        TestData.putMed("m2", "Bad", ""); Repo.dao.putMedTime(MedTime("m2", "9am"))
        Repo.dao.putTask(Task("bt", "bad", TaskKind.Note, null, "noon", null, Repeat.None, true, false, null, nowMs(), 50))
        runReminders(ctx)  // must not throw
    }

    @Test fun nextWaterHandlesBadPrefs() = runBlocking {
        SettingsRepo.store.waterStart("oops")
        try { WaterRepo.nextWater() } finally { SettingsRepo.store.waterStart("08:00") }
        Unit
    }

    // ---- commands ----
    @Test fun parseStartsRoutineByAlias() = runBlocking {
        assertEquals(Cmd.Start("m-wake"), Commands.parse("I woke up"))
        assertEquals(Cmd.Start("m-sleep"), Commands.parse("going to bed"))
    }

    @Test fun parseStartsPlace() = runBlocking {
        assertEquals(Cmd.Start("m-market"), Commands.parse("going to market"))
        assertEquals(Cmd.Start("m-pharmacy"), Commands.parse("heading to the pharmacy"))
    }

    @Test fun parseWater() = runBlocking {
        assertEquals(Cmd.Water, Commands.parse("drank a glass of water"))
    }

    @Test fun parseChecklistAddsOnlyNewItems() = runBlocking {
        val r = Commands.parse("checklist office: Umbrella, ID card")
        assertEquals(Cmd.Added(1, "Before office"), r)
        assertTrue(Repo.dao.mitemsOnce().any { it.momentId == "m-office" && it.text == "Umbrella" })
    }

    @Test fun parseChecklistForUnknownPlaceCreates() = runBlocking {
        assertEquals(Cmd.Create("Airport", listOf("Passport", "Tickets")), Commands.parse("checklist airport: Passport, Tickets"))
    }

    @Test fun parseUnknownPlaceCreates() = runBlocking {
        assertEquals(Cmd.Create("Airport", emptyList()), Commands.parse("going to airport"))
    }

    @Test fun parseDoesNotMatchToInsideWords() = runBlocking {
        // "to"/"at" must be whole words, not the tail of "photo" / "what"
        assertEquals(Cmd.Unknown("photo booth"), Commands.parse("photo booth"))
        assertEquals(Cmd.Unknown("what ever"), Commands.parse("what ever"))
    }

    // ---- moments ----
    @Test fun runMomentRecordsUncheckedItems() = runBlocking {
        RoutineRepo.startMoment("m-gym")
        val first = Repo.dao.mitemsOnce().filter { it.momentId == "m-gym" }.minBy { it.sortOrder }
        RoutineRepo.setChecked(first.id, true)
        RoutineRepo.finishMoment()
        assertNull(Repo.dao.activeOnce())
        val run = Repo.dao.runsOnce().first { it.momentId == "m-gym" }
        assertEquals(1, run.done); assertEquals(4, run.total)
        assertEquals(3, Repo.dao.missedOnce().count { it.runId == run.id })
    }

    @Test fun sleepThenWakeRecordsSleep() = runBlocking {
        val before = Repo.dao.sleepsOnce().size
        RoutineRepo.startMoment("m-sleep"); assertTrue(SettingsRepo.current().sleeping)
        RoutineRepo.startMoment("m-wake"); assertFalse(SettingsRepo.current().sleeping)
        assertEquals(before + 1, Repo.dao.sleepsOnce().size)
    }

    @Test fun generateReviewProducesHeadline() = runBlocking {
        val r = DayRepo.generateReview()
        assertTrue(r.headline.contains("% habits"))
        assertTrue(r.pct in 0..100)
    }

    // ---- regressions from code review ----
    @Test fun resetAllWorksFromMainThread() = runBlocking {
        withContext(Dispatchers.Main) { Repo.resetAll() }  // used to throw "Cannot access database on the main thread"
        assertEquals(listOf("water"), Repo.dao.habitsOnce().map { it.id })   // reset = clean app, no demo data
    }

    @Test fun resetAllAlsoResetsPrefs() = runBlocking {
        SettingsRepo.store.glassMl(500); SettingsRepo.store.sleeping(true, nowMs())
        Repo.resetAll()
        assertEquals(250, SettingsRepo.current().glassMl); assertFalse(SettingsRepo.current().sleeping)
        assertEquals(DEFAULT_WATER_GOAL_ML, WaterRepo.water()!!.goal)
    }

    @Test fun takingOneDoseKeepsOtherDosesDue() = runBlocking {
        TestData.putMed("m3", "Twice", "00:00|00:01")
        MedicineRepo.markTaken("m3", "00:00")
        val due = MedicineRepo.medDue().filter { it.first.id == "m3" }.map { it.second }
        if (nowMin() >= 1) assertEquals(listOf("00:01"), due)
    }

    @Test fun snoozedDoseIsNotDue() = runBlocking {
        TestData.putMed("m4", "Snz", "00:00")
        MedicineRepo.snooze(MedicineRepo.medNotifKey("m4", today(), "00:00"), 10)
        assertTrue(MedicineRepo.medDue().none { it.first.id == "m4" })
    }

    @Test fun completeHabitNeverWipesProgress() = runBlocking {
        Repo.dao.putLog(HabitLog(today(), "read", 5))
        HabitRepo.completeHabit("read"); assertEquals(20, HabitRepo.logVal(today(), "read"))
        HabitRepo.completeHabit("read"); assertEquals(20, HabitRepo.logVal(today(), "read"))
    }

    @Test fun completeTaskIsIdempotent() = runBlocking {
        val x = Repo.dao.tasksOnce().first()
        TaskRepo.completeTask(x.id); TaskRepo.completeTask(x.id)
        assertTrue(Repo.dao.task(x.id)!!.done)
    }

    @Test fun rollDayCarriesMissedDailyTaskForward() = runBlocking {
        val call = Repo.dao.tasksOnce().first { it.repeat == Repeat.Daily }
        Repo.dao.putTask(call.copy(done = false, doneAt = null, date = dstr(addDays(-2))))
        DayRepo.rollDay()
        assertEquals(today(), Repo.dao.task(call.id)!!.date)
    }

    @Test fun regeneratingReviewReplacesThisWeeksRow() = runBlocking {
        DayRepo.generateReview(); DayRepo.generateReview()
        assertEquals(1, Repo.dao.reviewsOnce().size)
    }

    @Test fun nonWaterPhrasesDoNotLogWater() = runBlocking {
        assertNotEquals(Cmd.Water, Commands.parse("took my vitamins"))
        assertEquals(Cmd.Water, Commands.parse("taken water"))
    }

    @Test fun streakMatchesAfterSingleQueryRewrite() = runBlocking {
        val h = Repo.dao.habit("walk")!!
        Repo.dao.putLog(HabitLog(today(), "walk", 1))
        assertTrue(HabitRepo.streak(h) >= 1)
    }
}
