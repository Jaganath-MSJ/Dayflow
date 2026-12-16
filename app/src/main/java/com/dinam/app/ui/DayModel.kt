package com.dinam.app.ui

import com.dinam.app.minuteOfDay
import com.dinam.app.NO_TIME
import com.dinam.app.data.*
import com.dinam.app.today
import com.dinam.app.rules.*
import java.time.LocalDate

/*
 * The day as the 1.1.0 screens see it, computed from the ViewModel's live state with the rules (rules/).
 * Reading these in a composable subscribes it to the state they use.
 * "The app day" ends at 4 am (routineDay), so a routine finished at 00:30 belongs to the evening before.
 */

/** Today's app day. Re-read on [Vm.minute] so it flips at 4 am while the app stays open. */
fun Vm.appDate(): LocalDate = appDay
fun Vm.kindSetup(): KindSetup = kindSetupNow
/** The kind of [date]; null when day types are off. */
fun Vm.kindOn(date: LocalDate): String? = kindOf(date, kindSetup())
fun Vm.usualKind(date: LocalDate): String? = if (prefs.value.dayTypesOn) prefs.value.usualWeek.getOrNull(dowOf(date)) else null
fun Vm.kind(id: String?): DayKind? = kinds.value.find { it.id == id }

private fun Vm.skippedOn(date: LocalDate) = skipsByDay[date.toString()].orEmpty().map { it.momentId }.toSet()

/*
 * The plan of a day: today (and later) uses the live habits, routines and tasks; a past day uses them as they were
 * that day (plan history, data/History.kt), so changing a goal or a schedule today doesn't rewrite the days before.
 */
private fun Vm.past(date: LocalDate) = date.isBefore(appDate())
/**
 * Before the day you started (install, or Erase everything: Prefs.historyFrom) nothing was planned: those days score
 * "—" and are left out, instead of counting today's plan as missed (F-TOD-04 / F-DAT-03, 15 Dec 2026). A restored
 * backup brings its own start day.
 */
fun Vm.beforeStart(date: LocalDate): Boolean = prefs.value.historyFrom?.let { date.toString() < it } ?: false
fun Vm.habitsAt(date: LocalDate): List<Habit> = when { beforeStart(date) -> emptyList()
    past(date) -> history.habitsOn(date.toString(), habits.value); else -> habits.value }
fun Vm.allRoutinesAt(date: LocalDate): List<Routine> = when { beforeStart(date) -> emptyList()
    past(date) -> history.routinesOn(date.toString(), routines.value); else -> routines.value }
fun Vm.tasksAt(date: LocalDate): List<Task> = when { beforeStart(date) -> emptyList()
    past(date) -> history.tasksOn(date.toString(), tasks.value); else -> tasks.value }
/** [h] as it was on [date]; null when it didn't exist yet. */
fun Vm.habitAt(h: Habit, date: LocalDate): Habit? = when { beforeStart(date) -> null
    past(date) -> history.habitOn(date.toString(), h, h.id); else -> h }

/** Routines on [date]'s plan, in time order (rules.routinePlanned). */
fun Vm.routinesOn(date: LocalDate): List<Routine> {
    val k = kindOn(date); val dw = dowOf(date); val sk = skippedOn(date)
    return allRoutinesAt(date).filter { routinePlanned(it, dw, k, it.id in sk) }.sortedBy { it.usualTime }
}
/** Habits on [date]'s plan, water not included (it has its own card). */
fun Vm.habitsOn(date: LocalDate): List<Habit> {
    val k = kindOn(date); val dw = dowOf(date)
    return habitsAt(date).filter { it.id != WATER_ID && habitPlanned(it, dw, k) }.sortedBy { it.sortOrder }
}
/** Names of routines and habits paused on [date] by its kind of day. */
fun Vm.pausedOn(date: LocalDate): List<String> = pausedBy(kindOn(date), dowOf(date), allRoutinesAt(date), habitsAt(date))

fun Vm.routineDone(id: String, date: LocalDate) = runsByDay[date.toString()].orEmpty().any { it.momentId == id }
fun Vm.habitValue(id: String, date: LocalDate) = logIndex[date.toString() to id] ?: 0
/** Was [h] done on [date], by the goal it had that day? */
fun Vm.habitDone(h: Habit, date: LocalDate): Boolean {
    val then = habitAt(h, date) ?: return false
    val v = habitValue(h.id, date); return if (then.type == HabitType.Count) v >= then.goal else v > 0
}
fun Vm.water(): Habit? = habits.value.find { it.id == WATER_ID }

/** The day score of [date] (rules + dayScore): the same numbers on Today, Progress and the wrap-up. */
fun Vm.scoreOn(date: LocalDate): DayScore = scoreMemo.getOrPut(date) { computeScore(date) }

private fun Vm.computeScore(date: LocalDate): DayScore {
    val d = date.toString(); val today = date == appDate()
    return dayScore(d, dowOf(date), today, habitsAt(date), { habitValue(it, date) }, tasksAt(date),
        doneByDay[d].orEmpty().map { it.taskId }.toSet(),
        allRoutinesAt(date), runsByDay[d].orEmpty().map { it.momentId }.toSet(),
        kind = kindOn(date), skipped = skippedOn(date))
}

/** Today as the shared model sees it (rules.todayPlan): the same as the Today widget and the reminders (A4). */
fun Vm.todayPlan(): TodayPlan {
    val date = appDate(); val d = date.toString()
    return todayPlan(date, minute, kindOn(date), habits.value, { habitValue(it, date) },
        routines.value, runsByDay[d].orEmpty().map { it.momentId }.toSet(), skippedOn(date), active.value?.momentId,
        tasks.value, doneByDay[d].orEmpty().map { it.taskId }.toSet())
}

/** The routine to do next: running now, else the first not done whose time is within the last hour or later. */
fun Vm.upNext(): Routine? = todayPlan().next

/** Today's open tasks: overdue first, then today's, by time (Today shows up to 6). */
fun Vm.tasksToday(): Pair<List<Task>, List<Task>> = todayPlan().let { it.overdue to it.dueToday }

/** Day streak of a habit: days it wasn't planned (weekday or kind) are skipped (rules.streak). */
fun Vm.streakOf(h: Habit): Int = streaks[h.id] ?: computeStreak(h)

internal fun Vm.computeStreak(h: Habit): Int {
    val ks = kindSetup()
    // each day by the habit as it was then: not planned before it existed, its goal that day
    return streak(appDate(), { d -> habitPlannedOn(h, d, ks) }, { d -> habitDone(h, d) })
}


/** A habit's page numbers: streak now, best streak (last 371 days) and the share done of the last 14 planned days. */
data class HabitStats(val streak: Int, val best: Int, val pct14: Int)

/** Was [h] planned on [d], by the habit as it was then (plan history): not before it existed or on its old weekdays. */
fun Vm.habitPlannedOn(h: Habit, d: LocalDate, ks: KindSetup = kindSetup()): Boolean =
    habitAt(h, d)?.let { habitPlanned(it, dowOf(d), kindOf(d, ks)) } ?: false

fun Vm.habitStats(h: Habit): HabitStats = statsMemo.getOrPut(h.id) { computeStats(h) }

private fun Vm.computeStats(h: Habit): HabitStats {
    val today = appDate(); val ks = kindSetup()
    val planned = { d: LocalDate -> habitPlannedOn(h, d, ks) }
    val done = { d: LocalDate -> habitDone(h, d) }
    val p14 = (13 downTo 0).map { today.minusDays(it.toLong()) }.filter(planned)
    val pct = if (p14.isEmpty()) 0 else p14.count(done) * 100 / p14.size
    return HabitStats(streakOf(h), bestStreak((370 downTo 0).map { today.minusDays(it.toLong()) }, planned, done), pct)
}

private fun Vm.finishOf(mkey: String, date: LocalDate): Int? {
    val id = routines.value.find { it.mkey == mkey }?.id ?: return null
    return runsByDay[date.toString()].orEmpty().filter { it.momentId == id }.maxByOrNull { it.ts }?.let { minuteOfDay(it.ts) }
}
/** Sleep hours are tracked only with both "I woke up" and "Going to sleep"; work only with "Before office" and "Back home"
 *  (decided 15 Dec 2026: with one of them deleted, those hours aren't shown). */
fun Vm.sleepTracked(): Boolean = routines.value.let { r -> r.any { it.mkey == "wake" } && r.any { it.mkey == "sleep" } }
fun Vm.workTracked(): Boolean = routines.value.let { r -> r.any { it.mkey == "office" } && r.any { it.mkey == "home" } }

/** The night that ended on the morning of [date]: Going to sleep finished the evening before → I woke up finished. */
fun Vm.nightEnding(date: LocalDate): Night? = nightOf(finishOf("sleep", date.minusDays(1)), finishOf("wake", date))
/** Work on [date]: Before office finished → Back home finished. */
fun Vm.workOn(date: LocalDate): WorkDay? = workOf(finishOf("office", date), finishOf("home", date))

/** Medicine doses due within the next 90 minutes and not taken (Today). */
fun Vm.medsDueSoon(): List<Pair<Medicine, String>> {
    val d = today(); val now = minute   // medicine follows the clock (calendar day)
    return meds.value.filter { it.enabled }.flatMap { m -> timesOf(m.id).map { m to it } }
        .filter { (m, t) -> (com.dinam.app.tmin(t) ?: NO_TIME) <= now + 90 &&
            medLogIndex[d to MedicineRepo.doseKey(m.id, t)]?.takenAt == null }
        .sortedBy { com.dinam.app.tmin(it.second) }
}
