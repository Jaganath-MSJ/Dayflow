package com.dayflow.app.rules

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class StreakTest {
    private val today = LocalDate.of(2026, 11, 25)
    private fun d(back: Long) = today.minusDays(back)

    @Test fun countsBackOverDoneDays() {
        val done = setOf(d(0), d(1), d(2), d(3))
        assertEquals(4, streak(today, { true }, { it in done }))
    }

    @Test fun anUnfinishedTodayDoesNotBreakIt() {
        assertEquals(3, streak(today, { true }, { it in setOf(d(1), d(2), d(3)) }))
    }

    @Test fun aMissedDayBreaksIt() {
        assertEquals(1, streak(today, { true }, { it in setOf(d(0), d(2), d(3)) }))
    }

    @Test fun aSickDayInTheMiddleIsSkipped() {
        val sick = d(2)   // paused by the kind of day: not planned
        val done = setOf(d(0), d(1), d(3), d(4))
        assertEquals(4, streak(today, { it != sick }, { it in done }))
    }

    @Test fun weekdaysOffAreSkipped() {
        // Mon–Sat habit; Sunday 22 Nov not planned
        val planned = { x: LocalDate -> x.dayOfWeek.value != 7 }
        val done = (0L..6L).map { d(it) }.filter(planned).toSet()
        assertEquals(6, streak(today, planned, { it in done }))
    }

    @Test fun bestStreakUsesTheSameRule() {
        val days = (13L downTo 0L).map { d(it) }
        val done = days.toSet() - d(5)
        assertEquals("4 + 3 around the skipped day, then 5 after the miss: best is 7", 7, bestStreak(days, { it != d(9) }, { it in done && it != d(9) }))
    }
}
