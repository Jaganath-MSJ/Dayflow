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
    private val dw get() = dow(java.util.Calendar.getInstance())

    @Before fun reset() = runBlocking { Repo.init(ctx); Repo.resetAll() }   // water habit + 4 home routines
    private fun task(id: String, date: String? = null, repeat: String = "none") =
        Task(id, id, "note", date, null, null, repeat, false, false, null, 0, 0)

    @Test fun freshInstallIsWaterPlusFourRoutines() = runBlocking {
        assertEquals(0, Repo.todayStats().first)
        Repo.addWater(8)                                     // water done = 1 of 5 items
        assertEquals(20, Repo.todayStats().first)
        Repo.startMoment("m-wake"); Repo.finishMoment()      // 2 of 5
        assertEquals(40, Repo.todayStats().first)
    }

    @Test fun nothingPlannedIsNull() = runBlocking {
        dao.habitsOnce().forEach { dao.delHabit(it.id) }; dao.momentsOnce().forEach { dao.delMoment(it.id) }
        assertNull(Repo.todayStats().first)
    }

    @Test fun overdueTaskIsOnTodayAndCounted() = runBlocking {
        dao.putTask(task("late", dstr(addDays(-2))))
        val t = dao.tasksOnce().single()
        assertTrue(Repo.onToday(t, today(), dw))
        val (pct, tasksLeft, _) = Repo.todayStats()
        assertEquals(1, tasksLeft); assertEquals(0, pct)    // 6 items, none done
        Repo.completeTask("late")
        assertEquals("1 of 6 items", 16, Repo.todayStats().first)
        assertEquals(0, Repo.todayStats().second)
    }

    @Test fun undatedOneOffCountsOnlyOnceDone() = runBlocking {
        Repo.addWater(8)
        dao.putTask(task("someday"))
        assertEquals("still 1 of 5 — the note isn't part of today's plan", 20, Repo.todayStats().first)
        Repo.completeTask("someday")
        assertEquals("2 of 6", 33, Repo.todayStats().first)
    }

    @Test fun routineOffTodayIsHiddenAndNotCounted() = runBlocking {
        val notToday = ALL_DAYS.split("|").filter { it != routineDow().toString() }.joinToString("|")
        dao.putMoment(dao.moment("m-office")!!.copy(days = notToday))
        val home = Repo.homeMoments(dao.momentsOnce(), dao.completedOn(routineDay()).toSet()).map { it.id }
        assertFalse("m-office" in home); assertEquals(3, home.size)
        Repo.addWater(8)
        assertEquals("water + 3 routines = 1 of 4", 25, Repo.todayStats().first)
    }

    @Test fun runIsDatedWithTheRoutineDay() = runBlocking {
        Repo.startMoment("m-sleep"); Repo.finishMoment()
        assertEquals(routineDay(), dao.runsOnce().first().date)
    }
}
