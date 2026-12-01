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
    suspend fun startMoment(id: String) {
        val m = dao.moment(id) ?: return; val now = nowMs(); val pp = SettingsRepo.current()
        if (m.mkey == "sleep" && !pp.sleeping) SettingsRepo.store.sleeping(true, now)
        if (m.mkey == "wake" && pp.sleeping) {
            val mins = ((now - pp.sleepStart) / 60000L).toInt().coerceAtLeast(1)
            dao.putSleep(SleepEntry(uid(), today(), pp.sleepStart, now, mins)); SettingsRepo.store.sleeping(false, 0L)
        }
        dao.putActive(Active(momentId = id, startedAt = now, checked = "", note = "")); Repo.touch()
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
    suspend fun finishMoment() {
        val a = dao.activeOnce() ?: return; val m = dao.moment(a.momentId) ?: return
        val its = dao.mitemsOnce().filter { it.momentId == m.id }; val ck = uncsv(a.checked)
        val run = MomentRun(uid(), m.id, routineDay(), nowMs(), ck.size, its.size, a.note)
        dao.putRun(run)
        its.filter { !ck.contains(it.id) }.forEachIndexed { i, x -> dao.putMissed(RunMissed(run.id, i, x.text)) }
        dao.putMoment(m.copy(runs = m.runs + 1, lastRun = nowMs()))
        dao.clearActive(); Repo.touch()
    }
    suspend fun forgotten(momentId: String): List<Pair<String, Int>> {
        val counts = mutableMapOf<String, Int>()
        val runs = dao.runsOnce().filter { it.momentId == momentId }.map { it.id }.toSet()
        dao.missedOnce().filter { it.runId in runs }.forEach { counts[it.text] = (counts[it.text] ?: 0) + 1 }
        return counts.entries.sortedByDescending { it.value }.take(3).map { it.key to it.value }
    }
}
