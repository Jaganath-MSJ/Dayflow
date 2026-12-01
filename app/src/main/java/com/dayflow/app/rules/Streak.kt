package com.dayflow.app.rules

import java.time.LocalDate

/**
 * Day streak (RELEASE_1.1.0 §5): count back from today over the days the item was planned. Days it wasn't
 * planned (weekday off, paused by the kind of day, "Not today") are skipped, never broken. Today only counts once
 * done; an unfinished today doesn't break the streak yet.
 *
 * @param planned was the item planned on that day
 * @param done was it done on that day
 * @param maxDays how far back to look
 */
fun streak(today: LocalDate, planned: (LocalDate) -> Boolean, done: (LocalDate) -> Boolean, maxDays: Int = 370): Int {
    var d = today; var n = 0
    if (planned(d) && !done(d)) d = d.minusDays(1)
    repeat(maxDays) {
        if (planned(d)) { if (done(d)) n++ else return n }
        d = d.minusDays(1)
    }
    return n
}

/** Best streak in the given days (oldest first), with the same skip rule. */
fun bestStreak(days: List<LocalDate>, planned: (LocalDate) -> Boolean, done: (LocalDate) -> Boolean): Int {
    var best = 0; var cur = 0
    days.forEach { d -> if (planned(d)) { if (done(d)) { cur++; best = maxOf(best, cur) } else cur = 0 } }
    return best
}
