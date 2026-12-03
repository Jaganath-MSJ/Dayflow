package com.dayflow.app.rules

import com.dayflow.app.data.*
import org.junit.Assert.*
import org.junit.Test

class PlannedTest {
    private fun routine(id: String, days: String = ALL_DAYS, kinds: String? = null, paused: Boolean = false, time: Int? = 540, type: RoutineType = RoutineType.Routine) =
        Routine(id, null, type, id, "•", "#fff", 0, null, 0, showOnHome = !paused, days = days, usualTime = time, kinds = kinds)
    private fun habit(id: String, days: String = ALL_DAYS, kinds: String? = null) =
        Habit(id, id, "•", "#fff", HabitType.Tick, 1, "", days, null, false, 0, kinds)
    private val wed = 3

    @Test fun weekdayAndKindMustBothMatch() {
        val office = routine("office", days = "1|2|3|4|5", kinds = "office")
        assertTrue(routinePlanned(office, wed, "office"))
        assertFalse("holiday pauses it", routinePlanned(office, wed, "holiday"))
        assertFalse("not on Sunday", routinePlanned(office, 0, "office"))
        assertTrue("day types off: kinds ignored", routinePlanned(office, wed, null))
    }

    @Test fun pausedSkippedPlacesAndAnyTimeAreNotPlanned() {
        assertFalse(routinePlanned(routine("r", paused = true), wed, null))
        assertFalse(routinePlanned(routine("r"), wed, null, skipped = true))
        assertFalse(routinePlanned(routine("p", type = RoutineType.Place, time = null), wed, null))
        assertFalse("any-time routines aren't on Today", routinePlanned(routine("r", time = null), wed, null))
    }

    @Test fun habitsFollowKindsButWaterNever() {
        assertFalse(habitPlanned(habit("walk", kinds = "office|home"), wed, "sick"))
        assertTrue(habitPlanned(habit("walk", kinds = "office|home"), wed, "home"))
        assertTrue(habitPlanned(habit(WATER_ID, kinds = "office"), wed, "sick"))
    }

    @Test fun pausedByTheKindListsNames() {
        val ms = listOf(routine("Back home", kinds = "office", time = 1110), routine("Before office", kinds = "office", time = 540), routine("I woke up"))
        val hs = listOf(habit("Read", kinds = "office"), habit(WATER_ID, kinds = "office"))
        assertEquals(listOf("Before office", "Back home", "Read"), pausedBy("holiday", wed, ms, hs))
        assertTrue(pausedBy(null, wed, ms, hs).isEmpty())
    }
}
