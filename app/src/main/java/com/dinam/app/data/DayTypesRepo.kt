package com.dinam.app.data

import com.dinam.app.rules.*
import com.dinam.app.uid

/** Day types (RELEASE_1.1.0 §8): the list of kinds, the usual week, what's on each kind, on/off. */
object DayTypesRepo {
    private val dao get() = Repo.dao

    /** The key a preset uses for an item: a routine's mkey, or the habit template with the same name. */
    private fun keyOf(m: Routine) = m.mkey
    private fun keyOf(h: Habit) = HABIT_TEMPLATES.values.find { it.name.equals(h.name, ignoreCase = true) }?.id

    suspend fun setOn(on: Boolean) { SettingsRepo.store.dayTypesOn(on); Repo.touch() }

    /**
     * Starts from a suggested list: replaces the kinds and the usual week, and sets what's on each kind for every
     * routine and habit (items the preset doesn't know stay on for every kind). Day types turn on.
     */
    suspend fun applyPreset(key: String) = Repo.tx {
        val p = KIND_PRESETS[key] ?: return@tx
        val oldIds = dao.kindsOnce().map { it.id }.toSet()
        dao.kindsOnce().forEach { dao.delKind(it.id) }
        dao.kindChangesOnce().forEach { dao.delKindChange(it.date) }
        p.kinds.forEachIndexed { i, k -> dao.putKind(DayKind(k.id, k.name, k.icon, i, k.newPaused)) }
        fun kindsFor(itemKey: String?): String? {
            val on = p.kinds.filter { it.isOn(itemKey) }.map { it.id }.toSet()
            return if (on.size == p.kinds.size || on.isEmpty()) null else storeKinds(on)
        }
        // your own items (not from a suggestion) keep what you chose for the kinds both lists have; kinds new to you
        // follow the list's default (decided 12 Dec 2026, TC-DTY-012: they used to be reset to the list's default)
        fun ownKinds(stored: String?): String? {
            val chosen = parseKinds(stored)   // null = on for every kind
            val on = p.kinds.filter { k -> if (k.id in oldIds) chosen == null || k.id in chosen else k.isOn(null) }.map { it.id }.toSet()
            return if (on.size == p.kinds.size || on.isEmpty()) null else storeKinds(on)
        }
        dao.routinesOnce().filter { it.type == RoutineType.Routine }.forEach {
            val k = keyOf(it); dao.putRoutine(it.copy(kinds = if (k != null) kindsFor(k) else ownKinds(it.kinds))) }
        dao.habitsOnce().filter { it.id != WATER_ID }.forEach {
            val k = keyOf(it); dao.putHabit(it.copy(kinds = if (k != null) kindsFor(k) else ownKinds(it.kinds))) }
        SettingsRepo.store.usualWeek(p.usual); SettingsRepo.store.dayTypesOn(true); Repo.touch()
    }

    /** The usual kind for a weekday (0 = Sunday). */
    suspend fun setUsual(dow: Int, kind: String) {
        val w = SettingsRepo.current().usualWeek.toMutableList(); while (w.size < 7) w.add(null)
        w[dow] = kind; SettingsRepo.store.usualWeek(w); Repo.touch()
    }

    /**
     * Adds a kind (up to [MAX_KINDS]). [copyFrom]: another kind's id (same things on), "all" or "none". With "none" every
     * item gets an explicit list without the new kind.
     */
    suspend fun add(name: String, icon: String, newPaused: Boolean, copyFrom: String): String? = Repo.tx {
        val kinds = dao.kindsOnce(); if (kinds.size >= MAX_KINDS) return@tx null
        val id = uid(); dao.putKind(DayKind(id, name.trim(), icon, kinds.size, newPaused))
        val all = kinds.map { it.id }.toSet()
        fun next(cur: String?): String? {
            val on = parseKinds(cur) ?: all   // null = every (old) kind
            val with = when (copyFrom) { "all" -> true; "none" -> false; else -> copyFrom in on }
            val res = if (with) on + id else on
            return if (res.containsAll(all + id)) null else storeKinds(res)
        }
        dao.routinesOnce().filter { it.type == RoutineType.Routine }.forEach { dao.putRoutine(it.copy(kinds = next(it.kinds))) }
        dao.habitsOnce().filter { it.id != WATER_ID }.forEach { dao.putHabit(it.copy(kinds = next(it.kinds))) }
        Repo.touch(); return@tx id
    }

    suspend fun edit(k: DayKind) { dao.putKind(k); Repo.touch() }

    /** Deletes a kind (never below [MIN_KINDS]): its usual weekdays move to the first other kind; days set to it go back. */
    suspend fun delete(id: String) = Repo.tx {
        val setup = DayRepo.kindSetup(); val (after, _) = deleteKind(setup, id)
        if (after === setup) return@tx
        SettingsRepo.store.usualWeek(after.usual)
        dao.delKind(id); dao.delKindChangesTo(id)
        dao.kindsOnce().sortedBy { it.sortOrder }.forEachIndexed { i, k -> if (k.sortOrder != i) dao.putKind(k.copy(sortOrder = i)) }
        dao.routinesOnce().forEach { m -> if (m.kinds != null) dao.putRoutine(m.copy(kinds = storeKinds(withoutKind(parseKinds(m.kinds), id)))) }
        dao.habitsOnce().forEach { h -> if (h.kinds != null) dao.putHabit(h.copy(kinds = storeKinds(withoutKind(parseKinds(h.kinds), id)))) }
        Repo.touch()
    }

    /** The what's-on grid: turns [kind] on or off for a routine or habit; at least one kind always stays on. */
    suspend fun toggle(itemId: String, routine: Boolean, kind: String) {
        val all = dao.kindsOnce().map { it.id }.toSet()
        fun next(cur: String?): String? {
            val on = parseKinds(cur) ?: all
            val res = if (kind in on) on - kind else on + kind
            return when { res.isEmpty() -> cur; res.containsAll(all) -> null; else -> storeKinds(res) }
        }
        if (routine) dao.routine(itemId)?.let { dao.putRoutine(it.copy(kinds = next(it.kinds))) }
        else dao.habit(itemId)?.let { dao.putHabit(it.copy(kinds = next(it.kinds))) }
        Repo.touch()
    }
}
