package com.dayflow.app.rules

/*
 * Time per step in a running routine (RELEASE_1.1.0 §4). Minutes are optional per step; Ready by is optional.
 */

/** A step as the runner sees it. */
data class Step(val id: String, val minutes: Int?, val checked: Boolean = false, val skipped: Boolean = false)

/** Minutes of the whole routine ("about 11 min"); null when no step has minutes. */
fun totalMinutes(steps: List<Step>): Int? = steps.mapNotNull { it.minutes }.takeIf { it.isNotEmpty() }?.sum()

/** Minutes still to go: steps not ticked and not skipped. */
fun minutesLeft(steps: List<Step>): Int = steps.filter { !it.checked && !it.skipped }.sumOf { it.minutes ?: 0 }

/** The step to do now ("Now, 3 min"): the first not ticked and not skipped. */
fun currentStep(steps: List<Step>): Step? = steps.firstOrNull { !it.checked && !it.skipped }

/** When it should be done if started at / continued at [now] (minutes since midnight). */
fun eta(steps: List<Step>, now: Int): Int = now + minutesLeft(steps)

/**
 * Minutes late against Ready by: > 0 late ("About 4 min late"), ≤ 0 on time. Null when there is no Ready by or no
 * step has minutes (nothing to say).
 */
fun lateBy(steps: List<Step>, now: Int, readyBy: Int?): Int? =
    if (readyBy == null || totalMinutes(steps) == null) null else eta(steps, now) - readyBy
