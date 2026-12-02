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
    suspend fun fixDay(day: String, waterMl: Int, habits: Map<String, Boolean>, routines: Map<String, Boolean>, kind: String?) {
        HabitRepo.setLog(day, WATER_ID, waterMl.coerceIn(0, MAX_WATER_ML))
        val history = PlanHistory(dao.versionsOnce())
        habits.forEach { (id, on) ->
            // "done" means that day's goal, not today's (plan history)
            val h = history.habitOn(day, dao.habit(id), id) ?: return@forEach; val goal = if (h.type == HabitType.Count) h.goal else 1
            val v = HabitRepo.logVal(day, id)
            if (on && v < goal) HabitRepo.setLog(day, id, goal) else if (!on && v >= goal) HabitRepo.setLog(day, id, 0)
        }
        val runs = dao.runsOnce().filter { it.date == day }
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
    val reviews get() = dao.reviews()
    val views get() = dao.views()
    /** (percent done today — null when nothing is planned, tasks left on Today, habits left). See [dayScore]. */
    suspend fun todayStats(): Triple<Int?, Int, Int> {
        val t = today(); val c = Calendar.getInstance(); val dw = dow(c)
        val hs = dao.habitsOnce(); val ts = dao.tasksOnce()
        val logs = hs.associate { it.id to HabitRepo.logVal(t, it.id) }
        val score = dayScore(t, dw, true, hs, { logs[it] ?: 0 }, ts,
            dao.taskDoneOnce().filter { it.date == t }.map { it.taskId }.toSet(),
            dao.momentsOnce(), dao.completedOn(t).toSet())
        return Triple(score.pct, ts.count { TaskRepo.onToday(it, t, dw) }, hs.count { HabitRepo.scheduled(it, c) && !HabitRepo.doneHabit(it, t) })
    }
    suspend fun nextReminder(): Pair<String, String>? {
        val nm = nowMin(); val t = today(); var best: Pair<Int, String>? = null
        WaterRepo.nextWater()?.let { if (it > nm) best = it to "💧 Water" }
        dao.habitsOnce().forEach { h ->
            if (h.id == "water" || h.time == null || !HabitRepo.scheduled(h, Calendar.getInstance()) || HabitRepo.doneHabit(h, t)) return@forEach
            val m = tmin(h.time) ?: return@forEach; if (m > nm && (best == null || m < best.first)) best = m to "${h.icon} ${h.name}"
        }
        dao.tasksOnce().forEach { x ->
            if (x.done || x.time == null || !TaskRepo.dueToday(x)) return@forEach
            val m = tmin(x.time) ?: return@forEach; if (m > nm && (best == null || m < best.first)) best = m to "⏰ ${x.title}"
        }
        return best?.let { it.second to fmtMin(it.first) }
    }
    suspend fun generateReview(): Review {
        val ds = last7(); var done = 0; var total = 0; var best = 0; var wsum = 0; var runs = 0
        val hs = dao.habitsOnce(); val rs = dao.runsOnce()
        hs.forEach { h -> best = maxOf(best, HabitRepo.streak(h))
            ds.forEach { d -> if (HabitRepo.scheduled(h, calOf(d))) { total++; if (HabitRepo.doneHabit(h, d)) done++ } } }
        ds.forEach { d -> wsum += HabitRepo.logVal(d, "water"); runs += rs.count { it.date == d } }
        val td = dao.taskDoneOnce().count { it.date in ds }   // history, so repeating tasks count every day
        val sl = dao.sleepsOnce().filter { ds.contains(it.date) }
        val sa = if (sl.isEmpty()) 0 else sl.sumOf { it.minutes } / sl.size
        val pct = if (total > 0) done * 100 / total else 0
        val wk = weekKey(Calendar.getInstance())
        val r = Review("review-$wk", wk, today(),
            "$pct% habits · $td tasks done · ${fmtDur(sa)} avg sleep", pct, td,
            litres(wsum / 7) + " L", sa, runs, best, nowMs())
        dao.putReview(r); Repo.touch(); return r
    }
    /** Re-opens repeating tasks completed on an earlier day. Runs on every start and reminder tick, so it must be idempotent. */
    suspend fun rollDay() {
        val t = today(); val dw = dow(Calendar.getInstance())
        // a repeating checklist's ticks clear each new day, done or not (yesterday's stay in task_done history)
        if (SettingsRepo.store.lastRollDay() != t) {
            dao.tasksOnce().filter { it.kind == TaskKind.Checklist && it.repeat != Repeat.None && !it.done }.forEach { x ->
                dao.itemsOnce().filter { it.taskId == x.id && it.done }.forEach { dao.putItem(it.copy(done = false)) }
            }
            SettingsRepo.store.lastRollDay(t)
        }
        dao.tasksOnce().forEach { x ->
            val repeatsToday = x.repeat == Repeat.Daily || (x.repeat == Repeat.Weekdays && dw in 1..5)
            if (!repeatsToday) return@forEach
            val doneEarlier = x.done && (x.doneAt == null || dstr(calOfMs(x.doneAt)) != t)
            val missed = !x.done && x.date != null && x.date < t   // open from a past day: bring it forward
            if (doneEarlier || missed) dao.putTask(x.copy(done = false, doneAt = null, date = t))
            if (doneEarlier) dao.itemsOnce().filter { it.taskId == x.id }.forEach { dao.putItem(it.copy(done = false)) }
        }
        // reminder bookkeeping keys are date-scoped; drop anything older than two days so the tables don't grow forever
        val cut = nowMs() - 2 * 86_400_000L
        dao.pruneNotified(cut); dao.pruneSnoozes(cut)
    }
}
