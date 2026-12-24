// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.components

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt

/**
 * Centralized iOS-calibrated motion physics for Aurelis Music.
 *
 * Uses critically damped springs (`DampingRatioNoBouncy`) so page pushes, pops,
 * and modal presentations start immediately and settle smoothly with zero bounce
 * across 60Hz–144Hz displays, without fade/scale ghosting over AMOLED `#000000`.
 */
object AurelisMotion {

    /** iOS UINavigationController background parallax ratio (~28%). */
    const val PARALLAX_FRACTION: Float = 0.28f

    /** Maximum horizontal shift during 1:1 interactive predictive back drag. */
    const val PREDICTIVE_BACK_MAX_SHIFT_FRACTION: Float = 0.18f

    /** Minimum scale during interactive predictive back drag. */
    const val PREDICTIVE_BACK_MIN_SCALE: Float = 0.96f

    /** Critically damped spring for horizontal push/pop navigation (~330ms natural settle). */
    val NavigationSlideSpring: FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 420f,
        visibilityThreshold = IntOffset.VisibilityThreshold,
    )

    /** Spring used when a predictive-back swipe is cancelled and snaps back to rest. */
    val NavigationCancelSpring: FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 460f,
    )

    /** Soft alpha dimming for the background page during parallax push/pop. */
    val NavigationParallaxAlphaSpec: FiniteAnimationSpec<Float> = tween(
        durationMillis = 260,
        easing = CompactMotionEasing,
    )

    /** Critically damped spring for vertical modal presentations (e.g., Settings). */
    val ModalSlideSpring: FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 360f,
        visibilityThreshold = IntOffset.VisibilityThreshold,
    )

    /** Critically damped scale spring for modal backdrop recession. */
    val ModalScaleSpring: FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 360f,
    )

    /** Snappy tactile spring for press/toggle micro-interactions. */
    val MicroSpring: FiniteAnimationSpec<Float> = spring(
        dampingRatio = 0.82f,
        stiffness = 720f,
    )

    /** Fast, clean Apple Music-style crossfade for bottom navigation tabs. */
    fun iosTabCrossfadeTransition(reducedMotion: Boolean): ContentTransform =
        if (reducedMotion) {
            EnterTransition.None togetherWith ExitTransition.None
        } else {
            fadeIn(tween(durationMillis = 165, easing = CompactMotionEasing)) togetherWith
                fadeOut(tween(durationMillis = 140, easing = CompactMotionEasing))
        }

    /**
     * iOS `UINavigationController` push: incoming screen slides 100% over the
     * outgoing screen, which recedes 28% in parallax with subtle dimming (no
     * transparency ghosting on AMOLED black).
     */
    fun iosPushTransition(
        direction: Int,
        reducedMotion: Boolean,
    ): ContentTransform {
        if (reducedMotion) return EnterTransition.None togetherWith ExitTransition.None
        val dir = if (direction >= 0) 1 else -1
        return (
            slideInHorizontally(animationSpec = NavigationSlideSpring) { fullWidth ->
                dir * fullWidth
            } togetherWith (
                slideOutHorizontally(animationSpec = NavigationSlideSpring) { fullWidth ->
                    (-dir * fullWidth * PARALLAX_FRACTION).roundToInt()
                } + fadeOut(
                    animationSpec = NavigationParallaxAlphaSpec,
                    targetAlpha = 0.72f,
                )
                )
            ).apply { targetContentZIndex = 1f }
    }

    /**
     * iOS `UINavigationController` pop: outgoing top screen glides 100% off to the
     * edge above the returning screen, which recovers smoothly from 28% parallax.
     */
    fun iosPopTransition(
        direction: Int,
        reducedMotion: Boolean,
    ): ContentTransform {
        if (reducedMotion) return EnterTransition.None togetherWith ExitTransition.None
        val dir = if (direction >= 0) 1 else -1
        return (
            (
                slideInHorizontally(animationSpec = NavigationSlideSpring) { fullWidth ->
                    (-dir * fullWidth * PARALLAX_FRACTION).roundToInt()
                } + fadeIn(
                    animationSpec = NavigationParallaxAlphaSpec,
                    initialAlpha = 0.72f,
                )
                ) togetherWith slideOutHorizontally(animationSpec = NavigationSlideSpring) { fullWidth ->
                dir * fullWidth
            }
            ).apply { targetContentZIndex = -1f }
    }

    /** Vertical modal sheet presentation with gentle backdrop recession. */
    fun iosModalEnterTransition(reducedMotion: Boolean): ContentTransform {
        if (reducedMotion) return EnterTransition.None togetherWith ExitTransition.None
        return (
            slideInVertically(animationSpec = ModalSlideSpring) { it } togetherWith (
                scaleOut(animationSpec = ModalScaleSpring, targetScale = 0.94f) +
                    fadeOut(animationSpec = NavigationParallaxAlphaSpec, targetAlpha = 0.76f)
                )
            ).apply { targetContentZIndex = 1f }
    }

    /** Vertical modal sheet dismissal with backdrop recovery. */
    fun iosModalExitTransition(reducedMotion: Boolean): ContentTransform {
        if (reducedMotion) return EnterTransition.None togetherWith ExitTransition.None
        return (
            (
                scaleIn(animationSpec = ModalScaleSpring, initialScale = 0.94f) +
                    fadeIn(animationSpec = NavigationParallaxAlphaSpec, initialAlpha = 0.76f)
                ) togetherWith slideOutVertically(animationSpec = ModalSlideSpring) { it }
            ).apply { targetContentZIndex = -1f }
    }

    /** Pure math: horizontal finger-tracking offset during Predictive Back (px). */
    fun predictiveBackOffsetX(
        progress: Float,
        widthPx: Float,
        fromRightEdge: Boolean,
    ): Float {
        val clamped = progress.coerceIn(0f, 1f)
        if (widthPx <= 0f || clamped <= 0f) return 0f
        val direction = if (fromRightEdge) -1f else 1f
        return direction * clamped * widthPx * PREDICTIVE_BACK_MAX_SHIFT_FRACTION
    }

    /** Pure math: subtle depth scale during Predictive Back (`1f` -> `0.96f`). */
    fun predictiveBackScale(progress: Float): Float {
        val clamped = progress.coerceIn(0f, 1f)
        return 1f - (1f - PREDICTIVE_BACK_MIN_SCALE) * clamped
    }

    /** Pure math: subtle rounded corner radius (dp) during Predictive Back (`0dp` -> `28dp`). */
    fun predictiveBackCornerDp(progress: Float): Float {
        val clamped = progress.coerceIn(0f, 1f)
        return clamped * 28f
    }
}
