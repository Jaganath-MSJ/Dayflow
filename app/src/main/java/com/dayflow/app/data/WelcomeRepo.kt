package com.dayflow.app.data

import com.dayflow.app.hhmm
import com.dayflow.app.csv
import com.dayflow.app.rules.*
import com.dayflow.app.uid

/** Applies the welcome screens' plan (RELEASE_1.1.0 §2, "On finish"). */
object WelcomeRepo {
    private val dao get() = Repo.dao
    private val SEEDED = setOf("m-wake", "m-office", "m-home", "m-sleep")

    /** One routine row on the plan: its template key, time and whether it's ticked. */
    data class Row(val key: String, val time: Int, val on: Boolean)

    /**
     * Ticked routines are created or kept with their times; unticked suggestions are not created, and sample routines
     * that were never used are removed (routines you made yourself stay). Picked habits are created (existing ones
     * kept). Medicine reminders follow the switch. Day types are applied if turned on. The answers are kept.
     */
    suspend fun apply(answers: List<String>, rows: List<Row>, habits: List<String>, medicineOn: Boolean, trackSleepWork: Boolean,
                      name: String, wake: Int, sleep: Int, dayTypes: Boolean, reminders: Boolean) = Repo.tx {
        val s = SettingsRepo.store
        s.name(name.trim()); s.wake(hhmm(wake)); s.sleepTime(hhmm(sleep)); s.trackSleepWork(trackSleepWork); s.notifications(reminders)
        val routines = dao.routinesOnce()
        rows.forEach { r ->
            val existing = routines.find { it.mkey == r.key }
            val t = ROUTINE_TEMPLATES[r.key]
            when {
                r.on && existing != null -> dao.putRoutine(existing.copy(usualTime = r.time, showOnHome = true,
                    days = if (existing.id in SEEDED && t != null) csv(t.days.sorted().map { it.toString() }) else existing.days))
                r.on && t != null -> {
                    val m = Routine(uid(), t.key, RoutineType.Routine, t.name, t.icon, t.color, 0, null, (routines.maxOfOrNull { it.sortOrder } ?: 0) + 1,
                        showOnHome = true, days = csv(t.days.sorted().map { it.toString() }), usualTime = r.time)
                    dao.putRoutine(m); t.steps.forEachIndexed { i, x -> dao.putStep(RoutineStep(uid(), m.id, x, i)) }
                }
                !r.on && existing != null && existing.id in SEEDED && existing.runs == 0 -> { dao.delRoutine(existing.id); dao.delStepsOf(existing.id) }
            }
        }
        // sample routines that weren't offered at all (e.g. Before office for a student) go too, if never used
        dao.routinesOnce().filter { it.id in SEEDED && it.runs == 0 && rows.none { r -> r.key == it.mkey } }
            .forEach { dao.delRoutine(it.id); dao.delStepsOf(it.id) }
        val have = dao.habitsOnce()
        habits.filter { it != "water" }.mapNotNull { HABIT_TEMPLATES[it] }.forEachIndexed { i, t ->
            if (have.none { it.name.equals(t.name, true) })
                dao.putHabit(Habit(uid(), t.name, t.icon, "#FFB347", if (t.count) HabitType.Count else HabitType.Tick, maxOf(1, t.goal), t.unit,
                    csv(t.days.sorted().map { it.toString() }), t.time?.let(::hhmm), t.time != null, have.size + i + 1))
        }
        if (!medicineOn) dao.medsOnce().forEach { dao.putMed(it.copy(enabled = false)) }
        if (dayTypes) DayTypesRepo.applyPreset(answers.firstOrNull()?.let { ANSWERS[it]?.preset } ?: "office")
        s.welcome(true, answers)
        Repo.touch()
    }

}
