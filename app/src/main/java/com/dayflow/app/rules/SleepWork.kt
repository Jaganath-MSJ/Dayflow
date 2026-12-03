package com.dayflow.app.rules

import kotlin.math.roundToInt

/*
 * Sleep and work hours from routine finish times (RELEASE_1.1.0 §7). Times are minutes since midnight.
 * Sleep: finishing "Going to sleep" → finishing "I woke up"; a night belongs to the morning it ends.
 * Work: finishing "Before office" → finishing "Back home". A day missing either end is "not tracked" (null).
 */

/** One night: [bed] = finished "Going to sleep", [wake] = finished "I woke up". */
data class Night(val bed: Int, val wake: Int) {
    /** minutes asleep; a bedtime before midnight wraps into the next day */
    val minutes: Int get() = (wake + 1440 - bed) % 1440
}
/** One workday: [start] = finished "Before office", [end] = finished "Back home". */
data class WorkDay(val start: Int, val end: Int) { val minutes: Int get() = end - start }

/** Week or Month numbers. Null where nothing was tracked. */
data class SleepWorkStats(
    val nights: Int, val ofNights: Int,
    val sleepAvg: Int?, val bedAvg: Int?, val wakeAvg: Int?, val shortest: Int?, val longest: Int?,
    val workDays: Int, val workAvg: Int?, val startAvg: Int?, val endAvg: Int?, val workTotal: Int,
)

private fun avg(a: List<Int>): Int? = if (a.isEmpty()) null else (a.sum().toDouble() / a.size).roundToInt()

/** Average clock time. With [late], times after midnight (before noon) count as late, not early: 00:30 → 24:30. */
fun avgClock(times: List<Int>, late: Boolean = false): Int? =
    avg(times.map { if (late && it < com.dayflow.app.NOON) it + 1440 else it })?.let { it % 1440 }

/** Stats for a run of days; null entries are untracked days. */
fun sleepWorkStats(nights: List<Night?>, work: List<WorkDay?>): SleepWorkStats {
    val n = nights.filterNotNull(); val w = work.filterNotNull()
    val sm = n.map { it.minutes }; val wm = w.map { it.minutes }
    return SleepWorkStats(
        nights = n.size, ofNights = nights.size,
        sleepAvg = avg(sm), bedAvg = avgClock(n.map { it.bed }, late = true), wakeAvg = avgClock(n.map { it.wake }),
        shortest = sm.minOrNull(), longest = sm.maxOrNull(),
        workDays = w.size, workAvg = avg(wm), startAvg = avgClock(w.map { it.start }), endAvg = avgClock(w.map { it.end }),
        workTotal = wm.sum(),
    )
}

/**
 * The night that ended on a morning, from the finish times: [bedFinishedPrevEvening] (or after midnight that
 * morning) and [wokeFinished]. Null when either is missing.
 */
fun nightOf(bedFinishedPrevEvening: Int?, wokeFinished: Int?): Night? =
    if (bedFinishedPrevEvening == null || wokeFinished == null) null else Night(bedFinishedPrevEvening, wokeFinished)

fun workOf(start: Int?, end: Int?): WorkDay? = if (start == null || end == null || end < start) null else WorkDay(start, end)
