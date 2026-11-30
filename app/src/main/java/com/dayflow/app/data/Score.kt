package com.dayflow.app.data

import com.dayflow.app.calOfMs
import com.dayflow.app.dow
import com.dayflow.app.dstr
import com.dayflow.app.nowMs
import com.dayflow.app.uncsv

/** Every weekday, in the same "0|1|…|6" format as Habit.days (0 = Sunday). */
const val ALL_DAYS = "0|1|2|3|4|5|6"

/** Is a "0|1|…|6" weekday list switched on for [dow] (0 = Sunday … 6 = Saturday)? */
fun onDays(days: String, dow: Int) = uncsv(days).contains(dow.toString())

/**
 * Routines finished in the small hours belong to the day before ("Going to sleep" at 00:30 is last night's).
 * Until this hour the routine day is still yesterday.
 */
const val ROUTINE_DAY_ENDS_AT_HOUR = 4
private const val ROUTINE_SHIFT_MS = ROUTINE_DAY_ENDS_AT_HOUR * 3_600_000L
/** The day a routine run at [ms] counts for (yyyy-MM-dd). */
fun routineDay(ms: Long = nowMs()): String = dstr(calOfMs(ms - ROUTINE_SHIFT_MS))
/** Weekday (0 = Sunday) of [routineDay]. */
fun routineDow(ms: Long = nowMs()): Int = dow(calOfMs(ms - ROUTINE_SHIFT_MS))

/** Progress for one day: [credit] earned out of [items]. Every item is worth 1. */
data class DayScore(val credit: Double, val items: Int) {
    /** Whole percent, rounded down (so 100% only when everything is done); null when nothing was planned. */
    val pct: Int? get() = if (items == 0) null else (credit * 100 / items + 1e-9).toInt()
}

/**
 * Is an open task part of [day]'s plan? Dated → its date (and, on today, anything overdue). Repeating → its
 * days. Undated one-off tasks are "someday" notes: they only count once completed (see [dayScore]).
 */
fun plannedOpen(x: Task, day: String, dow: Int, isToday: Boolean): Boolean = when {
    x.date != null -> x.date == day || (isToday && x.date < day)
    x.repeat == Repeat.Daily -> true
    x.repeat == Repeat.Weekdays -> dow in 1..5
    else -> false
}

/**
 * The day's completion percentage — one rule for the Today ring, the Today widget and the Stats chart.
 * Each item is worth 1:
 *  - habits scheduled that weekday (water included): a tick habit 0 or 1, a count habit its share of the goal
 *    (6 of 8 glasses = 0.75, capped at 1);
 *  - tasks: open ones planned for the day ([plannedOpen]) earn 0, each completion that day earns 1;
 *  - routines switched on for home and scheduled that weekday: 1 once completed that (routine) day.
 * Places, medicine and sleep are not counted.
 *
 * @param logOf the day's logged value for a habit id
 * @param doneTaskIds tasks completed on [day] (task_done history, so deleted tasks still count)
 * @param doneMomentIds moments completed on [day] (moment_runs, dated with [routineDay])
 */
fun dayScore(
    day: String, dow: Int, isToday: Boolean,
    habits: List<Habit>, logOf: (String) -> Int,
    tasks: List<Task>, doneTaskIds: Set<String>,
    moments: List<Moment>, doneMomentIds: Set<String>,
): DayScore {
    var credit = 0.0; var items = 0
    habits.filter { onDays(it.days, dow) }.forEach { h ->
        items++; val v = logOf(h.id)
        credit += if (h.type == HabitType.Count) (v.toDouble() / maxOf(1, h.goal)).coerceIn(0.0, 1.0) else if (v > 0) 1.0 else 0.0
    }
    // a task created after that day wasn't part of its plan (matters for past days in Stats)
    items += tasks.count { !it.done && it.id !in doneTaskIds && dstr(calOfMs(it.createdAt)) <= day && plannedOpen(it, day, dow, isToday) }
    items += doneTaskIds.size; credit += doneTaskIds.size
    moments.filter { it.type == MomentType.Routine && it.showOnHome && onDays(it.days, dow) }.forEach { m ->
        items++; if (m.id in doneMomentIds) credit += 1.0
    }
    return DayScore(credit, items)
}
