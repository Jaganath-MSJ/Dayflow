package com.dayflow.app.rules

import com.dayflow.app.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

/** The shared Today model (A4): the screen, widget and reminders all ask it. */
class TodayTest {
    private val wed = LocalDate.of(2026, 12, 2)   // a Wednesday
    private fun routine(id: String, time: Int, kinds: String? = null) =
        Routine(id, null, RoutineType.Routine, id, "•", "#fff", 0, null, 0, showOnHome = true, usualTime = time, kinds = kinds)
    private fun habit(id: String, order: Int = 0, kinds: String? = null) =
        Habit(id, id, "•", "#fff", HabitType.Tick, 1, "", ALL_DAYS, null, false, order, kinds)
    private fun task(id: String, date: String? = null, time: String? = null, done: Boolean = false, repeat: Repeat = Repeat.None) =
        Task(id, id, TaskKind.Note, date, time, null, repeat, false, done, null, 0L, 0)

    private fun plan(minute: Int, routines: List<Routine> = emptyList(), habits: List<Habit> = emptyList(), tasks: List<Task> = emptyList(),
                     done: Set<String> = emptySet(), skipped: Set<String> = emptySet(), running: String? = null, kind: String? = null) =
        todayPlan(wed, minute, kind, habits, { 0 }, routines, done, skipped, running, tasks, emptySet())

    private val day = listOf(routine("wake", 420), routine("office", 540), routine("home", 1110), routine("sleep", 1380))

    @Test fun upNextIsTheFirstOpenRoutineFromAnHourAgo() {
        assertEquals("office", plan(9 * 60 + 30, day).next?.id)
        assertEquals("home", plan(11 * 60, day).next?.id)
        assertEquals("finished ones are skipped", "sleep", plan(19 * 60, day, done = setOf("home")).next?.id)
    }

    @Test fun theRunningRoutineIsAlwaysNext() {
        val p = plan(22 * 60, day, running = "wake")
        assertEquals("wake", p.next?.id); assertTrue(p.nextRunning)
    }

    @Test fun afterMidnightTheEveningRoutineIsStillNext() {
        // 01:00 is 25:00 of the app day: Going to sleep (23:00) is within the last ~2 hours, not "tomorrow's" I woke up
        assertEquals("sleep", plan(60, day, done = setOf("wake", "office", "home")).next?.id)
    }

    @Test fun skippedAndPausedRoutinesAreNotPlanned() {
        val p = plan(8 * 60, day + routine("gym", 1200, kinds = "home"), skipped = setOf("office"), kind = "office")
        assertEquals(listOf("wake", "home", "sleep"), p.routines.map { it.id })
    }

    @Test fun overdueTasksComeFirstOldestFirstThenTodaysByTime() {
        val p = plan(9 * 60, tasks = listOf(
            task("today-late", "2026-12-02", "18:00"), task("today-untimed", "2026-12-02"), task("today-early", "2026-12-02", "08:00"),
            task("over-1", "2026-11-30", "20:00"), task("over-2", "2026-12-01", "07:00"), task("over-0", "2026-11-30", "06:00"),
            task("future", "2026-12-03"), task("done", "2026-12-02", done = true)))
        assertEquals(listOf("over-0", "over-1", "over-2"), p.overdue.map { it.id })
        assertEquals(listOf("today-early", "today-late", "today-untimed"), p.dueToday.map { it.id })
        assertEquals(p.overdue + p.dueToday, p.tasks)
    }

    @Test fun weekdayTasksAreNotDueAtTheWeekend() {
        val sat = "2026-12-05"
        assertFalse(taskDueOn(task("w", repeat = Repeat.Weekdays), sat, 6))
        assertTrue(taskDueOn(task("w", repeat = Repeat.Weekdays), wed.toString(), 3))
        assertTrue("undated one-off: any day", taskDueOn(task("n"), sat, 6))
        assertTrue("overdue is on today", taskOnToday(task("o", "2026-12-01"), wed.toString(), 3))
    }

    @Test fun habitsExcludeWaterAndFollowTheKind() {
        val p = plan(9 * 60, habits = listOf(habit("read", 2), habit(WATER_ID), habit("walk", 1), habit("gym", 3, kinds = "home")), kind = "office")
        assertEquals(listOf("walk", "read"), p.habits.map { it.id })
    }

    @Test fun theScoreIsTheSharedDayScore() {
        val p = plan(9 * 60, day, done = setOf("wake"))
        assertEquals(DayScore(1.0, 4, 1), p.score)
    }
}
