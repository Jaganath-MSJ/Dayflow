package com.dinam.app.ui.nav

import androidx.annotation.StringRes
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.dinam.app.R
import com.dinam.app.ui.design.Hue
import com.dinam.app.ui.icons.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person

/** Every place the app can show. Kept in [Nav]'s back stack (Navigation 3: the back stack is a plain list). */
sealed interface Route {
    /** One of the four bottom tabs. */
    enum class Tab(@StringRes val label: Int, val icon: ImageVector) : Route {
        Today(R.string.tab_today, Icons.Filled.WbSunny),
        Plan(R.string.tab_plan, Icons.Filled.Checklist),
        Routines(R.string.tab_routines, Icons.Filled.Bolt),
        Progress(R.string.tab_progress, Icons.Filled.Insights),
    }
    data object Settings : Route
    data class SettingsPage(val page: SettingsSection) : Route
    /** The full-screen routine runner. */
    data object Runner : Route
    /** A routine finished today, opened again from the Today arc: the runner's page, its ticks editable. */
    data class RunDone(val runId: String) : Route
    /** A habit's page: streaks, weekly chart, last 14 days. */
    data class HabitPage(val id: String) : Route
    /** New (id null) or edit routine or place. */
    data class RoutineEdit(val id: String?) : Route
    /** New (id null; [date] pre-sets it) or edit task. */
    data class TaskEdit(val id: String?, val date: String? = null) : Route
    /** The evening wrap-up. */
    data object WrapUp : Route
    /** New (id null) or edit medicine. */
    data class MedEdit(val id: String?) : Route
    /** The welcome screens (first run, or Settings › Show the welcome screens again). */
    data object Welcome : Route
    data object Privacy : Route
    data object Licences : Route
}

/** A bottom sheet open over the current page (one at a time). */
sealed interface UiSheet {
    data object WaterAmount : UiSheet
    /** Choose the kind of [date] (yyyy-MM-dd). */
    data class Kind(val date: String) : UiSheet
    /** New ([id] null) or edit habit. */
    data class Habit(val id: String?) : UiSheet
    /** A task, read only; checklists tick here. [canEdit] only when opened from Plan. */
    data class TaskView(val id: String, val canEdit: Boolean) : UiSheet
    /** Fix yesterday (Progress). */
    data object FixYesterday : UiSheet
    /** Add ([id] null) or edit a kind of day. */
    data class KindEdit(val id: String?) : UiSheet
    /** Start again from a suggested list of kinds of day. */
    data object KindPresets : UiSheet
}

/** Settings pages, in the order of RELEASE_1.1.0 §14. */
enum class SettingsSection(@StringRes val title: Int, @StringRes val sub: Int, val icon: ImageVector, val hue: Color) {
    Profile(R.string.settings_profile, R.string.settings_profile_sub, Icons.Filled.Person, Hue.violet),
    Reminders(R.string.settings_reminders, R.string.settings_reminders_sub, Icons.Filled.Notifications, Hue.amber),
    DayTypes(R.string.settings_day_types, R.string.settings_day_types_sub, Icons.Filled.CalendarMonth, Hue.blue),
    MorningEvening(R.string.settings_morning_evening, R.string.settings_morning_evening_sub, Icons.Filled.WbSunny, Hue.pink),
    Water(R.string.settings_water, R.string.settings_water_sub, Icons.Filled.WaterDrop, Hue.teal),
    Medicine(R.string.settings_medicine, R.string.settings_medicine_sub, Icons.Filled.Medication, Hue.red),
    Look(R.string.settings_look, R.string.settings_look_sub, Icons.Filled.Palette, Hue.green),
    Backup(R.string.settings_backup, R.string.settings_backup_sub, Icons.Filled.SaveAlt, Hue.slate),
    About(R.string.settings_about, R.string.settings_about_sub, Icons.Filled.Info, Hue.slate),
}

/**
 * The app's back stack. The bottom of the stack is always Today; another tab sits above it, so Back from Plan
 * returns to Today and Back from Today leaves the app. Pages (Settings, the runner…) are pushed on top.
 */
class Nav(start: List<Route> = listOf(Route.Tab.Today)) {
    val backStack = mutableStateListOf<Route>().apply { addAll(start) }
    val top: Route get() = backStack.last()
    /** The tab the bottom bar highlights. */
    val tab: Route.Tab get() = backStack.filterIsInstance<Route.Tab>().last()

    // Switching tabs keeps the welcome screens if they're open (TC-SHC-011: "Add a task" on a new install used to
    // clear the welcome away)
    fun selectTab(t: Route.Tab) {
        val welcome = Route.Welcome in backStack
        backStack.clear(); backStack.add(Route.Tab.Today)
        if (t != Route.Tab.Today) backStack.add(t)
        if (welcome) backStack.add(Route.Welcome)
    }
    fun open(r: Route) { if (top != r) backStack.add(r) }
    /**
     * For pages a shortcut, widget or notification opens: under the welcome screens while they're open, so the
     * welcome still comes first and the page is there when it's finished (TC-SHC-011). The welcome's own pages
     * (adding a medicine) use [open] and go on top.
     */
    fun openFromOutside(r: Route) {
        fromOutside = r
        if (top == Route.Welcome && r != Route.Welcome) { if (r !in backStack) backStack.add(backStack.lastIndex, r) }
        else open(r)
    }
    /** The last page [openFromOutside] opened: the welcome may have been pushed on top of it after (it waits for the data). */
    private var fromOutside: Route? = null
    /** The welcome is done: Today, plus the page a shortcut asked for meanwhile, if it's still there underneath. */
    fun welcomeFinished() {
        val keep = fromOutside?.takeIf { it in backStack.takeWhile { r -> r != Route.Welcome } }
        close(Route.Welcome); selectTab(Route.Tab.Today)
        keep?.let { open(it) }; fromOutside = null
    }
    /** Pops one page; false when already at the bottom (the system then closes the app). */
    fun back(): Boolean = if (backStack.size > 1) { backStack.removeAt(backStack.lastIndex); closedAt = System.nanoTime(); true } else false
    fun close(r: Route) { if (backStack.remove(r)) closedAt = System.nanoTime() }
    private var closedAt = 0L
    /**
     * A page closed less than half a second ago. The tab bar comes back at once under a closing page, so a quick
     * second tap meant for the page (Done for today) landed on a tab (TC-WRP-013); the bar ignores taps meanwhile.
     */
    fun justClosed(): Boolean = System.nanoTime() - closedAt < 500_000_000L
}
