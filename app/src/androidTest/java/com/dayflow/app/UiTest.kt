package com.dayflow.app

import android.Manifest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.dayflow.app.data.Repo
import com.dayflow.app.data.HabitRepo
import com.dayflow.app.data.WaterRepo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UiTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain
        // POST_NOTIFICATIONS only exists on Android 13+; on Android 12 there is nothing to grant
        .outerRule(if (android.os.Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
            else org.junit.rules.TestRule { base, _ -> base })
        .around(compose)

    @Before fun reset() = runBlocking {
        Repo.init(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        Repo.resetAll(); WaterRepo.addMl(750)
    }

    private fun waitText(t: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitDesc(d: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithContentDescription(d, substring = true).fetchSemanticsNodes().isNotEmpty()
    }
    private fun tab(name: String) = compose.onAllNodesWithText(name).onLast().performClick()

    /** DB writes must be reflected on screen without any other UI interaction. */
    @Test fun addGlassUpdatesWaterAmount() {
        waitDesc("Add 250 ml")
        compose.onNodeWithContentDescription("Add 250 ml").performClick()
        compose.waitUntil(5_000) { runBlocking { WaterRepo.ml() } == 1000 }
        waitText("1 L")
    }

    @Test fun allTabsRender() {
        listOf("Plan" to "Add task", "Routines" to "In time order", "Progress" to "Sleep and work", "Today" to "Habits").forEach { (t, marker) ->
            tab(t); waitText(marker)
        }
    }

    /** Settings opens from the gear on Today; Back returns to Today. Its pages and the 1.0 settings open from it. */
    @Test fun settingsOpensFromTodayAndBackReturns() {
        compose.onNodeWithContentDescription("Open settings").performClick()
        waitText("Profile")
        compose.onNodeWithText("Water").performClick()
        waitText("Being rebuilt")
        compose.onNodeWithText("Open current settings").performClick()
        waitText("Current settings")
        androidx.test.espresso.Espresso.pressBack(); androidx.test.espresso.Espresso.pressBack()
        waitText("Profile")
        androidx.test.espresso.Espresso.pressBack()
        waitText("Up next")
    }

    /** Back from another tab goes to Today (not out of the app). */
    @Test fun backFromATabReturnsToToday() {
        tab("Progress"); waitText("Sleep and work")
        androidx.test.espresso.Espresso.pressBack()
        waitText("done today")
    }

    /** Add habit from Today: a count habit whose goal field can be cleared and retyped. */
    @Test fun addCountHabitFromToday() {
        compose.onNodeWithText("Add habit").performScrollTo().performClick()
        waitText("New habit")
        compose.onNodeWithContentDescription("Name").performTextInput("Pages")
        compose.onNodeWithText("Count").performClick()
        val goal = compose.onNodeWithContentDescription("Goal")
        goal.performTextClearance(); goal.performTextInput("5")
        androidx.test.espresso.Espresso.closeSoftKeyboard(); compose.waitForIdle()
        compose.onAllNodesWithText("Add habit").onLast().performScrollTo().performClick()
        compose.waitUntil(5_000) { runBlocking { com.dayflow.app.data.Repo.dao.habitsOnce().any { it.name == "Pages" } } }
        assertEquals(5, runBlocking { com.dayflow.app.data.Repo.dao.habitsOnce().first { it.name == "Pages" }.goal })
    }

    /** Plan: add a task for tomorrow, then open it from the list (read-only view with Edit). */
    @Test fun addTaskForTomorrowAndOpenIt() {
        tab("Plan"); waitText("Add task")
        compose.onNodeWithText("Add task").performClick(); waitText("New task")
        compose.onNodeWithContentDescription("Title").performTextInput("Dentist")
        androidx.test.espresso.Espresso.closeSoftKeyboard(); compose.waitForIdle()
        compose.onNodeWithText("Tomorrow").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5_000) { runBlocking { com.dayflow.app.data.Repo.dao.tasksOnce().any { it.title == "Dentist" } } }
        assertEquals(dstr(addDays(1)), runBlocking { com.dayflow.app.data.Repo.dao.tasksOnce().first { it.title == "Dentist" }.date })
        compose.onNodeWithText("Dentist").performClick()
        waitText("Mark done"); compose.onNodeWithText("Edit").assertExists()
    }

    /** Routines › Start opens the runner; Done with steps unticked asks first, then records the run. */
    @Test fun routineStartsAndFinishes() {
        tab("Routines"); waitText("Back home")
        compose.onAllNodesWithText("Start")[2].performClick()     // I woke up, Before office, Back home
        waitText("Finish later")
        compose.onNodeWithText("Done").performClick()
        waitText("Finish anyway")
        compose.onNodeWithText("Finish anyway").performClick()
        compose.waitUntil(5_000) { runBlocking { com.dayflow.app.data.Repo.dao.activeOnce() } == null }
        assertEquals(1, runBlocking { com.dayflow.app.data.Repo.dao.completedOn(com.dayflow.app.data.routineDay()) }.count { it == "m-home" })
    }

    /** Optional checklist: Done finishes straight away, no "Finish anyway?" step. */
    @Test fun optionalChecklistFinishesWithoutWarning() {
        runBlocking { com.dayflow.app.data.Repo.dao.putMoment(com.dayflow.app.data.Repo.dao.moment("m-home")!!.copy(optionalChecklist = true)) }
        tab("Routines"); waitText("Back home")
        compose.onAllNodesWithText("Start")[2].performClick()
        waitText("Checklist is optional")
        compose.onNodeWithText("Done").performClick()
        compose.waitUntil(5_000) { runBlocking { com.dayflow.app.data.Repo.dao.activeOnce() } == null }
        assertTrue(compose.onAllNodesWithText("Finish anyway").fetchSemanticsNodes().isEmpty())
    }
}
