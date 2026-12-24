// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings

/**
 * Semantic haptic cues triggered during Replay Stories.
 */
internal enum class ReplayHapticCue {
    TAP_STEP,
    HOLD_PAUSE,
    COUNTER_TICK,
    COUNTER_SETTLE,
    CHAPTER_ENTER,
    BEAT_DOWNBEAT,
    GENRE_PREVIEW,
    SUMMARY_REVEAL,
    EXPORT_DONE,
}

/**
 * A single primitive entry in a planned [VibrationEffect.Composition].
 *
 * Primitive IDs mirror Android's [VibrationEffect.Composition] constants so the planner
 * stays pure JVM-testable without framework stubs:
 * - CLICK = 1
 * - THUD = 2 (API 31+)
 * - SPIN = 3 (API 31+)
 * - TICK = 7
 * - LOW_TICK = 8 (API 31+)
 */
internal data class ReplayHapticStep(
    val primitiveId: Int,
    val scale: Float,
    val delayMs: Int = 0,
)

/**
 * Planned output of [ReplayHapticsPlanner]. Empty [steps] means complete silence.
 */
internal data class ReplayHapticPlan(
    val steps: List<ReplayHapticStep>,
    val usePwleEnvelope: Boolean = false,
) {
    val isSilent: Boolean get() = steps.isEmpty()

    companion object {
        val SILENT = ReplayHapticPlan(emptyList(), usePwleEnvelope = false)
    }
}

/**
 * Pure API-gated haptic composition planner for Replay Vivo.
 *
 * Contract:
 * - API < 30: silent (never uses VibrationEffect.createOneShot).
 * - API 30: only TICK or CLICK, verified against [supportedPrimitives].
 * - API 31+: allows LOW_TICK, THUD, SPIN (plus TICK/CLICK), each verified against [supportedPrimitives].
 * - API 36+: PWLE envelopes only when `sdkInt >= 36` and [deviceSupportsPwle] is true.
 * - Multi-step pauses are strictly >= 50 ms and multi-step scale ratios >= 1.4x.
 * - Reduced motion or disabled haptics always yield silence.
 */
internal object ReplayHapticsPlanner {
    const val PRIMITIVE_CLICK: Int = 1
    const val PRIMITIVE_THUD: Int = 2
    const val PRIMITIVE_SPIN: Int = 3
    const val PRIMITIVE_TICK: Int = 7
    const val PRIMITIVE_LOW_TICK: Int = 8

    const val MIN_PAUSE_MS: Int = 50
    const val MIN_SCALE_RATIO: Float = 1.4f
    const val API_PRIMITIVES_MIN: Int = 30
    const val API_RICH_PRIMITIVES_MIN: Int = 31
    const val API_PWLE_MIN: Int = 36

    val ALL_CANDIDATE_PRIMITIVES: IntArray = intArrayOf(
        PRIMITIVE_CLICK,
        PRIMITIVE_THUD,
        PRIMITIVE_SPIN,
        PRIMITIVE_TICK,
        PRIMITIVE_LOW_TICK,
    )

    fun plan(
        cue: ReplayHapticCue,
        sdkInt: Int,
        supportedPrimitives: Set<Int>,
        reducedMotion: Boolean,
        hapticsEnabled: Boolean,
        deviceSupportsPwle: Boolean = false,
    ): ReplayHapticPlan {
        if (reducedMotion || !hapticsEnabled || sdkInt < API_PRIMITIVES_MIN) {
            return ReplayHapticPlan.SILENT
        }

        val allowRich = sdkInt >= API_RICH_PRIMITIVES_MIN
        val pwleEnabled = sdkInt >= API_PWLE_MIN && deviceSupportsPwle

        fun pick(vararg candidates: Int): Int? {
            for (id in candidates) {
                if (!allowRich && (id == PRIMITIVE_LOW_TICK || id == PRIMITIVE_THUD || id == PRIMITIVE_SPIN)) {
                    continue
                }
                if (id in supportedPrimitives) return id
            }
            return null
        }

        val rawSteps: List<ReplayHapticStep> = when (cue) {
            ReplayHapticCue.TAP_STEP -> {
                val p = pick(PRIMITIVE_TICK, PRIMITIVE_CLICK) ?: return ReplayHapticPlan.SILENT
                listOf(ReplayHapticStep(p, scale = 0.42f, delayMs = 0))
            }
            ReplayHapticCue.HOLD_PAUSE -> {
                val p = pick(PRIMITIVE_LOW_TICK, PRIMITIVE_TICK, PRIMITIVE_CLICK)
                    ?: return ReplayHapticPlan.SILENT
                listOf(ReplayHapticStep(p, scale = 0.55f, delayMs = 0))
            }
            ReplayHapticCue.COUNTER_TICK -> {
                val p = pick(PRIMITIVE_LOW_TICK, PRIMITIVE_TICK, PRIMITIVE_CLICK)
                    ?: return ReplayHapticPlan.SILENT
                listOf(ReplayHapticStep(p, scale = 0.35f, delayMs = 0))
            }
            ReplayHapticCue.COUNTER_SETTLE -> {
                val p = pick(PRIMITIVE_CLICK, PRIMITIVE_TICK) ?: return ReplayHapticPlan.SILENT
                listOf(ReplayHapticStep(p, scale = 0.65f, delayMs = 0))
            }
            ReplayHapticCue.BEAT_DOWNBEAT -> {
                val p = pick(PRIMITIVE_LOW_TICK, PRIMITIVE_TICK, PRIMITIVE_CLICK)
                    ?: return ReplayHapticPlan.SILENT
                listOf(ReplayHapticStep(p, scale = 0.40f, delayMs = 0))
            }
            ReplayHapticCue.GENRE_PREVIEW -> {
                val p1 = pick(PRIMITIVE_LOW_TICK, PRIMITIVE_TICK, PRIMITIVE_CLICK)
                    ?: return ReplayHapticPlan.SILENT
                val p2 = pick(PRIMITIVE_CLICK, PRIMITIVE_TICK) ?: p1
                listOf(
                    ReplayHapticStep(p1, scale = 0.38f, delayMs = 0),
                    ReplayHapticStep(p2, scale = 0.68f, delayMs = 55), // ratio 1.79x >= 1.4x, pause >= 50ms
                )
            }
            ReplayHapticCue.CHAPTER_ENTER -> {
                val p1 = pick(PRIMITIVE_LOW_TICK, PRIMITIVE_TICK, PRIMITIVE_CLICK)
                    ?: return ReplayHapticPlan.SILENT
                val p2 = pick(PRIMITIVE_THUD, PRIMITIVE_CLICK, PRIMITIVE_TICK) ?: p1
                listOf(
                    ReplayHapticStep(p1, scale = 0.38f, delayMs = 0),
                    ReplayHapticStep(p2, scale = 0.78f, delayMs = 60), // ratio 2.05x >= 1.4x, pause >= 50ms
                )
            }
            ReplayHapticCue.SUMMARY_REVEAL -> {
                val p1 = pick(PRIMITIVE_SPIN, PRIMITIVE_TICK, PRIMITIVE_CLICK)
                    ?: return ReplayHapticPlan.SILENT
                val p2 = pick(PRIMITIVE_THUD, PRIMITIVE_CLICK, PRIMITIVE_TICK) ?: p1
                listOf(
                    ReplayHapticStep(p1, scale = 0.42f, delayMs = 0),
                    ReplayHapticStep(p2, scale = 0.88f, delayMs = 70), // ratio 2.10x >= 1.4x, pause >= 50ms
                )
            }
            ReplayHapticCue.EXPORT_DONE -> {
                val p1 = pick(PRIMITIVE_TICK, PRIMITIVE_CLICK) ?: return ReplayHapticPlan.SILENT
                val p2 = pick(PRIMITIVE_THUD, PRIMITIVE_CLICK, PRIMITIVE_TICK) ?: p1
                listOf(
                    ReplayHapticStep(p1, scale = 0.40f, delayMs = 0),
                    ReplayHapticStep(p2, scale = 0.84f, delayMs = 65), // ratio 2.10x >= 1.4x, pause >= 50ms
                )
            }
        }

        val usePwle = pwleEnabled && (cue == ReplayHapticCue.SUMMARY_REVEAL || cue == ReplayHapticCue.CHAPTER_ENTER)
        return ReplayHapticPlan(steps = rawSteps, usePwleEnvelope = usePwle)
    }
}

/**
 * Android runtime haptic engine for Replay Stories.
 * Never uses `VibrationEffect.createOneShot`; strictly uses `arePrimitivesSupported` +
 * `VibrationEffect.startComposition()` on API 30+, enforces >= 50 ms minimum spacing,
 * and stays silent when reduced motion or system/app haptics are disabled.
 */
internal class ReplayHapticsEngine(context: Context) {
    private val appContext: Context = context.applicationContext
    private val vibrator: Vibrator? = resolveVibrator(appContext)
    private val supportedPrimitives: Set<Int> = probeSupportedPrimitives(vibrator)
    private val supportsPwle: Boolean = probePwleSupport(vibrator)
    private var lastPlayedElapsedMs: Long = 0L

    fun play(
        cue: ReplayHapticCue,
        reducedMotion: Boolean,
        hapticsEnabled: Boolean = true,
    ) {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        if (!isSystemHapticEnabled()) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastPlayedElapsedMs < ReplayHapticsPlanner.MIN_PAUSE_MS.toLong()) return

        val plan = ReplayHapticsPlanner.plan(
            cue = cue,
            sdkInt = Build.VERSION.SDK_INT,
            supportedPrimitives = supportedPrimitives,
            reducedMotion = reducedMotion,
            hapticsEnabled = hapticsEnabled,
            deviceSupportsPwle = supportsPwle,
        )
        if (plan.isSilent) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val composition = VibrationEffect.startComposition()
                for (step in plan.steps) {
                    val scale = step.scale.coerceIn(0f, 1f)
                    val delay = step.delayMs.coerceAtLeast(0)
                    when (step.primitiveId) {
                        ReplayHapticsPlanner.PRIMITIVE_CLICK ->
                            composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, scale, delay)
                        ReplayHapticsPlanner.PRIMITIVE_TICK ->
                            composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, scale, delay)
                        ReplayHapticsPlanner.PRIMITIVE_THUD -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, scale, delay)
                        }
                        ReplayHapticsPlanner.PRIMITIVE_SPIN -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_SPIN, scale, delay)
                        }
                        ReplayHapticsPlanner.PRIMITIVE_LOW_TICK -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, scale, delay)
                        }
                    }
                }
                vib.vibrate(composition.compose())
                lastPlayedElapsedMs = now
            } catch (_: Exception) {
                // Ignore vendor vibrator quirks without falling back to createOneShot
            }
        }
    }

    private fun isSystemHapticEnabled(): Boolean = try {
        Settings.System.getInt(
            appContext.contentResolver,
            Settings.System.HAPTIC_FEEDBACK_ENABLED,
            1,
        ) != 0
    } catch (_: Exception) {
        true
    }

    companion object {
        private fun resolveVibrator(context: Context): Vibrator? = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Exception) {
            null
        }

        private fun probeSupportedPrimitives(vibrator: Vibrator?): Set<Int> {
            if (vibrator == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptySet()
            return try {
                val supported = mutableSetOf<Int>()
                val baseResults = vibrator.arePrimitivesSupported(
                    VibrationEffect.Composition.PRIMITIVE_CLICK,
                    VibrationEffect.Composition.PRIMITIVE_TICK,
                )
                if (baseResults.getOrNull(0) == true) supported.add(ReplayHapticsPlanner.PRIMITIVE_CLICK)
                if (baseResults.getOrNull(1) == true) supported.add(ReplayHapticsPlanner.PRIMITIVE_TICK)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val richResults = vibrator.arePrimitivesSupported(
                        VibrationEffect.Composition.PRIMITIVE_THUD,
                        VibrationEffect.Composition.PRIMITIVE_SPIN,
                        VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                    )
                    if (richResults.getOrNull(0) == true) supported.add(ReplayHapticsPlanner.PRIMITIVE_THUD)
                    if (richResults.getOrNull(1) == true) supported.add(ReplayHapticsPlanner.PRIMITIVE_SPIN)
                    if (richResults.getOrNull(2) == true) supported.add(ReplayHapticsPlanner.PRIMITIVE_LOW_TICK)
                }
                supported
            } catch (_: Exception) {
                emptySet()
            }
        }

        private fun probePwleSupport(vibrator: Vibrator?): Boolean {
            if (vibrator == null || Build.VERSION.SDK_INT < ReplayHapticsPlanner.API_PWLE_MIN) {
                return false
            }
            return try {
                vibrator.areEnvelopeEffectsSupported()
            } catch (_: Throwable) {
                false
            }
        }
    }
}
