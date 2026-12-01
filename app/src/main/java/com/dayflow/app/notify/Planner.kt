package com.dayflow.app.notify

import android.content.Context
import com.dayflow.app.*
import com.dayflow.app.R
import com.dayflow.app.data.*
import com.dayflow.app.rules.*
import java.time.LocalDate
import java.time.LocalDateTime

/*
 * Every reminder of a day, planned from the data (RELEASE_1.1.0 §9). Each one has a stable key —
 * kind:id:date:time — so it fires once (ISS-12), and its buttons act on that date, never on today by mistake.
 */

enum class Kind { Water, Habit, Task, Med, Routine, Briefing, WrapUp, BeforeBed, Late }

/**
 * One planned notification. [at]: minutes since midnight on [date]. [ringsInQuiet]: may ring during quiet hours
 * (medicines set to ring through). [lateBy]: how long after [at] it is still worth showing (null = any time today).
 */
data class Notice(
    val key: String, val kind: Kind, val at: Int, val date: String,
    val title: String, val body: String, val ref: String = "",
    val ringsInQuiet: Boolean = false, val lateBy: Int? = null, val color: String? = null,
    /** for Before bed: the single open tick habit, so the button can be Done */
    val single: String? = null,
)

/** Notification ids: all water reminders share one (a new slot replaces the old); summaries share one (Before bed replaces the wrap-up). */
const val WATER_NOTIF_ID = 4242
const val SUMMARY_NOTIF_ID = 4343
const val RUNNING_NOTIF_ID = 4444
fun nid(key: String) = when {
    key.startsWith("w:") -> WATER_NOTIF_ID
    key.startsWith("wrap:") || key.startsWith("bed:") -> SUMMARY_NOTIF_ID
    else -> key.hashCode()
}

private fun hhmm(m: Int) = "${pad(m / 60)}:${pad(m % 60)}"
private fun minuteOfMs(ms: Long) = calOfMs(ms).let { it.get(java.util.Calendar.HOUR_OF_DAY) * 60 + it.get(java.util.Calendar.MINUTE) }

/** Is it quiet now? From finishing Going to sleep until I woke up; otherwise between the Profile sleep and wake-up times. */
fun isQuiet(p: Prefs, minute: Int, wokeToday: Boolean): Boolean {
    if (!p.quietSleep) return false
    if (p.sleeping) return true
    val sleep = tmin(p.sleep) ?: return false; val wake = tmin(p.wake) ?: return false
    val inNight = if (sleep < wake) minute in sleep until wake else minute >= sleep || minute < wake
    // finished I woke up before the wake-up time: the morning is no longer quiet
    return inNight && !(wokeToday && minute < wake)
}

/** Everything that could notify today, whether due yet or not. Reads the data as it is now. */
suspend fun planDay(ctx: Context, now: LocalDateTime): List<Notice> {
    val dao = Repo.dao; val p = SettingsRepo.current()
    val date = now.toLocalDate(); val d = date.toString(); val dw = dowOf(date)
    val ks = DayRepo.kindSetup(); val kind = kindOf(date, ks)
    val moments = dao.momentsOnce(); val runsToday = dao.runsOnce().filter { it.date == d }
    val active = dao.activeOnce()
    val out = mutableListOf<Notice>()
    val wake = tmin(p.wake) ?: 390; val sleep = tmin(p.sleep) ?: 1380
    val wakeM = moments.find { it.mkey == "wake" }; val sleepM = moments.find { it.mkey == "sleep" }
    val wokeAt = runsToday.filter { it.momentId == wakeM?.id }.maxOfOrNull { it.ts }?.let(::minuteOfMs)
    val sleepStarted = active?.takeIf { it.momentId == sleepM?.id }?.startedAt?.let(::minuteOfMs)
        ?: runsToday.filter { it.momentId == sleepM?.id }.maxOfOrNull { it.ts }?.let(::minuteOfMs)
    val habits = dao.habitsOnce()

    // water: the interval counts from the last glass (ISS-39); the text says what has been drunk (ISS-40)
    habits.find { it.id == WATER_ID }?.let { w ->
        val ml = HabitRepo.logVal(d, WATER_ID); val last = p.lastGlassOn(d)
        val (start, end) = waterWindow(wake, sleep, wakeM != null && wakeM.showOnHome, wokeAt, sleepStarted)
        val slot = dueWaterSlot(now.hour * 60 + now.minute, start, end, p.waterInterval, last, ml >= w.goal)
        val next = nextWaterSlot(now.hour * 60 + now.minute, start, end, p.waterInterval, last, ml >= w.goal)
        val body = ctx.getString(R.string.n_water_body, fmtMl(ml), fmtMl(w.goal)) +
            (last?.let { " · " + ctx.getString(R.string.n_water_last, fmtT(hhmm(it))) } ?: "")
        listOfNotNull(slot, next).distinct().forEach { s ->
            out += Notice("w:$d:$s", Kind.Water, s, d, ctx.getString(R.string.n_water_title), body, WATER_ID)
        }
    }
    // habits at their reminder time (planned that day: weekday and kind)
    habits.filter { it.id != WATER_ID && it.remind && it.time != null && habitPlanned(it, dw, kind) && !HabitRepo.doneHabit(it, d) }.forEach { h ->
        val at = tmin(h.time) ?: return@forEach
        out += Notice("h:${h.id}:$d:${h.time}", Kind.Habit, at, d, "${h.icon} ${h.name}", ctx.getString(R.string.n_habit_body, fmtT(h.time)), h.id)
    }
    // tasks with "Remind me at the time"
    dao.tasksOnce().filter { !it.done && it.notify && it.time != null && TaskRepo.dueOn(it, d, dw) }.forEach { t ->
        val at = tmin(t.time) ?: return@forEach
        out += Notice("t:${t.id}:$d:${t.time}", Kind.Task, at, d, "⏰ ${t.title}", ctx.getString(R.string.n_task_body, fmtT(t.time)), t.id)
    }
    // medicine doses not taken
    dao.medsOnce().filter { it.enabled }.forEach { m ->
        dao.timesOf(m.id).forEach { tm ->
            val at = tmin(tm) ?: return@forEach
            if (!MedicineRepo.doseTaken(m.id, tm, d))
                out += Notice(MedicineRepo.medNotifKey(m.id, d, tm), Kind.Med, at, d, "💊 ${m.name}",
                    listOf(m.dose, fmtT(tm)).filter { it.isNotBlank() }.joinToString(" · "), MedicineRepo.doseKey(m.id, tm), ringsInQuiet = m.overrideQuiet)
        }
    }
    // routines at their usual time, unless done, running or skipped
    val skipped = dao.skipsOnce().filter { it.date == d }.map { it.momentId }.toSet()
    val items = dao.mitemsOnce()
    moments.filter { routinePlanned(it, dw, kind, it.id in skipped) && runsToday.none { r -> r.momentId == it.id } && active?.momentId != it.id }.forEach { m ->
        val at = m.usualTime ?: return@forEach
        val its = items.filter { it.momentId == m.id }; val mins = totalMinutes(its.map { Step(it.id, it.minutes) })
        val body = ctx.resources.getQuantityString(R.plurals.n_routine_things, its.size, its.size) +
            (mins?.let { ctx.getString(R.string.n_routine_min, it) } ?: "") + (m.readyBy?.let { ctx.getString(R.string.n_routine_ready, fmtT(hhmm(it))) } ?: "")
        out += Notice("r:${m.id}:$d:${hhmm(at)}", Kind.Routine, at, d, "${m.icon} ${m.name}", body, m.id, lateBy = 120, color = m.color)
    }
    // running late (once per run)
    if (active != null && p.liveLate) {
        val m = moments.find { it.id == active.momentId }
        if (m?.readyBy != null) {
            val ck = uncsv(active.checked).toSet(); val sk = uncsv(active.skipped).toSet()
            val steps = items.filter { it.momentId == m.id }.sortedBy { it.sortOrder }.map { Step(it.id, it.minutes, it.id in ck, it.id in sk) }
            if (totalMinutes(steps) != null) {
                val lateAt = m.readyBy - minutesLeft(steps)   // from this minute on, finishing on time is no longer possible
                val late = lateBy(steps, now.hour * 60 + now.minute, m.readyBy) ?: 0
                out += Notice("late:${m.id}:${active.startedAt}", Kind.Late, lateAt.coerceAtLeast(0), d,
                    ctx.getString(R.string.n_late_title, m.name), ctx.getString(R.string.n_late_body, late.coerceAtLeast(1), fmtT(hhmm(m.readyBy))), m.id, color = m.color)
            }
        }
    }
    // morning briefing
    if (p.morningOn) {
        val at = tmin(p.morningAt) ?: wake
        out += Notice("brief:$d", Kind.Briefing, at, d, ctx.getString(R.string.n_brief_title), briefing(ctx, p, date, kind, moments, items), lateBy = 180)
    }
    // evening wrap-up, and habits left before bed (which replaces it)
    val habitsLeft = habits.filter { it.id != WATER_ID && habitPlanned(it, dw, kind) && !HabitRepo.doneHabit(it, d) }
    val bedStarted = sleepStarted != null || p.sleeping
    if (p.beforeBedOn && habitsLeft.isNotEmpty() && !bedStarted) {
        val at = sleep - p.beforeBedMin
        val one = habitsLeft.singleOrNull()?.takeIf { it.type == HabitType.Tick }
        out += Notice("bed:$d", Kind.BeforeBed, at, d, ctx.getString(R.string.n_bed_title),
            if (habitsLeft.size == 1) ctx.getString(R.string.n_bed_one, habitsLeft[0].name) else ctx.getString(R.string.n_bed_many, habitsLeft.joinToString(", ") { it.name }),
            lateBy = p.beforeBedMin + 120, single = one?.id)
    }
    if (p.wrapUpOn && p.wrappedOn != d && !bedStarted) {
        val at = tmin(p.wrapUpAt) ?: (sleep - 60)
        val tasks = dao.tasksOnce().count { TaskRepo.onToday(it, d, dw) }
        val left = habitsLeft.size + tasks
        out += Notice("wrap:$d", Kind.WrapUp, at, d, ctx.getString(R.string.n_wrap_title),
            if (left > 0) ctx.resources.getQuantityString(R.plurals.n_wrap_left, left, left) else ctx.getString(R.string.n_wrap_done), lateBy = 180)
    }
    return out
}

/** The morning briefing text, following Settings › Morning and evening. */
private suspend fun briefing(ctx: Context, p: Prefs, date: LocalDate, kind: String?, moments: List<Moment>, items: List<MomentItem>): String {
    val d = date.toString(); val dw = dowOf(date); val dao = Repo.dao
    val lines = mutableListOf<String>()
    if (BriefPart.Kind in p.morningParts && kind != null) dao.kindsOnce().find { it.id == kind }?.let { lines += it.icon + " " + ctx.getString(R.string.n_brief_kind, it.name) }
    if (BriefPart.Routine in p.morningParts) {
        moments.filter { routinePlanned(it, dw, kind) && it.mkey != "wake" }.minByOrNull { it.usualTime ?: 9999 }?.let { m ->
            val mins = totalMinutes(items.filter { it.momentId == m.id }.map { Step(it.id, it.minutes) })
            lines += m.icon + " " + (if (mins != null) ctx.getString(R.string.n_brief_first_min, m.name, fmtT(hhmm(m.usualTime!!)), mins)
                else ctx.getString(R.string.n_brief_first, m.name, fmtT(hhmm(m.usualTime!!))))
        }
    }
    if (BriefPart.Tasks in p.morningParts) {
        val open = dao.tasksOnce().filter { TaskRepo.onToday(it, d, dw) }
        if (open.isNotEmpty()) {
            val overdue = open.count { it.date != null && it.date < d }
            lines += "📝 " + ctx.resources.getQuantityString(R.plurals.n_brief_tasks, open.size, open.size) + (if (overdue > 0) ctx.getString(R.string.n_brief_overdue, overdue) else "")
            open.filter { it.time == null }.takeIf { it.isNotEmpty() }?.let { u -> lines += ctx.getString(R.string.n_brief_untimed, u.joinToString(", ") { it.title }) }
        }
    }
    if (BriefPart.Meds in p.morningParts) {
        val doses = dao.medsOnce().filter { it.enabled }.flatMap { m -> dao.timesOf(m.id) }.sorted()
        if (doses.isNotEmpty()) lines += "💊 " + ctx.resources.getQuantityString(R.plurals.n_brief_meds, doses.size, doses.size, fmtT(doses.first()))
    }
    return lines.joinToString("\n").ifEmpty { ctx.getString(R.string.n_brief_nothing) }
}

/**
 * One reminder pass: posts what is due and hasn't been shown, unless snoozed, quiet (except medicines set to ring
 * through) or too late to matter. Then schedules the next wake-up and refreshes the running-routine notification.
 */
suspend fun runReminders(ctx: Context, now: LocalDateTime = LocalDateTime.now()) {
    DayRepo.rollDay()
    val p = SettingsRepo.current(); val minute = now.hour * 60 + now.minute; val nowMs = nowMs()
    val plan = planDay(ctx, now)
    if (p.notifications) {
        val snoozes = Repo.dao.snoozes().associate { it.key to it.until }
        val shown = Repo.dao.notified().map { it.key }.toSet()
        val wakeId = Repo.dao.momentsOnce().find { it.mkey == "wake" }?.id
        val woke = Repo.dao.runsOnce().any { it.date == now.toLocalDate().toString() && it.momentId == wakeId }
        val quiet = isQuiet(p, minute, woke)
        val due = plan.filter { n -> n.at <= minute && (n.lateBy == null || minute - n.at <= n.lateBy) && n.key !in shown &&
            (snoozes[n.key]?.let { nowMs >= it } ?: true) && (!quiet || n.ringsInQuiet) }
        // water: only the latest slot; summaries: Before bed wins over the wrap-up when both are due
        val water = due.filter { it.kind == Kind.Water }.maxByOrNull { it.at }
        val bed = due.find { it.kind == Kind.BeforeBed }
        due.filter { it.kind != Kind.Water && !(bed != null && it.kind == Kind.WrapUp) }.plus(listOfNotNull(water)).forEach { n ->
            Repo.dao.putNotified(Notified(n.key, nowMs)); Notifier.post(ctx, n)
        }
    }
    Repo.touch()   // re-plans the next pass (refresh), and widgets and Today re-read time-based state
}
