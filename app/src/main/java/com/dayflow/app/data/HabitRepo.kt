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
        afterLog(d, h, v > old)
    }
    /**
     * Adds [delta] to a day's value in one SQL statement, kept between 0 and [max], so two quick taps (or a tap and a
     * widget tap) can't both read 250 and both write 500 (B7).
     */
    suspend fun addLog(d: String, h: String, delta: Int, max: Int) {
        Repo.tx { dao.ensureLog(d, h); dao.addToLog(d, h, delta, max) }
        afterLog(d, h, delta > 0)
    }
    /** Done in the app, a widget or a notification → its reminder is no longer needed (#11). */
    private suspend fun afterLog(d: String, h: String, up: Boolean) {
        if (h == WATER_ID) { if (up) Repo.clearReminders("w:$d:") }
        else dao.habit(h)?.let { if (doneHabit(it, d)) { Repo.clearReminders("h:$h:$d")
            // "Habits left before bed" goes once the last habit planned today (weekday and kind of day) is done (B6)
            val day = java.time.LocalDate.parse(d); val kind = com.dayflow.app.rules.kindOf(day, DayRepo.kindSetup())
            if (dao.habitsOnce().none { x -> x.id != WATER_ID && com.dayflow.app.rules.habitPlanned(x, com.dayflow.app.rules.dowOf(day), kind) && !doneHabit(x, d) })
                Repo.clearReminders("bed:$d") } }
        Repo.touch()
    }
    // habits are ticked on the app day, the day Today shows (until 4 am it is still the evening before; B1)
    suspend fun tickHabit(id: String) {
        val h = dao.habit(id) ?: return; val t = routineDay(); val cur = logVal(t, id)
        setLog(t, id, if (cur > 0) 0 else if (h.type == HabitType.Count) h.goal else 1)
    }
    suspend fun bumpHabit(id: String, d: Int) {
        val h = dao.habit(id) ?: return
        addLog(routineDay(), id, d, h.goal)
    }
    /** Idempotent completion, used by notification actions (which may be stale). */
    suspend fun completeHabit(id: String) {
        val h = dao.habit(id) ?: return
        val goal = if (h.type == HabitType.Count) h.goal else 1
        if (logVal(routineDay(), id) < goal) setLog(routineDay(), id, goal)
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
    suspend fun doneHabit(h: Habit, d: String): Boolean {
        val v = logVal(d, h.id); return if (h.type == HabitType.Count) v >= h.goal else v > 0
    }
}
