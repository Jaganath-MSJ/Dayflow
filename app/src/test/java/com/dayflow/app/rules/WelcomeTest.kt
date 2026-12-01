package com.dayflow.app.rules

import org.junit.Assert.*
import org.junit.Test

class WelcomeTest {
    private fun keys(p: WelcomePlan) = p.routines.map { it.key }

    @Test fun work() {
        val p = welcomePlan(listOf("work"))
        assertEquals(390 to 1380, p.wake to p.sleep)
        assertEquals(listOf("wake", "office", "home", "sleep"), keys(p))
        assertEquals(listOf("water", "walk", "read"), p.habits); assertFalse(p.medicine); assertEquals("office", p.preset)
    }

    @Test fun homeAndFamily() {
        val p = welcomePlan(listOf("home"))
        assertEquals(360 to 1350, p.wake to p.sleep); assertEquals(listOf("wake", "kids", "sleep"), keys(p))
        assertEquals(listOf("water", "pray", "walk"), p.habits); assertEquals("homemaker", p.preset)
    }

    @Test fun health() {
        val p = welcomePlan(listOf("health"))
        assertEquals(listOf("wake", "sleep"), keys(p)); assertEquals(listOf("water", "walk", "meditate"), p.habits)
        assertTrue(p.medicine); assertEquals("retired", p.preset)
    }

    @Test fun study() {
        val p = welcomePlan(listOf("study"))
        assertEquals(420 to 1410, p.wake to p.sleep); assertEquals(listOf("wake", "college", "back", "sleep"), keys(p))
        assertEquals(listOf("water", "study", "read"), p.habits); assertEquals("student", p.preset)
    }

    @Test fun mixedAnswersWithAMainOne() {
        val p = welcomePlan(listOf("study", "work", "health"))
        assertEquals("main = study", 420 to 1410, p.wake to p.sleep); assertEquals("student", p.preset)
        assertEquals("in time order, no repeats", listOf("wake", "college", "office", "back", "home", "sleep"), keys(p))
        assertEquals("up to 3 habits, in answer order, plus water", listOf("water", "study", "read", "walk"), p.habits)
        assertTrue(p.medicine)
        assertEquals("study", p.routines.first { it.key == "college" }.from); assertEquals("work", p.routines.first { it.key == "office" }.from)
    }

    @Test fun noAnswerAndSkip() {
        val none = welcomePlan(emptyList())
        assertEquals(listOf("wake", "sleep"), keys(none)); assertEquals(listOf("water", "walk"), none.habits); assertNull(none.preset)
        val skip = welcomePlan(listOf("work"), skipped = true)
        assertEquals(listOf("wake", "sleep"), keys(skip)); assertEquals(listOf("water"), skip.habits)
    }

    @Test fun presetsHaveTwoToSixKindsAndAFullWeek() {
        KIND_PRESETS.values.forEach { p ->
            assertTrue(p.kinds.size in MIN_KINDS..MAX_KINDS); assertEquals(7, p.usual.size)
            assertTrue(p.usual.all { u -> p.kinds.any { it.id == u } })
            assertTrue("Sick starts paused", p.kinds.first { it.id == "sick" }.newPaused)
        }
        ANSWERS.values.forEach { a -> assertNotNull(KIND_PRESETS[a.preset]); a.routines.forEach { assertNotNull(ROUTINE_TEMPLATES[it]) }; a.habits.forEach { assertNotNull(HABIT_TEMPLATES[it]) } }
    }
}
