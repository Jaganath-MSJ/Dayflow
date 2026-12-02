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

/** Habits and their daily logs: values, done, streaks, schedules. */
object HabitRepo {
    private val dao get() = Repo.dao

    val habits get() = dao.habits()
    val logs get() = dao.logs()
    suspend fun logVal(d: String, h: String) = dao.log(d, h)?.value ?: 0
    suspend fun setLog(d: String, h: String, v: Int) {
        val old = logVal(d, h)
        dao.putLog(HabitLog(d, h, v))
        // done in the Repo.app / a widget / a notification → its reminder is no longer needed (#11)
        if (h == "water") { if (v > old) Repo.clearReminders("w:$d:") }
        else dao.habit(h)?.let { if (doneHabit(it, d)) { Repo.clearReminders("h:$h:$d")
            // "Habits left before bed" disappears once the last one is ticked
            if (dao.habitsOnce().none { x -> x.id != WATER_ID && scheduled(x, calOf(d)) && !doneHabit(x, d) }) Repo.clearReminders("bed:$d") } }
        Repo.touch()
    }
    suspend fun tickHabit(id: String) {
        val h = dao.habit(id) ?: return; val t = today(); val cur = logVal(t, id)
        setLog(t, id, if (cur > 0) 0 else if (h.type == HabitType.Count) h.goal else 1)
    }
    suspend fun bumpHabit(id: String, d: Int) {
        val h = dao.habit(id) ?: return
        setLog(today(), id, (logVal(today(), id) + d).coerceIn(0, h.goal))
    }
    /** Idempotent completion, used by notification actions (which may be stale). */
    suspend fun completeHabit(id: String) {
        val h = dao.habit(id) ?: return
        val goal = if (h.type == HabitType.Count) h.goal else 1
        if (logVal(today(), id) < goal) setLog(today(), id, goal)
    }
    /** Adds or updates a habit. */
    suspend fun save(h: Habit) { dao.putHabit(h); Repo.touch() }
    /**
     * Deletes a habit; returns what Undo needs. Its logs stay, so its past days don't change (plan history keeps
     * the habit as it was).
     */
    suspend fun delete(id: String): (suspend () -> Unit)? {
        val h = dao.habit(id) ?: return null
        dao.delHabit(id); Repo.touch()
        return { dao.putHabit(h); Repo.touch() }
    }
    fun scheduled(h: Habit, c: Calendar) = uncsv(h.days).contains(dow(c).toString())
    suspend fun doneHabit(h: Habit, d: String): Boolean {
        val v = logVal(d, h.id); return if (h.type == HabitType.Count) v >= h.goal else v > 0
    }
    suspend fun streak(h: Habit): Int {
        val vals = dao.logsFor(h.id).associate { it.date to it.value }
        fun done(d: String) = (vals[d] ?: 0).let { if (h.type == HabitType.Count) it >= h.goal else it > 0 }
        var s = 0; var c = Calendar.getInstance()
        if (scheduled(h, c) && !done(today())) c = addDays(-1)
        var g = 0
        while (g++ < 370) {
            if (scheduled(h, c)) { if (done(dstr(c))) s++ else break }
            c.add(Calendar.DAY_OF_YEAR, -1)
        }
        return s
    }
}
