package com.dayflow.app.data

import android.content.Context
import com.dayflow.app.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar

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
    suspend fun kindSetup(): com.dayflow.app.rules.KindSetup {
        val p = SettingsRepo.current()
        return com.dayflow.app.rules.KindSetup(p.dayTypesOn, dao.kindsOnce().map { com.dayflow.app.rules.KindDef(it.id, it.newPaused) },
            p.usualWeek, dao.kindChangesOnce().associate { java.time.LocalDate.parse(it.date) to it.kindId })
    }
    /** Sets [days] days from [from] to [kind]; days that are usually that kind need no change (rules.setKind). */
    suspend fun setKind(from: java.time.LocalDate, days: Int, kind: String) {
        val before = kindSetup(); val after = com.dayflow.app.rules.setKind(before, from, days, kind)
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
                val m = dao.moment(id) ?: return@forEach
                val ts = calOf(day).timeInMillis + (m.usualTime ?: 720) * 60_000L   // finished "at its usual time"
                dao.putRun(MomentRun(uid(), id, day, ts, 0, 0, ""))
            }
        }
        if (kind != null) setKind(java.time.LocalDate.parse(day), 1, kind)
        dao.putEdit(DayEdit(day, nowMs())); Repo.touch()
    }

    /** The evening wrap-up was finished today ("Done for today"). */
    suspend fun wrapUp(day: String = routineDay()) { SettingsRepo.store.wrappedOn(day); Repo.touch() }
    /** (percent done today — null when nothing is planned, tasks left on Today, habits left). See [dayScore]. */
    suspend fun todayStats(): Triple<Int?, Int, Int> {
        val t = today(); val c = Calendar.getInstance(); val dw = dow(c)
        val hs = dao.habitsOnce(); val ts = dao.openTasksOnce()
        val logs = hs.associate { it.id to HabitRepo.logVal(t, it.id) }
        val score = dayScore(t, dw, true, hs, { logs[it] ?: 0 }, ts,
            dao.taskDoneOn(t).map { it.taskId }.toSet(),
            dao.momentsOnce(), dao.completedOn(t).toSet())
        return Triple(score.pct, ts.count { TaskRepo.onToday(it, t, dw) }, hs.count { onDays(it.days, dow(c)) && !HabitRepo.doneHabit(it, t) })
    }
    suspend fun nextReminder(): Pair<String, String>? {
        val nm = nowMin(); val t = today(); var best: Pair<Int, String>? = null
        WaterRepo.nextWater()?.let { if (it > nm) best = it to "💧 Water" }
        dao.habitsOnce().forEach { h ->
            if (h.id == "water" || h.time == null || !onDays(h.days, dow(nowCal())) || HabitRepo.doneHabit(h, t)) return@forEach
            val m = tmin(h.time) ?: return@forEach; if (m > nm && (best == null || m < best.first)) best = m to "${h.icon} ${h.name}"
        }
        dao.openTasksOnce().forEach { x ->
            if (x.done || x.time == null || !TaskRepo.dueToday(x)) return@forEach
            val m = tmin(x.time) ?: return@forEach; if (m > nm && (best == null || m < best.first)) best = m to "⏰ ${x.title}"
        }
        return best?.let { it.second to fmtMin(it.first) }
    }
    /** Re-opens repeating tasks completed on an earlier day. Runs on every start and reminder tick, so it must be idempotent. */
    suspend fun rollDay() {
        Repo.tx { rollTasks() }
        // keep SQLite's query plans good as tables grow (milliseconds, once a day; R8). Outside the transaction:
        // a raw query on another thread inside it would wait for the transaction to end
        runCatching { withContext(Dispatchers.IO) { Repo.db.openHelper.writableDatabase.query("PRAGMA optimize").use { it.moveToFirst() } } }
    }
    private suspend fun rollTasks() {
        // the app day: repeating tasks re-open when Today moves on (4 am), not at midnight (B1)
        val t = routineDay(); val dw = routineDow()
        // a repeating checklist's ticks clear each new day, done or not (yesterday's stay in task_done history)
        if (SettingsRepo.store.lastRollDay() != t) {
            dao.openTasksOnce().filter { it.kind == TaskKind.Checklist && it.repeat != Repeat.None && !it.done }.forEach { x ->
                dao.itemsOf(x.id).filter { it.done }.forEach { dao.putItem(it.copy(done = false)) }
            }
            SettingsRepo.store.lastRollDay(t)
        }
        dao.openTasksOnce().forEach { x ->
            val repeatsToday = x.repeat == Repeat.Daily || (x.repeat == Repeat.Weekdays && dw in 1..5)
            if (!repeatsToday) return@forEach
            val doneEarlier = x.done && (x.doneAt == null || routineDay(x.doneAt) != t)
            val missed = !x.done && x.date != null && x.date < t   // open from a past day: bring it forward
            if (doneEarlier || missed) dao.putTask(x.copy(done = false, doneAt = null, date = t))
            if (doneEarlier) dao.itemsOf(x.id).forEach { dao.putItem(it.copy(done = false)) }
        }
        // reminder bookkeeping keys are date-scoped; drop anything older than two days so the tables don't grow forever
        val cut = nowMs() - 2 * 86_400_000L
        dao.pruneNotified(cut); dao.pruneSnoozes(cut)
    }
}
