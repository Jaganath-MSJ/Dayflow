package com.dayflow.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.dayflow.app.ui.design.DarkColors
import com.dayflow.app.ui.design.DfColors
import com.dayflow.app.ui.design.Hue
import com.dayflow.app.ui.design.LightColors
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 6: text colours reach 4.5:1 (WCAG AA) on every surface they're drawn on, in light and dark. */
class ContrastTest {
    private fun ratio(fg: Color, bg: Color): Double {
        val a = fg.compositeOver(bg).luminance() + 0.05; val b = bg.luminance() + 0.05
        return maxOf(a, b) / minOf(a, b)
    }

    private fun failures(c: DfColors): List<String> {
        val name = if (c.isDark) "dark" else "light"
        val surfaces = mapOf("bg" to c.bg, "surf" to c.surf, "surf2" to c.surf2)
        val text = mapOf("ink" to c.ink, "mut" to c.mut, "accText" to c.accText, "water" to c.water, "night" to c.night,
            "done" to c.done, "alert" to c.alert)
        val out = mutableListOf<String>()
        fun need(fgName: String, fg: Color, bgName: String, bg: Color, min: Double = 4.5) {
            val r = ratio(fg, bg); if (r < min) out += "$name: $fgName on $bgName = ${"%.2f".format(r)}"
        }
        text.forEach { (fn, fg) -> surfaces.forEach { (bn, bg) -> need(fn, fg, bn, bg) } }
        need("accInk", c.accInk, "acc", c.acc)
        // settings tile icons are graphics: 3:1 against their tinted tile on the card
        listOf(Hue.violet, Hue.amber, Hue.teal, Hue.red, Hue.green, Hue.blue, Hue.pink, Hue.slate).forEach { h ->
            need("icon($h)", c.iconOf(h), "tile", c.tileOf(h).compositeOver(c.surf), 3.0)
        }
        return out
    }

    @Test fun lightThemeTextContrast() { val f = failures(LightColors); assertTrue(f.joinToString("\n"), f.isEmpty()) }
    @Test fun darkThemeTextContrast() { val f = failures(DarkColors); assertTrue(f.joinToString("\n"), f.isEmpty()) }

    /** Widget text on the solid widget background and on the row tiles used at Clear (ISS-38). */
    @Test fun widgetTextContrast() {
        val surf = Color(0xFF181B36); val tileOnWhite = Color(0xFF181B36).copy(alpha = 0.85f).compositeOver(Color.White)
        val f = mutableListOf<String>()
        mapOf("ink" to Color(0xFFF3EFE4), "mut" to Color(0xFFAEB3D6), "acc" to Color(0xFFFFB347), "water" to Color(0xFF4FD6DE),
            "done" to Color(0xFF5BE38E)).forEach { (n, fg) ->
            listOf("surface" to surf, "tile on a white wallpaper" to tileOnWhite).forEach { (bn, bg) ->
                val r = ratio(fg, bg); if (r < 4.5) f += "$n on $bn = ${"%.2f".format(r)}" }
        }
        mapOf("acc" to Color(0xFFFFB347), "water" to Color(0xFF4FD6DE)).forEach { (n, bg) ->
            val r = ratio(Color(0xFF2A1600), bg); if (r < 4.5) f += "button text on $n = ${"%.2f".format(r)}" }
        assertTrue(f.joinToString("\n"), f.isEmpty())
    }
}
