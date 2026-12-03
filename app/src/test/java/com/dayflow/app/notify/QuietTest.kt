package com.dayflow.app.notify

import com.dayflow.app.data.Prefs
import org.junit.Assert.*
import org.junit.Test

/** Quiet while you sleep (Settings › Reminders): from the sleep time to the wake-up time, or while Going to sleep runs. */
class QuietTest {
    private val p = Prefs(wake = "06:30", sleep = "23:00", quietSleep = true)
    private fun at(h: Int, m: Int = 0) = h * 60 + m

    @Test fun quietBetweenSleepAndWakeAcrossMidnight() {
        assertTrue(isQuiet(p, at(23, 30), wokeToday = false))
        assertTrue(isQuiet(p, at(2), wokeToday = false))
        assertTrue(isQuiet(p, at(6, 29), wokeToday = false))
        assertFalse(isQuiet(p, at(6, 30), wokeToday = false))
        assertFalse(isQuiet(p, at(12), wokeToday = false))
        assertFalse(isQuiet(p, at(22, 59), wokeToday = false))
    }

    @Test fun wakingUpEarlyEndsTheQuiet() {
        assertFalse("I woke up finished at 05:45", isQuiet(p, at(5, 50), wokeToday = true))
        assertTrue("but not the evening before bed", isQuiet(p, at(23, 30), wokeToday = true))
    }

    @Test fun sleepingIsAlwaysQuietAndTheSwitchTurnsItOff() {
        assertTrue("Going to sleep is running", isQuiet(p.copy(sleeping = true), at(15), wokeToday = true))
        assertFalse(isQuiet(p.copy(quietSleep = false), at(2), wokeToday = false))
        assertFalse(isQuiet(p.copy(quietSleep = false, sleeping = true), at(2), wokeToday = false))
    }

    @Test fun aDaytimeSleepWindowWorksToo() {
        val night = p.copy(wake = "14:00", sleep = "06:00")   // night shift
        assertTrue(isQuiet(night, at(9), wokeToday = false)); assertFalse(isQuiet(night, at(20), wokeToday = false))
    }

    @Test fun unreadableTimesAreNeverQuiet() {
        assertFalse(isQuiet(p.copy(sleep = "late"), at(2), wokeToday = false))
    }
}
