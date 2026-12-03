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

/** Routines on Today (the shared model): finished today, paused, places, order; and the runner's checklist. */
@RunWith(AndroidJUnit4::class)
class RoutinesTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dao get() = Repo.dao

    @Before fun reset() = runBlocking { Repo.init(ctx); Repo.resetAll() }   // 4 routines, all on home

    /** The routines still to do on Today, in time order. */
    private suspend fun home() = DayRepo.todayPlan().openRoutines.map { it.id }

    @Test fun allRoutinesStartOnHomeInOrder() = runBlocking {
        assertEquals(listOf("m-wake", "m-office", "m-home", "m-sleep"), home())
    }

    @Test fun completedTodayIsHiddenUntilTomorrow() = runBlocking {
        RoutineRepo.startRoutine("m-office"); RoutineRepo.finishRoutine()
        assertFalse("hidden after completing today", "m-office" in home())
        // a run from yesterday doesn't hide it today
        dao.delRunsBefore("9999")
        dao.putRun(RoutineRun("r1", "m-office", java.time.LocalDate.parse(routineDay()).minusDays(1).toString(), nowMs(), 5, 5, ""))
        assertTrue("back the next day", "m-office" in home())
    }

    @Test fun completeAnywayAlsoCountsAsCompleted() = runBlocking {
        RoutineRepo.startRoutine("m-home")   // nothing ticked
        RoutineRepo.finishRoutine()
        assertFalse("m-home" in home())
    }

    @Test fun pausingARoutineHidesIt() = runBlocking {
        dao.putRoutine(dao.routine("m-wake")!!.copy(showOnHome = false))
        assertFalse("m-wake" in home())
        assertEquals("still listed in the Moments tab", 4, dao.routinesOnce().size)
    }

    @Test fun placesAreNeverOnToday() = runBlocking {
        dao.putRoutine(Routine("p1", null, RoutineType.Place, "Market", "🛒", "#F472B6", 0, null, 9, showOnHome = true, usualTime = 600))
        assertFalse("a place has no usual time on Today", "p1" in home())
    }

    @Test fun routineOrderIsSaved() = runBlocking {
        RoutineRepo.saveRoutineOrder(listOf("m-sleep", "m-wake", "m-office", "m-home"))
        assertEquals(listOf("m-sleep", "m-wake", "m-office", "m-home"), dao.routinesOnce().map { it.id })
        assertEquals("Today keeps time order", listOf("m-wake", "m-office", "m-home", "m-sleep"), home())
    }

    @Test fun checklistOrderIsSaved() = runBlocking {
        val items = dao.stepsOnce().filter { it.momentId == "m-wake" }.sortedBy { it.sortOrder }
        val reversed = items.reversed().map { it.id }
        RoutineRepo.saveItemOrder(reversed)
        assertEquals(reversed, dao.stepsOnce().filter { it.momentId == "m-wake" }.sortedBy { it.sortOrder }.map { it.id })
        assertEquals("other moments untouched", 5, dao.stepsOnce().count { it.momentId == "m-office" })
    }

    @Test fun optionalChecklistIsStoredAndDefaultsOff() = runBlocking {
        assertFalse(dao.routine("m-home")!!.optionalChecklist)
        dao.putRoutine(dao.routine("m-home")!!.copy(optionalChecklist = true))
        assertTrue(dao.routine("m-home")!!.optionalChecklist)
    }
}
