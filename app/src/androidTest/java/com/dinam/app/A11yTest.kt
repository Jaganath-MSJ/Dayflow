package com.dinam.app

import android.Manifest
import android.util.Log
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.dinam.app.data.*
import com.dinam.app.ui.Vm
import com.dinam.app.ui.nav.Route
import com.dinam.app.ui.nav.SettingsSection
import com.dinam.app.ui.nav.UiSheet
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * Phase 6 accessibility (ISS-27, ISS-28): opens every page, sheet and welcome step with realistic data and runs
 * Google's Accessibility Test Framework on each (labels, 48 dp touch targets, contrast). Collects every problem
 * before failing, so one run lists them all (logcat tag "A11Y").
 */
@RunWith(AndroidJUnit4::class)
class A11yTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain
        .outerRule(if (android.os.Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
            else org.junit.rules.TestRule { base, _ -> base })
        .around(compose)

    private val vm: Vm get() = ViewModelProvider(compose.activity)[Vm::class.java]
    private val problems = mutableListOf<String>()

    @Before fun seed() = runBlocking {
        Repo.init(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        Repo.resetAll(); TestData.legacySeed(); WaterRepo.addMl(750)
        val dao = Repo.dao; val t = today()
        dao.putTask(Task("t1", "Pay electricity bill", TaskKind.Note, t, "17:00", null, Repeat.None, true, false, null, nowMs(), 0))
        dao.putTask(Task("t2", "Packing list", TaskKind.Checklist, t, null, null, Repeat.None, false, false, null, nowMs(), 1))
        dao.putItem(TaskItem("i1", "t2", "Passport", true, 0)); dao.putItem(TaskItem("i2", "t2", "Charger", false, 1))
        TestData.putMed("med1", "Vitamin D", "09:00|21:00")
        DayTypesRepo.applyPreset("office")
        Repo.touch()
    }

    private fun idle() { compose.waitForIdle(); Thread.sleep(400); compose.waitForIdle() }

    /**
     * Runs the checks on what's on screen now; records problems instead of stopping. A touch-target result for an
     * element that is really 48 dp or more but partly scrolled out of view is ignored (the checker measures only the
     * visible part); a genuinely small target still fails.
     */
    private fun check(where: String) {
        idle()
        val msg = try { compose.onRoot(useUnmergedTree = true).tryPerformAccessibilityChecks(); null } catch (e: Throwable) { e.message ?: "$e" }
        val real = msg?.split(Regex("""(?=View with bounds:)""")).orEmpty().filter { it.startsWith("View with bounds:") }.filterNot(::clippedTarget)
        if (real.isEmpty()) { Log.i("A11Y", "ok $where"); return }
        val text = "$where:\n" + real.joinToString("\n")
        problems += text; text.chunked(3000).forEach { Log.w("A11Y", it) }
    }

    private fun clippedTarget(result: String): Boolean {
        if ("TouchTargetSizeCheck" !in result) return false
        val (l, t, r, b) = Regex("""\[(\d+),(\d+)\]\[(\d+),(\d+)\]""").find(result)?.destructured?.toList()?.map { it.toFloat() } ?: return false
        val min = 48 * compose.activity.resources.displayMetrics.density - 1
        return compose.onAllNodes(hasClickAction() or isToggleable() or isSelectable(), useUnmergedTree = true).fetchSemanticsNodes().any { n ->
            val v = n.boundsInWindow
            v.left <= l + 2 && v.top <= t + 2 && v.right >= r - 2 && v.bottom >= b - 2 && n.size.width >= min && n.size.height >= min
        }
    }

    private fun ui(f: Vm.() -> Unit) = compose.runOnUiThread { vm.f() }
    private fun page(r: Route, where: String) { ui { nav.open(r) }; check(where); ui { nav.back() } }
    private fun sheet(s: UiSheet, where: String) { ui { uiSheet = s }; check(where); ui { uiSheet = null } }

    @Test fun everyScreenPassesAccessibilityChecks() {
        compose.enableAccessibilityChecks()
        // loaded: Today's "n of m done today" sits at the top, so it shows on any screen size (CI's emulator is 320×640 dp;
        // lower sections like Habits aren't composed there until scrolled to)
        compose.waitUntil(UI_WAIT_MS) { compose.onAllNodesWithText("done today", substring = true).fetchSemanticsNodes().isNotEmpty() }

        Route.Tab.entries.forEach { t -> ui { nav.selectTab(t) }; check("tab ${t.name}") }
        // Progress has three views; the tab above shows Day. Week and Month too (TC-A11Y-002)
        ui { nav.selectTab(Route.Tab.Progress) }; idle()
        compose.onNodeWithText("Week", useUnmergedTree = true).performClick(); check("Progress › Week")
        compose.onNodeWithText("Month", useUnmergedTree = true).performClick(); check("Progress › Month")
        compose.onNodeWithText("Day", useUnmergedTree = true).performClick(); idle()
        ui { nav.selectTab(Route.Tab.Today) }

        page(Route.Settings, "Settings")
        SettingsSection.entries.forEach { page(Route.SettingsPage(it), "Settings › ${it.name}") }
        page(Route.Privacy, "Privacy"); page(Route.Licences, "Licences")
        page(Route.HabitPage("read"), "Habit page (count)"); page(Route.HabitPage("walk"), "Habit page (tick)")
        page(Route.HabitPage(WATER_ID), "Water page")
        page(Route.RoutineEdit("m-wake"), "Routine editor"); page(Route.RoutineEdit(null), "New routine")
        page(Route.TaskEdit("t2"), "Task editor (checklist)"); page(Route.TaskEdit(null), "New task")
        page(Route.MedEdit("med1"), "Medicine editor")
        page(Route.WrapUp, "Wrap-up")

        sheet(UiSheet.WaterAmount, "Water amount sheet")
        sheet(UiSheet.Kind(today()), "Kind of day sheet")
        sheet(UiSheet.Habit("read"), "Habit sheet"); sheet(UiSheet.Habit(null), "New habit sheet")
        sheet(UiSheet.TaskView("t2", canEdit = true), "Task view")
        sheet(UiSheet.FixYesterday, "Fix yesterday")
        sheet(UiSheet.KindEdit("office"), "Kind edit"); sheet(UiSheet.KindEdit(null), "New kind")
        sheet(UiSheet.KindPresets, "Kind presets")

        ui { startRoutine("m-wake") }; check("Runner"); ui { runner = false }

        // the welcome steps: walk forward with the main button
        ui { nav.open(Route.Welcome) }; check("Welcome 1")
        for (step in 2..6) {
            val next = compose.onAllNodes(hasClickAction() and (hasText("Next", substring = true) or hasText("Get started", substring = true)
                or hasText("Continue", substring = true) or hasText("Looks good", substring = true)))
            if (next.fetchSemanticsNodes().isEmpty()) {
                // step 2 needs an answer first; the last step has no Next at all
                val work = compose.onAllNodesWithText("Work", substring = true)
                if (work.fetchSemanticsNodes().isEmpty()) break
                work.onFirst().performClick(); idle()
            }
            val again = compose.onAllNodes(hasClickAction() and (hasText("Next", substring = true) or hasText("Get started", substring = true)
                or hasText("Continue", substring = true) or hasText("Looks good", substring = true)))
            if (again.fetchSemanticsNodes().isEmpty()) break
            again.onLast().performClick(); check("Welcome $step")
        }

        assertTrue("${problems.size} screens with accessibility problems:\n" + problems.joinToString("\n\n"), problems.isEmpty())
    }
}
