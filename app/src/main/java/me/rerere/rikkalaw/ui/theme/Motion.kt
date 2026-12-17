package me.rerere.rikkalaw.ui.theme

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.ui.Modifier

/**
 * Animated scale.
 *
 * The animation effects of this set of interfaces have only three purposes, corresponding to three levels of duration - **not moving for good looks, only providing cause and effect for "what happened"**:
 *
 * - [enter] (160ms): Content appears. Messages, action bars, suggestion capsules. Must be shorter than the perception delay of finger lift.
 * - [emphasis] (240ms): Container deformation. The input bar expands, the bubble height changes, and the top bar collapses.
 * - [exit] (120ms): The content disappears. Faster than appearance - disappearance does not need to be seen.
 *
 * Easing uniformly uses a curve close to the Material standard (fast out and slow in). Previously used everywhere
 * `FastOutSlowIn` / `LinearOutSlowIn` / Default `spring`, when two kinds of easing are superimposed on the same screen,
 * One element has stopped and the other is still floating, which looks like a dropped frame.
 */
object Motion {

    /** The content appears. */
    const val ENTER_MS = 160

    /** Container deformation (expand/collapse/height change). */
    const val EMPHASIS_MS = 240

    /** The content disappears. */
    const val EXIT_MS = 120

    /** Standard curve: fast start, stable landing point. Used for most displacements and fades. */
    val Standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** Deformation curve: Slower at both ends, used for "structural" properties such as fillets and dimensions. */
    val Shape: Easing = FastOutSlowInEasing

    /** Exit curve: go straight down without tailing. */
    val Exit: Easing = FastOutLinearInEasing

    /** Slightly overshoot on entry (only used for small elements that need a "grounded feel", such as action bars). */
    val Settle: Easing = LinearOutSlowInEasing

    fun <T> enter() = tween<T>(durationMillis = ENTER_MS, easing = Standard)

    fun <T> emphasis() = tween<T>(durationMillis = EMPHASIS_MS, easing = Shape)

    fun <T> exit() = tween<T>(durationMillis = EXIT_MS, easing = Exit)

    /**
     * The container grows taller (expands).
     *
     * The same curve and the same duration as [emphasis]: expansion, filleting, and displacement are several sides of the same deformation.
     * When divided into two curves, there will be a misalignment of "the border has become rounded, but the content is still long".
     */
    fun <T> grow() = tween<T>(durationMillis = EMPHASIS_MS, easing = Standard)

    /** The container becomes shorter (folded): Exiting is one step faster than entering, the same as [exit]. */
    fun <T> shrink() = tween<T>(durationMillis = EXIT_MS, easing = Exit)
}

/**
 * Height changes follow the same deformation curve.
 *
 * `animateContentSize()` The default spring will go its own way with the rounded corner animation next to it: the rounded corners will be in place first, and the content will still be long.
 * So the middle 200ms looks like "breathing". After changing to the same curve as [Motion.emphasis],
 *Height and fillet are two halves of the same motion.
 */
fun Modifier.motionContentSize(): Modifier =
    animateContentSize(animationSpec = Motion.emphasis())

/** Content appears: Fade in + 1/8 of its own height from bottom to top. */
fun contentEnter(): EnterTransition =
    fadeIn(Motion.enter()) + slideInVertically(Motion.enter()) { it / 8 }

/** Content disappears: fade out + 1/8 down. */
fun contentExit(): ExitTransition =
    fadeOut(Motion.exit()) + slideOutVertically(Motion.exit()) { it / 8 }

/** Small elements appear: fade in + zoom in from 92%. Use it for action bars and floating buttons without displacement. */
fun popEnter(): EnterTransition =
    fadeIn(Motion.enter()) + scaleIn(Motion.enter(), initialScale = 0.92f)

/** Small elements disappear. */
fun popExit(): ExitTransition =
    fadeOut(Motion.exit()) + scaleOut(Motion.exit(), targetScale = 0.94f)
