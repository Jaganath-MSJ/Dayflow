package com.dayflow.app

import android.Manifest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.dayflow.app.data.*
import com.dayflow.app.ui.Vm
import com.dayflow.app.ui.nav.Route
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.time.LocalDate

/** Phase 6: the main flows, driven through the screens: welcome, fix yesterday, kind of day, wrap-up. */
@RunWith(AndroidJUnit4::class)
class FlowsTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain
        .outerRule(if (android.os.Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
            else org.junit.rules.TestRule { base, _ -> base })
        .around(compose)

    private val vm: Vm get() = ViewModelProvider(compose.activity)[Vm::class.java]
    private val dao get() = Repo.dao

    @Before fun reset() = runBlocking {
        Repo.init(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        Repo.resetAll()
        dao.putHabit(Habit("stretch", "Stretch", "✨", "#fff", HabitType.Tick, 1, "", ALL_DAYS, null, false, 1))
        Repo.touch()
    }

    private fun waitText(t: String, ms: Long = UI_WAIT_MS) = compose.waitUntil(ms) {
        compose.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    }
    private fun waitDesc(d: String) = compose.waitUntil(UI_WAIT_MS) {
        compose.onAllNodesWithContentDescription(d, substring = true).fetchSemanticsNodes().isNotEmpty()
    }
    private fun click(t: String) {
        waitText(t); val n = compose.onAllNodesWithText(t, substring = true).onFirst()
        runCatching { n.performScrollTo() }   // only when it's inside a scrolling list
        n.performClick()
    }
    private fun tab(name: String) = compose.onAllNodesWithText(name).onLast().performClick()

    @Test fun welcomeFlowAppliesThePlan() {
        runBlocking { SettingsRepo.store.welcome(false, emptyList()) }   // the test runner marks it done
        compose.runOnUiThread { vm.nav.open(Route.Welcome) }
        click("Get started")
        click("Study"); click("Continue")          // what fills your days → starting plan
        waitText("Your starting plan"); click("Continue")
        waitText("Your day"); click("Continue")
        waitText("Reminders"); click("Not now")
        compose.waitUntil(UI_WAIT_MS) { runBlocking { SettingsRepo.current().welcomeDone } }
        waitText("Up next")
        runBlocking {
            val keys = dao.routinesOnce().mapNotNull { it.mkey }.toSet()
            assertTrue("college and back from the Study plan: $keys", keys.containsAll(setOf("wake", "college", "back", "sleep")))
            assertFalse("unused Before office sample removed", "office" in keys)
            assertEquals(listOf("study"), SettingsRepo.current().welcomeAnswers)
            assertTrue(dao.habitsOnce().any { it.name == "Study" })
        }
    }

    @Test fun fixYesterdayTicksAHabit() {
        val y = LocalDate.parse(routineDay()).minusDays(1).toString()
        tab("Progress"); waitText("Day")
        compose.onNodeWithContentDescription("Earlier").performClick()
        click("Edit")
        waitText("Fix yesterday")
        compose.onNodeWithContentDescription("Stretch done").performClick()
        click("Save")
        compose.waitUntil(UI_WAIT_MS) { runBlocking { HabitRepo.logVal(y, "stretch") } == 1 }
        waitText("Edited")
    }

    @Test fun changeTodaysKindOfDay() {
        runBlocking { DayTypesRepo.applyPreset("office") }
        val today = LocalDate.parse(routineDay())
        val usual = runBlocking { kindOfDay(today) }
        val other = if (usual == "holiday") "home" else "holiday"
        val otherName = if (other == "holiday") "Holiday" else "Home"
        waitDesc(" day")
        compose.onAllNodesWithContentDescription(" day", substring = true).onFirst().performClick()
        waitText("What kind of day is today?")
        click(otherName); click("Save")
        compose.waitUntil(UI_WAIT_MS) { runBlocking { kindOfDay(today) } == other }
        waitDesc("$otherName day")
    }

    @Test fun wrapUpMarksTheDayWrapped() {
        runBlocking { dao.putTask(Task("t1", "Pay rent", TaskKind.Note, routineDay(), null, null, Repeat.None, false, false, null, nowMs(), 0)) }
        compose.runOnUiThread { vm.nav.open(Route.WrapUp) }
        waitText("Still open"); waitText("Pay rent")
        click("Tomorrow")                                // move the open task to tomorrow
        compose.waitUntil(UI_WAIT_MS) { runBlocking { dao.tasksOnce().single().date } == LocalDate.parse(routineDay()).plusDays(1).toString() }
        click("Done for today")
        compose.waitUntil(UI_WAIT_MS) { runBlocking { SettingsRepo.current().wrappedOn } == routineDay() }
    }

    private suspend fun kindOfDay(d: LocalDate) = com.dayflow.app.rules.kindOf(d, DayRepo.kindSetup())
}
