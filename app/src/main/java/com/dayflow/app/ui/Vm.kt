package com.dayflow.app.ui

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dayflow.app.*
import com.dayflow.app.data.*
import com.dayflow.app.ui.design.DfToastState
import com.dayflow.app.ui.nav.Nav
import com.dayflow.app.ui.nav.Route
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import java.util.Calendar

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
/** Days of history the screens hold (streaks look back 370 days). */
const val HISTORY_DAYS = 400L

class Vm(app: Application) : AndroidViewModel(app) {
    /** Compose State backed by a DB flow: reading `.value` in a composable subscribes it to updates. */
    private fun <T> Flow<T>.asState(initial: T): State<T> {
        val s = mutableStateOf(initial)
        viewModelScope.launch { collect { s.value = it } }
        return s
    }
    /*
     * History is held for a window, not for ever (docs/DB_OPTIMIZATION.md R5, R6): from [windowFrom] (400 days back,
     * enough for streaks and habit pages) or further when Progress is looked at further back. Tasks are the ones
     * still in play (open, repeating, or finished inside the window); every task only while Plan's Done list or
     * search needs them. Writes to a table re-run only its window, not its whole history.
     */
    private val windowFrom = kotlinx.coroutines.flow.MutableStateFlow(java.time.LocalDate.parse(routineDay()).minusDays(HISTORY_DAYS))
    private val allTasks = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** Progress or a habit page looks at [date]: make sure its history is loaded (a month more, so paging back is smooth). */
    fun needHistoryFrom(date: java.time.LocalDate) { if (date.isBefore(windowFrom.value)) windowFrom.value = date.minusDays(31) }
    /** Plan's Done list and search show every task, including ones finished long ago. */
    fun needAllTasks(on: Boolean) { if (allTasks.value != on) allTasks.value = on }
    private fun <T> windowed(q: (String) -> Flow<T>) = windowFrom.flatMapLatest { q(it.toString()) }
    private fun startMs(d: java.time.LocalDate) = d.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    val prefs = SettingsRepo.store.flow.asState(Prefs())
    val habits = HabitRepo.habits.asState(emptyList())
    val logs = windowed { Repo.dao.logsSince(it) }.asState(emptyList())
    val tasks = kotlinx.coroutines.flow.combine(windowFrom, allTasks) { f, all -> f to all }
        .flatMapLatest { (f, all) -> if (all) Repo.dao.tasks() else Repo.dao.liveTasks(startMs(f)) }.asState(emptyList())
    val items = kotlinx.coroutines.flow.combine(windowFrom, allTasks) { f, all -> f to all }
        .flatMapLatest { (f, all) -> if (all) Repo.dao.items() else Repo.dao.liveItems(startMs(f)) }.asState(emptyList())
    /** The first day with any history (Progress can go back to it), from the database rather than the window. */
    val firstDay = Repo.dao.firstDay().asState(null)
    val moments = RoutineRepo.moments.asState(emptyList())
    val mitems = RoutineRepo.mitems.asState(emptyList())
    val runs = windowed { Repo.dao.runsSince(it) }.asState(emptyList())
    val sleeps = windowed { Repo.dao.sleepsSince(it) }.asState(emptyList())
    val meds = MedicineRepo.meds.asState(emptyList())
    val medLogs = windowed { Repo.dao.medLogsSince(it) }.asState(emptyList())
    val medTimes = MedicineRepo.medTimes.asState(emptyList())
    /** a medicine's dose times, "HH:mm", earliest first */
    fun timesOf(medId: String) = medTimes.value.filter { it.medId == medId }.map { it.time }
    val active = RoutineRepo.active.asState(null)
    val taskDone = windowed { Repo.dao.taskDoneSince(it) }.asState(emptyList())
    val kinds = DayRepo.kinds.asState(emptyList())
    val kindChanges = DayRepo.kindChanges.asState(emptyList())
    val skips = DayRepo.skips.asState(emptyList())
    private val versions = windowed { Repo.dao.versionsSince(it) }.asState(emptyList())   // the window, like other history (B2)
    /** The plan as it was on past days (History.kt), rebuilt only when the history changes. */
    val history by androidx.compose.runtime.derivedStateOf { PlanHistory(versions.value) }
    val edits = DayRepo.edits.asState(emptyList())
    /** (date, habitId) -> value; streak() calls logVal hundreds of times per row, so avoid a linear scan each time. */
    internal val logIndex by derivedStateOf { logs.value.associate { (it.date to it.habitId) to it.value } }
    // grouped by day once (R3): screens look a day up instead of scanning every run, completion and skip
    internal val runsByDay by derivedStateOf { runs.value.groupBy { it.date } }
    internal val doneByDay by derivedStateOf { taskDone.value.groupBy { it.date } }
    internal val skipsByDay by derivedStateOf { skips.value.groupBy { it.date } }
    internal val medLogIndex by derivedStateOf { medLogs.value.associateBy { it.date to it.medId } }

    /** Where the app is: tabs, pages and the runner (survives rotation with the ViewModel). */
    val nav = Nav()
    /** Messages at the bottom of the screen, optionally with Undo. */
    val toasts = DfToastState()
    /** The 1.1.0 bottom sheet open now, if any. */
    var uiSheet by mutableStateOf<com.dayflow.app.ui.nav.UiSheet?>(null)

    /** Runs [action]; when it returns an undo, shows [message] with Undo. */
    fun undoable(message: String, action: suspend () -> (suspend () -> Unit)?) = run {
        val undo = action() ?: return@run
        say(message) { run { undo() } }
    }
    /** The full-screen routine runner is open. Setting it opens or closes the runner page. */
    var runner: Boolean
        get() = Route.Runner in nav.backStack
        set(v) { if (v) nav.open(Route.Runner) else nav.close(Route.Runner) }
    /** today's date, kept current while the app stays open (so "completed today" resets after midnight) */
    var day by mutableStateOf(today()); private set
    /** minutes since midnight, refreshed with [day]: time-based UI (Up next, greeting, the arc) recomposes on it */
    var minute by mutableStateOf(nowMin()); private set
    // first run: the welcome screens (RELEASE_1.1.0 §2)
    init { viewModelScope.launch { Repo.init(getApplication()); if (!SettingsRepo.current().welcomeDone) nav.open(Route.Welcome) } }
    init { viewModelScope.launch { while (true) { kotlinx.coroutines.delay(30_000)
        today().let { if (it != day) day = it }; minute = nowMin() } } }

    fun run(block: suspend () -> Unit) = viewModelScope.launch { block() }
    fun say(m: String, undo: (() -> Unit)? = null) = toasts.show(m, undo)
    fun itemsOf(id: String) = items.value.filter { it.taskId == id }.sortedBy { it.sortOrder }
    fun mitemsOf(id: String) = mitems.value.filter { it.momentId == id }.sortedBy { it.sortOrder }
    fun moment(id: String?) = moments.value.find { it.id == id }

    /** Opens (or continues) a routine in the full-screen runner. */
    fun startMoment(id: String) = run { RoutineRepo.startMoment(id); runner = true }
}
