package com.dinam.app.data

import android.content.Context
import com.dinam.app.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The day as a whole: today's score, the next reminder, the weekly review, the daily roll-over. */
object DayRepo {
    private val dao get() = Repo.dao

    val sleeps get() = dao.sleeps()
    val kinds get() = dao.kinds()
    val kindChanges get() = dao.kindChanges()
    val skips get() = dao.skips()
    /** Plan history (History.kt). */
    val versions get() = dao.versions()
    val edits get() = dao.edits()

    /** Everything that decides a day's kind (settings + tables). */
    suspend fun kindSetup(): com.dinam.app.rules.KindSetup {
        val p = SettingsRepo.current()
        return com.dinam.app.rules.KindSetup(p.dayTypesOn, dao.kindsOnce().map { com.dinam.app.rules.KindDef(it.id, it.newPaused) },
            p.usualWeek, dao.kindChangesOnce().associate { java.time.LocalDate.parse(it.date) to it.kindId })
    }
    /** Sets [days] days from [from] to [kind]; days that are usually that kind need no change (rules.setKind). */
    suspend fun setKind(from: java.time.LocalDate, days: Int, kind: String) {
        val before = kindSetup(); val after = com.dinam.app.rules.setKind(before, from, days, kind)
        (before.changes.keys + after.changes.keys).forEach { d ->
            val k = after.changes[d]; if (k == null) dao.delKindChange(d.toString()) else dao.putKindChange(DayKindChange(d.toString(), k))
        }
        Repo.touch()
    }

    /**
     * Saves a fix of [day] (only yesterday can be fixed, rules.canEditDay): water in ml, habits and routines done or
     * not, optionally its kind of day. Marks the day edited. Tasks, sleep and work aren't changed.
     */
    suspend fun fixDay(day: String, waterMl: Int, habits: Map<String, Boolean>, routines: Map<String, Boolean>, kind: String?) = Repo.tx {
        HabitRepo.setLog(day, WATER_ID, waterMl.coerceIn(0, MAX_WATER_ML))
        val history = PlanHistory(dao.versionsOnce())
        habits.forEach { (id, on) ->
            // "done" means that day's goal, not today's (plan history)
            val h = history.habitOn(day, dao.habit(id), id) ?: return@forEach; val goal = if (h.type == HabitType.Count) h.goal else 1
            val v = HabitRepo.logVal(day, id)
            if (on && v < goal) HabitRepo.setLog(day, id, goal) else if (!on && v >= goal) HabitRepo.setLog(day, id, 0)
        }
        val runs = dao.runsOn(day)
        routines.forEach { (id, on) ->
            val mine = runs.filter { it.momentId == id }
            if (!on) mine.forEach { dao.delRun(it.id) }
            else if (mine.isEmpty()) {
                val m = dao.routine(id) ?: return@forEach
                val ts = startOfDayMs(day) + (m.usualTime ?: NOON) * 60_000L   // finished "at its usual time"
                dao.putRun(RoutineRun(uid(), id, day, ts, 0, 0, ""))
            }
        }
        if (kind != null) setKind(java.time.LocalDate.parse(day), 1, kind)
        dao.putEdit(DayEdit(day, nowMs())); Repo.touch()
    }

    /** The evening wrap-up was finished today ("Done for today"). */
    suspend fun wrapUp(day: String = routineDay()) { SettingsRepo.store.wrappedOn(day); Repo.touch() }
    /**
     * Today right now, read from the database: the shared model (rules.todayPlan) for the Today widget and its
     * shortcut. The app's screens build the same model from what they already hold (ui/DayModel.kt).
     */
    suspend fun todayPlan(): com.dinam.app.rules.TodayPlan {
        val d = routineDay(); val day = java.time.LocalDate.parse(d)
        val hs = dao.habitsOnce(); val logs = hs.associate { it.id to HabitRepo.logVal(d, it.id) }
        // one day only (R1): open tasks, and today's runs, skips and completions by their date index
        return com.dinam.app.rules.todayPlan(day, nowMin(), com.dinam.app.rules.kindOf(day, kindSetup()), hs, { logs[it] ?: 0 },
            dao.routinesOnce(), dao.runsOn(d).map { it.momentId }.toSet(), dao.skipsOn(d).map { it.momentId }.toSet(),
            dao.activeOnce()?.momentId, dao.openTasksOnce(), dao.taskDoneOn(d).map { it.taskId }.toSet())
    }
    /** Re-opens repeating tasks completed on an earlier day. Runs on every start and reminder tick, so it must be idempotent. */
    /** Returns whether anything changed (the screens and widgets are then refreshed, P6). */
    suspend fun rollDay(): Boolean {
        val closed = RoutineRepo.closeOvernightRun()   // a routine left running past midnight is saved on its day
        // "I woke up" never finished: 3 hours after the wake-up time the night is over (no sleep entry is made, the
        // wake time isn't known). Otherwise the wrap-up and Before bed stayed off the next evening too (F-PLN-02)
        val pp = SettingsRepo.current()
        if (pp.sleeping && (com.dinam.app.nowMs() >= com.dinam.app.notify.sleepQuietUntil(pp) + 3 * 3_600_000L ||
                dao.routinesOnce().none { it.mkey == "wake" })) SettingsRepo.store.sleeping(false, 0L)
        val (newDay, tasksChanged) = Repo.tx { rollTasks() }; val changed = tasksChanged || closed
        // keep SQLite's query plans good as tables grow (milliseconds, once a day; R8). Outside the transaction:
        // a raw query on another thread inside it would wait for the transaction to end
        if (newDay) runCatching { withContext(Dispatchers.IO) { Repo.db.openHelper.writableDatabase.query("PRAGMA optimize").use { it.moveToFirst() } } }
            .onFailure { com.dinam.app.logError("PRAGMA optimize", it) }
        if (changed) Repo.touch()
        return changed
    }
    /** (the app day moved on since the last roll, a task or checklist step was changed) */
    private suspend fun rollTasks(): Pair<Boolean, Boolean> {
        var changed = false
        // the app day: repeating tasks re-open when Today moves on (4 am), not at midnight (B1)
        val t = routineDay(); val dw = routineDow()
        // a repeating checklist's ticks clear each new day, done or not (yesterday's stay in task_done history)
        val newDay = SettingsRepo.store.lastRollDay() != t
        if (newDay) {
            dao.openTasksOnce().filter { it.kind == TaskKind.Checklist && it.repeat != Repeat.None && !it.done }.forEach { x ->
                dao.itemsOf(x.id).filter { it.done }.forEach { dao.putItem(it.copy(done = false)); changed = true }
            }
            SettingsRepo.store.lastRollDay(t)
        }
        dao.openTasksOnce().forEach { x ->
            val repeatsToday = x.repeat == Repeat.Daily || (x.repeat == Repeat.Weekdays && dw in 1..5)
            if (!repeatsToday) return@forEach
            val doneEarlier = x.done && (x.doneAt == null || routineDay(x.doneAt) != t)
            val missed = !x.done && x.date != null && x.date < t   // open from a past day: bring it forward
            if (doneEarlier || missed) { dao.putTask(x.copy(done = false, doneAt = null, date = t)); changed = true }
            if (doneEarlier) dao.itemsOf(x.id).forEach { dao.putItem(it.copy(done = false)) }
        }
        // reminder bookkeeping keys are date-scoped; drop anything older than two days so the tables don't grow forever
        val cut = nowMs() - 2 * 86_400_000L
        dao.pruneNotified(cut); dao.pruneSnoozes(cut)
        return newDay to changed
    }
}
