package com.dayflow.app.rules

import org.junit.Assert.*
import org.junit.Test

/** "Before office" in the prototype: steps of 1, 3, 1, 1 and 5 min, ready by 9:15 am. */
class StepTimeTest {
    private val office = listOf(Step("id", 1), Step("laptop", 3), Step("keys", 1), Step("bottle", 1), Step("meetings", 5))
    private val readyBy = 555

    @Test fun aboutElevenMinutes() = assertEquals(11, totalMinutes(office))

    @Test fun onTimeAtNine() {
        assertEquals("done 9:11, 4 min early", -4, lateBy(office, 540, readyBy))
    }

    @Test fun lateWhenWhatIsLeftEndsAfterReadyBy() {
        val two = office.mapIndexed { i, s -> if (i < 2) s.copy(checked = true) else s }
        assertEquals(7, minutesLeft(two)); assertEquals("about 2 min late", 2, lateBy(two, 550, readyBy))
        assertEquals("keys", currentStep(two)!!.id)
    }

    @Test fun skippedStepsDoNotCount() {
        val s = office.map { if (it.id == "meetings") it.copy(skipped = true) else it }
        assertEquals(6, minutesLeft(s)); assertEquals("id", currentStep(s)!!.id)
    }

    @Test fun noMinutesOrNoReadyByMeansNothingToSay() {
        val none = office.map { it.copy(minutes = null) }
        assertNull(totalMinutes(none)); assertNull(lateBy(none, 540, readyBy))
        assertNull(lateBy(office, 540, null))
    }

    @Test fun someStepsWithoutMinutes() {
        val mixed = listOf(Step("a", 5), Step("b", null), Step("c", 2))
        assertEquals(7, totalMinutes(mixed)); assertEquals(547, eta(mixed, 540))
    }
}
