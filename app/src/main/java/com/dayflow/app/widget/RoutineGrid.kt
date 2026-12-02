package com.dayflow.app.widget

import kotlin.math.ceil
import kotlin.math.floor

/*
 * Layout rules for the Routines widget, kept free of Android so they can be unit tested. Sizes are in dp.
 */

/** Smallest tile that's still easy to tap (and fits the 22 sp icon). */
const val MIN_TILE_DP = 44f
const val TILE_GAP_DP = 6f
/** Largest tile: on a big widget with few routines they stay this size and sit in the middle. */
const val MAX_TILE_DP = 96f

/** [shown] tiles in [cols] × [rows]; each tile is [tileW] × [tileH] dp. */
data class RoutineGrid(val shown: Int, val cols: Int, val rows: Int, val tileW: Float, val tileH: Float)

/**
 * How many of [count] routines fit in a [w] × [h] dp area, and in what grid. Shows as many as fit (at least
 * [MIN_TILE_DP] a side); among grids that show that many, picks the one with the largest tiles, so a few routines
 * get big tiles and many get small ones. Tiles are at most [MAX_TILE_DP] a side; ties go to fewer empty cells, then
 * more columns (2 routines side by side rather than stacked). RemoteViews containers hold at most 10 children, so
 * rows and columns ≤ 10.
 */
fun routineGrid(count: Int, w: Float, h: Float): RoutineGrid {
    if (count <= 0 || w < MIN_TILE_DP || h < MIN_TILE_DP) return RoutineGrid(0, 1, 1, w, h)
    val maxCols = floor((w + TILE_GAP_DP) / (MIN_TILE_DP + TILE_GAP_DP)).toInt().coerceIn(1, 10)
    val maxRows = floor((h + TILE_GAP_DP) / (MIN_TILE_DP + TILE_GAP_DP)).toInt().coerceIn(1, 10)
    val shown = minOf(count, maxCols * maxRows)
    var best: RoutineGrid? = null
    for (cols in 1..minOf(maxCols, shown)) {
        val rows = ceil(shown / cols.toFloat()).toInt()
        if (rows > maxRows) continue
        val tw = minOf(MAX_TILE_DP, (w - TILE_GAP_DP * (cols - 1)) / cols); val th = minOf(MAX_TILE_DP, (h - TILE_GAP_DP * (rows - 1)) / rows)
        val g = RoutineGrid(shown, cols, rows, tw, th)
        val side = minOf(tw, th); val bestSide = best?.let { minOf(it.tileW, it.tileH) } ?: -1f
        val tie = kotlin.math.abs(side - bestSide) <= 0.5f
        // the larger the smaller side, the better; then fewer empty cells; then more columns
        if (best == null || side > bestSide + 0.5f || (tie && cols * rows < best.cols * best.rows) ||
            (tie && cols * rows == best.cols * best.rows && cols > best.cols)) best = g
    }
    return best ?: RoutineGrid(shown, 1, shown, minOf(w, MAX_TILE_DP), minOf(h, MAX_TILE_DP))
}

/** How a tile shows its routine: the icon with the whole name on 1 or 2 lines beside/below it, or the icon alone. */
enum class TileLabel { Below, Beside, IconOnly }

/** Average width of one character of the 12 sp bold label, in dp (Latin text; a little generous). */
private const val CHAR_DP = 7f

/**
 * Whether [name] fits whole (no "…") on a [tileW] × [tileH] dp tile, and where. A name that would be cut is left
 * out and the tile shows only the icon (TalkBack still reads the name).
 */
fun tileLabel(name: String, tileW: Float, tileH: Float): TileLabel {
    val pad = 12f   // 6 dp each side
    // icon (22 sp ≈ 28 dp) above, then up to 2 lines of 16 dp
    val linesBelow = floor((tileH - 4f - 28f) / 16f).toInt().coerceIn(0, 2)
    if (linesBelow >= 1 && wraps(name, ((tileW - pad) / CHAR_DP).toInt(), linesBelow)) return TileLabel.Below
    // icon (14 sp ≈ 20 dp) to the left, one line
    if (tileH >= 24f && wraps(name, ((tileW - pad - 24f) / CHAR_DP).toInt(), 1)) return TileLabel.Beside
    return TileLabel.IconOnly
}

/** Whether [text] word-wraps into [perLine] characters a line within [lines] lines without cutting a word. */
internal fun wraps(text: String, perLine: Int, lines: Int): Boolean {
    if (perLine <= 0 || lines <= 0) return false
    var used = 1; var len = 0
    for (word in text.trim().split(Regex("\\s+"))) {
        if (word.length > perLine) return false
        len = when {
            len == 0 -> word.length
            len + 1 + word.length <= perLine -> len + 1 + word.length
            else -> { used++; word.length }
        }
        if (used > lines) return false
    }
    return true
}

/**
 * One style for every tile, so a row doesn't mix named and unnamed tiles: names below if they all fit there, beside
 * if they all fit there, otherwise icons only.
 */
fun commonLabel(names: List<String>, tileW: Float, tileH: Float): TileLabel {
    val each = names.map { tileLabel(it, tileW, tileH) }
    return when {
        each.isEmpty() -> TileLabel.IconOnly
        each.all { it == TileLabel.Below } -> TileLabel.Below
        each.all { it != TileLabel.IconOnly } && names.all { wraps(it, ((tileW - 36f) / 7f).toInt(), 1) } && tileH >= 24f -> TileLabel.Beside
        else -> TileLabel.IconOnly
    }
}
