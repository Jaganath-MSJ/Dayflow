package com.dayflow.app.rules

import org.junit.Assert.*
import org.junit.Test

/** Numbers from the prototype's Progress › Week (docs/design/dayflow-prototype-6.html). */
class SleepWorkTest {
    private val nights = listOf(Night(1370, 395), Night(1405, 400), Night(1430, 470), Night(1395, 455),
        Night(1380, 390), Night(1410, 395), Night(1400, 385))
    private val work = listOf(WorkDay(545, 1105), null, null, null, WorkDay(540, 1120), WorkDay(555, 1110), null)

    @Test fun weekSleep() {
        val s = sleepWorkStats(nights, work)
        assertEquals(7, s.nights); assertEquals(7, s.ofNights)
        assertEquals("7 h 34 m", 454, s.sleepAvg)
        assertEquals("bed 11:19 pm", 1399, s.bedAvg); assertEquals("up 6:53 am", 413, s.wakeAvg)
        assertEquals(425, s.shortest); assertEquals(500, s.longest)
    }

    @Test fun weekWork() {
        val s = sleepWorkStats(nights, work)
        assertEquals(3, s.workDays); assertEquals("9 h 25 m", 565, s.workAvg)
        assertEquals("in 9:07 am", 547, s.startAvg); assertEquals("out 6:32 pm", 1112, s.endAvg)
        assertEquals(1695, s.workTotal)
    }

    @Test fun aBedtimeAfterMidnightCountsAsLate() {
        assertEquals("23:30 and 00:30 average to midnight, not noon", 0, avgClock(listOf(1410, 30), late = true))
        assertEquals(Night(30, 420).minutes, 390)
    }

    @Test fun aMissingEndIsNotTracked() {
        assertNull(nightOf(null, 400)); assertNull(workOf(540, null))
        val s = sleepWorkStats(listOf(null, Night(1380, 390)), listOf(null))
        assertEquals(1, s.nights); assertEquals(2, s.ofNights); assertNull(s.workAvg); assertEquals(0, s.workTotal)
    }
}
