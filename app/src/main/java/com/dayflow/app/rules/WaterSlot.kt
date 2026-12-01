package com.dayflow.app.rules

/*
 * Water reminders (RELEASE_1.1.0 §11, ISS-39). Times are minutes since midnight.
 * The interval counts from the last glass: drink at 10:50 with 2 h and the next is 12:50, not 11:00.
 * No glass yet today → the first reminder is at the start of the window. While nothing is drunk, reminders
 * repeat every interval. None outside the window, none once the goal is met.
 */

/**
 * The reminder times for the rest of the day, earliest first: starting at the window start (no glass yet) or one
 * interval after the last glass (but never before the window starts), then every [interval] until before [end].
 */
fun waterSlots(start: Int, end: Int, interval: Int, lastGlass: Int?, goalMet: Boolean): List<Int> {
    if (goalMet || interval <= 0 || end <= start) return emptyList()
    val first = if (lastGlass == null) start else maxOf(start, lastGlass + interval)
    return generateSequence(first) { it + interval }.takeWhile { it < end }.toList()   // none at the sleep time itself
}

/** The reminder that is due at [now] (the latest slot at or before now), or null. */
fun dueWaterSlot(now: Int, start: Int, end: Int, interval: Int, lastGlass: Int?, goalMet: Boolean): Int? =
    waterSlots(start, end, interval, lastGlass, goalMet).lastOrNull { it <= now }

/** The next reminder after [now], or null (window over or goal met). */
fun nextWaterSlot(now: Int, start: Int, end: Int, interval: Int, lastGlass: Int?, goalMet: Boolean): Int? =
    waterSlots(start, end, interval, lastGlass, goalMet).firstOrNull { it > now }

/**
 * The window: from finishing "I woke up" (or the Profile wake-up time when that routine isn't used; or wake-up
 * + 2 h if it isn't done by then) until starting "Going to sleep" (or the Profile sleep time).
 */
fun waterWindow(wakeTime: Int, sleepTime: Int, wakeRoutineUsed: Boolean, wokeFinishedAt: Int?, sleepStartedAt: Int?): Pair<Int, Int> {
    val start = when {
        !wakeRoutineUsed -> wakeTime
        wokeFinishedAt != null -> wokeFinishedAt
        else -> wakeTime + 120
    }
    return start to (sleepStartedAt ?: sleepTime)
}
