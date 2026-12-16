package com.dinam.app.notify

import android.content.Context
import com.dinam.app.*
import com.dinam.app.R
import com.dinam.app.data.*
import kotlinx.coroutines.sync.withLock
import com.dinam.app.rules.*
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


/** Is it quiet now? From finishing Going to sleep until I woke up; otherwise between the Profile sleep and wake-up times. */
fun isQuiet(p: Prefs, minute: Int, wokeToday: Boolean, nowMs: Long = com.dinam.app.nowMs()): Boolean {
    if (!p.quietSleep) return false
    // asleep: quiet until the Profile wake-up time, even if "I woke up" isn't finished; forgetting it (or deleting it)
    // used to keep every reminder silent for good (F-PLN-02 / F-REM-02, 15 Dec 2026)
    if (p.sleeping && nowMs < sleepQuietUntil(p)) return true
    val sleep = tmin(p.sleep) ?: return false; val wake = tmin(p.wake) ?: return false
    val inNight = if (sleep < wake) minute in sleep until wake else minute >= sleep || minute < wake
    // finished I woke up before the wake-up time: the morning is no longer quiet
    return inNight && !(wokeToday && minute < wake)
}

/** When the quiet hours of a night that began with "Going to sleep" end: the first Profile wake-up time after it. */
fun sleepQuietUntil(p: Prefs): Long {
    val zone = java.time.ZoneId.systemDefault()
    val start = java.time.Instant.ofEpochMilli(p.sleepStart).atZone(zone)
    val wake = tmin(p.wake) ?: (6 * 60 + 30)
    var at = start.toLocalDate().atStartOfDay(zone).plusMinutes(wake.toLong())
    if (!at.isAfter(start)) at = at.plusDays(1)
    return at.toInstant().toEpochMilli()
}

/** What a day's reminders are planned from, read once (C4: [planDay] is split by kind of reminder). */
private class Day(
    val ctx: Context, val p: Prefs, val now: LocalDateTime, val date: LocalDate, val kind: String?,
    val routines: List<Routine>, val steps: List<RoutineStep>, val active: Active?, val habits: List<Habit>,
    val openTasks: List<Task>, val plan: TodayPlan,
    /** minute I woke up finished today, and Going to sleep started (or finished), if they did */
    val wokeAt: Int?, val sleepStarted: Int?,
) {
    val d = date.toString(); val dw = dowOf(date); val minute = now.hour * 60 + now.minute
}

/** Everything that could notify today, whether due yet or not. Reads the data as it is now. */
suspend fun planDay(ctx: Context, now: LocalDateTime): List<Notice> {
    val dao = Repo.dao; val p = SettingsRepo.current()
    val date = now.toLocalDate(); val d = date.toString()
    val kind = kindOf(date, DayRepo.kindSetup())
    val routines = dao.routinesOnce(); val runsToday = dao.runsOn(d); val active = dao.activeOnce()
    val wakeM = routines.find { it.mkey == "wake" }; val sleepM = routines.find { it.mkey == "sleep" }
    val wokeAt = runsToday.filter { it.momentId == wakeM?.id }.maxOfOrNull { it.ts }?.let(::minuteOfDay)
    val sleepStarted = active?.takeIf { it.momentId == sleepM?.id }?.startedAt?.let(::minuteOfDay)
        ?: runsToday.filter { it.momentId == sleepM?.id }.maxOfOrNull { it.ts }?.let(::minuteOfDay)
    val habits = dao.habitsOnce(); val openTasks = dao.openTasksOnce()
    // the same model as the Today screen and widget (A4): what is planned, open and on today's list
    val logs = habits.associate { it.id to HabitRepo.logVal(d, it.id) }
    val plan = todayPlan(date, now.hour * 60 + now.minute, kind, habits, { logs[it] ?: 0 }, routines,
        runsToday.map { it.momentId }.toSet(), dao.skipsOn(d).map { it.momentId }.toSet(), active?.momentId, openTasks, emptySet())
    val day = Day(ctx, p, now, date, kind, routines, dao.stepsOnce(), active, habits, openTasks, plan, wokeAt, sleepStarted)
    return waterNotices(day) + habitNotices(day) + taskNotices(day) + medicineNotices(day) + routineNotices(day) +
        listOfNotNull(lateNotice(day)) + summaryNotices(day)
}

/** Water: the interval counts from the last glass (ISS-39); the text says what has been drunk (ISS-40). */
private suspend fun waterNotices(x: Day): List<Notice> = with(x) {
    val w = habits.find { it.id == WATER_ID } ?: return emptyList()
    val ml = HabitRepo.logVal(d, WATER_ID); val last = p.lastGlassOn(d)
    val wakeM = routines.find { it.mkey == "wake" }
    val (start, end) = waterWindow(p.wakeMin, p.sleepMin, wakeM != null && wakeM.showOnHome, wokeAt, sleepStarted)
    val slot = dueWaterSlot(minute, start, end, p.waterInterval, last, ml >= w.goal)
    val next = nextWaterSlot(minute, start, end, p.waterInterval, last, ml >= w.goal)
    val body = ctx.getString(R.string.n_water_body, fmtMl(ml), fmtMl(w.goal)) +
        (last?.let { " · " + ctx.getString(R.string.n_water_last, fmtT(hhmm(it))) } ?: "")
    listOfNotNull(slot, next).distinct().map { s -> Notice("w:$d:$s", Kind.Water, s, d, ctx.getString(R.string.n_water_title), body, WATER_ID) }
}

/**
 * How long after its time a habit reminder is still shown (minutes). After that the moment has passed: set up Dinam
 * at 6 pm and a 6:45 am "Meditate" reminder doesn't arrive that evening. Today and the before-bed reminder still list it.
 */
const val HABIT_LATE_BY = 180

/** Habits at their reminder time (planned that day: weekday and kind), unless done. */
private suspend fun habitNotices(x: Day): List<Notice> = with(x) {
    plan.habits.filter { it.remind && it.time != null && !HabitRepo.doneHabit(it, d) }.mapNotNull { h ->
        val at = tmin(h.time) ?: return@mapNotNull null
        Notice("h:${h.id}:$d:${h.time}", Kind.Habit, at, d, "${h.icon} ${h.name}", ctx.getString(R.string.n_habit_body, fmtT(h.time)), h.id,
            lateBy = HABIT_LATE_BY)
    }
}

/** Tasks with "Remind me at the time". */
private fun taskNotices(x: Day): List<Notice> = with(x) {
    // a time before 4 am is the end of its app day (decided Dec 2026, TC-REM-044): a daily "Night check" at 1:00
    // reminds at 1:00 that night. After midnight the app day is still yesterday, so its 00:00–03:59 tasks are due
    // now; from 4 am a 00:00–03:59 task waits for tonight instead of being sent hours late
    val dayEnd = com.dinam.app.data.ROUTINE_DAY_ENDS_AT_HOUR * 60
    val night = minute < dayEnd
    val appDay = if (night) date.minusDays(1) else date
    val ad = appDay.toString(); val adw = com.dinam.app.rules.dowOf(appDay)
    openTasks.filter { !it.done && it.notify && it.time != null && taskDueOn(it, ad, adw) }.mapNotNull { t ->
        val at = tmin(t.time) ?: return@mapNotNull null
        if (night != (at < dayEnd)) return@mapNotNull null
        Notice("t:${t.id}:$ad:${t.time}", Kind.Task, at, d, "⏰ ${t.title}", ctx.getString(R.string.n_task_body, fmtT(t.time)), t.id)
    }
}

/** Medicine doses not taken yet. */
private suspend fun medicineNotices(x: Day): List<Notice> = with(x) {
    val dao = Repo.dao; val out = mutableListOf<Notice>()
    dao.medsOnce().filter { it.enabled }.forEach { m ->
        dao.timesOf(m.id).forEach { tm ->
            val at = tmin(tm) ?: return@forEach
            if (!MedicineRepo.doseTaken(m.id, tm, d))
                out += Notice(MedicineRepo.medNotifKey(m.id, d, tm), Kind.Med, at, d, "💊 ${m.name}",
                    listOf(m.dose, fmtT(tm)).filter { it.isNotBlank() }.joinToString(" · "), MedicineRepo.doseKey(m.id, tm),
                    ringsInQuiet = m.overrideQuiet)
        }
    }
    out
}

/** Routines at their usual time, unless done, running or skipped. */
private fun routineNotices(x: Day): List<Notice> = with(x) {
    plan.openRoutines.filter { active?.momentId != it.id }.mapNotNull { m ->
        val at = m.usualTime ?: return@mapNotNull null
        val its = steps.filter { it.momentId == m.id }; val mins = totalMinutes(its.map { Step(it.id, it.minutes) })
        val body = ctx.resources.getQuantityString(R.plurals.n_routine_things, its.size, its.size) +
            (mins?.let { ctx.getString(R.string.n_routine_min, it) } ?: "") +
            (m.readyBy?.let { ctx.getString(R.string.n_routine_ready, fmtT(hhmm(it))) } ?: "")
        // "Going to sleep" is at the sleep time, the first quiet minute: it may ring then, for 30 minutes (F-REM-05)
        val bedtime = m.mkey == "sleep"
        Notice("r:${m.id}:$d:${hhmm(at)}", Kind.Routine, at, d, "${m.icon} ${m.name}", body, m.id, lateBy = if (bedtime) 30 else 120,
            color = m.color, ringsInQuiet = bedtime)
    }
}

/** Running late with the routine that's running (once per run), when it has step times and a "ready by". */
private fun lateNotice(x: Day): Notice? = with(x) {
    val a = active?.takeIf { p.liveLate } ?: return null
    val m = routines.find { it.id == a.momentId }?.takeIf { it.readyBy != null } ?: return null
    val readyBy = m.readyBy!!
    val ck = uncsv(a.checked).toSet(); val sk = uncsv(a.skipped).toSet()
    val its = steps.filter { it.momentId == m.id }.sortedBy { it.sortOrder }.map { Step(it.id, it.minutes, it.id in ck, it.id in sk) }
    if (totalMinutes(its) == null) return null
    val late = lateBy(its, minute, readyBy) ?: 0
    // from this minute on, finishing on time is no longer possible; from the wrapped late figure, so a Ready by just
    // after midnight isn't "late" at 23:50 (TC-RUN-012)
    val lateAt = (minute - late).coerceIn(0, 1439)
    Notice("late:${m.id}:${a.startedAt}", Kind.Late, lateAt.coerceAtLeast(0), d, ctx.getString(R.string.n_late_title, m.name),
        ctx.getString(R.string.n_late_body, late.coerceAtLeast(1), fmtT(hhmm(readyBy))), m.id, color = m.color)
}

/** The morning briefing, the evening wrap-up, and habits left before bed (which replaces the wrap-up when both are due). */
private suspend fun summaryNotices(x: Day): List<Notice> = with(x) {
    val out = mutableListOf<Notice>()
    if (p.morningOn) out += Notice("brief:$d", Kind.Briefing, p.morningMin, d, ctx.getString(R.string.n_brief_title),
        briefing(ctx, p, date, kind, routines, steps, plan), lateBy = 180)
    val habitsLeft = plan.habits.filter { !HabitRepo.doneHabit(it, d) }
    val bedStarted = sleepStarted != null || p.sleeping
    if (p.beforeBedOn && habitsLeft.isNotEmpty() && !bedStarted) {
        val one = habitsLeft.singleOrNull()?.takeIf { it.type == HabitType.Tick }
        val body = if (habitsLeft.size == 1) ctx.getString(R.string.n_bed_one, habitsLeft[0].name)
            else ctx.getString(R.string.n_bed_many, habitsLeft.joinToString(", ") { it.name })
        out += Notice("bed:$d", Kind.BeforeBed, p.sleepMin - p.beforeBedMin, d, ctx.getString(R.string.n_bed_title), body,
            lateBy = p.beforeBedMin + 120, single = one?.id)
    }
    if (p.wrapUpOn && p.wrappedOn != d && !bedStarted) {
        val left = habitsLeft.size + plan.tasks.size
        out += Notice("wrap:$d", Kind.WrapUp, p.wrapUpMin, d, ctx.getString(R.string.n_wrap_title),
            if (left > 0) ctx.resources.getQuantityString(R.plurals.n_wrap_left, left, left) else ctx.getString(R.string.n_wrap_done),
            lateBy = 180)
    }
    out
}

/** The morning briefing text, following Settings › Morning and evening. */
private suspend fun briefing(ctx: Context, p: Prefs, date: LocalDate, kind: String?, routines: List<Routine>, items: List<RoutineStep>,
    plan: TodayPlan): String {
    val dw = dowOf(date); val dao = Repo.dao
    val lines = mutableListOf<String>()
    if (BriefPart.Kind in p.morningParts && kind != null) {
        dao.kindsOnce().find { it.id == kind }?.let { lines += it.icon + " " + ctx.getString(R.string.n_brief_kind, it.name) }
    }
    if (BriefPart.Routine in p.morningParts) {
        routines.filter { routinePlanned(it, dw, kind) && it.mkey != "wake" }.minByOrNull { it.usualTime ?: NO_TIME }?.let { m ->
            val mins = totalMinutes(items.filter { it.momentId == m.id }.map { Step(it.id, it.minutes) })
            lines += m.icon + " " + (if (mins != null) ctx.getString(R.string.n_brief_first_min, m.name, fmtT(hhmm(m.usualTime!!)), mins)
                else ctx.getString(R.string.n_brief_first, m.name, fmtT(hhmm(m.usualTime!!))))
        }
    }
    if (BriefPart.Tasks in p.morningParts) {
        val open = plan.tasks
        if (open.isNotEmpty()) {
            val overdue = plan.overdue.size
            lines += "📝 " + ctx.resources.getQuantityString(R.plurals.n_brief_tasks, open.size,
                open.size) + (if (overdue > 0) ctx.getString(R.string.n_brief_overdue, overdue) else "")
            open.filter { it.time == null }.takeIf { it.isNotEmpty() }?.let { u -> lines += ctx.getString(R.string.n_brief_untimed,
                u.joinToString(", ") { it.title }) }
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
/**
 * What a pass at [now] posts ([first]) and what it drops for good ([second]): due, not shown, not snoozed, not too
 * late, not held by quiet hours. Water posts only its latest slot; Before bed wins over the wrap-up when both are due.
 * Shared by the pass and by [refresh], which runs a pass at once when something is due now (TC-REM-065: finishing
 * "I woke up" early lets the held briefing through straight away, not at the next 15-minute pass).
 */
internal suspend fun dueNow(ctx: Context, p: Prefs, now: LocalDateTime, plan: List<Notice>): Pair<List<Notice>, List<Notice>> {
    val minute = now.hour * 60 + now.minute; val nowMs = nowMs()
    val snoozes = Repo.dao.snoozes().associate { it.key to it.until }
    val shown = Repo.dao.notified().map { it.key }.toSet()
    val wakeId = Repo.dao.routinesOnce().find { it.mkey == "wake" }?.id
    val woke = Repo.dao.runsOn(now.toLocalDate().toString()).any { it.momentId == wakeId }
    val quiet = isQuiet(p, minute, woke, nowMs)
    // a Before bed you put off with "In 15 min" comes back even if quiet hours have begun: you asked for it (F-REM-04)
    fun rings(n: Notice) = !quiet || n.ringsInQuiet || (n.kind == Kind.BeforeBed && n.key in snoozes)
    val due = plan.filter { n -> n.at <= minute && (n.lateBy == null || minute - n.at <= n.lateBy) && n.key !in shown &&
        (snoozes[n.key]?.let { nowMs >= it } ?: true) && rings(n) }
    val water = due.filter { it.kind == Kind.Water }.maxByOrNull { it.at }
    val bed = due.find { it.kind == Kind.BeforeBed }
    val skipped = due.filter { bed != null && it.kind == Kind.WrapUp }
    return due.filter { it.kind != Kind.Water && it !in skipped }.plus(listOfNotNull(water)) to skipped
}

/** One reminder pass at a time: the exact alarm, the next-reminder job and the 15-minute pass could overlap (F-REM-07). */
private val passLock = kotlinx.coroutines.sync.Mutex()

suspend fun runReminders(ctx: Context, now: LocalDateTime = nowLocal()) = passLock.withLock { runRemindersLocked(ctx, now) }

private suspend fun runRemindersLocked(ctx: Context, now: LocalDateTime) {
    val rolled = DayRepo.rollDay()   // refreshes by itself when it changed tasks
    val p = SettingsRepo.current(); val minute = now.hour * 60 + now.minute; val nowMs = nowMs()
    var posted = 0
    if (p.notifications) {   // reminders off: nothing to plan or post (P6)
        val (post, skip) = dueNow(ctx, p, now, planDay(ctx, now))
        // a wrap-up skipped for Before bed is done for the day: it must not come back at the next pass (TC-REM-074)
        skip.forEach { Repo.dao.putNotified(Notified(it.key, nowMs)) }
        // posted only by the pass that records it first (insert if not there): never twice (F-REM-07)
        post.forEach { n -> if (Repo.dao.claimNotified(Notified(n.key, nowMs)) != -1L) { Notifier.post(ctx, n); posted++ } }
    }
    // Widgets change with time only when the app day or up next moves on; otherwise a quiet pass doesn't redraw them,
    // it only plans the next pass and updates the running routine (P6: 96 passes a day used to redraw everything)
    val state = routineDay() + "|" + DayRepo.todayPlan().next?.id
    if (posted > 0 || rolled || state != lastPassState) { lastPassState = state; Repo.touch() } else refresh(ctx)
}

/** What the widgets showed after the last reminder pass (in memory: a new process refreshes once). */
@Volatile private var lastPassState: String? = null
