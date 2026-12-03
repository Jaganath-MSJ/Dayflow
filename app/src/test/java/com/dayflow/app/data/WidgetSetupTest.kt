package com.dayflow.app.data

import org.junit.Assert.*
import org.junit.Test

/** A home-screen widget's setup, stored as one settings string per widget. */
class WidgetSetupTest {
    private fun roundTrip(w: WidgetSetup) = PrefsStore.decodeWidget(PrefsStore.encodeWidget(w))

    @Test fun everyFieldComesBack() {
        val w = WidgetSetup(show = setOf("tasks", "next"), rows = 6, waterAdd = "500", routines = listOf("m-wake", "m-sleep"), doneRoutines = "dim")
        assertEquals(w, roundTrip(w))
        assertEquals(WidgetSetup(), roundTrip(WidgetSetup()))
    }

    @Test fun nothingStoredIsTheDefault() = assertEquals(WidgetSetup(), PrefsStore.decodeWidget(null))

    @Test fun anEmptyRoutineListMeansAll() = assertEquals(emptyList<String>(), roundTrip(WidgetSetup(routines = emptyList())).routines)

    @Test fun damagedOrOlderValuesFallBackFieldByField() {
        val w = PrefsStore.decodeWidget("show=habits;rows=lots;nonsense;done=blink")
        assertEquals(setOf("habits"), w.show)
        assertEquals("unreadable rows", WidgetSetup().rows, w.rows)
        assertEquals("unknown choice", "hide", w.doneRoutines)
        assertEquals("missing", "glass", w.waterAdd)
        assertEquals("written before Routines had a setup", WidgetSetup().routines, PrefsStore.decodeWidget("show=next;rows=4;add=glass").routines)
    }
}
