package com.dayflow.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dayflow.app.data.*
import com.dayflow.app.widget.nextRoutine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Between midnight and 4 am it's still the evening before (the app day): Today, the widget and "Plan tomorrow". */
@RunWith(AndroidJUnit4::class)
class NightTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dao get() = Repo.dao
    private val evening = LocalDate.now().minusDays(1)

    /** The app clock at [time] on the night after [evening]. */
    private fun at(time: LocalTime) { val ms = evening.plusDays(1).atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(); AppClock.now = { ms } }

    @Before fun reset() = runBlocking { Repo.init(ctx); Repo.resetAll(); Repo.settle() }
    @After fun realClock() { AppClock.now = { System.currentTimeMillis() } }

    @Test fun at1amTodayIsStillTheEvening() = runBlocking {
        at(LocalTime.of(1, 0))
        assertEquals(evening.toString(), routineDay())
        // the evening's routines are done except Going to sleep: it is next, on the widget's shortcut too
        listOf("m-wake", "m-office", "m-home").forEach { dao.putRun(RoutineRun("r-$it", it, evening.toString(), nowMs(), 5, 5, "")) }
        assertEquals("m-sleep", DayRepo.todayPlan().next?.id)
        assertEquals("m-sleep", nextRoutine()?.id)
    }

    @Test fun at1amTheEveningsTasksAreStillOnToday() = runBlocking {
        at(LocalTime.of(1, 0))
        dao.putTask(Task("t", "Pay rent", TaskKind.Note, evening.toString(), "21:00", null, Repeat.None, false, false, null, nowMs(), 0))
        val plan = DayRepo.todayPlan()
        assertEquals(listOf("t"), plan.dueToday.map { it.id }); assertTrue("not overdue yet", plan.overdue.isEmpty())
    }

    @Test fun at4amANewDayStarts() = runBlocking {
        at(LocalTime.of(4, 0))
        assertEquals(evening.plusDays(1).toString(), routineDay())
        dao.putTask(Task("t", "Pay rent", TaskKind.Note, evening.toString(), "21:00", null, Repeat.None, false, false, null, nowMs(), 0))
        assertEquals("yesterday's task is now overdue", listOf("t"), DayRepo.todayPlan().overdue.map { it.id })
    }

    @Test fun planTomorrowAt1amIsForTheComingDay() = runBlocking {
        at(LocalTime.of(1, 0))
        TaskRepo.saveTomorrowPlan(listOf("  Call the bank ", "", "Buy milk"))
        val ts = dao.tasksOnce().filter { it.title in setOf("Call the bank", "Buy milk") }
        assertEquals("blank lines dropped, text trimmed", 2, ts.size)
        assertTrue("dated the day after the evening, which is the calendar today", ts.all { it.date == evening.plusDays(1).toString() })
        assertEquals("kept in the order typed", listOf("Call the bank", "Buy milk"), ts.sortedBy { it.sortOrder }.map { it.title })
    }

    @Test fun planTomorrowInTheEveningIsForTheNextDay() = runBlocking {
        AppClock.now = { evening.atTime(21, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
        TaskRepo.saveTomorrowPlan(listOf("Gym"))
        assertEquals(evening.plusDays(1).toString(), dao.tasksOnce().single { it.title == "Gym" }.date)
    }
}
