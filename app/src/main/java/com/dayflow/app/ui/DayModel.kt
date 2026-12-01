package com.dayflow.app.ui

import com.dayflow.app.calOfMs
import com.dayflow.app.data.*
import com.dayflow.app.dstr
import com.dayflow.app.rules.*
import java.time.LocalDate
import java.util.Calendar

/*
 * The day as the 1.1.0 screens see it, computed from the ViewModel's live state with the rules (rules/).
 * Reading these in a composable subscribes it to the state they use.
 * "The app day" ends at 4 am (routineDay), so a routine finished at 00:30 belongs to the evening before.
 */

/** Today's app day. Re-read on [Vm.minute] so it flips at 4 am while the app stays open. */
fun Vm.appDate(): LocalDate { minute.let { }; return LocalDate.parse(routineDay()) }
fun Vm.kindSetup(): KindSetup = KindSetup(prefs.value.dayTypesOn, kinds.value.map { KindDef(it.id, it.newPaused) },
    prefs.value.usualWeek, kindChanges.value.associate { LocalDate.parse(it.date) to it.kindId })
/** The kind of [date]; null when day types are off. */
fun Vm.kindOn(date: LocalDate): String? = kindOf(date, kindSetup())
fun Vm.usualKind(date: LocalDate): String? = if (prefs.value.dayTypesOn) prefs.value.usualWeek.getOrNull(dowOf(date)) else null
fun Vm.kind(id: String?): DayKind? = kinds.value.find { it.id == id }

private fun Vm.skippedOn(date: LocalDate) = skips.value.filter { it.date == date.toString() }.map { it.momentId }.toSet()

/** Routines on [date]'s plan, in time order (rules.routinePlanned). */
fun Vm.routinesOn(date: LocalDate): List<Moment> {
    val k = kindOn(date); val dw = dowOf(date); val sk = skippedOn(date)
    return moments.value.filter { routinePlanned(it, dw, k, it.id in sk) }.sortedBy { it.usualTime }
}
/** Habits on [date]'s plan, water not included (it has its own card). */
fun Vm.habitsOn(date: LocalDate): List<Habit> {
    val k = kindOn(date); val dw = dowOf(date)
    return habits.value.filter { it.id != WATER_ID && habitPlanned(it, dw, k) }.sortedBy { it.sortOrder }
}
/** Names of routines and habits paused on [date] by its kind of day. */
fun Vm.pausedOn(date: LocalDate): List<String> = pausedBy(kindOn(date), dowOf(date), moments.value, habits.value)

fun Vm.routineDone(id: String, date: LocalDate) = runs.value.any { it.momentId == id && it.date == date.toString() }
fun Vm.habitValue(id: String, date: LocalDate) = logIndex[date.toString() to id] ?: 0
fun Vm.habitDone(h: Habit, date: LocalDate): Boolean {
    val v = habitValue(h.id, date); return if (h.type == HabitType.Count) v >= h.goal else v > 0
}
fun Vm.water(): Habit? = habits.value.find { it.id == WATER_ID }

/** The day score of [date] (rules + dayScore): the same numbers on Today, Progress and the wrap-up. */
fun Vm.scoreOn(date: LocalDate): DayScore {
    val d = date.toString(); val today = date == appDate()
    return dayScore(d, dowOf(date), today, habits.value, { habitValue(it, date) }, tasks.value,
        taskDone.value.filter { it.date == d }.map { it.taskId }.toSet(),
        moments.value, runs.value.filter { it.date == d }.map { it.momentId }.toSet(),
        kind = kindOn(date), skipped = skippedOn(date))
}

/** The routine to do next: running now, else the first not done whose time is within the last hour or later. */
fun Vm.upNext(): Moment? {
    val date = appDate(); val running = active.value?.momentId
    val open = routinesOn(date).filter { !routineDone(it.id, date) }
    open.find { it.id == running }?.let { return it }
    val now = minute + if (minute < ROUTINE_DAY_ENDS_AT_HOUR * 60) 1440 else 0
    return open.find { (it.usualTime ?: 0) >= now - 60 } ?: open.firstOrNull()
}

/** Today's open tasks: overdue first, then today's, by time (Today shows up to 6). */
fun Vm.tasksToday(): Pair<List<Task>, List<Task>> {
    val d = appDate().toString(); val dw = dowOf(appDate())
    val open = tasks.value.filter { TaskRepo.onToday(it, d, dw) }
    val overdue = open.filter { it.date != null && it.date < d }.sortedBy { it.date }
    return overdue to (open - overdue.toSet()).sortedBy { com.dayflow.app.tmin(it.time) ?: 9999 }
}

/** Day streak of a habit: days it wasn't planned (weekday or kind) are skipped (rules.streak). */
fun Vm.streakOf(h: Habit): Int {
    val ks = kindSetup()
    return streak(appDate(), { d -> habitPlanned(h, dowOf(d), kindOf(d, ks)) }, { d -> habitDone(h, d) })
}

/** Minutes since midnight of [ms]. */
fun minuteOf(ms: Long): Int = calOfMs(ms).let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }

private fun Vm.finishOf(mkey: String, date: LocalDate): Int? {
    val id = moments.value.find { it.mkey == mkey }?.id ?: return null
    return runs.value.filter { it.momentId == id && it.date == date.toString() }.maxByOrNull { it.ts }?.let { minuteOf(it.ts) }
}
/** The night that ended on the morning of [date]: Going to sleep finished the evening before → I woke up finished. */
fun Vm.nightEnding(date: LocalDate): Night? = nightOf(finishOf("sleep", date.minusDays(1)), finishOf("wake", date))
/** Work on [date]: Before office finished → Back home finished. */
fun Vm.workOn(date: LocalDate): WorkDay? = workOf(finishOf("office", date), finishOf("home", date))

/** Medicine doses due within the next 90 minutes and not taken (Today). */
fun Vm.medsDueSoon(): List<Pair<Medicine, String>> {
    val d = dstr(Calendar.getInstance()); val now = minute
    return meds.value.filter { it.enabled }.flatMap { m -> timesOf(m.id).map { m to it } }
        .filter { (m, t) -> (com.dayflow.app.tmin(t) ?: 9999) <= now + 90 &&
            medLogs.value.none { it.date == d && it.medId == MedicineRepo.doseKey(m.id, t) && it.takenAt != null } }
        .sortedBy { com.dayflow.app.tmin(it.second) }
}
