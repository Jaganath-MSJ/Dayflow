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

/** Moments: home visibility (completed today / show-on-home switch), ordering, optional checklist. */
@RunWith(AndroidJUnit4::class)
class MomentsTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dao get() = Repo.dao

    @Before fun reset() = runBlocking { Repo.init(ctx); Repo.resetAll() }   // 4 routines, all on home

    private suspend fun home() = RoutineRepo.homeMoments(dao.momentsOnce(), dao.completedOn(com.dayflow.app.data.routineDay()).toSet()).map { it.id }

    @Test fun allRoutinesStartOnHomeInOrder() = runBlocking {
        assertEquals(listOf("m-wake", "m-office", "m-home", "m-sleep"), home())
    }

    @Test fun completedTodayIsHiddenUntilTomorrow() = runBlocking {
        RoutineRepo.startMoment("m-office"); RoutineRepo.finishMoment()
        assertFalse("hidden after completing today", "m-office" in home())
        // a run from yesterday doesn't hide it today
        dao.delRunsBefore("9999")
        dao.putRun(MomentRun("r1", "m-office", dstr(calOf(routineDay()).apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }), nowMs(), 5, 5, "", ""))
        assertTrue("back the next day", "m-office" in home())
    }

    @Test fun completeAnywayAlsoCountsAsCompleted() = runBlocking {
        RoutineRepo.startMoment("m-home")   // nothing ticked
        RoutineRepo.finishMoment()
        assertFalse("m-home" in home())
    }

    @Test fun showOnHomeSwitchHidesMoment() = runBlocking {
        dao.putMoment(dao.moment("m-wake")!!.copy(showOnHome = false))
        assertFalse("m-wake" in home())
        assertEquals("still listed in the Moments tab", 4, dao.momentsOnce().size)
    }

    @Test fun placeCanBeSwitchedOntoHome() = runBlocking {
        dao.putMoment(Moment("p1", null, MomentType.Place, "Market", "🛒", "#F472B6", "", 0, null, 9, showOnHome = false))
        assertFalse("p1" in home())
        dao.putMoment(dao.moment("p1")!!.copy(showOnHome = true))
        assertEquals("p1", home().last())
    }

    @Test fun momentOrderIsSaved() = runBlocking {
        RoutineRepo.saveMomentOrder(listOf("m-sleep", "m-wake", "m-office", "m-home"))
        assertEquals(listOf("m-sleep", "m-wake", "m-office", "m-home"), dao.momentsOnce().map { it.id })
        assertEquals(listOf("m-sleep", "m-wake", "m-office", "m-home"), home())
    }

    @Test fun checklistOrderIsSaved() = runBlocking {
        val items = dao.mitemsOnce().filter { it.momentId == "m-wake" }.sortedBy { it.sortOrder }
        val reversed = items.reversed().map { it.id }
        RoutineRepo.saveItemOrder(reversed)
        assertEquals(reversed, dao.mitemsOnce().filter { it.momentId == "m-wake" }.sortedBy { it.sortOrder }.map { it.id })
        assertEquals("other moments untouched", 5, dao.mitemsOnce().count { it.momentId == "m-office" })
    }

    @Test fun optionalChecklistIsStoredAndDefaultsOff() = runBlocking {
        assertFalse(dao.moment("m-home")!!.optionalChecklist)
        dao.putMoment(dao.moment("m-home")!!.copy(optionalChecklist = true))
        assertTrue(dao.moment("m-home")!!.optionalChecklist)
    }
}
