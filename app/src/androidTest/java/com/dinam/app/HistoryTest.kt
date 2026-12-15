package com.dinam.app

import android.Manifest
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.dinam.app.data.*
import com.dinam.app.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * Changing the plan today must not rewrite the days before (water goal, habits, routines, tasks; data/History.kt).
 * Checked through the same ViewModel functions Progress, the habit page and Fix yesterday use.
 */
@RunWith(AndroidJUnit4::class)
class HistoryTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain
        .outerRule(if (android.os.Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
            else org.junit.rules.TestRule { base, _ -> base })
        .around(compose)
    private val vm: Vm get() = ViewModelProvider(compose.activity)[Vm::class.java]
    private val dao get() = Repo.dao
    private val today get() = LocalDate.parse(routineDay())
    private val yesterday get() = today.minusDays(1)
    private val y get() = yesterday.toString()

    @Before fun reset() = runBlocking {
        Repo.init(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        Repo.resetAll()
        SettingsRepo.store.historyFrom("2000-01-01")   // as on a phone that's been in use: keep history for yesterday
        // the plan as it stood yesterday, written without history (as if it had been set up long ago)
        val raw = Repo.db.dao()
        raw.putHabit(raw.habit(WATER_ID)!!.copy(goal = 1500))
        raw.putHabit(Habit("read", "Read", "📖", "#fff", HabitType.Count, 20, "pages", ALL_DAYS, null, false, 1))
        raw.putTask(Task("t1", "Pay rent", TaskKind.Note, y, null, null, Repeat.None, false, false, null, nowMs() - 3 * 86_400_000L, 0))
        raw.putLog(HabitLog(y, WATER_ID, 1500)); raw.putLog(HabitLog(y, "read", 20))
        Repo.touch()
    }

    /** Waits for the ViewModel to see the database, then reads [f] on the main thread. */
    private fun <T> read(f: Vm.() -> T): T { compose.waitForIdle(); Thread.sleep(300); compose.waitForIdle(); var r: T? = null; compose.runOnUiThread { r = vm.f() }; return r!! }

    @Test fun raisingTheWaterGoalTodayKeepsYesterdayMet() {
        val before = read { scoreOn(yesterday) }
        runBlocking { WaterRepo.setGoal(2000) }
        assertEquals("today uses the new goal", 2000, read { water()!!.goal })
        assertEquals("yesterday keeps 1.5 L", 1500, read { habitsAt(yesterday).first { it.id == WATER_ID }.goal })
        assertEquals("yesterday's score is unchanged", before, read { scoreOn(yesterday) })
        assertTrue("1.5 L still met yesterday's goal", read { habitDone(water()!!, yesterday) })
    }

    @Test fun aCountHabitsNewGoalDoesntBreakYesterdayOrTheStreak() {
        val streak = read { streakOf(habits.value.first { it.id == "read" }) }
        runBlocking { HabitRepo.save(dao.habit("read")!!.copy(goal = 30)) }
        val read = read { habits.value.first { it.id == "read" } }
        assertEquals(30, read.goal)
        assertTrue("20 pages met yesterday's goal of 20", read { habitDone(read, yesterday) })
        assertEquals(streak, read { streakOf(read) })
    }

    @Test fun aHabitAddedTodayIsNotMissedYesterday() {
        val before = read { scoreOn(yesterday) }
        runBlocking { HabitRepo.save(Habit("walk", "Walk", "🚶", "#fff", HabitType.Tick, 1, "", ALL_DAYS, null, false, 2)) }
        assertTrue(read { habitsOn(today).any { it.id == "walk" } })
        assertFalse(read { habitsOn(yesterday).any { it.id == "walk" } })
        assertEquals(before, read { scoreOn(yesterday) })
    }

    @Test fun aHabitDeletedTodayStaysOnYesterday() {
        val before = read { scoreOn(yesterday) }
        runBlocking { HabitRepo.delete("read") }
        assertFalse(read { habitsOn(today).any { it.id == "read" } })
        assertTrue(read { habitsOn(yesterday).any { it.id == "read" } })
        assertEquals("its log is kept", 20, runBlocking { HabitRepo.logVal(y, "read") })
        assertEquals(before, read { scoreOn(yesterday) })
        assertEquals("Check my data keeps it", 0, runBlocking { BackupRepo.check() })
        assertEquals(20, runBlocking { HabitRepo.logVal(y, "read") })
    }

    @Test fun aRoutinesWeekdaysChangedTodayKeepYesterday() {
        val wake = runBlocking { dao.routine("m-wake")!! }
        val before = read { routinesOn(yesterday).map { it.id } }
        assertTrue("m-wake" in before)
        val off = (0..6).filter { it != yesterday.dayOfWeek.value % 7 }.joinToString("|")
        runBlocking { RoutineRepo.save(wake.copy(days = off), emptyList()) }
        assertEquals(before, read { routinesOn(yesterday).map { it.id } })
    }

    @Test fun aRoutineAddedTodayIsNotMissedYesterday() {
        val before = read { scoreOn(yesterday) }
        runBlocking { dao.putRoutine(Routine("m-new", null, RoutineType.Routine, "Gym", "🏋️", "#fff", 0, null, 9, usualTime = 1100)) }
        assertFalse(read { routinesOn(yesterday).any { it.id == "m-new" } })
        assertEquals(before, read { scoreOn(yesterday) })
    }

    @Test fun aTaskMovedOrFinishedTodayStaysMissedYesterday() {
        val before = read { scoreOn(yesterday) }
        assertEquals("Pay rent is open on yesterday", 1, read { tasksAt(yesterday).count { it.id == "t1" } })
        runBlocking { TaskRepo.moveToTomorrow("t1") }
        assertEquals("moving it today doesn't take it off yesterday", before, read { scoreOn(yesterday) })
        runBlocking { TaskRepo.complete(listOf("t1")) }
        assertEquals("finishing it today doesn't either", before, read { scoreOn(yesterday) })
    }

    @Test fun onlyTheFirstChangeOfTheDayIsKeptForYesterday() {
        runBlocking { WaterRepo.setGoal(2000); WaterRepo.setGoal(2500) }
        assertEquals(1500, read { habitsAt(yesterday).first { it.id == WATER_ID }.goal })
        assertEquals(2500, read { water()!!.goal })
    }

    @Test fun fixYesterdayUsesYesterdaysGoal() {
        runBlocking {
            WaterRepo.setGoal(2000); HabitRepo.save(dao.habit("read")!!.copy(goal = 30))
            DayRepo.fixDay(y, 1500, mapOf("read" to false), emptyMap(), null)
            DayRepo.fixDay(y, 1500, mapOf("read" to true), emptyMap(), null)
        }
        assertEquals("done means yesterday's 20 pages, not today's 30", 20, runBlocking { HabitRepo.logVal(y, "read") })
    }

    @Test fun nothingIsKeptBeforeANewInstallsFirstDay() = runBlocking {
        SettingsRepo.store.historyFrom(routineDay())
        WaterRepo.setGoal(3000)
        assertTrue(dao.versionsOnce().isEmpty())
    }

    /** Days before you started (install, Erase everything) have nothing planned: "—", not 0 % (F-TOD-04 / F-DAT-03). */
    @Test fun daysBeforeYouStartedHaveNoScore() {
        runBlocking { SettingsRepo.store.historyFrom(today.toString()) }
        assertTrue("yesterday, before you started: no score", read { scoreOn(yesterday).pct == null })
        assertTrue("nothing planned then", read { habitsAt(yesterday).isEmpty() && allRoutinesAt(yesterday).isEmpty() })
        assertFalse("the habit page doesn't count it", read { habitPlannedOn(habits.value.first { it.id == "read" }, yesterday) })
        runBlocking { SettingsRepo.store.historyFrom("2000-01-01") }
        assertTrue("with an earlier start day it counts again", read { scoreOn(yesterday).pct != null })
    }
}
