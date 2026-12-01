package com.dayflow.app.rules

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DayKindsTest {
    private val office = listOf(KindDef("office"), KindDef("home"), KindDef("holiday"), KindDef("sick", newPaused = true))
    private val usual = listOf("home", "office", "office", "office", "office", "office", "home")   // Sun..Sat
    private val on = KindSetup(true, office, usual)
    private val wed = LocalDate.of(2026, 11, 25)   // a Wednesday
    private val sun = LocalDate.of(2026, 11, 29)

    @Test fun offMeansNoKind() {
        assertNull(kindOf(wed, on.copy(on = false)))
        assertFalse(changedByHand(wed, on.copy(on = false, changes = mapOf(wed to "holiday"))))
    }

    @Test fun onFollowsTheUsualWeek() {
        assertEquals("office", kindOf(wed, on)); assertEquals("home", kindOf(sun, on))
    }

    @Test fun setByHandWins() {
        val s = setKind(on, wed, 1, "holiday")
        assertEquals("holiday", kindOf(wed, s)); assertTrue(changedByHand(wed, s))
        assertEquals("the next day is usual again", "office", kindOf(wed.plusDays(1), s))
    }

    @Test fun aRangeOfDays() {
        val s = setKind(on, wed, 7, "sick")
        (0L..6L).forEach { assertEquals("sick", kindOf(wed.plusDays(it), s)) }
        assertEquals("after a week the usual week returns", "office", kindOf(wed.plusDays(7), s))
    }

    @Test fun settingTheUsualKindStoresNoChange() {
        val s = setKind(setKind(on, wed, 1, "holiday"), wed, 1, "office")
        assertTrue(s.changes.isEmpty()); assertFalse(changedByHand(wed, s))
    }

    @Test fun deletingAKind() {
        val withChange = setKind(on, wed, 1, "home")
        val (s, moved) = deleteKind(withChange, "office")
        assertEquals("usual office days move to the first other kind", listOf(1, 2, 3, 4, 5), moved)
        assertEquals("home", kindOf(wed, s))
        assertTrue(s.kinds.none { it.id == "office" })
        val (s2, _) = deleteKind(setKind(on, wed, 1, "holiday"), "holiday")
        assertEquals("days set to it go back to the usual week", "office", kindOf(wed, s2))
    }

    @Test fun aDeletedKindStillReferencedIsIgnored() {
        val s = on.copy(changes = mapOf(wed to "gone"))
        assertEquals("office", kindOf(wed, s))
    }

    @Test fun neverFewerThanTwoKinds() {
        val two = on.copy(kinds = office.take(2))
        assertSame(two, deleteKind(two, "home").first)
    }

    @Test fun itemsKeepAtLeastOneKind() {
        assertEquals(setOf("home"), withoutKind(setOf("office", "home"), "office"))
        assertNull("its only kind went: on for every kind", withoutKind(setOf("office"), "office"))
        assertNull(withoutKind(null, "office"))
    }

    @Test fun newThingsStartPausedOnSick() {
        assertEquals(setOf("office", "home", "holiday"), newItemKinds(on))
        assertNull(newItemKinds(on.copy(on = false)))
        assertNull("no paused kinds: every kind", newItemKinds(on.copy(kinds = office.take(3))))
    }

    @Test fun storedKinds() {
        assertEquals(setOf("a", "b"), parseKinds("b|a")); assertNull(parseKinds(null))
        assertEquals("a|b", storeKinds(setOf("b", "a")))
    }
}
