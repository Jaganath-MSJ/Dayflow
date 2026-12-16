package com.dinam.app.ui

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dinam.app.*
import com.dinam.app.data.*
import com.dinam.app.ui.design.DfToastState
import com.dinam.app.ui.nav.Nav
import com.dinam.app.ui.nav.Route
import com.dinam.app.ui.nav.UiSheet
import com.dinam.app.ui.nav.backStackOf
import com.dinam.app.ui.nav.saved
import com.dinam.app.ui.nav.sheetOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/** Days of history the screens hold (streaks look back 370 days). */
const val HISTORY_DAYS = 400L
private const val NAV_KEY = "nav"; private const val SHEET_KEY = "sheet"

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)   // flatMapLatest
class Vm(app: Application, private val handle: androidx.lifecycle.SavedStateHandle) : AndroidViewModel(app) {
    /** Compose State backed by a DB flow: reading `.value` in a composable subscribes it to updates. */
    private fun <T> Flow<T>.asState(initial: T): State<T> {
        val s = mutableStateOf(initial)
        // a database that can't be opened shows the problem screen instead of crashing (A6)
        viewModelScope.launch { catch { Repo.reportProblem(it) }.collect { s.value = it } }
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
    /** The settings (theme, welcome) have loaded: the launch screen can go (P7). */
    var ready by mutableStateOf(false); private set
    init { viewModelScope.launch { runCatching { SettingsRepo.store.flow.first() }; ready = true } }
    /** The habits have been read once (until then [habits] is empty, not "no habits"). */
    var habitsLoaded by mutableStateOf(false); private set
    val habits = HabitRepo.habits.onEach { habitsLoaded = true }.asState(emptyList())
    val logs = windowed { Repo.dao.logsSince(it) }.asState(emptyList())
    /**
     * The tasks have been read once (until then [tasks] is empty, not "no tasks"). Declared before [tasks]: its loader
     * sets this, and with the data already cached it runs before later properties exist (a crash in testing).
     */
    var tasksLoaded by mutableStateOf(false); private set
    val tasks = kotlinx.coroutines.flow.combine(windowFrom, allTasks) { f, all -> f to all }
        .flatMapLatest { (f, all) -> if (all) Repo.dao.tasks() else Repo.dao.liveTasks(startMs(f)) }.onEach { tasksLoaded = true }.asState(emptyList())
    val items = kotlinx.coroutines.flow.combine(windowFrom, allTasks) { f, all -> f to all }
        .flatMapLatest { (f, all) -> if (all) Repo.dao.items() else Repo.dao.liveItems(startMs(f)) }.asState(emptyList())
    /** The first day with any history (Progress can go back to it), from the database rather than the window. */
    val firstDay = Repo.dao.firstDay().asState(null)
    val routines = RoutineRepo.routines.asState(emptyList())
    val steps = RoutineRepo.steps.asState(emptyList())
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

    /*
     * Worked out once and kept until what they're made from changes (P1, P3), not on every redraw or every minute
     * tick: the app day, the kind-of-day setup, streaks, habit page numbers and day scores.
     */
    /** The app day; read [minute] so it flips at 4 am, but only tells its readers when the day really changes. */
    internal val appDay by derivedStateOf(structuralEqualityPolicy()) { minute; java.time.LocalDate.parse(routineDay()) }
    internal val kindSetupNow by derivedStateOf(structuralEqualityPolicy()) {
        com.dinam.app.rules.KindSetup(prefs.value.dayTypesOn, kinds.value.map { com.dinam.app.rules.KindDef(it.id, it.newPaused) },
            prefs.value.usualWeek, kindChanges.value.associate { java.time.LocalDate.parse(it.date) to it.kindId })
    }
    /** Every habit's streak now, by id. */
    internal val streaks by derivedStateOf { habits.value.associate { it.id to computeStreak(it) } }
    /** Habit page numbers, by habit id; filled as pages are opened. */
    internal val statsMemo by derivedStateOf { appDay; kindSetupNow; habits.value; history; logIndex; prefs.value.historyFrom; HashMap<String, HabitStats>() }
    /** Day scores, by day; filled as days are shown, emptied when anything a score uses changes. */
    internal val scoreMemo by derivedStateOf {
        appDay; kindSetupNow; habits.value; logIndex; tasks.value; doneByDay; routines.value; runsByDay; skipsByDay; history
        prefs.value.historyFrom   // days before you started have no plan
        HashMap<java.time.LocalDate, DayScore>()
    }

    /**
     * Where the app is: tabs, pages and the runner. Survives rotation with the ViewModel, and Android stopping the
     * app in the background through the SavedStateHandle (A5).
     */
    val nav = Nav(backStackOf(handle.get<ArrayList<String>>(NAV_KEY)))
    /** Messages at the bottom of the screen, optionally with Undo. */
    val toasts = DfToastState()
    /** The 1.1.0 bottom sheet open now, if any. */
    var uiSheet by mutableStateOf<UiSheet?>(handle.get<String>(SHEET_KEY)?.let(::sheetOf))
    // keep the saved copies current: they're what comes back after the process is stopped (A5)
    init {
        viewModelScope.launch { snapshotFlow { ArrayList(nav.backStack.map { it.saved() }) }.collect { handle[NAV_KEY] = it } }
        viewModelScope.launch { snapshotFlow { uiSheet?.saved() }.collect { handle[SHEET_KEY] = it } }
    }

    /** Runs [action]; when it returns an undo, shows [message] with Undo. */
    fun undoable(message: String, action: suspend () -> (suspend () -> Unit)?) = act {
        val undo = action() ?: return@act
        say(message) { act { undo() } }
    }
    /** The full-screen routine runner is open. Setting it opens or closes the runner page. */
    var runner: Boolean
        get() = Route.Runner in nav.backStack
        set(v) { if (v) nav.open(Route.Runner) else nav.close(Route.Runner) }
    /** Minutes since midnight, refreshed every 30 s: time-based UI (Up next, greeting, the arc, the app day) recomposes on it. */
    var minute by mutableIntStateOf(nowMin()); private set
    /** The clock or time zone changed: the screens move to the new time at once, not at the next 30 s tick (TC-RUN-044). */
    private val timeChanged = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: android.content.Intent) {
            java.util.TimeZone.setDefault(null)   // read the new zone, not a cached one
            minute = nowMin(); viewModelScope.launch { Repo.touch() }   // widgets and reminders too
        }
    }
    init {
        androidx.core.content.ContextCompat.registerReceiver(getApplication(), timeChanged, android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_TIMEZONE_CHANGED); addAction(android.content.Intent.ACTION_TIME_CHANGED)
        }, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
    }
    override fun onCleared() { runCatching { getApplication<Application>().unregisterReceiver(timeChanged) } }
    // first run: the welcome screens (RELEASE_1.1.0 §2)
    init { viewModelScope.launch {
        // a failure is in Repo.problem (the database problem screen), not a crash (A6)
        if (runCatching { Repo.init(getApplication()) }.isFailure) return@launch
        // not again when Android brought the welcome back itself, with its Add medicine page on top (TC-WEL-023)
        if (!SettingsRepo.current().welcomeDone && Route.Welcome !in nav.backStack) nav.open(Route.Welcome)
    } }
    // a write that failed: say so instead of crashing or doing nothing (A6)
    init { viewModelScope.launch { Repo.writeErrors.collect { say(getApplication<Application>().getString(com.dinam.app.R.string.err_save)) } } }
    init { viewModelScope.launch { while (true) { kotlinx.coroutines.delay(30_000)
        minute = nowMin() } } }

    /**
     * Runs a user action. App-wide (Repo.writes), so a save finishes even if the screen closes or the activity is
     * finished (A1); a failure is logged and shown as "Couldn't save" (A6).
     */
    fun act(block: suspend () -> Unit) = Repo.writes.launch { block() }
    fun say(m: String, undo: (() -> Unit)? = null) = toasts.show(m, undo)
    // grouped once per change, not filtered and sorted per row on every redraw (P4)
    private val itemsByTask by derivedStateOf { items.value.groupBy { it.taskId }.mapValues { (_, l) -> l.sortedBy { it.sortOrder } } }
    private val stepsByRoutine by derivedStateOf { steps.value.groupBy { it.momentId }.mapValues { (_, l) -> l.sortedBy { it.sortOrder } } }
    fun itemsOf(id: String): List<TaskItem> = itemsByTask[id].orEmpty()
    fun stepsOf(id: String): List<RoutineStep> = stepsByRoutine[id].orEmpty()
    fun routine(id: String?) = routines.value.find { it.id == id }

    /** From the Today arc: a routine finished on [date] opens that run (its ticks editable); otherwise it starts. */
    fun openRoutine(id: String, date: java.time.LocalDate) {
        val run = runs.value.filter { it.momentId == id && it.date == date.toString() }.maxByOrNull { it.ts }
        if (run != null) nav.open(com.dinam.app.ui.nav.Route.RunDone(run.id)) else startRoutine(id)
    }
    /** Opens (or continues) a routine in the full-screen runner. */
    fun startRoutine(id: String) = act { RoutineRepo.startRoutine(id); runner = true }
}
