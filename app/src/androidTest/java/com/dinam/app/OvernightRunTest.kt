package com.dinam.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dinam.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

/** A routine still running at midnight is saved on the day it was started, with its ticks so far (6 Dec 2026). */
@RunWith(AndroidJUnit4::class)
class OvernightRunTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dao get() = Repo.dao
    private val day: LocalDate = LocalDate.now().minusDays(3)
    private fun at(d: LocalDate, h: Int, m: Int = 0) { val ms = d.atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(); AppClock.now = { ms } }
    private suspend fun steps(id: String) = dao.stepsOnce().filter { it.momentId == id }.sortedBy { it.sortOrder }
    private fun endOf(d: LocalDate) = d.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() - 1

    @Before fun reset() = runBlocking { Repo.init(ctx); Repo.resetAll(); Repo.settle() }
    @After fun clock() = TestClock.reset()

    @Test fun beforeMidnightItKeepsRunning() = runBlocking {
        at(day, 22, 0); RoutineRepo.startRoutine("m-home")
        at(day, 23, 59); DayRepo.rollDay()
        assertEquals("m-home", dao.activeOnce()?.momentId)
        assertTrue(dao.runsOnce().none { it.momentId == "m-home" })
    }

    @Test fun theDayRollOverSavesItOnItsOwnDayWithItsTicks() = runBlocking {
        val s = steps("m-home")
        at(day, 18, 40); RoutineRepo.startRoutine("m-home"); RoutineRepo.toggleStep(s[0].id); RoutineRepo.toggleStep(s[1].id)
        at(day.plusDays(1), 0, 5); DayRepo.rollDay()
        assertNull("the new day starts with nothing running", dao.activeOnce())
        val run = dao.runsOnce().single { it.momentId == "m-home" }
        assertEquals(day.toString(), run.date); assertEquals(endOf(day), run.ts)
        assertEquals(2, run.done); assertEquals(s.size, run.total)
        assertEquals(s.drop(2).map { it.text }, dao.missedOf(run.id).map { it.text })
    }

    /** Going to sleep too, but only the run: no sleep or quiet hours start from it. */
    @Test fun goingToSleepLeftOpenDoesNotStartSleep() = runBlocking {
        at(day, 23, 40); RoutineRepo.startRoutine("m-sleep")
        at(day.plusDays(1), 7, 0); DayRepo.rollDay()
        assertEquals(day.toString(), dao.runsOnce().single { it.momentId == "m-sleep" }.date)
        assertFalse(SettingsRepo.current().sleeping)
    }

    /** Done tapped after midnight on yesterday's runner: saved on yesterday, not today, and nothing else starts. */
    @Test fun finishingAfterMidnightSavesItOnItsOwnDay() = runBlocking {
        at(day, 23, 50); RoutineRepo.startRoutine("m-sleep")
        at(day.plusDays(1), 0, 10); RoutineRepo.finishRoutine()
        assertEquals(day.toString(), dao.runsOnce().single { it.momentId == "m-sleep" }.date)
        assertFalse(SettingsRepo.current().sleeping); assertNull(dao.activeOnce())
    }

    /** Starting another routine the next day doesn't throw yesterday's open one away. */
    @Test fun startingANewOneTheNextDayKeepsYesterdays() = runBlocking {
        at(day, 18, 40); RoutineRepo.startRoutine("m-home")
        at(day.plusDays(1), 6, 40); RoutineRepo.startRoutine("m-wake")
        assertEquals(day.toString(), dao.runsOnce().single { it.momentId == "m-home" }.date)
        assertEquals("m-wake", dao.activeOnce()?.momentId)
    }
}
