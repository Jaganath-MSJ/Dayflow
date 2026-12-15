package com.dinam.app.notify

import com.dinam.app.data.Prefs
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

    @Test fun sleepingIsQuietUntilTheWakeUpTimeAndTheSwitchTurnsItOff() {
        // Going to sleep finished at 15:00 (a nap): quiet until the next wake-up time (06:30), not for ever (F-PLN-02)
        val day = java.time.LocalDate.of(2026, 12, 10); val zone = java.time.ZoneId.systemDefault()
        fun ms(d: java.time.LocalDate, h: Int, m: Int = 0) = d.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
        val asleep = p.copy(sleeping = true, sleepStart = ms(day, 15))
        assertTrue("asleep at 15:30", isQuiet(asleep, at(15) + 30, wokeToday = true, nowMs = ms(day, 15, 30)))
        assertTrue("still asleep at 02:00", isQuiet(asleep, at(2), wokeToday = false, nowMs = ms(day.plusDays(1), 2)))
        assertFalse("the wake-up time ends it, though I woke up wasn't finished", isQuiet(asleep, at(7), wokeToday = false, nowMs = ms(day.plusDays(1), 7)))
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
