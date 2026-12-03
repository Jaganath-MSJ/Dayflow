package com.dayflow.app.ui.nav

import androidx.compose.runtime.saveable.SaverScope
import com.dayflow.app.data.*
import com.dayflow.app.ui.MedicineDraftSaver
import com.dayflow.app.ui.TaskDraftSaver
import com.dayflow.app.ui.TimesDraftSaver
import com.dayflow.app.ui.nullable
import org.junit.Assert.*
import org.junit.Test

/** The back stack, the open sheet and editor drafts survive Android stopping the app (A5). */
class SavedTest {
    @Test fun everyRouteComesBackTheSame() {
        val all = Route.Tab.entries + SettingsSection.entries.map { Route.SettingsPage(it) } + listOf(
            Route.Settings, Route.Runner, Route.HabitPage("walk"), Route.RoutineEdit(null), Route.RoutineEdit("m-wake"),
            Route.TaskEdit(null), Route.TaskEdit(null, "2026-12-03"), Route.TaskEdit("t1"), Route.WrapUp,
            Route.MedEdit(null), Route.MedEdit("med1"), Route.Welcome, Route.Privacy, Route.Licences)
        all.forEach { assertEquals(it, routeOf(it.saved())) }
    }

    @Test fun everySheetComesBackTheSame() {
        listOf(UiSheet.WaterAmount, UiSheet.Kind("2026-12-03"), UiSheet.Habit(null), UiSheet.Habit("walk"),
            UiSheet.TaskView("t1", true), UiSheet.TaskView("t2", false), UiSheet.FixYesterday, UiSheet.KindEdit(null),
            UiSheet.KindEdit("office"), UiSheet.KindPresets).forEach { assertEquals(it, sheetOf(it.saved())) }
    }

    @Test fun aDamagedStackFallsBackToToday() {
        assertEquals(listOf(Route.Tab.Today), backStackOf(null))
        assertEquals(listOf(Route.Tab.Today), backStackOf(listOf("nonsense", "habit\u001Fwalk")))   // the bottom must be a tab
        assertEquals(listOf(Route.Tab.Today, Route.Tab.Plan, Route.TaskEdit("t1")),
            backStackOf(listOf("tab\u001FToday", "tab\u001FPlan", "tab\u001FGone", "task-edit\u001Ft1\u001F")))
    }

    private val scope = SaverScope { true }

    @Test fun draftsComeBackTheSame() {
        val t = Task("t1", "Pay rent", TaskKind.Checklist, "2026-12-03", "10:00", null, Repeat.None, true, false, null, 5L, 2)
        assertEquals(t, TaskDraftSaver.restore(with(TaskDraftSaver) { scope.save(t) }!!))
        val m = Medicine("m1", "Vitamin D", "1 tab", 10, true, false, 9L)
        val ms = MedicineDraftSaver.nullable()
        assertEquals(m, ms.restore(with(ms) { scope.save(m) }!!))
        assertNull("no draft yet", ms.restore(with(ms) { scope.save(null) }!!))
        val times = listOf("09:00", "21:00")
        assertEquals(times, TimesDraftSaver.restore(with(TimesDraftSaver) { scope.save(times) }!!))
    }
}
