package com.dinam.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dinam.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** A routine finished today opens again from the Today arc with its ticks, which can be corrected. */
@RunWith(AndroidJUnit4::class)
class RunDoneTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dao get() = Repo.dao

    @Before fun reset() = runBlocking { Repo.init(ctx); Repo.resetAll(); Repo.settle() }

    private suspend fun finishWith(ticks: Int): Pair<RoutineRun, List<RoutineStep>> {
        val steps = dao.stepsOnce().filter { it.momentId == "m-office" }.sortedBy { it.sortOrder }
        RoutineRepo.startRoutine("m-office")
        steps.take(ticks).forEach { RoutineRepo.toggleStep(it.id) }
        RoutineRepo.finishRoutine()
        return dao.runsOnce().first { it.momentId == "m-office" } to steps
    }

    @Test fun aFinishedRunComesBackWithItsTicks() = runBlocking {
        val (run, steps) = finishWith(2)
        assertTrue("needs 3+ steps", steps.size >= 3)
        assertEquals(steps.take(2).map { it.id }.toSet(), RoutineRepo.runTicks(run))
        assertNull("nothing started again", dao.activeOnce())
    }

    @Test fun correctingTicksUpdatesTheRunAndItsMissedSteps() = runBlocking {
        val (run, steps) = finishWith(1)
        val all = steps.map { it.id }.toSet()
        RoutineRepo.editRun(run.id, all)
        assertEquals(steps.size, dao.run(run.id)!!.done)
        assertTrue("nothing missed", dao.missedOf(run.id).isEmpty())
        assertEquals(all, RoutineRepo.runTicks(dao.run(run.id)!!))
        RoutineRepo.editRun(run.id, all - steps.last().id)
        assertEquals(listOf(steps.last().text), dao.missedOf(run.id).map { it.text })
        assertEquals("still one run", 1, dao.runsOnce().count { it.momentId == "m-office" })
    }
}
