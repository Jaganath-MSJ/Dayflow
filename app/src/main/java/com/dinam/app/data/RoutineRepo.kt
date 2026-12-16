package com.dinam.app.data

import android.content.Context
import com.dinam.app.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Routines and places ("moments"): the running routine, its checklist, finishing, order, home chips. */
object RoutineRepo {
    private val dao get() = Repo.dao

    val routines get() = dao.routines()
    val steps get() = dao.steps()
    val runs get() = dao.runs()
    val active get() = dao.active()

    /** The built-in routine [mkey] ("wake", "sleep") takes its usual time from the Profile time [hhmm]. */
    suspend fun syncUsualTime(mkey: String, hhmm: String) {
        Repo.tx { dao.routinesOnce().filter { it.mkey == mkey }.forEach { dao.putRoutine(it.copy(usualTime = tmin(hhmm))) } }
        Repo.touch()
    }
    /**
     * Opens a routine in the runner. If it is already running, it continues where it was. Nothing else happens
     * until it is finished: sleep and work hours start and end on finishing (RELEASE_1.1.0 §4).
     */
    suspend fun startRoutine(id: String) {
        if (closeOvernightRun()) Repo.touch()   // yesterday's open run is saved on its day, not replaced
        if (dao.routine(id) == null) return
        dao.activeOnce()?.takeIf { it.momentId == id }?.let { a ->
            // opened again (Continue): a running notification swiped away earlier comes back
            dao.delNotified(com.dinam.app.notify.runDismissedKey(a.startedAt)); Repo.touch(); return
        }
        // each routine keeps its own ticks (decided Dec 2026, TC-RTN-008): the running one is set aside with its
        // ticks, skips and note, and a routine set aside earlier today continues where it was
        Repo.tx {
            dao.activeOnce()?.let { cur -> dao.putActive(cur.copy(id = pausedId(cur.momentId))) }
            val saved = dao.activeRow(pausedId(id))
            if (saved != null) { dao.delActiveRow(saved.id); dao.putActive(saved.copy(id = "active")); dao.delNotified(com.dinam.app.notify.runDismissedKey(saved.startedAt)) }
            else dao.putActive(Active(momentId = id, startedAt = nowMs(), checked = "", note = ""))
        }
        Repo.clearReminders("r:$id:")   // started: its "time for …" reminder is done with
        Repo.touch()
    }
    /** The row that keeps a routine's progress while another one runs. */
    private fun pausedId(momentId: String) = "paused:$momentId"
    /** Ticks or unticks a step of the running routine (a ticked step is no longer skipped). */
    suspend fun toggleStep(itemId: String) {
        val a = dao.activeOnce() ?: return
        val ck = uncsv(a.checked).toMutableList(); val sk = uncsv(a.skipped).toMutableList()
        if (itemId in ck) ck.remove(itemId) else { ck.add(itemId); sk.remove(itemId) }
        dao.putActive(a.copy(checked = csv(ck), skipped = csv(sk))); Repo.touch()
    }
    /** Skips a step (or un-skips it): it no longer counts toward the time left. */
    suspend fun skipStep(itemId: String) {
        val a = dao.activeOnce() ?: return
        val sk = uncsv(a.skipped).toMutableList()
        if (itemId in sk) sk.remove(itemId) else if (itemId !in uncsv(a.checked)) sk.add(itemId)
        dao.putActive(a.copy(skipped = csv(sk))); Repo.touch()
    }
    suspend fun setChecked(itemId: String, on: Boolean) {
        val a = dao.activeOnce() ?: return
        val s = uncsv(a.checked).toMutableList()
        if (on) { if (!s.contains(itemId)) s.add(itemId) } else s.remove(itemId)
        dao.putActive(a.copy(checked = csv(s))); Repo.touch()
    }
    /** Persist a new routine order (drag & drop): [ids] is the full list, top to bottom. */
    suspend fun saveRoutineOrder(ids: List<String>) {
        val byId = dao.routinesOnce().associateBy { it.id }
        ids.forEachIndexed { i, id -> byId[id]?.let { if (it.sortOrder != i) dao.putRoutine(it.copy(sortOrder = i)) } }
        Repo.touch()
    }

    /** Persist a new checklist order for one routine: [ids] is that routine's items, top to bottom. */
    suspend fun saveItemOrder(ids: List<String>) {
        val byId = dao.stepsOnce().associateBy { it.id }
        ids.forEachIndexed { i, id -> byId[id]?.let { if (it.sortOrder != i) dao.putStep(it.copy(sortOrder = i)) } }
        Repo.touch()
    }

    suspend fun setNote(n: String) { val a = dao.activeOnce() ?: return; dao.putActive(a.copy(note = n)) }
    /**
     * Finishes the running routine: records the run (its time is the finish time, which sleep and work hours
     * are measured from) and the steps left unticked. Going to sleep starts sleep and quiet hours; I woke up
     * ends them and records the night.
     */
    // one transaction: the run, its missed steps, the counters and clearing the running routine are saved together,
    // and a notification "Finish" racing the app's records one run, not two (B7)
    suspend fun finishRoutine() {
        if (closeOvernightRun()) { Repo.touch(); return }   // left open past midnight: it belongs to its own day
        finishNow()
    }
    private suspend fun finishNow() = Repo.tx {
        val a = dao.activeOnce() ?: return@tx; val m = dao.routine(a.momentId) ?: return@tx
        val its = dao.stepsOnce().filter { it.momentId == m.id }; val ck = uncsv(a.checked); val now = nowMs()
        val run = RoutineRun(uid(), m.id, routineDay(now), now, ck.size, its.size, a.note)
        dao.putRun(run)
        its.filter { !ck.contains(it.id) }.forEachIndexed { i, x -> dao.putMissed(RunMissed(run.id, i, x.text)) }
        dao.putRoutine(m.copy(runs = m.runs + 1, lastRun = now))
        val pp = SettingsRepo.current()
        // asleep only when there is an "I woke up" to end it (decided 15 Dec 2026: without one, no sleep hours)
        if (m.mkey == "sleep" && dao.routinesOnce().any { it.mkey == "wake" }) SettingsRepo.store.sleeping(true, now)
        if (m.mkey == "wake" && pp.sleeping) {
            val mins = ((now - pp.sleepStart) / 60000L).toInt().coerceAtLeast(1)
            dao.putSleep(SleepEntry(uid(), today(), pp.sleepStart, now, mins)); SettingsRepo.store.sleeping(false, 0L)
        }
        dao.clearActive()
        clearRemindersOf(m.id)   // its "time for …" and "running late" notifications go with it (Dec 2026)
        Repo.touch()
    }
    /** Removes the reminders already posted for routine [id]: its usual-time reminder and the "running late" one. */
    private suspend fun clearRemindersOf(id: String) { Repo.clearReminders("r:$id:"); Repo.clearReminders("late:$id:") }
    /**
     * A routine still running at midnight (Finish later, or never finished) is saved on the day it was started,
     * with the steps ticked so far, and the new day starts with nothing running (decided 6 Dec 2026, for every
     * routine, Going to sleep too). Only the run is saved: no sleep, quiet hours or work hours start from it.
     * Called by the day roll-over (app start and the after-midnight pass), and before finishing or starting one.
     * Returns true when it saved a run; the caller refreshes.
     */
    suspend fun closeOvernightRun(): Boolean = Repo.tx {
        // routines set aside for another one are closed the same way as the running one
        var closed = false
        dao.pausedOnce().forEach { p -> if (closeOvernight(p)) { dao.delActiveRow(p.id); closed = true } }
        val a = dao.activeOnce() ?: return@tx closed
        if (!closeOvernight(a)) return@tx closed
        dao.clearActive(); true
    }
    /** Saves [a] as a run on the day it was started, if that day has ended; true when it did. */
    private suspend fun closeOvernight(a: Active): Boolean {
        val started = localOf(a.startedAt).toLocalDate()
        if (!nowLocal().toLocalDate().isAfter(started)) return false
        val m = dao.routine(a.momentId)
        if (m != null) {
            val its = stepsOf(m.id); val ck = uncsv(a.checked).toSet()
            // the last moment of its day, so it sorts and counts there (the Today arc, Progress, streaks)
            val end = started.plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() - 1
            val run = RoutineRun(uid(), m.id, routineDay(a.startedAt), end, its.count { it.id in ck }, its.size, a.note)
            dao.putRun(run)
            its.filter { it.id !in ck }.forEachIndexed { i, x -> dao.putMissed(RunMissed(run.id, i, x.text)) }
            dao.putRoutine(m.copy(runs = m.runs + 1, lastRun = end))
        }
        return true
    }
    /**
     * A finished run's ticked steps, for opening it again (the Today arc). A run keeps the steps left unticked by
     * their text, so a step is ticked when its text isn't among them (each missed text counts once).
     */
    suspend fun runTicks(run: RoutineRun): Set<String> {
        val missed = dao.missedOf(run.id).map { it.text }.toMutableList()
        return stepsOf(run.momentId).filter { !missed.remove(it.text) }.map { it.id }.toSet()
    }
    /** Corrects a finished run's ticks: its count of done and the steps left unticked ("Did you forget?" counts those). */
    suspend fun editRun(runId: String, ticked: Set<String>) = Repo.tx {
        val run = dao.run(runId) ?: return@tx; val its = stepsOf(run.momentId)
        dao.putRun(run.copy(done = its.count { it.id in ticked }, total = its.size))
        dao.delMissedOf(run.id)
        its.filter { it.id !in ticked }.forEachIndexed { i, x -> dao.putMissed(RunMissed(run.id, i, x.text)) }
        Repo.touch()
    }
    private suspend fun stepsOf(momentId: String) = dao.stepsOnce().filter { it.momentId == momentId }.sortedBy { it.sortOrder }

    /** Stops the running routine without recording a run (Discard). */
    suspend fun discard() { dao.clearActive(); Repo.touch() }

    /** Saves a routine or place and its checklist ([items] in order; their sortOrder is renumbered). */
    suspend fun save(m: Routine, items: List<RoutineStep>) = Repo.tx {
        dao.putRoutine(m)
        val keep = items.map { it.id }.toSet()
        dao.stepsOnce().filter { it.momentId == m.id && it.id !in keep }.forEach { dao.delStep(it.id) }
        items.forEachIndexed { i, it -> dao.putStep(it.copy(momentId = m.id, sortOrder = i)) }
        Repo.touch()
    }
    /** Deletes a routine and its checklist; returns what Undo needs. Its past runs stay, so past days don't change. */
    suspend fun delete(id: String): (suspend () -> Unit)? {
        val m = dao.routine(id) ?: return null; val its = dao.stepsOnce().filter { it.momentId == id }
        // "I woke up" or "Going to sleep" deleted: no sleep hours any more, so no "asleep" state left behind
        if ((m.mkey == "wake" || m.mkey == "sleep") && SettingsRepo.current().sleeping) SettingsRepo.store.sleeping(false, 0L)
        if (dao.activeOnce()?.momentId == id) dao.clearActive()
        dao.delActiveRow(pausedId(id))
        dao.delRoutine(id); dao.delStepsOf(id); Repo.touch()
        return { dao.putRoutine(m); its.forEach { dao.putStep(it) }; Repo.touch() }
    }
    /** Pause routine / Resume routine: a paused routine leaves Today (stored as showOnHome = false). */
    suspend fun setPaused(id: String, paused: Boolean) {
        val m = dao.routine(id) ?: return; dao.putRoutine(m.copy(showOnHome = !paused)); Repo.touch()
    }
    /** "Not today": pauses the routine for one day (not counted, streak kept). [on] false undoes it. */
    suspend fun notToday(id: String, on: Boolean = true, day: String = routineDay()) {
        if (on) dao.putSkip(RoutineSkip(id, day)) else dao.delSkip(id, day); Repo.touch()
    }
    /** The steps most often left unticked in the last 30 days, with how often ("Did you forget?"). */
    suspend fun forgotten(momentId: String, sinceDays: Int = 30): List<Pair<String, Int>> {
        val counts = mutableMapOf<String, Int>(); val since = java.time.LocalDate.parse(today()).minusDays(sinceDays.toLong()).toString()
        val runs = dao.runsOnce().filter { it.momentId == momentId && it.date >= since }.map { it.id }.toSet()
        dao.missedOnce().filter { it.runId in runs }.forEach { counts[it.text] = (counts[it.text] ?: 0) + 1 }
        return counts.entries.sortedByDescending { it.value }.take(3).map { it.key to it.value }
    }
}
