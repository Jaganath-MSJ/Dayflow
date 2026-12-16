package com.dinam.app.widget

import org.junit.Assert.assertEquals
import org.junit.Test

/** The Today widget shows as many rows as its height fits (no fixed row count). */
class TodayRowsTest {
    @Test fun aTallWidgetShowsEveryRow() = assertEquals(7, todayRowsThatFit(420f, showNext = true, count = 7))

    @Test fun aShortWidgetShowsWhatFitsBesideMore() {
        // 180 high: 180 - 24 - 28 - 35 = 93 of room; 7 rows do not fit, so (93 - 18) / 37 = 2 rows and "+5 more"
        assertEquals(2, todayRowsThatFit(180f, showNext = true, count = 7))
        assertEquals(1, todayRowsThatFit(130f, showNext = false, count = 7))
    }

    @Test fun neverMoreThanTenRows() = assertEquals(W_MAX_ROWS, todayRowsThatFit(1000f, showNext = false, count = 15))

    @Test fun noRowsWhenThereIsNoRoom() = assertEquals(0, todayRowsThatFit(60f, showNext = false, count = 3))
}
