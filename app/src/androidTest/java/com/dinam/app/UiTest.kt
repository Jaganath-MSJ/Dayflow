package com.dinam.app

import android.Manifest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.dinam.app.data.Repo
import com.dinam.app.data.HabitRepo
import com.dinam.app.data.WaterRepo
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

    private fun waitText(t: String) = compose.waitUntil(UI_WAIT_MS) {
        compose.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitDesc(d: String) = compose.waitUntil(UI_WAIT_MS) {
        compose.onAllNodesWithContentDescription(d, substring = true).fetchSemanticsNodes().isNotEmpty()
    }
    private fun tab(name: String) = compose.onAllNodesWithText(name).onLast().performClick()
    // Back and hiding the keyboard through the activity, not Espresso: Espresso first waits for the window to have
    // focus, and on CI's slow emulator a system dialog ("… isn't responding") can hold it (Dec 2026)
    private fun back() { compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; compose.waitForIdle() }
    private fun hideKeyboard() {
        compose.runOnUiThread { val w = compose.activity.window
            androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).hide(androidx.core.view.WindowInsetsCompat.Type.ime()) }
        compose.waitForIdle()
    }

    /** DB writes must be reflected on screen without any other UI interaction. */
    @Test fun addGlassUpdatesWaterAmount() {
        waitDesc("Add 250 ml")
        compose.onNodeWithContentDescription("Add 250 ml").performClick()
        compose.waitUntil(UI_WAIT_MS) { runBlocking { WaterRepo.ml() } == 1000 }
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
        waitText("Your glass or bottle")   // the real Water settings page (Phase 5)
        back()
        waitText("Profile")
        back()
        waitText("Up next")
    }

    /** Back from another tab goes to Today (not out of the app). */
    @Test fun backFromATabReturnsToToday() {
        tab("Progress"); waitText("Sleep and work")
        back()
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
        hideKeyboard()
        compose.onAllNodesWithText("Add habit").onLast().performScrollTo().performClick()
        compose.waitUntil(UI_WAIT_MS) { runBlocking { com.dinam.app.data.Repo.dao.habitsOnce().any { it.name == "Pages" } } }
        assertEquals(5, runBlocking { com.dinam.app.data.Repo.dao.habitsOnce().first { it.name == "Pages" }.goal })
    }

    /** Plan: add a task for tomorrow, then open it from the list (read-only view with Edit). */
    @Test fun addTaskForTomorrowAndOpenIt() {
        tab("Plan"); waitText("Add task")
        compose.onNodeWithText("Add task").performClick(); waitText("New task")
        compose.onNodeWithContentDescription("Title").performTextInput("Dentist")
        hideKeyboard()
        compose.onNodeWithText("Tomorrow").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(UI_WAIT_MS) { runBlocking { com.dinam.app.data.Repo.dao.tasksOnce().any { it.title == "Dentist" } } }
        assertEquals(dayFromToday(1), runBlocking { com.dinam.app.data.Repo.dao.tasksOnce().first { it.title == "Dentist" }.date })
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
        compose.waitUntil(UI_WAIT_MS) { runBlocking { com.dinam.app.data.Repo.dao.activeOnce() } == null }
        assertEquals(1, runBlocking { com.dinam.app.data.Repo.dao.completedOn(com.dinam.app.data.routineDay()) }.count { it == "m-home" })
    }

    /** Optional checklist: Done finishes straight away, no "Finish anyway?" step. */
    @Test fun optionalChecklistFinishesWithoutWarning() {
        runBlocking { com.dinam.app.data.Repo.dao.putRoutine(com.dinam.app.data.Repo.dao.routine("m-home")!!.copy(optionalChecklist = true)) }
        tab("Routines"); waitText("Back home")
        compose.onAllNodesWithText("Start")[2].performClick()
        waitText("Checklist is optional")
        compose.onNodeWithText("Done").performClick()
        compose.waitUntil(UI_WAIT_MS) { runBlocking { com.dinam.app.data.Repo.dao.activeOnce() } == null }
        assertTrue(compose.onAllNodesWithText("Finish anyway").fetchSemanticsNodes().isEmpty())
    }
}
