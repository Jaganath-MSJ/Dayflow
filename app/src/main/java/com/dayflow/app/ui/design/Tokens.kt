package com.dayflow.app.ui.design

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp

/**
 * Dayflow 1.1.0 colour tokens, taken from `docs/design/dayflow-prototype-6.html` (`.light` / `.dark` and `ACC`).
 * Screens read them through [Df.colors]; nothing in a rebuilt screen should use a raw hex value.
 */
@Immutable
data class DfColors(
    val isDark: Boolean,
    /** screen background */
    val bg: Color,
    /** cards, sheets, dialogs, the tab bar */
    val surf: Color,
    /** raised or selected surfaces: segment "on", filled icon buttons, pills */
    val surf2: Color,
    /** main text */
    val ink: Color,
    /** secondary text and icons (4.5:1 on bg and surf) */
    val mut: Color,
    /** borders and dividers */
    val line: Color,
    /** marigold accent: primary buttons, switches, the current step */
    val acc: Color,
    /** text and icons drawn on [acc] */
    val accInk: Color,
    /** accent used as text on bg/surf (darker in light, lighter in dark, for contrast) */
    val accText: Color,
    val water: Color,
    val night: Color,
    val done: Color,
    val alert: Color,
    /** the not-yet-reached part of the day arc */
    val arcFuture: Color,
    /** day-arc sky gradient, top and bottom */
    val sky1: Color,
    val sky2: Color,
    /** dim layer behind sheets and dialogs */
    val scrim: Color,
) {
    /**
     * Icon colour for a settings tile: [hue] mixed toward the text colour so it keeps contrast in both themes
     * (RELEASE_1.1.0 §15). The tile behind it is [tileOf].
     */
    fun iconOf(hue: Color): Color = lerp(hue, ink, if (isDark) 0.15f else 0.35f)
    fun tileOf(hue: Color): Color = hue.copy(alpha = if (isDark) 0.22f else 0.14f)
}

val LightColors = DfColors(
    isDark = false,
    bg = Color(0xFFF4F6FC), surf = Color(0xFFFFFFFF), surf2 = Color(0xFFE9EDF8),
    ink = Color(0xFF181A33), mut = Color(0xFF555B7E), line = Color(0xFFDCE1F0),
    acc = Color(0xFFE8901A), accInk = Color(0xFF2A1600), accText = Color(0xFF9E5700),
    water = Color(0xFF0B7782), night = Color(0xFF5B4BD6), done = Color(0xFF1E7B45), alert = Color(0xFFC92E45),
    arcFuture = Color(0xFFC9D0E6), sky1 = Color(0xFFFFF3DF), sky2 = Color(0xFFF4F6FC),
    scrim = Color(0x73181A33),
)

val DarkColors = DfColors(
    isDark = true,
    bg = Color(0xFF0F1126), surf = Color(0xFF181B36), surf2 = Color(0xFF232750),
    ink = Color(0xFFF3EFE4), mut = Color(0xFFAEB3D6), line = Color(0xFF2E3361),
    acc = Color(0xFFFFB347), accInk = Color(0xFF2A1600), accText = Color(0xFFFFC266),
    water = Color(0xFF4FD6DE), night = Color(0xFFA898FF), done = Color(0xFF5BE38E), alert = Color(0xFFFF7A8C),
    arcFuture = Color(0xFF3A3F72), sky1 = Color(0xFF1B1D44), sky2 = Color(0xFF0F1126),
    scrim = Color(0x99000000),
)

/** Hues for settings tiles and other category colours; pass them through [DfColors.iconOf] / [DfColors.tileOf]. */
object Hue {
    val violet = Color(0xFF7C6CF0)
    val amber = Color(0xFFE8901A)
    val teal = Color(0xFF14A3AE)
    val red = Color(0xFFE0485E)
    val green = Color(0xFF2FA35F)
    val blue = Color(0xFF3D7FE0)
    val pink = Color(0xFFD9529B)
    val slate = Color(0xFF6B7299)
}

/** Spacing scale (dp). Screens use a 16 dp side gutter. */
object Space {
    val xxs = 2.dp
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val gutter = 16.dp
}

/** Corner radii (dp), from the prototype. */
object Radius {
    val check = 9.dp
    val field = 14.dp
    val tile = 12.dp
    val fab = 18.dp
    val card = 20.dp
    val sheet = 28.dp
    val dialog = 28.dp
    val pill = 999.dp
}

/** Sizes (dp). Every touch target is at least [touch] (RELEASE_1.1.0 §15). */
object Size {
    val touch = 48.dp
    val icon = 24.dp
    val tile = 40.dp
    val rowMin = 56.dp
    val tabBar = 74.dp
}
