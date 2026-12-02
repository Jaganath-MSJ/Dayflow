package com.dayflow.app.widget

import org.junit.Assert.*
import org.junit.Test

/** The Routines widget shows as many routines as fit, and a name only when it fits whole. */
class RoutineGridTest {
    @Test fun fewRoutinesGetBigTiles() {
        val g = routineGrid(2, 276f, 86f)          // 4×2 widget, 2 routines: one row of two
        assertEquals(2, g.shown); assertEquals(2, g.cols); assertEquals(1, g.rows)
        assertEquals("capped", MAX_TILE_DP, g.tileW, 0.01f)
    }

    @Test fun tilesNeverGrowPastTheMaximum() {
        val g = routineGrid(1, 400f, 400f)          // one routine on a big widget: one 96 dp square, not the whole widget
        assertEquals(1, g.shown); assertEquals(MAX_TILE_DP, g.tileW, 0.01f); assertEquals(MAX_TILE_DP, g.tileH, 0.01f)
        val two = routineGrid(2, 400f, 400f)        // two: side by side, not stacked
        assertEquals(2, two.cols); assertEquals(1, two.rows)
    }

    @Test fun manyRoutinesFillTheSpace() {
        val g = routineGrid(12, 276f, 150f)         // fits 5 columns × 3 rows of ≥ 44 dp
        assertEquals(12, g.shown)
        assertTrue(g.cols * g.rows >= 12)
        assertTrue(g.tileW >= MIN_TILE_DP && g.tileH >= MIN_TILE_DP)
    }

    @Test fun onlyWhatFitsIsShown() {
        val g = routineGrid(20, 150f, 44f)          // one row: (150 + 6) / 50 = 3 tiles
        assertEquals(3, g.shown); assertEquals(1, g.rows)
    }

    @Test fun tooSmallShowsNothing() = assertEquals(0, routineGrid(5, 40f, 40f).shown)

    @Test fun neverMoreThanTenARowOrColumn() {
        val g = routineGrid(40, 1000f, 1000f)
        assertTrue(g.cols <= 10 && g.rows <= 10)
    }

    @Test fun nameShowsOnlyWhenItFitsWhole() {
        assertEquals(TileLabel.Below, tileLabel("Back home", 120f, 90f))
        assertEquals(TileLabel.Below, tileLabel("Going to sleep", 90f, 70f))     // two lines
        assertEquals(TileLabel.Beside, tileLabel("Back home", 140f, 40f))
        assertEquals(TileLabel.IconOnly, tileLabel("Going to sleep", 50f, 50f))  // would be "Goi…": icon only
        assertEquals(TileLabel.IconOnly, tileLabel("Before college", 60f, 44f))
    }

    @Test fun wrapping() {
        assertTrue(wraps("I woke up", 9, 1)); assertFalse(wraps("I woke up", 8, 1)); assertTrue(wraps("I woke up", 6, 2)); assertFalse(wraps("I woke up", 5, 2))
        assertFalse(wraps("Extraordinary", 10, 3))   // a word longer than a line never fits
    }

    @Test fun allTilesUseOneStyle() {
        // "Back home" alone would fit under its icon, "Going to sleep" wouldn't: both show icons only
        assertEquals(TileLabel.IconOnly, commonLabel(listOf("Back home", "Going to sleep"), 47f, 80f))
        assertEquals(TileLabel.Below, commonLabel(listOf("Back home", "Going to sleep"), 100f, 80f))
    }
}
