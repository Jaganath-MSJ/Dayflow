package com.dayflow.app.rules

import com.dayflow.app.data.Habit
import com.dayflow.app.data.Routine
import com.dayflow.app.data.RoutineType
import com.dayflow.app.data.WATER_ID
import com.dayflow.app.data.onDays

/*
 * What is planned on a day (RELEASE_1.1.0 §3, §4, §8): the weekday must match AND the kind of day must match.
 * Anything not planned is "paused" for that day: hidden, not counted, streak kept, no reminders.
 */

/** A habit is planned when its weekdays and kinds match. Water is never paused by the kind of day. */
fun habitPlanned(h: Habit, dow: Int, kind: String?): Boolean =
    onDays(h.days, dow) && (h.id == WATER_ID || onKind(parseKinds(h.kinds), kind))

/**
 * A routine is on a day's plan (Today, the arc, the score) when it is a routine (not a place), has a usual
 * time, isn't paused ([Routine.showOnHome] false = paused), wasn't skipped with "Not today", and its weekdays
 * and kinds match.
 */
fun routinePlanned(m: Routine, dow: Int, kind: String?, skipped: Boolean = false): Boolean =
    m.type == RoutineType.Routine && m.showOnHome && m.usualTime != null && !skipped &&
        onDays(m.days, dow) && onKind(parseKinds(m.kinds), kind)

/**
 * Routines and habits that are scheduled on [dow] but paused by the kind of day — for "Paused today: …" and the
 * kind-of-day line ("Holiday day. Paused: Before office, Back home").
 */
fun pausedBy(kind: String?, dow: Int, routines: List<Routine>, habits: List<Habit>): List<String> {
    if (kind == null) return emptyList()
    val r = routines.filter { it.type == RoutineType.Routine && it.showOnHome && it.usualTime != null && onDays(it.days,
        dow) && !onKind(parseKinds(it.kinds), kind) }
    val h = habits.filter { it.id != WATER_ID && onDays(it.days, dow) && !onKind(parseKinds(it.kinds), kind) }
    return r.sortedBy { it.usualTime }.map { it.name } + h.sortedBy { it.sortOrder }.map { it.name }
}
