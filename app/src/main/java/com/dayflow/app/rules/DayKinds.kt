package com.dayflow.app.rules

import java.time.LocalDate

/*
 * Kinds of day (RELEASE_1.1.0 §8). Plain Kotlin, no Android: unit-tested in DayKindsTest.
 * Weekday index everywhere: 0 = Sunday … 6 = Saturday (same as Habit.days / Routine.days).
 */

/** A kind of day as the rules need it. [newPaused]: new routines and habits start paused on it (Sick). */
data class KindDef(val id: String, val newPaused: Boolean = false)

/** Everything that decides a day's kind: on/off, the list, the usual week, and days changed by hand. */
data class KindSetup(
    val on: Boolean,
    val kinds: List<KindDef>,
    /** index 0 = Sunday; null = no usual kind that weekday */
    val usual: List<String?> = List(7) { null },
    val changes: Map<LocalDate, String> = emptyMap(),
)

fun dowOf(d: LocalDate) = d.dayOfWeek.value % 7   // java.time: Monday = 1 … Sunday = 7 → 0 = Sunday

/**
 * The kind of [date]: set by hand, else the usual week; null when day types are off. A change or usual slot
 * pointing at a kind that no longer exists is ignored.
 */
fun kindOf(date: LocalDate, s: KindSetup): String? {
    if (!s.on) return null
    val ids = s.kinds.map { it.id }.toSet()
    s.changes[date]?.let { if (it in ids) return it }
    return s.usual.getOrNull(dowOf(date))?.takeIf { it in ids }
}

/** Is [date] a different kind from its usual one (shown with an emoji in Plan's week strip)? */
fun changedByHand(date: LocalDate, s: KindSetup): Boolean =
    s.on && kindOf(date, s) != s.usual.getOrNull(dowOf(date))

/**
 * Sets [days] days from [from] to [kind] ("this day", "2 days", "3 days", "a week"); after that the usual week
 * returns. A day whose usual kind already is [kind] needs no change, so its change is removed instead.
 */
fun setKind(s: KindSetup, from: LocalDate, days: Int, kind: String): KindSetup {
    val ch = s.changes.toMutableMap()
    repeat(days.coerceAtLeast(1)) { i ->
        val d = from.plusDays(i.toLong())
        if (s.usual.getOrNull(dowOf(d)) == kind) ch.remove(d) else ch[d] = kind
    }
    return s.copy(changes = ch)
}

/**
 * Deletes a kind: its usual weekdays move to the first other kind, days set to it go back to the usual week.
 * Routines and habits stay (their kind lists are cleaned with [withoutKind]). Refused (returns [s]) when only
 * the minimum of 2 kinds is left. [movedWeekdays] tells the dialog which weekdays move.
 */
fun deleteKind(s: KindSetup, id: String): Pair<KindSetup, List<Int>> {
    if (s.kinds.size <= MIN_KINDS || s.kinds.none { it.id == id }) return s to emptyList()
    val to = s.kinds.first { it.id != id }.id
    val moved = (0..6).filter { s.usual.getOrNull(it) == id }
    val usual = (0..6).map { s.usual.getOrNull(it).let { k -> if (k == id) to else k } }
    return s.copy(kinds = s.kinds.filter { it.id != id }, usual = usual, changes = s.changes.filterValues { it != id }) to moved
}

const val MIN_KINDS = 2
const val MAX_KINDS = 6

/** Ids parsed from a stored kind list ("a|b"); null = every kind. */
fun parseKinds(stored: String?): Set<String>? = stored?.split('|')?.filter { it.isNotEmpty() }?.toSet()
fun storeKinds(kinds: Set<String>?): String? = kinds?.sorted()?.joinToString("|")

/** An item's kinds after a kind is deleted. Never leaves it empty: an item always keeps at least one kind (null = all). */
fun withoutKind(itemKinds: Set<String>?, id: String): Set<String>? =
    itemKinds?.minus(id)?.takeIf { it.isNotEmpty() }

/** Is an item with [itemKinds] (null = every kind) on for a day of [kind] (null = day types off)? */
fun onKind(itemKinds: Set<String>?, kind: String?): Boolean = kind == null || itemKinds == null || kind in itemKinds

/** Kinds a brand-new routine or habit gets: every kind except "new things start paused" ones; null when off. */
fun newItemKinds(s: KindSetup): Set<String>? =
    if (!s.on) null else s.kinds.filter { !it.newPaused }.map { it.id }.toSet().takeIf { it.size < s.kinds.size }
