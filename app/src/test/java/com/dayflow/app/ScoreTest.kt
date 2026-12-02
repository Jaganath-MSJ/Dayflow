package com.dayflow.app

import com.dayflow.app.data.*
import org.junit.Assert.*
import org.junit.Test

/** The day-completion rule shared by the Today ring, the Today widget and the Stats chart. */
class ScoreTest {
    private val day = "2026-11-17"      // a Tuesday
    private val tue = 2
    private fun habit(id: String, type: HabitType = HabitType.Tick, goal: Int = 1, days: String = ALL_DAYS) =
        Habit(id, id, "•", "#fff", type, goal, "", days, null, false, 0)
    private fun task(id: String, date: String? = null, repeat: Repeat = Repeat.None, done: Boolean = false, created: String = "2026-11-01") =
        Task(id, id, TaskKind.Note, date, null, null, repeat, false, done, null, calOf(created).timeInMillis + 12 * 3_600_000L, 0)   // created at midday (00:00–04:00 is the evening before)
    private fun routine(id: String, days: String = ALL_DAYS, home: Boolean = true, type: MomentType = MomentType.Routine) =
        Moment(id, null, type, id, "•", "#fff", 0, null, 0, showOnHome = home, days = days, usualTime = if (type == MomentType.Routine) 540 else null)

    private fun score(habits: List<Habit> = emptyList(), logs: Map<String, Int> = emptyMap(), tasks: List<Task> = emptyList(),
                      doneTasks: Set<String> = emptySet(), moments: List<Moment> = emptyList(), doneMoments: Set<String> = emptySet(),
                      d: String = day, dow: Int = tue, isToday: Boolean = true) =
        dayScore(d, dow, isToday, habits, { logs[it] ?: 0 }, tasks, doneTasks, moments, doneMoments)

    @Test fun nothingPlannedIsNullNotZero() { assertNull(score().pct) }

    @Test fun waterIsOneItemWithPartialCredit() {
        val water = habit("water", HabitType.Count, 8)
        assertEquals(75, score(listOf(water), mapOf("water" to 6)).pct)
        assertEquals("capped at the goal", 100, score(listOf(water), mapOf("water" to 12)).pct)
    }

    @Test fun everyItemWeighsTheSame() {
        // water 8/8 alone no longer outweighs everything else: 1 of 4 items
        val s = score(listOf(habit("water", HabitType.Count, 8), habit("walk")), mapOf("water" to 8),
            tasks = listOf(task("t1", day)), moments = listOf(routine("m1")))
        assertEquals(4, s.items); assertEquals(25, s.pct)
    }

    @Test fun exampleDayA() {
        // water 6/8, walk ✓, read 10/20, 2 of 3 tasks, 3 of 4 routines → 7.25 / 10 = 72%
        val hs = listOf(habit("water", HabitType.Count, 8), habit("walk"), habit("read", HabitType.Count, 20))
        val ts = listOf(task("open", day))   // the third task, still open; two were completed today
        val ms = (1..4).map { routine("m$it") }
        val s = score(hs, mapOf("water" to 6, "walk" to 1, "read" to 10), ts, setOf("d1", "d2"), ms, setOf("m1", "m2", "m3"))
        assertEquals(10, s.items); assertEquals(72, s.pct)
    }

    @Test fun roundsDownSo100MeansAllDone() {
        // 1 open task + 8 completed today = 8/9 = 88.9 → 88
        assertEquals(88, score(tasks = listOf(task("open", day)), doneTasks = (1..8).map { "d$it" }.toSet()).pct)
    }

    @Test fun habitsOnlyOnTheirDays() {
        val s = score(listOf(habit("gym", days = "1|3|5")))   // Mon/Wed/Fri, today is Tuesday
        assertNull(s.pct)
    }

    @Test fun overdueTasksCountTodayOnly() {
        val late = task("late", "2026-11-16")
        assertEquals(1, score(tasks = listOf(late)).items)
        assertEquals("not part of a past day's plan", 0, score(tasks = listOf(late), d = "2026-11-15", dow = 0, isToday = false).items)
    }

    @Test fun undatedOneOffTasksCountOnlyWhenDone() {
        assertEquals(0, score(tasks = listOf(task("someday"))).items)
        assertEquals(100, score(tasks = listOf(task("someday", done = true)), doneTasks = setOf("someday")).pct)
    }

    @Test fun repeatingTasks() {
        assertEquals(1, score(tasks = listOf(task("daily", repeat = Repeat.Daily))).items)
        assertEquals(1, score(tasks = listOf(task("wd", repeat = Repeat.Weekdays))).items)
        assertEquals("weekdays task on Sunday", 0, score(tasks = listOf(task("wd", repeat = Repeat.Weekdays)), d = "2026-11-15", dow = 0).items)
    }

    @Test fun completedTaskIsNotCountedTwice() {
        // reopened (open again) but its completion today is in the history: one item, done
        val s = score(tasks = listOf(task("t", day)), doneTasks = setOf("t"))
        assertEquals(1, s.items); assertEquals(100, s.pct)
    }

    @Test fun tasksCreatedLaterDontCountForPastDays() {
        val t = task("new", repeat = Repeat.Daily, created = "2026-11-17")
        assertEquals(0, score(tasks = listOf(t), d = "2026-11-16", dow = 1, isToday = false).items)
    }

    @Test fun onlyHomeRoutinesOnTheirDays() {
        val ms = listOf(routine("wake"), routine("office", days = "1|2|3|4|5"), routine("hidden", home = false),
            routine("market", type = MomentType.Place, home = true))
        assertEquals("wake + office on Tuesday", 2, score(moments = ms).items)
        assertEquals("office skipped on Sunday", 1, score(moments = ms, d = "2026-11-15", dow = 0).items)
        assertEquals(50, score(moments = ms, doneMoments = setOf("wake")).pct)
    }

    @Test fun routineDayRollsOverAt4am() {
        fun at(date: String, h: Int, m: Int) = calOf(date).apply { set(java.util.Calendar.HOUR_OF_DAY, h); set(java.util.Calendar.MINUTE, m) }.timeInMillis
        assertEquals("2026-11-16", routineDay(at("2026-11-17", 0, 30)))
        assertEquals("2026-11-16", routineDay(at("2026-11-17", 3, 59)))
        assertEquals("2026-11-17", routineDay(at("2026-11-17", 4, 0)))
        assertEquals("2026-11-17", routineDay(at("2026-11-17", 23, 30)))
        assertEquals(1, routineDow(at("2026-11-17", 1, 0)))   // still Monday
    }
}
