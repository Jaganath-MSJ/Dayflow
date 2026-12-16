package com.dinam.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dinam.app.ui.design.Df

/** One bar: its value, the label under it and the value text over it (null hides it). [back] draws a faint bar behind (last week). */
data class Bar(val value: Float, val label: String, val top: String? = null, val back: Float? = null, val desc: String = "")

/**
 * A bar chart in the prototype's style: rounded bars, optional dashed goal/average line with a caption, value text
 * over bars, labels under them. Tapping a bar calls [onTap] (Week/Month open that day). Each bar is described for
 * TalkBack through [Bar.desc].
 */
@Composable
fun BarChart(bars: List<Bar>, max: Float, color: Color, modifier: Modifier = Modifier, height: Int = 130,
             line: Float? = null, lineLabel: String? = null, dimLast: Boolean = false, onTap: ((Int) -> Unit)? = null) {
    val c = Df.colors; val tm = rememberTextMeasurer()
    // chart text grows with the font size up to 1.3×, and each label stays within its bar's width: at 200 % they ran
    // together ("HabitsRoutinesTasks", TC-A11Y-007). The chart's own description reads every bar in full
    val fs = androidx.compose.ui.platform.LocalDensity.current.fontScale; val k = if (fs > 1.3f) 1.3f / fs else 1f
    val label = androidx.compose.ui.text.TextStyle(fontSize = 11.sp * k, color = c.mut)
    val top = androidx.compose.ui.text.TextStyle(fontSize = 11.sp * k, color = c.ink)
    val m = if (max <= 0f) 1f else max
    Canvas(modifier.fillMaxWidth().height(height.dp)
        .then(if (onTap != null) Modifier.pointerInput(bars.size) {
            detectTapGestures { p -> val i = (p.x / (size.width / bars.size)).toInt().coerceIn(0, bars.lastIndex); onTap(i) }
        } else Modifier)
        .semantics { contentDescription = bars.joinToString(". ") { it.desc.ifEmpty { "${it.label} ${it.top ?: it.value}" } } }) {
        val n = bars.size; if (n == 0) return@Canvas
        val labelH = maxOf(18.dp.toPx(), tm.measure("Ag", label).size.height + 4.dp.toPx())
        val topH = maxOf(16.dp.toPx(), tm.measure("Ag", top).size.height.toFloat()); val plot = size.height - labelH - topH
        val slot = size.width / n; val bw = (slot * 0.62f).coerceAtMost(44.dp.toPx())
        fun y(v: Float) = topH + plot - (v / m).coerceIn(0f, 1.1f) * plot
        bars.forEachIndexed { i, b ->
            val x = slot * i + (slot - bw) / 2
            b.back?.let { bv -> val h = (bv / m).coerceIn(0f, 1.1f) * plot
                drawRoundRect(c.surf2, Offset(x - 3.dp.toPx(), topH + plot - h), Size(bw + 6.dp.toPx(), h), CornerRadius(7.dp.toPx())) }
            val h = ((b.value / m).coerceIn(0f, 1.1f) * plot).coerceAtLeast(4.dp.toPx())
            drawRoundRect(if (b.value <= 0f) c.line else color.copy(alpha = if (dimLast && i == n - 1) .6f else 1f),
                Offset(x, topH + plot - h), Size(bw, h), CornerRadius(minOf(8.dp.toPx(), bw / 2)))
            b.top?.let { t -> val r = tm.measure(t, top); drawText(r, topLeft = Offset(x + bw / 2 - r.size.width / 2, topH + plot - h - r.size.height)) }
            // room up to the next labelled bar: Month labels only every 7th day, so it has 7 bars' width, not one
            val gap = (i + 1 until n).firstOrNull { bars[it].label.isNotEmpty() }?.let { it - i } ?: (n - i)
            val r = tm.measure(b.label, label, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, maxLines = 1,
                constraints = androidx.compose.ui.unit.Constraints(maxWidth = (slot * gap - 2.dp.toPx()).toInt().coerceAtLeast(1)))
            drawText(r, topLeft = Offset(x + bw / 2 - r.size.width / 2, size.height - labelH + 2.dp.toPx()))
        }
        line?.let { lv ->
            val ly = y(lv)
            drawLine(c.mut, Offset(0f, ly), Offset(size.width, ly), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())))
            lineLabel?.let { t -> val r = tm.measure(t, label); drawText(r, topLeft = Offset(size.width - r.size.width, ly - r.size.height - 2.dp.toPx())) }
        }
    }
}
