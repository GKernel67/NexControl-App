package com.nexcontrol.core.ui.motion

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.unit.dp

/**
 * Screen-to-screen motion, defined once and applied by the NavHost (and by the navigation bar, which
 * moves in step with it):
 * - between tabs: Material fade through (fade + slight scale, about 200 ms), no sliding, no stacking;
 * - forward to a full-screen destination: Material shared axis X: the new screen comes in from the end
 *   with a fade while the old one fades and shifts slightly back. Back is the exact mirror, and the
 *   predictive back gesture scrubs that same animation;
 * - modal tasks (a new connection, PIN setup): shared axis Y, so they read as a task on top;
 * - reduced motion: every transition is a 90 ms crossfade.
 */
object NexTransitions {
    /** What a destination is, for choosing the motion between two of them. */
    enum class Kind { TAB, PUSH, MODAL }

    private enum class Motion { FADE_THROUGH, AXIS_X, AXIS_Y }

    const val SHARED_AXIS_MILLIS = 300
    const val FADE_THROUGH_MILLIS = 200
    const val REDUCED_MILLIS = 90

    /** How far the shared-axis transitions move content. */
    val SharedAxisDistance = 30.dp

    private const val FADE_THROUGH_SCALE = 0.92f

    /** Arriving somewhere new: a tab is always a fade through, a modal task rises, anything else slides in. */
    private fun forward(to: Kind): Motion = when (to) {
        Kind.TAB -> Motion.FADE_THROUGH
        Kind.MODAL -> Motion.AXIS_Y
        Kind.PUSH -> Motion.AXIS_X
    }

    /** Going back mirrors how the popped screen arrived. */
    private fun backward(from: Kind, to: Kind): Motion = when {
        from == Kind.TAB && to == Kind.TAB -> Motion.FADE_THROUGH
        from == Kind.MODAL -> Motion.AXIS_Y
        else -> Motion.AXIS_X
    }

    /**
     * Parameters shared by every transition of one NavHost: [distancePx] is [SharedAxisDistance] in pixels,
     * [rtl] mirrors "from the end", [reduced] is LocalReducedMotion.
     */
    class Spec(private val distancePx: Int, private val rtl: Boolean, private val reduced: Boolean) {
        private val end: Int get() = if (rtl) -distancePx else distancePx

        /** Navigating forward to a destination of kind [to] (the new screen). */
        fun enter(to: Kind): EnterTransition = enterFor(forward(to), forwardDirection = true)

        /** The screen being left when navigating forward to [to]. */
        fun exit(to: Kind): ExitTransition = exitFor(forward(to), forwardDirection = true)

        /** [from] is the screen being popped, [to] the one revealed. */
        fun popEnter(from: Kind, to: Kind): EnterTransition = enterFor(backward(from, to), forwardDirection = false)

        fun popExit(from: Kind, to: Kind): ExitTransition = exitFor(backward(from, to), forwardDirection = false)

        private fun enterFor(motion: Motion, forwardDirection: Boolean): EnterTransition {
            if (reduced) return fadeIn(tween(REDUCED_MILLIS))
            return when (motion) {
                Motion.FADE_THROUGH -> fadeInAfter(FADE_THROUGH_MILLIS) +
                    scaleIn(tween(FADE_THROUGH_MILLIS, easing = FastOutSlowInEasing), initialScale = FADE_THROUGH_SCALE)
                Motion.AXIS_X -> slideInHorizontally(axis()) { if (forwardDirection) end else -end } + fadeInAfter(SHARED_AXIS_MILLIS)
                Motion.AXIS_Y -> slideInVertically(axis()) { if (forwardDirection) distancePx else -distancePx } + fadeInAfter(SHARED_AXIS_MILLIS)
            }
        }

        private fun exitFor(motion: Motion, forwardDirection: Boolean): ExitTransition {
            if (reduced) return fadeOut(tween(REDUCED_MILLIS))
            return when (motion) {
                Motion.FADE_THROUGH -> fadeOutFirst(FADE_THROUGH_MILLIS)
                Motion.AXIS_X -> slideOutHorizontally(axis()) { if (forwardDirection) -end else end } + fadeOutFirst(SHARED_AXIS_MILLIS)
                Motion.AXIS_Y -> slideOutVertically(axis()) { if (forwardDirection) -distancePx else distancePx } + fadeOutFirst(SHARED_AXIS_MILLIS)
            }
        }

        private fun <T> axis() = tween<T>(SHARED_AXIS_MILLIS, easing = FastOutSlowInEasing)

        /** The outgoing screen is gone after the first 30 %; the incoming one fades in over the remaining 70 %. */
        private fun fadeOutFirst(total: Int) = fadeOut(tween(total * 3 / 10, easing = FastOutLinearInEasing))

        private fun fadeInAfter(total: Int) = fadeIn(tween(total * 7 / 10, delayMillis = total * 3 / 10, easing = LinearOutSlowInEasing))
    }
}
