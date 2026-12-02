package com.dayflow.app.data

import org.junit.Assert.*
import org.junit.Test

/** Past days read the plan as it was: the version with the smallest "until" ≥ the day, else the live row. */
class PlanHistoryTest {
    private fun water(goal: Int) = Habit(WATER_ID, "Drink water", "💧", "#39D0D8", HabitType.Count, goal, "ml", ALL_DAYS, null, true, 0)
    private fun walk(days: String = ALL_DAYS) = Habit("walk", "Walk", "🚶", "#fff", HabitType.Tick, 1, "", days, null, false, 1)

    @Test fun noHistoryMeansTheLivePlan() {
        val live = listOf(water(2000))
        assertEquals(live, PlanHistory(emptyList()).habitsOn("2026-12-01", live))
    }

    @Test fun aGoalChangedTodayKeepsYesterdaysGoal() {
        // 1.5 L until 1 Dec, changed to 2 L on 2 Dec
        val h = PlanHistory(listOf(PlanVersion(H_HABIT, WATER_ID, "2026-12-01", water(1500).toJson())))
        val live = listOf(water(2000))
        assertEquals(1500, h.habitsOn("2026-12-01", live).single().goal)
        assertEquals(1500, h.habitsOn("2026-11-20", live).single().goal)
        assertEquals(2000, h.habitsOn("2026-12-02", live).single().goal)
    }

    @Test fun severalChangesEachApplyToTheirOwnDays() {
        val h = PlanHistory(listOf(
            PlanVersion(H_HABIT, WATER_ID, "2026-11-10", water(1000).toJson()),
            PlanVersion(H_HABIT, WATER_ID, "2026-11-30", water(1500).toJson())))
        val live = listOf(water(2000))
        assertEquals(1000, h.habitOn("2026-11-05", live[0], WATER_ID)!!.goal)
        assertEquals(1500, h.habitOn("2026-11-11", live[0], WATER_ID)!!.goal)
        assertEquals(2000, h.habitOn("2026-12-01", live[0], WATER_ID)!!.goal)
    }

    @Test fun aHabitAddedTodayIsNotOnPastDays() {
        val h = PlanHistory(listOf(PlanVersion(H_HABIT, "walk", "2026-12-01", null)))
        val live = listOf(water(2000), walk())
        assertEquals(listOf(WATER_ID), h.habitsOn("2026-12-01", live).map { it.id })
        assertEquals(listOf(WATER_ID, "walk"), h.habitsOn("2026-12-02", live).map { it.id })
    }

    @Test fun aDeletedHabitStaysOnItsPastDays() {
        val h = PlanHistory(listOf(PlanVersion(H_HABIT, "walk", "2026-12-01", walk("1|3|5").toJson())))
        val live = listOf(water(2000))
        assertEquals("1|3|5", h.habitsOn("2026-11-28", live).single { it.id == "walk" }.days)
        assertTrue(h.habitsOn("2026-12-02", live).none { it.id == "walk" })
        assertTrue(h.hasHistory(H_HABIT, "walk"))
    }

    @Test fun addedThenDeletedOnlyExistsInBetween() {
        val h = PlanHistory(listOf(PlanVersion(H_HABIT, "walk", "2026-11-09", null), PlanVersion(H_HABIT, "walk", "2026-11-19", walk().toJson())))
        assertTrue(h.habitsOn("2026-11-09", emptyList()).isEmpty())
        assertEquals(1, h.habitsOn("2026-11-15", emptyList()).size)
        assertTrue(h.habitsOn("2026-11-20", emptyList()).isEmpty())
    }

    @Test fun routinesAndTasksRoundTrip() {
        val m = Moment("m1", "office", MomentType.Routine, "Before office", "🏢", "#5EA8FF", "office", 3, 123L, 1,
            showOnHome = true, optionalChecklist = false, days = "1|2|3|4|5", usualTime = 540, readyBy = 560, kinds = "office")
        assertEquals(m, momentOf(m.toJson()))
        val t = Task("t1", "Pay \"rent\"", TaskKind.Checklist, "2026-12-01", "17:00", null, Repeat.None, true, false, null, 5L, 2)
        assertEquals(t, taskOf(t.toJson()))
        val h = PlanHistory(listOf(PlanVersion(H_TASK, "t1", "2026-12-01", t.toJson())))
        assertEquals("2026-12-01", h.tasksOn("2026-12-01", listOf(t.copy(date = "2026-12-03"))).single().date)
    }

    @Test fun planKeyIgnoresNamesAndRunCounts() {
        assertEquals(planKey(walk()), planKey(walk().copy(name = "Evening walk", icon = "🌙")))
        assertNotEquals(planKey(walk()), planKey(walk("1|2")))
        assertNotEquals(planKey(water(1500)), planKey(water(2000)))
    }

    @Test fun aOneOffTaskFinishedLaterWasStillOpen() {
        val ms = java.util.Calendar.getInstance().apply { set(2026, 11, 2, 10, 0) }.timeInMillis
        val t = Task("t1", "Pay rent", TaskKind.Note, "2026-12-01", null, null, Repeat.None, false, true, ms, 0L, 0)
        assertFalse(doneBy(t, "2026-12-01")); assertTrue(doneBy(t, "2026-12-02"))
        assertFalse("a repeating task's done flag is only about today", doneBy(t.copy(repeat = Repeat.Daily), "2026-12-02"))
    }
}
