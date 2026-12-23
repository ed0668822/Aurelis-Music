// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import androidx.compose.runtime.Immutable
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Snapshot of reactive audio energy for a single rendered Replay frame.
 * Defaults to [NEUTRAL] (zeros) until live PCM envelope processing connects in Phase 5.
 */
@Immutable
data class ReplayAudioFrame(
    val rmsEnv: Float = 0f,
    val bassHit: Float = 0f,
    val beatPhase: Float = 0f,
    val playing: Boolean = false,
) {
    companion object {
        val NEUTRAL: ReplayAudioFrame = ReplayAudioFrame()
    }
}

/**
 * Adaptive chapter palette derived from the user's top 3 cover artworks,
 * with fallback `#121218` background, `#9E0B2B` accent, and `#F8F7F4` ink.
 */
@Immutable
data class ReplayAdaptivePalette(
    val baseBgArgb: Int,
    val accentArgb: Int,
    val inkArgb: Int,
    val secondaryAccentArgb: Int,
    val mutedArgb: Int,
    val cardFillArgb: Int,
    val cardBorderArgb: Int,
) {
    companion object {
        const val FALLBACK_BG_ARGB: Int = 0xFF121218.toInt()
        const val FALLBACK_ACCENT_ARGB: Int = 0xFF9E0B2B.toInt()
        const val FALLBACK_INK_ARGB: Int = 0xFFF8F7F4.toInt()

        val FALLBACK: ReplayAdaptivePalette = ReplayAdaptivePalette(
            baseBgArgb = FALLBACK_BG_ARGB,
            accentArgb = FALLBACK_ACCENT_ARGB,
            inkArgb = FALLBACK_INK_ARGB,
            secondaryAccentArgb = 0xFFD7002F.toInt(),
            mutedArgb = 0xFF281924.toInt(),
            cardFillArgb = withAlpha(FALLBACK_INK_ARGB, 0x1A),
            cardBorderArgb = withAlpha(FALLBACK_INK_ARGB, 0x33),
        )

        /**
         * Builds a deterministic, high-contrast adaptive palette from up to 3 top-cover ARGB
         * swatches. Rotates hue gently by [chapterIndex] so consecutive chapters stay distinct
         * while preserving the user's cover-art color identity.
         */
        fun fromCoverSwatches(
            topCoverColors: List<Int>,
            chapterIndex: Int = 0,
        ): ReplayAdaptivePalette {
            val valid = topCoverColors
                .take(3)
                .map { it or 0xFF000000.toInt() }
                .filter { color ->
                    val hsl = rgbToHsl(color)
                    hsl[1] >= 0.12f && hsl[2] in 0.08f..0.92f
                }
            if (valid.isEmpty()) return FALLBACK

            val primarySrc = valid[chapterIndex.mod(valid.size)]
            val secondarySrc = valid[(chapterIndex + 1).mod(valid.size)]
            val mutedSrc = valid[(chapterIndex + 2).mod(valid.size)]

            val primaryHsl = rgbToHsl(primarySrc)
            val secondaryHsl = rgbToHsl(secondarySrc)
            val mutedHsl = rgbToHsl(mutedSrc)

            // Gentle deterministic hue offset when fewer than 3 unique covers exist
            val hueShift = if (valid.size == 1) (chapterIndex * 26f) % 360f else (chapterIndex * 11f) % 360f
            val baseHue = (primaryHsl[0] + hueShift) % 360f

            // Rich, dark editorial backdrop guaranteeing >= 7:1 contrast with #F8F7F4 ink
            val bgArgb = hslToRgb(
                h = baseHue,
                s = primaryHsl[1].coerceIn(0.28f, 0.56f),
                l = 0.115f,
            )

            // Vivid accent tuned for legibility on dark backdrop
            var accentL = primaryHsl[2].coerceIn(0.46f, 0.64f)
            val accentS = primaryHsl[1].coerceIn(0.62f, 0.92f)
            var accentArgb = hslToRgb(baseHue, accentS, accentL)
            var guard = 0
            while (contrastRatio(accentArgb, bgArgb) < 4.5 && guard < 8) {
                accentL = (accentL + 0.045f).coerceAtMost(0.84f)
                accentArgb = hslToRgb(baseHue, accentS, accentL)
                guard++
            }

            val secHue = (secondaryHsl[0] + hueShift * 0.5f) % 360f
            val secondaryAccentArgb = hslToRgb(
                h = secHue,
                s = secondaryHsl[1].coerceIn(0.55f, 0.88f),
                l = secondaryHsl[2].coerceIn(0.48f, 0.66f),
            )

            val mutedArgb = hslToRgb(
                h = mutedHsl[0],
                s = mutedHsl[1].coerceIn(0.22f, 0.48f),
                l = 0.20f,
            )

            val inkArgb = FALLBACK_INK_ARGB
            return ReplayAdaptivePalette(
                baseBgArgb = bgArgb,
                accentArgb = accentArgb,
                inkArgb = inkArgb,
                secondaryAccentArgb = secondaryAccentArgb,
                mutedArgb = mutedArgb,
                cardFillArgb = withAlpha(inkArgb, 0x1C),
                cardBorderArgb = withAlpha(inkArgb, 0x36),
            )
        }

        private fun withAlpha(argb: Int, alpha: Int): Int =
            (argb and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)

        internal fun rgbToHsl(argb: Int): FloatArray {
            val r = ((argb ushr 16) and 0xFF) / 255f
            val g = ((argb ushr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val delta = max - min
            val l = (max + min) * 0.5f
            val s = if (delta == 0f) 0f else delta / (1f - abs(2f * l - 1f))
            val h = when {
                delta == 0f -> 0f
                max == r -> 60f * (((g - b) / delta) % 6f)
                max == g -> 60f * (((b - r) / delta) + 2f)
                else -> 60f * (((r - g) / delta) + 4f)
            }
            return floatArrayOf((h + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
        }

        internal fun hslToRgb(h: Float, s: Float, l: Float): Int {
            val hh = ((h % 360f) + 360f) % 360f
            val ss = s.coerceIn(0f, 1f)
            val ll = l.coerceIn(0f, 1f)
            val c = (1f - abs(2f * ll - 1f)) * ss
            val x = c * (1f - abs((hh / 60f) % 2f - 1f))
            val m = ll - c * 0.5f
            val (r1, g1, b1) = when {
                hh < 60f -> Triple(c, x, 0f)
                hh < 120f -> Triple(x, c, 0f)
                hh < 180f -> Triple(0f, c, x)
                hh < 240f -> Triple(0f, x, c)
                hh < 300f -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }
            val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
            val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
            val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        internal fun contrastRatio(fgArgb: Int, bgArgb: Int): Double {
            fun lum(argb: Int): Double {
                fun lin(ch: Int): Double {
                    val s = ch / 255.0
                    return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
                }
                return 0.2126 * lin((argb ushr 16) and 0xFF) +
                    0.7152 * lin((argb ushr 8) and 0xFF) +
                    0.0722 * lin(argb and 0xFF)
            }
            val l1 = lum(fgArgb)
            val l2 = lum(bgArgb)
            return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
        }
    }
}

/**
 * Canonical 10-chapter Replay timeline with deterministic duration and hero-hold timestamps.
 */
enum class ReplayChapterId(
    val chapterNumber: Int,
    val durationMs: Long,
    val holdMs: Long,
) {
    INTRO(chapterNumber = 1, durationMs = 5_200L, holdMs = 3_200L),
    MINUTES(chapterNumber = 2, durationMs = 6_000L, holdMs = 3_800L),
    ARTISTS(chapterNumber = 3, durationMs = 6_800L, holdMs = 4_600L),
    SONGS(chapterNumber = 4, durationMs = 6_800L, holdMs = 4_600L),
    ALBUMS(chapterNumber = 5, durationMs = 6_200L, holdMs = 4_000L),
    GENRES(chapterNumber = 6, durationMs = 6_400L, holdMs = 4_200L),
    MOMENTS(chapterNumber = 7, durationMs = 6_800L, holdMs = 4_600L),
    PERSONALITY(chapterNumber = 8, durationMs = 6_600L, holdMs = 4_300L),
    DISCOVERIES(chapterNumber = 9, durationMs = 6_200L, holdMs = 4_000L),
    SUMMARY(chapterNumber = 10, durationMs = 6_000L, holdMs = 1_600L);

    /** Timestamp where the chapter's hero composition is fully settled for posters and previews. */
    fun heroHoldMillis(): Long = holdMs
}

/**
 * Immutable descriptor for a scheduled Replay chapter.
 */
@Immutable
data class ReplayChapterSpec(
    val id: ReplayChapterId,
    val durationMs: Long = id.durationMs,
    val holdMs: Long = id.holdMs,
)

/**
 * Complete deterministic input vector for rendering a single Replay frame:
 * `f(tMs, audioFrame, palette, reducedMotion)`.
 */
@Immutable
data class ReplaySceneFrameState(
    val chapter: ReplayChapterId,
    val tMs: Long,
    val audioFrame: ReplayAudioFrame = ReplayAudioFrame.NEUTRAL,
    val palette: ReplayAdaptivePalette = ReplayAdaptivePalette.FALLBACK,
    val reducedMotion: Boolean = false,
)
