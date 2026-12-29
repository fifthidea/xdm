package com.olaph.xdm.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.IntOffset

/**
 * Shared, lightweight motion tokens. Every animation is finite (zero idle loops, zero blur shaders) and runs in
 * the draw/transform phase wherever possible so 60/120 Hz scrolling stays completely jank-free.
 */
object XdmMotion {
    const val FAST_MS = 160
    const val STANDARD_MS = 220

    val fastTween = tween<Float>(FAST_MS, easing = FastOutSlowInEasing)
    val standardTween = tween<Float>(STANDARD_MS, easing = FastOutSlowInEasing)
    val offsetTween = tween<IntOffset>(STANDARD_MS, easing = FastOutSlowInEasing)
    val listSpring = spring<IntOffset>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
    val progressSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow)

    val bannerEnter: EnterTransition =
        fadeIn(tween(FAST_MS)) + expandVertically(tween(STANDARD_MS, easing = FastOutSlowInEasing))
    val bannerExit: ExitTransition =
        fadeOut(tween(120)) + shrinkVertically(tween(FAST_MS, easing = FastOutSlowInEasing))

    val fabEnter: EnterTransition =
        fadeIn(tween(FAST_MS)) + scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium), initialScale = 0.8f)
    val fabExit: ExitTransition =
        fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.8f)

    /** Push/pop horizontal screen glide with subtle depth scale (mirrors native Android predictive transitions). */
    fun screenSlide(forward: Boolean): ContentTransform {
        val dir = if (forward) 1 else -1
        val enter = fadeIn(tween(STANDARD_MS, easing = FastOutSlowInEasing)) +
            slideInHorizontally(tween(STANDARD_MS, easing = FastOutSlowInEasing)) { it / 7 * dir }
        val exit = fadeOut(tween(FAST_MS, easing = FastOutSlowInEasing)) +
            slideOutHorizontally(tween(STANDARD_MS, easing = FastOutSlowInEasing)) { -it / 12 * dir } +
            scaleOut(tween(STANDARD_MS, easing = FastOutSlowInEasing), targetScale = if (forward) 0.97f else 1f)
        return enter togetherWith exit
    }

    /** Crisp crossfade for sibling tabs (no heavy slide). */
    fun crossfade(): ContentTransform =
        fadeIn(tween(FAST_MS, easing = FastOutSlowInEasing)) togetherWith fadeOut(tween(120, easing = FastOutSlowInEasing))

    /** Directional slide+fade for filter tab switches. */
    fun tabSlide(forward: Boolean): ContentTransform {
        val dir = if (forward) 1 else -1
        val enter = fadeIn(tween(FAST_MS)) + slideInHorizontally(tween(STANDARD_MS, easing = FastOutSlowInEasing)) { it / 10 * dir }
        val exit = fadeOut(tween(110)) + slideOutHorizontally(tween(FAST_MS, easing = FastOutSlowInEasing)) { -it / 10 * dir }
        return enter togetherWith exit
    }

    /** Snappy icon/button state swap (Pause <-> Play <-> Refresh). */
    fun iconSwap(): ContentTransform =
        (fadeIn(tween(140)) + scaleIn(tween(160, easing = FastOutSlowInEasing), initialScale = 0.82f)) togetherWith
            (fadeOut(tween(100)) + scaleOut(tween(120), targetScale = 0.82f))
}

/**
 * Progress bar whose indicator glides smoothly between discrete engine updates. Reads the animated value inside the
 * draw lambda so progress ticks do not trigger recomposition of the surrounding row.
 */
@Composable
fun SmoothProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = ProgressIndicatorDefaults.linearTrackColor,
) {
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = XdmMotion.progressSpring,
        label = "progress",
    )
    LinearProgressIndicator(
        progress = { animated },
        modifier = modifier,
        color = color,
        trackColor = trackColor,
        strokeCap = StrokeCap.Round,
        drawStopIndicator = {},
    )
}
