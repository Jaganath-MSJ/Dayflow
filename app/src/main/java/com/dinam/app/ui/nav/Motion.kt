package com.dinam.app.ui.nav

import androidx.compose.animation.*
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.navigation3.ui.NavDisplay

/*
 * Page and tab transitions (Material motion). Each route carries its own transitions as NavEntry metadata, so
 * NavDisplay animates a push with the new page's spec and a pop (Back, or the predictive back gesture) with the
 * spec of the page being closed. With "Remove animations" on (Accessibility), everything switches instantly.
 */

private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
private const val PAGE_MS = 300
private const val FADE_OUT_MS = 90
private const val FADE_IN_MS = 210

/** How a route enters and leaves. */
enum class Motion { Tab, Page, Modal }

/** Tabs: the four top-level places. Modal: full-screen tasks you close with ✕. Everything else is a page. */
fun motionOf(r: Route): Motion = when (r) {
    is Route.Tab -> Motion.Tab
    Route.Runner, is Route.RunDone, Route.WrapUp, Route.Welcome, is Route.RoutineEdit, is Route.TaskEdit, is Route.MedEdit -> Motion.Modal
    else -> Motion.Page
}

/** Fade through: the old screen fades out quickly, the new one fades and scales in (tabs). */
private fun fadeThrough(): ContentTransform =
    (fadeIn(tween(FADE_IN_MS, delayMillis = FADE_OUT_MS, easing = Emphasized)) +
        scaleIn(tween(FADE_IN_MS, delayMillis = FADE_OUT_MS, easing = Emphasized), initialScale = 0.96f)) togetherWith
        fadeOut(tween(FADE_OUT_MS))

/** Shared axis X: forward slides in from the right, back slides out to the right (pages). */
private fun axisX(forward: Boolean): ContentTransform {
    val dir = if (forward) 1 else -1
    return (slideInHorizontally(tween(PAGE_MS, easing = Emphasized)) { w -> dir * w / 5 } + fadeIn(tween(FADE_IN_MS, delayMillis = 60))) togetherWith
        (slideOutHorizontally(tween(PAGE_MS, easing = Emphasized)) { w -> -dir * w / 5 } + fadeOut(tween(FADE_OUT_MS)))
}

/**
 * Full-screen task: slides up from the bottom as a solid sheet over the screen beneath, which stays as it is;
 * closing slides it back down, drawn above the screen it returns to. No fade, so two screens never show through
 * each other.
 */
private fun rise(open: Boolean): ContentTransform =
    if (open) slideInVertically(tween(PAGE_MS + 50, easing = Emphasized)) { h -> h } togetherWith
        fadeOut(tween(1, delayMillis = PAGE_MS + 50))   // the screen beneath stays solid until the task covers it
    else ContentTransform(EnterTransition.None,
        slideOutVertically(tween(PAGE_MS - 50, easing = EmphasizedAccelerate)) { h -> h },
        targetContentZIndex = -1f)

private val none = EnterTransition.None togetherWith ExitTransition.None

/** The NavEntry metadata for [r]: its transition on open, on Back, and during the predictive back gesture. */
fun motionMetadata(r: Route, reduceMotion: Boolean): Map<String, Any> {
    if (reduceMotion) return NavDisplay.transitionSpec { none } + NavDisplay.popTransitionSpec { none } +
        NavDisplay.predictivePopTransitionSpec { none }
    return when (motionOf(r)) {
        Motion.Tab -> NavDisplay.transitionSpec { fadeThrough() } + NavDisplay.popTransitionSpec { fadeThrough() } +
            NavDisplay.predictivePopTransitionSpec { fadeThrough() }
        Motion.Page -> NavDisplay.transitionSpec { axisX(true) } + NavDisplay.popTransitionSpec { axisX(false) } +
            NavDisplay.predictivePopTransitionSpec { axisX(false) }
        Motion.Modal -> NavDisplay.transitionSpec { rise(true) } + NavDisplay.popTransitionSpec { rise(false) } +
            NavDisplay.predictivePopTransitionSpec { rise(false) }
    }
}

/** Android's "Remove animations" (Settings › Accessibility): animator duration scale 0. */
fun reduceMotion(ctx: android.content.Context): Boolean =
    android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
