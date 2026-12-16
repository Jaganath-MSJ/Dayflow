package com.dinam.app.data

import com.dinam.app.localOf
import com.dinam.app.nowMs
import com.dinam.app.rules.dowOf
import com.dinam.app.rules.habitPlanned
import com.dinam.app.rules.routinePlanned
import com.dinam.app.uncsv

/** Every weekday, in the same "0|1|…|6" format as Habit.days (0 = Sunday). */
const val ALL_DAYS = "0|1|2|3|4|5|6"

/** Is a "0|1|…|6" weekday list switched on for [dow] (0 = Sunday … 6 = Saturday)? */
fun onDays(days: String, dow: Int) = uncsv(days).contains(dow.toString())

/**
 * Routines finished in the small hours belong to the day before ("Going to sleep" at 00:30 is last night's).
 * Until this hour the routine day is still yesterday.
 */
const val ROUTINE_DAY_ENDS_AT_HOUR = 4
/** The day a routine run at [ms] counts for (yyyy-MM-dd). The app day: Today, habits, water and tasks all use it. */
// 4 am on the wall clock, not 4 hours of real time: on a daylight-saving day they differ by an hour, and the app
// day has to agree with rules.appDay (Progress's Edit) and with what the clock shows (TC-FIX-017)
fun routineDay(ms: Long = nowMs()): String = localOf(ms).minusHours(ROUTINE_DAY_ENDS_AT_HOUR.toLong()).toLocalDate().toString()
/** The app day after [routineDay] ("Tomorrow" in the wrap-up and task moves). */
fun routineTomorrow(): String = java.time.LocalDate.parse(routineDay()).plusDays(1).toString()
/** Weekday (0 = Sunday) of [routineDay]. */
fun routineDow(ms: Long = nowMs()): Int = dowOf(localOf(ms).minusHours(ROUTINE_DAY_ENDS_AT_HOUR.toLong()).toLocalDate())

/** Progress for one day: [credit] earned out of [items]; [full] items fully done ("x of y done"). Every item is worth 1. */
data class DayScore(val credit: Double, val items: Int, val full: Int = 0) {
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

/** Was [x] already finished by the end of [day]? (A repeating task's done flag is only about today.) */
fun doneBy(x: Task, day: String): Boolean = doneBy(x, appDayEndMs(day))
/** [doneBy] with the end of the app day already worked out (dayScore asks for every task). */
fun doneBy(x: Task, dayEndMs: Long): Boolean = x.done && x.repeat == Repeat.None && (x.doneAt == null || x.doneAt < dayEndMs)
/** The first moment after the app day [day] ("yyyy-MM-dd"): 4 am the next calendar day. routineDay(ms) <= day exactly when ms < this. */
fun appDayEndMs(day: String): Long = java.time.LocalDate.parse(day).plusDays(1).atTime(ROUTINE_DAY_ENDS_AT_HOUR, 0)
    .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

/**
 * The day score (RELEASE_1.1.0 §3) — one rule for Today, the widget and Progress. Each item is worth 1:
 *  - water and habits planned that day ([habitPlanned]: weekday and kind of day): a tick habit 0 or 1, a count
 *    habit its share of the goal (750 of 2000 ml = 0.375, capped at 1);
 *  - tasks: open ones planned for the day ([plannedOpen]) earn 0, each completion that day earns 1;
 *  - routines planned that day ([routinePlanned]: not paused, not skipped, weekday and kind): 1 once finished.
 * Paused items, places, medicine and sleep are not counted.
 *
 * @param kind the day's kind (null = day types off)
 * @param skipped routines put off with "Not today" on that day
 *
 * @param logOf the day's logged value for a habit id
 * @param doneTaskIds tasks completed on [day] (task_done history, so deleted tasks still count)
 * @param doneRoutineIds routines completed on [day] (moment_runs, dated with [routineDay])
 */
fun dayScore(
    day: String, dow: Int, isToday: Boolean,
    habits: List<Habit>, logOf: (String) -> Int,
    tasks: List<Task>, doneTaskIds: Set<String>,
    routines: List<Routine>, doneRoutineIds: Set<String>,
    kind: String? = null, skipped: Set<String> = emptySet(),
): DayScore {
    var credit = 0.0; var items = 0; var full = 0
    fun add(c: Double) { items++; credit += c; if (c >= 1.0) full++ }
    habits.filter { habitPlanned(it, dow, kind) }.forEach { h ->
        val v = logOf(h.id)
        add(if (h.type == HabitType.Count) (v.toDouble() / maxOf(1, h.goal)).coerceIn(0.0, 1.0) else if (v > 0) 1.0 else 0.0)
    }
    // a task created after that day wasn't part of its plan (matters for past days in Progress); one finished later
    // than [day] was still open on it (a missed task stays missed)
    val end = appDayEndMs(day)   // compare instants, not formatted dates (P3)
    repeat(tasks.count { !doneBy(it, end) && it.id !in doneTaskIds && it.createdAt < end && plannedOpen(it, day, dow, isToday) }) { add(0.0) }
    repeat(doneTaskIds.size) { add(1.0) }
    routines.filter { routinePlanned(it, dow, kind, it.id in skipped) }.forEach { m -> add(if (m.id in doneRoutineIds) 1.0 else 0.0) }
    return DayScore(credit, items, full)
}
