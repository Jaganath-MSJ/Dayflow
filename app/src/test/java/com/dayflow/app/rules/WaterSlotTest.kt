package com.dayflow.app.rules

import org.junit.Assert.*
import org.junit.Test

/** ISS-39: the interval counts from the last glass. Window 8:00 to 22:00, every 2 h. */
class WaterSlotTest {
    private val start = 480; private val end = 1320; private val every = 120

    private fun next(now: Int, last: Int?, met: Boolean = false) = nextWaterSlot(now, start, end, every, last, met)
    private fun due(now: Int, last: Int?, met: Boolean = false) = dueWaterSlot(now, start, end, every, last, met)

    @Test fun noGlassYetStartsAtTheWindow() {
        assertEquals(480, next(400, null)); assertEquals(480, due(500, null))
    }

    @Test fun aGlassJustBeforeAReminderMovesIt() {
        // drank at 10:50 → next at 12:50, not 12:00 (old timetable 8, 10, 12…)
        assertEquals(770, next(655, 650)); assertNull("nothing due right after drinking", due(655, 650))
    }

    @Test fun noDrinkingRepeatsEveryInterval() {
        assertEquals(listOf(480, 600, 720, 840, 960, 1080, 1200), waterSlots(start, end, every, null, false))
        assertEquals(720, due(750, null))
    }

    @Test fun aGlassBeforeTheWindow() {
        assertEquals("6:00 glass → 8:00, the window start", 480, next(370, 360))
        assertEquals("7:30 glass → 9:30", 570, next(460, 450))
    }

    @Test fun goalMetMeansNoReminders() {
        assertNull(next(600, 590, met = true)); assertNull(due(1000, null, met = true))
    }

    @Test fun outsideTheWindow() {
        assertNull("after 22:00", next(1321, 1250))
        assertNull("21:30 glass → 23:30 is past the window", next(1300, 1290))
    }

    @Test fun windowFromRoutines() {
        assertEquals(400 to 1300, waterWindow(390, 1380, wakeRoutineUsed = true, wokeFinishedAt = 400, sleepStartedAt = 1300))
        assertEquals("routine not used: Profile times", 390 to 1380, waterWindow(390, 1380, false, null, null))
        assertEquals("not done yet: wake-up + 2 h", 510 to 1380, waterWindow(390, 1380, true, null, null))
    }
}
