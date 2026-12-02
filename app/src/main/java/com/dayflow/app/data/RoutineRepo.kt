package com.dayflow.app.data

import android.content.Context
import com.dayflow.app.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar

/** Routines and places ("moments"): the running routine, its checklist, finishing, order, home chips. */
object RoutineRepo {
    private val dao get() = Repo.dao

    val moments get() = dao.moments()
    val mitems get() = dao.mitems()
    val runs get() = dao.runs()
    val active get() = dao.active()
    /**
     * Opens a routine in the runner. If it is already running, it continues where it was. Nothing else happens
     * until it is finished: sleep and work hours start and end on finishing (RELEASE_1.1.0 §4).
     */
    suspend fun startMoment(id: String) {
        if (dao.moment(id) == null || dao.activeOnce()?.momentId == id) return
        dao.putActive(Active(momentId = id, startedAt = nowMs(), checked = "", note = "")); Repo.touch()
    }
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
    /**
     * Moments shown on "home" (Today-screen chips and the Moments widget): switched on for home, scheduled on
     * [dow] and not already completed that day. Pass the routine day ([routineDay]/[routineDow]) so a routine
     * finished after midnight stays hidden until 4 AM. Shared by the Repo.app and the widget so both always agree.
     */
    fun homeMoments(all: List<Moment>, completed: Set<String>, dow: Int = routineDow()): List<Moment> =
        all.filter { it.showOnHome && onDays(it.days, dow) && it.id !in completed }.sortedBy { it.sortOrder }
    /** Anything switched on for home on [dow] (to tell "all done" apart from "nothing on home today"). */
    fun anyHomeMoment(all: List<Moment>, dow: Int = routineDow()) = all.any { it.showOnHome && onDays(it.days, dow) }

    /** Persist a new moment order (drag & drop): [ids] is the full list, top to bottom. */
    suspend fun saveMomentOrder(ids: List<String>) {
        val byId = dao.momentsOnce().associateBy { it.id }
        ids.forEachIndexed { i, id -> byId[id]?.let { if (it.sortOrder != i) dao.putMoment(it.copy(sortOrder = i)) } }
        Repo.touch()
    }

    /** Persist a new checklist order for one moment: [ids] is that moment's items, top to bottom. */
    suspend fun saveItemOrder(ids: List<String>) {
        val byId = dao.mitemsOnce().associateBy { it.id }
        ids.forEachIndexed { i, id -> byId[id]?.let { if (it.sortOrder != i) dao.putMItem(it.copy(sortOrder = i)) } }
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
    suspend fun finishMoment() = Repo.tx {
        val a = dao.activeOnce() ?: return@tx; val m = dao.moment(a.momentId) ?: return@tx
        val its = dao.mitemsOnce().filter { it.momentId == m.id }; val ck = uncsv(a.checked); val now = nowMs()
        val run = MomentRun(uid(), m.id, routineDay(now), now, ck.size, its.size, a.note)
        dao.putRun(run)
        its.filter { !ck.contains(it.id) }.forEachIndexed { i, x -> dao.putMissed(RunMissed(run.id, i, x.text)) }
        dao.putMoment(m.copy(runs = m.runs + 1, lastRun = now))
        val pp = SettingsRepo.current()
        if (m.mkey == "sleep") SettingsRepo.store.sleeping(true, now)
        if (m.mkey == "wake" && pp.sleeping) {
            val mins = ((now - pp.sleepStart) / 60000L).toInt().coerceAtLeast(1)
            dao.putSleep(SleepEntry(uid(), today(), pp.sleepStart, now, mins)); SettingsRepo.store.sleeping(false, 0L)
        }
        dao.clearActive(); Repo.touch()
    }
    /** Stops the running routine without recording a run (Discard). */
    suspend fun discard() { dao.clearActive(); Repo.touch() }

    /** Saves a routine or place and its checklist ([items] in order; their sortOrder is renumbered). */
    suspend fun save(m: Moment, items: List<MomentItem>) = Repo.tx {
        dao.putMoment(m)
        val keep = items.map { it.id }.toSet()
        dao.mitemsOnce().filter { it.momentId == m.id && it.id !in keep }.forEach { dao.delMItem(it.id) }
        items.forEachIndexed { i, it -> dao.putMItem(it.copy(momentId = m.id, sortOrder = i)) }
        Repo.touch()
    }
    /** Deletes a routine and its checklist; returns what Undo needs. Its past runs stay, so past days don't change. */
    suspend fun delete(id: String): (suspend () -> Unit)? {
        val m = dao.moment(id) ?: return null; val its = dao.mitemsOnce().filter { it.momentId == id }
        if (dao.activeOnce()?.momentId == id) dao.clearActive()
        dao.delMoment(id); dao.delMItemsOf(id); Repo.touch()
        return { dao.putMoment(m); its.forEach { dao.putMItem(it) }; Repo.touch() }
    }
    /** Pause routine / Resume routine: a paused routine leaves Today (stored as showOnHome = false). */
    suspend fun setPaused(id: String, paused: Boolean) {
        val m = dao.moment(id) ?: return; dao.putMoment(m.copy(showOnHome = !paused)); Repo.touch()
    }
    /** "Not today": pauses the routine for one day (not counted, streak kept). [on] false undoes it. */
    suspend fun notToday(id: String, on: Boolean = true, day: String = routineDay()) {
        if (on) dao.putSkip(RoutineSkip(id, day)) else dao.delSkip(id, day); Repo.touch()
    }
    /** The steps most often left unticked in the last 30 days, with how often ("Did you forget?"). */
    suspend fun forgotten(momentId: String, sinceDays: Int = 30): List<Pair<String, Int>> {
        val counts = mutableMapOf<String, Int>(); val since = dstr(addDays(-sinceDays))
        val runs = dao.runsOnce().filter { it.momentId == momentId && it.date >= since }.map { it.id }.toSet()
        dao.missedOnce().filter { it.runId in runs }.forEach { counts[it.text] = (counts[it.text] ?: 0) + 1 }
        return counts.entries.sortedByDescending { it.value }.take(3).map { it.key to it.value }
    }
}
