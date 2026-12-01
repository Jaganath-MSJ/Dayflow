package com.dayflow.app.rules

import com.dayflow.app.calOf
import com.dayflow.app.data.*
import org.junit.Assert.*
import org.junit.Test

/**
 * The day score must give the same numbers as the prototype's Progress (docs/design/dayflow-prototype-6.html,
 * sample data: Wednesday 25 November 2026, 7:40 am).
 */
class PrototypeScoreTest {
    private val today = "2026-11-25"; private val wed = 3
    private val water = Habit(WATER_ID, "Water", "💧", "#fff", HabitType.Count, 2000, "ml", ALL_DAYS, null, true, 0)
    private val walk = Habit("walk", "Morning walk", "🚶", "#fff", HabitType.Tick, 1, "", ALL_DAYS, "07:00", true, 1)
    private val read = Habit("read", "Read", "📖", "#fff", HabitType.Count, 20, "pages", "1|2|3|4|5|6", "21:00", true, 2)
    private fun routine(id: String, time: Int?, days: String = ALL_DAYS, kinds: String? = null, place: Boolean = false) =
        Moment(id, id, if (place) MomentType.Place else MomentType.Routine, id, "•", "#fff", "", 0, null, 0,
            showOnHome = !place, days = days, usualTime = time, kinds = kinds)
    private fun task(id: String, date: String?, repeat: Repeat = Repeat.None, done: Boolean = false) =
        Task(id, id, TaskKind.Note, date, null, null, repeat, false, done, null, calOf("2026-11-01").timeInMillis, 0)

    // applyPreset('office'): Holiday pauses Before office and Back home
    private val routines = listOf(routine("wake", 390), routine("office", 540, "1|2|3|4|5", "office|home|sick|travel".replace("home|", "")),
        routine("home", 1110, kinds = "office|sick|travel"), routine("sleep", 1380), routine("market", null, place = true))
    private val tasks = listOf(task("t1", "2026-11-24"), task("t2", today), task("t3", null, Repeat.Weekdays),
        task("t4", "2026-11-27"), task("t5", null), task("t6", null, Repeat.Daily, done = true))

    private fun todayScore(kind: String? = null) = dayScore(today, wed, true, listOf(water, walk, read),
        { if (it == WATER_ID) 750 else 0 }, tasks, setOf("t6"), routines, setOf("wake"), kind = kind)

    @Test fun todayIs21PercentTwoOfEleven() {
        val s = todayScore()
        assertEquals(11, s.items); assertEquals(2, s.full); assertEquals(21, s.pct)
    }

    @Test fun aHolidayPausesOfficeAndHome() {
        val s = todayScore("holiday")
        assertEquals("water, 2 habits, 4 tasks, wake and sleep", 9, s.items); assertEquals(26, s.pct)
    }

    @Test fun yesterdayIs67PercentSixOfTen() {
        // water 1.5 L, walk and read not done, 3 tasks done, routines wake/office/home done but not sleep
        val s = dayScore("2026-11-24", 2, false, listOf(water, walk, read), { if (it == WATER_ID) 1500 else 0 },
            emptyList(), setOf("p1", "p2", "p3"), routines, setOf("wake", "office", "home"))
        assertEquals(10, s.items); assertEquals(6, s.full); assertEquals(67, s.pct)
    }

    @Test fun notTodaySkipsARoutine() {
        val s = dayScore(today, wed, true, listOf(water), { 0 }, emptyList(), emptySet(), routines, emptySet(), skipped = setOf("office"))
        assertEquals("water + wake, home, sleep", 4, s.items)
    }
}
