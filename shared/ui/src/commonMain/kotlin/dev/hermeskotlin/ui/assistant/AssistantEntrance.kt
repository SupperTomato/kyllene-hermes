package dev.hermeskotlin.ui.assistant

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * How the panel comes in on each call-up ([callUp] counts them): the card rises from below the navigation bar and
 * settles with a small bounce, the backdrop dims in behind it, and the phone gives one tick as the card lands (Android's
 * own touch-feedback setting still decides whether it's felt). Android's animation scale applies to all of it, off
 * included.
 */
internal class AssistantEntrance(
    /** How far below its place the card is, as a share of its height: 1 out of sight, 0 in place. */
    val rise: Animatable<Float, AnimationVector1D>,
    /** How dimmed the backdrop is, 0 to 1. */
    val dim: Animatable<Float, AnimationVector1D>,
)

@Composable
internal fun rememberAssistantEntrance(callUp: Int): AssistantEntrance {
    val entrance = remember { AssistantEntrance(Animatable(1f), Animatable(0f)) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(callUp) {
        entrance.rise.snapTo(1f)
        entrance.dim.snapTo(0f)
        launch { entrance.dim.animateTo(1f, tween(DIM_MS)) }
        launch {
            delay(LANDS_AFTER_MS)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
        entrance.rise.animateTo(0f, spring(dampingRatio = BOUNCE, stiffness = Spring.StiffnessMediumLow))
    }
    return entrance
}

/** The card where the [entrance] has it now. */
internal fun Modifier.assistantCardEntrance(entrance: AssistantEntrance): Modifier =
    graphicsLayer { translationY = size.height * entrance.rise.value }

/** A little overshoot, so the card lands rather than stops. */
internal const val BOUNCE = 0.72f
private const val DIM_MS = 260
private const val LANDS_AFTER_MS = 220L
