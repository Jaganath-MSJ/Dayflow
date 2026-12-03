package com.dayflow.app.rules

import com.dayflow.app.NO_TIME
import com.dayflow.app.data.*
import java.time.LocalDate

/*
 * Today, one model for every place that shows it (A4): the Today screen and runner (ui/DayModel.kt), the Today
 * widget and its "Start next routine" shortcut (widget/), and the reminder planner (notify/Planner.kt). Pure: the
 * callers load the rows, this decides what is planned, open, next and in what order.
 */

/** Is [x] due on [day]? Dated → only that date. Repeating → its days (weekdays: Mon–Fri). Undated one-off → any day. */
fun taskDueOn(x: Task, day: String, dow: Int): Boolean =
    if (x.date != null) x.date == day else !(x.repeat == Repeat.Weekdays && dow !in 1..5)

/** On Today's list: open, and due today or overdue (dated before today). */
fun taskOnToday(x: Task, day: String, dow: Int): Boolean = !x.done && (taskDueOn(x, day, dow) || (x.date != null && x.date < day))

/** What [todayPlan] decided. */
data class TodayPlan(
    /** Routines planned today (weekday, kind of day, not skipped), by usual time. */
    val routines: List<Routine>,
    /** Of [routines], the ones not finished yet. */
    val openRoutines: List<Routine>,
    /** Up next: the running routine, else the first open one due within the last hour or later, else the first open. */
    val next: Routine?,
    /** [next] is the routine running now. */
    val nextRunning: Boolean,
    /** Habits planned today, water not included (it has its own card), in the person's order. */
    val habits: List<Habit>,
    /** Open tasks dated before today: oldest first, then by time. */
    val overdue: List<Task>,
    /** Open tasks due today: by time, untimed last. */
    val dueToday: List<Task>,
    /** The day score (the same rule as Progress). */
    val score: DayScore,
) {
    /** Today's task list: overdue first, then today's. */
    val tasks: List<Task> get() = overdue + dueToday
}

/**
 * Today ([day], the app day, which ends at [ROUTINE_DAY_ENDS_AT_HOUR]) at clock minute [minute].
 *
 * @param kind the day's kind (null = day types off)
 * @param tasks the tasks in play (at least every open one); finished ones are only used for the score
 * @param logOf today's logged value for a habit id
 * @param doneTaskIds tasks completed today (task_done)
 * @param doneRoutines routines finished today (moment_runs)
 * @param skipped routines put off with "Not today"
 * @param runningId the routine running now, if any
 */
fun todayPlan(
    day: LocalDate, minute: Int, kind: String?,
    habits: List<Habit>, logOf: (String) -> Int,
    routines: List<Routine>, doneRoutines: Set<String>, skipped: Set<String>, runningId: String?,
    tasks: List<Task>, doneTaskIds: Set<String>,
): TodayPlan {
    val d = day.toString(); val dw = dowOf(day)
    val routines = routines.filter { routinePlanned(it, dw, kind, it.id in skipped) }.sortedBy { it.usualTime ?: NO_TIME }
    val open = routines.filter { it.id !in doneRoutines }
    // before 4 am it is still the evening before: 01:00 counts as 25:00, so evening routines stay ahead
    val now = minute + if (minute < ROUTINE_DAY_ENDS_AT_HOUR * 60) 1440 else 0
    val next = open.find { it.id == runningId } ?: open.find { (it.usualTime ?: NO_TIME) >= now - 60 } ?: open.firstOrNull()
    val onToday = tasks.filter { taskOnToday(it, d, dw) }
    val overdue = onToday.filter { it.date != null && it.date < d }.sortedWith(compareBy({ it.date }, { com.dayflow.app.tmin(it.time) ?: NO_TIME }))
    val due = (onToday - overdue.toSet()).sortedBy { com.dayflow.app.tmin(it.time) ?: NO_TIME }
    val score = dayScore(d, dw, true, habits, logOf, tasks, doneTaskIds, routines, doneRoutines, kind = kind, skipped = skipped)
    return TodayPlan(routines, open, next, next != null && next.id == runningId,
        habits.filter { it.id != WATER_ID && habitPlanned(it, dw, kind) }.sortedBy { it.sortOrder }, overdue, due, score)
}
