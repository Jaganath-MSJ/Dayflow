package com.dayflow.app.data

import com.dayflow.app.*

/** The water habit's id; water, the widget and reminders look it up by this. */
const val WATER_ID = "water"
/** A new install's goal: 2 L. */
const val DEFAULT_WATER_GOAL_ML = 2000
/** The most one day can hold, so a slip of the finger can't log 50 L. */
const val MAX_WATER_ML = 10_000

/** Water, in ml (DB v6): the built-in water habit, adding glasses or any amount, and the goal. */
object WaterRepo {
    private val dao get() = Repo.dao

    suspend fun water() = dao.habit(WATER_ID)
    /** ml drunk on [day] */
    suspend fun ml(day: String = routineDay()) = HabitRepo.logVal(day, WATER_ID)
    /** Adds [n] glasses of the glass size in settings (−n removes). */
    suspend fun addGlasses(n: Int = 1) = addMl(n * SettingsRepo.current().glassMl)
    /** Adds [ml] to today (negative removes), kept between 0 and [MAX_WATER_ML]. */
    suspend fun addMl(ml: Int, day: String = routineDay()) {
        if (water() == null) return
        // water is counted on the routine day (until 4 AM, like Today); the next reminder counts from this glass (ISS-39)
        if (ml > 0 && day == routineDay()) SettingsRepo.store.lastGlass(today(), nowMin())
        HabitRepo.addLog(day, WATER_ID, ml, MAX_WATER_ML)   // one SQL update: quick taps can't lose a glass (B7)
    }
    /** The daily goal in ml: 0.5 to 6 L in 250 ml steps. */
    suspend fun setGoal(ml: Int) {
        val h = water() ?: return
        dao.putHabit(h.copy(goal = (ml / 250 * 250).coerceIn(500, 6000))); Repo.touch()
    }
    /** 1.0.4 timetable for water reminders; phase 4 replaces it with [nextWaterSlot] (counted from the last glass). */
    suspend fun nextWater(): Int? {
        val h = water() ?: return null
        if (ml() >= h.goal) return null
        val pp = SettingsRepo.current(); val st = tmin(pp.waterStart) ?: return null; val en = tmin(pp.waterEnd) ?: return null
        if (pp.waterInterval <= 0) return null
        val nm = nowMin()
        if (nm < st) return st
        val slot = st + ((nm - st) / pp.waterInterval + 1) * pp.waterInterval
        return if (slot <= en) slot else null
    }
}
