package com.dayflow.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dayflow.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Today's progress (water, habits, tasks, home routines), overdue tasks on Today, routine weekdays, routine day. */
@RunWith(AndroidJUnit4::class)
class ProgressTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dao get() = Repo.dao
    private val dw get() = com.dayflow.app.rules.dowOf(java.time.LocalDate.parse(today()))

    @Before fun reset() = runBlocking { Repo.init(ctx); Repo.resetAll() }   // water habit + 4 home routines
    private fun task(id: String, date: String? = null, repeat: Repeat = Repeat.None) =
        Task(id, id, TaskKind.Note, date, null, null, repeat, false, false, null, 0, 0)

    @Test fun freshInstallIsWaterPlusFourRoutines() = runBlocking {
        assertEquals(0, DayRepo.todayPlan().score.pct)
        WaterRepo.addMl(DEFAULT_WATER_GOAL_ML)                                     // water done = 1 of 5 items
        assertEquals(20, DayRepo.todayPlan().score.pct)
        RoutineRepo.startRoutine("m-wake"); RoutineRepo.finishRoutine()      // 2 of 5
        assertEquals(40, DayRepo.todayPlan().score.pct)
    }

    @Test fun nothingPlannedIsNull() = runBlocking {
        dao.habitsOnce().forEach { dao.delHabit(it.id) }; dao.routinesOnce().forEach { dao.delRoutine(it.id) }
        assertNull(DayRepo.todayPlan().score.pct)
    }

    @Test fun overdueTaskIsOnTodayAndCounted() = runBlocking {
        dao.putTask(task("late", dayFromToday(-2)))
        val t = dao.tasksOnce().single()
        assertTrue(TaskRepo.onToday(t, today(), dw))
        val plan = DayRepo.todayPlan(); val pct = plan.score.pct; val tasksLeft = plan.tasks.size
        assertEquals(1, tasksLeft); assertEquals(0, pct)    // 6 items, none done
        TaskRepo.completeTask("late")
        assertEquals("1 of 6 items", 16, DayRepo.todayPlan().score.pct)
        assertEquals(0, DayRepo.todayPlan().tasks.size)
    }

    @Test fun undatedOneOffCountsOnlyOnceDone() = runBlocking {
        WaterRepo.addMl(DEFAULT_WATER_GOAL_ML)
        dao.putTask(task("someday"))
        assertEquals("still 1 of 5 — the note isn't part of today's plan", 20, DayRepo.todayPlan().score.pct)
        TaskRepo.completeTask("someday")
        assertEquals("2 of 6", 33, DayRepo.todayPlan().score.pct)
    }

    @Test fun routineOffTodayIsHiddenAndNotCounted() = runBlocking {
        val notToday = ALL_DAYS.split("|").filter { it != routineDow().toString() }.joinToString("|")
        dao.putRoutine(dao.routine("m-office")!!.copy(days = notToday))
        val home = DayRepo.todayPlan().openRoutines.map { it.id }
        assertFalse("m-office" in home); assertEquals(3, home.size)
        WaterRepo.addMl(DEFAULT_WATER_GOAL_ML)
        assertEquals("water + 3 routines = 1 of 4", 25, DayRepo.todayPlan().score.pct)
    }

    @Test fun runIsDatedWithTheRoutineDay() = runBlocking {
        RoutineRepo.startRoutine("m-sleep"); RoutineRepo.finishRoutine()
        assertEquals(routineDay(), dao.runsOnce().first().date)
    }
}
