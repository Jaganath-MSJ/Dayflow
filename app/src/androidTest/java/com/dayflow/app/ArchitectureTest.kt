package com.dayflow.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dayflow.app.data.*
import com.dayflow.app.ui.Vm
import com.dayflow.app.ui.nav.Route
import com.dayflow.app.ui.nav.UiSheet
import com.dayflow.app.ui.nav.saved
import com.dayflow.app.ui.todayPlan
import com.dayflow.app.widget.nextRoutine
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The architecture changes (docs/CODE_REVIEW.md A1–A8) as the running app sees them. */
@RunWith(AndroidJUnit4::class)
class ArchitectureTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dao get() = Repo.dao

    @Before fun reset() = runBlocking { Repo.init(ctx); Repo.resetAll(); Repo.settle() }

    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private fun vm(handle: SavedStateHandle = SavedStateHandle()): Vm { lateinit var v: Vm; onMain { v = Vm(ctx as Application, handle) }; return v }

    // ── A1, A6: user writes run app-wide; a failure is reported, not a crash ──
    @Test fun aFailedWriteIsReportedAndTheNextOneStillRuns() = runBlocking {
        val v = vm()
        val error = async { withTimeout(UI_WAIT_MS) { Repo.writeErrors.first() } }
        kotlinx.coroutines.yield()
        onMain { v.act { error("disk full") } }
        assertEquals("disk full", error.await().message)
        onMain { v.act { WaterRepo.addMl(250) } }
        withTimeout(UI_WAIT_MS) { while (WaterRepo.ml() < 250) kotlinx.coroutines.delay(20) }
    }

    // ── A2: the app installed the Android side effects; data/ only knows the interface ──
    @Test fun theAppSetsItsSideEffects() {
        assertNotSame(SideEffects.None, Repo.effects)
    }

    // ── A3: the Profile times move the built-in routines with them ──
    @Test fun changingTheWakeUpTimeMovesIWokeUp() = runBlocking {
        SettingsRepo.setWake("06:15"); SettingsRepo.setSleep("23:30")
        assertEquals(375, dao.routine("m-wake")!!.usualTime)
        assertEquals(1410, dao.routine("m-sleep")!!.usualTime)
    }

    // ── A4: the screen, the widget shortcut and the stats agree on today ──
    @Test fun theScreenAndTheWidgetPickTheSameNextRoutine() = runBlocking {
        val v = vm()
        withTimeout(UI_WAIT_MS) { while (v.routines.value.isEmpty()) kotlinx.coroutines.delay(20) }
        var fromScreen: String? = null; onMain { fromScreen = v.todayPlan().next?.id }
        assertEquals(nextRoutine()?.id, fromScreen)
        RoutineRepo.startRoutine("m-sleep")
        withTimeout(UI_WAIT_MS) { while (v.active.value?.momentId != "m-sleep") kotlinx.coroutines.delay(20) }
        onMain { fromScreen = v.todayPlan().next?.id }
        assertEquals("the running routine is next everywhere", "m-sleep", fromScreen)
        assertEquals("m-sleep", nextRoutine()?.id)
    }

    // ── A5: the back stack and the open sheet come back after the process is stopped ──
    @Test fun theBackStackAndSheetComeBackFromSavedState() {
        val first = vm()
        onMain {
            first.nav.selectTab(Route.Tab.Plan); first.nav.open(Route.TaskEdit(null, "2026-12-05"))
            first.uiSheet = UiSheet.Habit("walk")
        }
        // what the SavedStateHandle would hold after Android stopped the app
        val handle = SavedStateHandle(mapOf(
            "nav" to ArrayList(listOf(Route.Tab.Today, Route.Tab.Plan, Route.TaskEdit(null, "2026-12-05")).map { it.saved() }),
            "sheet" to UiSheet.Habit("walk").saved()))
        val again = vm(handle)
        assertEquals(first.nav.backStack.toList(), again.nav.backStack.toList())
        assertEquals(UiSheet.Habit("walk"), again.uiSheet)
    }

    @Test fun theViewModelKeepsItsSavedStateCurrent() = runBlocking {
        val handle = SavedStateHandle(); val v = vm(handle)
        onMain { v.nav.open(Route.Settings) }
        withTimeout(UI_WAIT_MS) { while (handle.get<ArrayList<String>>("nav")?.size != 2) kotlinx.coroutines.delay(20) }
        assertEquals(listOf(Route.Tab.Today.saved(), Route.Settings.saved()), handle.get<ArrayList<String>>("nav"))
    }

    // ── A8: Check my data runs its clean-up through the DAO ──
    @Test fun checkMyDataRemovesMissedStepsOfDeletedRuns() = runBlocking {
        dao.putMissed(RunMissed("gone-run", 0, "Keys"))
        assertTrue(BackupRepo.check() >= 1)
        assertTrue(dao.missedOnce().none { it.runId == "gone-run" })
    }
}
