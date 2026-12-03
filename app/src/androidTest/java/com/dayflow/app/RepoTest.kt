package com.dayflow.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dayflow.app.data.*
import com.dayflow.app.notify.A
import com.dayflow.app.notify.Kind
import com.dayflow.app.notify.handleAction
import com.dayflow.app.notify.planDay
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
        assertEquals(7, Repo.dao.routinesOnce().size)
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


    // ---- tasks / rollDay ----
    @Test fun rollDayKeepsDailyTaskCompletedToday() = runBlocking {
        val call = Repo.dao.tasksOnce().first { it.repeat == Repeat.Daily }
        TaskRepo.toggleTask(call.id)
        DayRepo.rollDay()   // runs on every app start and every reminder tick
        assertTrue("daily task completed today must stay done", Repo.dao.task(call.id)!!.done)
    }

    @Test fun rollDayResetsDailyTaskCompletedYesterday() = runBlocking {
        val call = Repo.dao.tasksOnce().first { it.repeat == Repeat.Daily }
        Repo.dao.putTask(call.copy(done = true, doneAt = msFromNow(-1)))
        DayRepo.rollDay()
        val t = Repo.dao.task(call.id)!!
        assertFalse(t.done); assertNull(t.doneAt); assertEquals(today(), t.date)
    }

    @Test fun rollDayDoesNotTouchNonRepeatingTasks() = runBlocking {
        val x = Repo.dao.tasksOnce().first { it.repeat == Repeat.None }
        Repo.dao.putTask(x.copy(done = true, doneAt = msFromNow(-3)))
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
    /** The doses of [med] the reminder planner still plans today ("HH:mm"). */
    private suspend fun plannedDoses(med: String) = planDay(ctx, java.time.LocalDateTime.now())
        .filter { it.kind == Kind.Med && it.ref.startsWith("$med@") }.map { it.ref.substringAfter('@') }

    @Test fun plannedDosesSkipTakenAndTolerateMalformedTimes() = runBlocking {
        TestData.putMed("m1", "Vit", "00:00")
        Repo.dao.putMedTime(MedTime("m1", "9am")); Repo.dao.putMedTime(MedTime("m1", "7"))   // bad rows written behind the editor's back
        assertEquals(listOf("00:00"), plannedDoses("m1"))   // must not throw
        MedicineRepo.markTaken("m1", "00:00")
        assertTrue(plannedDoses("m1").isEmpty())
    }

    @Test fun runRemindersToleratesMalformedTimes() = runBlocking {
        TestData.putMed("m2", "Bad", ""); Repo.dao.putMedTime(MedTime("m2", "9am"))
        Repo.dao.putTask(Task("bt", "bad", TaskKind.Note, null, "noon", null, Repeat.None, true, false, null, nowMs(), 50))
        runReminders(ctx)  // must not throw
    }

    @Test fun remindersTolerateBadProfileTimes() = runBlocking {
        SettingsRepo.store.wake("oops"); SettingsRepo.store.sleepTime("")
        runReminders(ctx)   // must not throw
    }

    // ---- routines ----
    @Test fun runRecordsUncheckedSteps() = runBlocking {
        RoutineRepo.startRoutine("m-gym")
        val first = Repo.dao.stepsOnce().filter { it.momentId == "m-gym" }.minBy { it.sortOrder }
        RoutineRepo.setChecked(first.id, true)
        RoutineRepo.finishRoutine()
        assertNull(Repo.dao.activeOnce())
        val run = Repo.dao.runsOnce().first { it.momentId == "m-gym" }
        assertEquals(1, run.done); assertEquals(4, run.total)
        assertEquals(3, Repo.dao.missedOnce().count { it.runId == run.id })
    }

    @Test fun sleepThenWakeRecordsSleep() = runBlocking {
        val before = Repo.dao.sleepsOnce().size
        // 1.1.0: finishing (not starting) Going to sleep starts sleep; finishing I woke up ends it
        RoutineRepo.startRoutine("m-sleep"); assertFalse(SettingsRepo.current().sleeping)
        RoutineRepo.finishRoutine(); assertTrue(SettingsRepo.current().sleeping)
        RoutineRepo.startRoutine("m-wake"); RoutineRepo.finishRoutine(); assertFalse(SettingsRepo.current().sleeping)
        assertEquals(before + 1, Repo.dao.sleepsOnce().size)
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
        assertEquals(listOf("00:01"), plannedDoses("m3"))
    }

    @Test fun snoozedDoseIsNotPosted() = runBlocking {
        TestData.putMed("m4", "Snz", "00:00")
        val key = MedicineRepo.medNotifKey("m4", today(), "00:00")
        MedicineRepo.snooze(key, 10)
        runReminders(ctx)
        assertTrue(Repo.dao.notified().none { it.key == key })
    }

    @Test fun theDoneButtonNeverWipesProgress() = runBlocking {
        Repo.dao.putLog(HabitLog(today(), "read", 5))
        handleAction(ctx, A.HABIT, "h:read", today(), "read"); assertEquals(20, HabitRepo.logVal(today(), "read"))
        handleAction(ctx, A.HABIT, "h:read", today(), "read"); assertEquals(20, HabitRepo.logVal(today(), "read"))
    }

    @Test fun completeTaskIsIdempotent() = runBlocking {
        val x = Repo.dao.tasksOnce().first()
        TaskRepo.completeTask(x.id); TaskRepo.completeTask(x.id)
        assertTrue(Repo.dao.task(x.id)!!.done)
    }

    @Test fun rollDayCarriesMissedDailyTaskForward() = runBlocking {
        val call = Repo.dao.tasksOnce().first { it.repeat == Repeat.Daily }
        Repo.dao.putTask(call.copy(done = false, doneAt = null, date = dayFromToday(-2)))
        DayRepo.rollDay()
        assertEquals(today(), Repo.dao.task(call.id)!!.date)
    }



}
