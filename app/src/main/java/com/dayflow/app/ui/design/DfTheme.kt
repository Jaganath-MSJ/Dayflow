package com.dayflow.app.ui.design

import android.content.Context
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily as PlatformFontFamily
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Typeface
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import com.dayflow.app.R
import androidx.compose.ui.text.font.Font as ComposeFont

/** Bricolage Grotesque, for headings and big numbers. */
val Bricolage = FontFamily(
    ComposeFont(R.font.bricolage_grotesque_500, FontWeight.Medium),
    ComposeFont(R.font.bricolage_grotesque_700, FontWeight.Bold),
    ComposeFont(R.font.bricolage_grotesque_800, FontWeight.ExtraBold),
)

/**
 * Body text: Atkinson Hyperlegible, but digits come from Lexend (a plain, unslashed zero). Android picks each
 * character from the first font that has it, so a digits-only Lexend goes first and Atkinson covers the rest.
 * Weight lookups on such a mixed typeface are unreliable, so there is one typeface per weight: styles that use
 * [bodyFamily] must keep the matching fontWeight (use the bodyStrong / label styles for bold, don't copy() weights).
 */
private fun bodyFamily(ctx: Context, weight: Int): FontFamily {
    val digits = if (weight >= 700) R.font.lexend_digits_700 else R.font.lexend_digits_400
    val text = if (weight >= 700) R.font.atkinson_hyperlegible_bold else R.font.atkinson_hyperlegible_regular
    fun family(res: Int) = PlatformFontFamily.Builder(Font.Builder(ctx.resources, res).setWeight(weight).build()).build()
    val typeface = android.graphics.Typeface.CustomFallbackBuilder(family(digits))
        .addCustomFallback(family(text))
        .setSystemFallback("sans-serif")
        .setStyle(android.graphics.fonts.FontStyle(weight, android.graphics.fonts.FontStyle.FONT_SLANT_UPRIGHT))
        .build()
    return FontFamily(Typeface(typeface))
}

/** Text styles. Nothing meaningful is smaller than 12 sp (RELEASE_1.1.0 §15). */
@Immutable
data class DfType(
    /** big hero numbers and the welcome title */
    val display: TextStyle,
    /** screen titles */
    val headline: TextStyle,
    /** card and sheet titles */
    val title: TextStyle,
    /** section headers, list-row titles that need weight */
    val titleSmall: TextStyle,
    val body: TextStyle,
    val bodyStrong: TextStyle,
    /** buttons, pills, tab labels */
    val label: TextStyle,
    /** secondary lines under a title */
    val caption: TextStyle,
)

private val trim = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

private fun dfType(body: FontFamily, bold: FontFamily) = DfType(
    display = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight.ExtraBold, fontSize = 32.sp, lineHeight = 38.sp, lineHeightStyle = trim),
    headline = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, lineHeight = 32.sp, lineHeightStyle = trim),
    title = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 25.sp, lineHeightStyle = trim),
    titleSmall = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp, lineHeightStyle = trim),
    body = TextStyle(fontFamily = body, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp, lineHeightStyle = trim),
    bodyStrong = TextStyle(fontFamily = bold, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 21.sp, lineHeightStyle = trim),
    label = TextStyle(fontFamily = bold, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 18.sp, lineHeightStyle = trim),
    caption = TextStyle(fontFamily = body, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp, lineHeightStyle = trim),
)

private val LocalDfColors = staticCompositionLocalOf { DarkColors }
private val LocalDfType = staticCompositionLocalOf<DfType> { error("Wrap the UI in DfTheme") }

/** Access to the design system from any composable inside [DfTheme]: `Df.colors.acc`, `Df.type.body`. */
object Df {
    val colors: DfColors @Composable @ReadOnlyComposable get() = LocalDfColors.current
    val type: DfType @Composable @ReadOnlyComposable get() = LocalDfType.current
}

/**
 * The 1.1.0 theme. [dark] follows the phone by default (the Light / Dark / Follow setting arrives with the
 * Look settings). Also maps the tokens onto MaterialTheme so stock Material 3 parts (pickers, ripples, text
 * selection) match.
 */
@Composable
fun DfTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val type = remember { ctx.applicationContext.let { dfType(bodyFamily(it, 400), bodyFamily(it, 700)) } }
    val c = if (dark) DarkColors else LightColors
    val scheme = if (dark) darkColorScheme(
        primary = c.acc, onPrimary = c.accInk, secondary = c.night, tertiary = c.water,
        background = c.bg, onBackground = c.ink, surface = c.surf, onSurface = c.ink,
        surfaceVariant = c.surf2, onSurfaceVariant = c.mut, surfaceContainerHigh = c.surf, surfaceContainerHighest = c.surf2,
        outline = c.mut, outlineVariant = c.line, error = c.alert, scrim = c.scrim,
    ) else lightColorScheme(
        primary = c.acc, onPrimary = c.accInk, secondary = c.night, tertiary = c.water,
        background = c.bg, onBackground = c.ink, surface = c.surf, onSurface = c.ink,
        surfaceVariant = c.surf2, onSurfaceVariant = c.mut, surfaceContainerHigh = c.surf, surfaceContainerHighest = c.surf2,
        outline = c.mut, outlineVariant = c.line, error = c.alert, scrim = c.scrim,
    )
    CompositionLocalProvider(LocalDfColors provides c, LocalDfType provides type) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
