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
import kotlinx.coroutines.launch
import java.util.Calendar

class Vm(app: Application) : AndroidViewModel(app) {
    /** Compose State backed by a DB flow: reading `.value` in a composable subscribes it to updates. */
    private fun <T> Flow<T>.asState(initial: T): State<T> {
        val s = mutableStateOf(initial)
        viewModelScope.launch { collect { s.value = it } }
        return s
    }
    val prefs = SettingsRepo.store.flow.asState(Prefs())
    val habits = HabitRepo.habits.asState(emptyList())
    val logs = HabitRepo.logs.asState(emptyList())
    val tasks = TaskRepo.tasks.asState(emptyList())
    val items = TaskRepo.items.asState(emptyList())
    val moments = RoutineRepo.moments.asState(emptyList())
    val mitems = RoutineRepo.mitems.asState(emptyList())
    val runs = RoutineRepo.runs.asState(emptyList())
    val sleeps = DayRepo.sleeps.asState(emptyList())
    val meds = MedicineRepo.meds.asState(emptyList())
    val medLogs = MedicineRepo.medLogs.asState(emptyList())
    val medTimes = MedicineRepo.medTimes.asState(emptyList())
    /** a medicine's dose times, "HH:mm", earliest first */
    fun timesOf(medId: String) = medTimes.value.filter { it.medId == medId }.map { it.time }
    /** the medicine editor's times field ("09:00|21:00") until the editor is rebuilt in phase 5 */
    var medTimesText by mutableStateOf("")
    val reviews = DayRepo.reviews.asState(emptyList())
    val views = DayRepo.views.asState(emptyList())
    val active = RoutineRepo.active.asState(null)
    val taskDone = TaskRepo.taskDone.asState(emptyList())
    val kinds = DayRepo.kinds.asState(emptyList())
    val kindChanges = DayRepo.kindChanges.asState(emptyList())
    val skips = DayRepo.skips.asState(emptyList())
    val edits = DayRepo.edits.asState(emptyList())
    /** (date, habitId) -> value; streak() calls logVal hundreds of times per row, so avoid a linear scan each time. */
    internal val logIndex by derivedStateOf { logs.value.associate { (it.date to it.habitId) to it.value } }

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
    /** The 1.0 sheet open in "Current settings" (medicine, confirm, weekly review) until phase 5 replaces it. */
    var sheet by mutableStateOf<String?>(null)
    var editId by mutableStateOf<String?>(null)
    var draft by mutableStateOf<Any?>(null)
    var confirmFn by mutableStateOf<(() -> Unit)?>(null)
    var review by mutableStateOf<Review?>(null)
    /** today's date, kept current while the app stays open (so "completed today" resets after midnight) */
    var day by mutableStateOf(today()); private set
    /** minutes since midnight, refreshed with [day]: time-based UI (Up next, greeting, the arc) recomposes on it */
    var minute by mutableStateOf(nowMin()); private set
    init { viewModelScope.launch { while (true) { kotlinx.coroutines.delay(30_000)
        today().let { if (it != day) day = it }; minute = nowMin() } } }

    fun run(block: suspend () -> Unit) = viewModelScope.launch { block() }
    fun say(m: String, undo: (() -> Unit)? = null) = toasts.show(m, undo)
    fun itemsOf(id: String) = items.value.filter { it.taskId == id }.sortedBy { it.sortOrder }
    fun mitemsOf(id: String) = mitems.value.filter { it.momentId == id }.sortedBy { it.sortOrder }
    fun moment(id: String?) = moments.value.find { it.id == id }

    /** Opens a 1.0 sheet ("med" for the medicine editor). */
    fun openSheet(kind: String, id: String? = null) {
        editId = id; sheet = kind
        draft = when (kind) {
            "med" -> id?.let { i -> meds.value.find { it.id == i } } ?: Medicine(uid(), "", "", 10, true, true, nowMs())
            else -> null
        }
        if (kind == "med") medTimesText = id?.let { timesOf(it).joinToString("|") } ?: "09:00"
    }
    fun closeSheet(@Suppress("UNUSED_PARAMETER") discard: Boolean = true) { sheet = null; draft = null; editId = null; confirmFn = null }
    fun saveDraft() = run {
        if (sheet == "med") { val d = draft as Medicine
            if (d.name.isBlank()) { say("Name required"); return@run }
            val raw = uncsv(medTimesText); val times = raw.mapNotNull { normTime(it) }.distinct().sorted()
            if (times.isEmpty() || times.size != raw.size) { say("Times must look like 09:00|21:00"); return@run }
            MedicineRepo.save(d, times); say("💊 Medicine saved") }
        Repo.touch(); closeSheet(discard = false)
    }
    fun deleteDraft() = run {
        if (sheet == "med") { MedicineRepo.delete((draft as Medicine).id); say("Medicine deleted") }
        Repo.touch(); closeSheet(discard = false)
    }
    /** Opens (or continues) a routine in the full-screen runner. */
    fun startMoment(id: String) = run { RoutineRepo.startMoment(id); runner = true }
}
