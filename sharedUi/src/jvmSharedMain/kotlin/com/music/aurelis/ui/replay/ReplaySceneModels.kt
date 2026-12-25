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

        fun contrastRatio(fgArgb: Int, bgArgb: Int): Double {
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

/**
 * Playback speed presets for live Replay story progression (`0.75×`, `1×`, `1.25×`).
 */
enum class ReplayPlaybackSpeed(
    val multiplier: Float,
    val label: String,
) {
    SLOW(multiplier = 0.75f, label = "0.75×"),
    NORMAL(multiplier = 1.0f, label = "1×"),
    FAST(multiplier = 1.25f, label = "1.25×");

    fun next(): ReplayPlaybackSpeed = when (this) {
        NORMAL -> FAST
        FAST -> SLOW
        SLOW -> NORMAL
    }
}

/**
 * Result of evaluating a horizontal tap zone on the Replay story stage.
 */
enum class ReplayStoryTapAction {
    NEXT,
    RESTART_CHAPTER,
    PREVIOUS,
}

/**
 * Resolves a Replay stage tap using the 35% left / 65% right ergonomic split.
 * Tapping the left 35% restarts the current chapter when `elapsedMs > 1200`,
 * or steps back to the previous chapter when `elapsedMs <= 1200`.
 */
fun resolveStoryTapAction(
    fractionX: Float,
    elapsedMs: Long,
    backZoneFraction: Float = 0.35f,
    restartThresholdMs: Long = 1_200L,
): ReplayStoryTapAction = when {
    fractionX >= backZoneFraction -> ReplayStoryTapAction.NEXT
    elapsedMs > restartThresholdMs -> ReplayStoryTapAction.RESTART_CHAPTER
    else -> ReplayStoryTapAction.PREVIOUS
}

/**
 * Chapter 6 fallback rule: if fewer than 2 tracks carry a valid genre,
 * show the hourly listening breakdown ("Horarios") instead of genre capsules.
 */
fun shouldFallbackGenresToHours(validGenreTrackCount: Int): Boolean = validGenreTrackCount < 2

/**
 * A 3-hour listening block for Chapter 6's Horarios fallback chart.
 */
@Immutable
data class ReplayHourlyBlock(
    val label: String,
    val value: Float,
    val isPeak: Boolean,
)

/**
 * Builds 8 three-hour blocks (`0h`..`21h`) whose highlighted and tallest block
 * always agrees with the single-hour [peakHour] headline.
 */
fun buildHourlyBlocksForPeak(
    hourOfDay: List&lt;Long&gt;,
    peakHour: Int?,
): List&lt;ReplayHourlyBlock&gt; {
    val normalized = List(24) { idx -> hourOfDay.getOrElse(idx) { 0L }.coerceAtLeast(0L) }
    val effectivePeakHour = peakHour?.takeIf { it in 0..23 }
        ?: normalized.withIndex().filter { it.value > 0L }.maxByOrNull { it.value }?.index
    val peakBlockIdx = effectivePeakHour?.div(3) ?: -1
    return (0 until 8).map { blockIdx ->
        val start = blockIdx * 3
        val blockPeak = maxOf(normalized[start], normalized[start + 1], normalized[start + 2]).toFloat()
        ReplayHourlyBlock(
            label = "${start}h",
            value = blockPeak,
            isPeak = blockIdx == peakBlockIdx && blockPeak > 0f,
        )
    }
}

/**
 * Aggregates per-day milliseconds (`YYYY-MM-DD` -> ms) into 4 monthly week buckets
 * (`S1`: days 1–7, `S2`: 8–14, `S3`: 15–21, `S4`: 22–31) without fabricating data.
 */
fun buildMonthlyWeekSeries(
    dailyMs: Map<String, Long>,
    targetYearMonth: String? = null,
): List<Pair<String, Float>> {
    val labels = buildMomentsXAxisLabels(ReplayMomentsPeriodKind.MONTHLY)
    val totals = LongArray(4)
    dailyMs.forEach { (dateStr, ms) ->
        if (ms <= 0L) return@forEach
        if (targetYearMonth != null && !dateStr.startsWith("$targetYearMonth-")) return@forEach
        val day = dateStr.substringAfterLast('-', "").toIntOrNull() ?: return@forEach
        if (day !in 1..31) return@forEach
        val weekIdx = ((day - 1) / 7).coerceIn(0, 3)
        totals[weekIdx] += ms
    }
    return labels.mapIndexed { idx, lbl -> lbl to totals[idx].toFloat() }
}

/**
 * Period granularity used by Chapter 7's explicit X-axis generator.
 */
enum class ReplayMomentsPeriodKind {
    MONTHLY,
    YEARLY,
    ALL_TIME,
}

private val YEARLY_MONTH_INITIALS_ES = listOf("E", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D")
private val MONTHLY_WEEK_LABELS = listOf("S1", "S2", "S3", "S4")

/**
 * Builds explicit X-axis labels for Chapter 7:
 * - Monthly: `S1`–`S4`
 * - Yearly: `E`–`D` (12 month initials)
 * - All Time: sorted real years when provided, falling back to `E`–`D` if empty.
 */
fun buildMomentsXAxisLabels(
    period: ReplayMomentsPeriodKind,
    years: List<Int> = emptyList(),
): List<String> = when (period) {
    ReplayMomentsPeriodKind.MONTHLY -> MONTHLY_WEEK_LABELS
    ReplayMomentsPeriodKind.YEARLY -> YEARLY_MONTH_INITIALS_ES
    ReplayMomentsPeriodKind.ALL_TIME -> {
        val validYears = years.filter { it in 1970..2100 }.distinct().sorted()
        if (validYears.isNotEmpty()) validYears.map { it.toString() } else YEARLY_MONTH_INITIALS_ES
    }
}

/**
 * Clamps a Chapter 7 receipt label to at most [maxChars] characters without ellipsis truncation.
 */
fun formatReceiptLabel(raw: String, maxChars: Int = 16): String {
    val clean = raw.trim().replace(Regex("\\s+"), " ")
    if (clean.length <= maxChars) return clean
    val slice = clean.substring(0, maxChars)
    val lastSpace = slice.lastIndexOf(' ')
    return if (lastSpace >= maxChars / 2) slice.substring(0, lastSpace).trimEnd() else slice.trimEnd()
}

/**
 * Verifiable stat pill for Chapter 8 (Audio Twin / Personality).
 */
@Immutable
data class ReplayPersonalityPill(
    val text: String,
    val kind: Kind,
) {
    enum class Kind {
        BPM,
        EXPLORATION,
        PEAK_HOUR,
        LOYALTY,
    }
}

/**
 * Builds up to 3 verifiable pills for Chapter 8.
 * Never invents a BPM value: BPM is included strictly when `meanBpm != null && meanBpm > 0`.
 */
fun buildPersonalityPills(
    meanBpm: Int?,
    explorationPercent: Int,
    distinctSongs: Int,
    peakHourLabel: String?,
    loyaltyLabel: String? = null,
): List<ReplayPersonalityPill> = buildList {
    if (meanBpm != null && meanBpm > 0) {
        add(ReplayPersonalityPill("$meanBpm BPM", ReplayPersonalityPill.Kind.BPM))
    }
    if (explorationPercent > 0 && distinctSongs > 0) {
        add(ReplayPersonalityPill("$explorationPercent%", ReplayPersonalityPill.Kind.EXPLORATION))
    }
    peakHourLabel?.trim()?.takeIf { it.isNotEmpty() }?.let {
        add(ReplayPersonalityPill(it, ReplayPersonalityPill.Kind.PEAK_HOUR))
    }
    if (size < 3) {
        loyaltyLabel?.trim()?.takeIf { it.isNotEmpty() }?.let {
            add(ReplayPersonalityPill(it, ReplayPersonalityPill.Kind.LOYALTY))
        }
    }
}.take(3)

/**
 * Secondary spotlight resolved for Chapter 9 (Discoveries):
 * "El regreso" (`>= 60` days gap) or fallback to "Primera canción del periodo".
 */
@Immutable
data class ReplayDiscoverySecondary(
    val isComeback: Boolean,
    val title: String,
    val gapDays: Int? = null,
)

/**
 * Resolves the Chapter 9 secondary card:
 * prefers a comeback with `gapDays >= 60`, otherwise falls back to the first song of the period.
 */
fun resolveDiscoverySecondary(
    comebackTitle: String?,
    comebackGapDays: Int?,
    firstSongTitle: String?,
    minComebackGapDays: Int = 60,
): ReplayDiscoverySecondary? {
    val cleanComeback = comebackTitle?.trim()?.takeIf { it.isNotEmpty() }
    if (cleanComeback != null && (comebackGapDays ?: 0) >= minComebackGapDays) {
        return ReplayDiscoverySecondary(
            isComeback = true,
            title = cleanComeback,
            gapDays = comebackGapDays,
        )
    }
    val cleanFirst = firstSongTitle?.trim()?.takeIf { it.isNotEmpty() }
    if (cleanFirst != null) {
        return ReplayDiscoverySecondary(
            isComeback = false,
            title = cleanFirst,
            gapDays = null,
        )
    }
    return null
}

/**
 * Four verified-contrast Summary Poster palettes for Chapter 10:
 * Adaptativa, Marfil Claro, Grafito Oscuro, Carmesí Clásico.
 */
enum class ReplaySummaryPalettePreset(
    val bgArgb: Int,
    val cardArgb: Int,
    val inkArgb: Int,
    val subArgb: Int,
    val pillArgb: Int,
    val pillTextArgb: Int,
    val accentArgb: Int,
    val isLightSurface: Boolean,
) {
    ADAPTIVE(
        bgArgb = 0xFF121218.toInt(),
        cardArgb = 0xFF1E1F29.toInt(),
        inkArgb = 0xFFF8F7F4.toInt(),
        subArgb = 0xFFC8C9D2.toInt(),
        pillArgb = 0xFFF8F7F4.toInt(),
        pillTextArgb = 0xFF121218.toInt(),
        accentArgb = 0xFFFF6B8A.toInt(),
        isLightSurface = false,
    ),
    IVORY_LIGHT(
        bgArgb = 0xFFF6F2E9.toInt(),
        cardArgb = 0xFFEAE3D5.toInt(),
        inkArgb = 0xFF16161B.toInt(),
        subArgb = 0xFF47454D.toInt(),
        pillArgb = 0xFF16161B.toInt(),
        pillTextArgb = 0xFFF6F2E9.toInt(),
        accentArgb = 0xFF9E0B2B.toInt(),
        isLightSurface = true,
    ),
    GRAPHITE_DARK(
        bgArgb = 0xFF121318.toInt(),
        cardArgb = 0xFF1E2028.toInt(),
        inkArgb = 0xFFF8F7F4.toInt(),
        subArgb = 0xFFC5C6CE.toInt(),
        pillArgb = 0xFFF8F7F4.toInt(),
        pillTextArgb = 0xFF121318.toInt(),
        accentArgb = 0xFF60A5FA.toInt(),
        isLightSurface = false,
    ),
    CLASSIC_CRIMSON(
        bgArgb = 0xFF7A0A22.toInt(),
        cardArgb = 0xFF5D0719.toInt(),
        inkArgb = 0xFFFFFFFF.toInt(),
        subArgb = 0xFFEAD0D6.toInt(),
        pillArgb = 0xFFFFFFFF.toInt(),
        pillTextArgb = 0xFF5D0719.toInt(),
        accentArgb = 0xFFFFB3C1.toInt(),
        isLightSurface = false,
    ),
}

/**
 * Accessible chapter narrative shared identically between the Story Canvas semantics
 * and the native scrollable Reading Mode sheet.
 */
@Immutable
data class ReplayChapterNarrative(
    val chapterId: ReplayChapterId,
    val chapterIndex: Int,
    val totalChapters: Int,
    val title: String,
    val headline: String,
    val details: List<String> = emptyList(),
) {
    fun toSpokenDescription(): String = buildString {
        append("Capítulo ")
        append(chapterIndex.coerceAtLeast(1))
        append(" de ")
        append(totalChapters.coerceAtLeast(1))
        if (title.isNotBlank()) {
            append(": ")
            append(title.trim())
        }
        if (headline.isNotBlank()) {
            append(". ")
            append(headline.trim())
        }
        details.filter { it.isNotBlank() }.forEach { line ->
            append(". ")
            append(line.trim())
        }
    }
}

fun buildChapterNarrative(
    chapterId: ReplayChapterId,
    chapterIndex: Int,
    totalChapters: Int,
    title: String,
    headline: String,
    details: List<String> = emptyList(),
): ReplayChapterNarrative = ReplayChapterNarrative(
    chapterId = chapterId,
    chapterIndex = chapterIndex.coerceAtLeast(1),
    totalChapters = totalChapters.coerceAtLeast(1),
    title = title.trim(),
    headline = headline.trim(),
    details = details.map { it.trim() }.filter { it.isNotEmpty() },
)

/**
 * Pure reduced-motion policy resolving user preference and system animation scales.
 */
@Immutable
data class ReplayMotionPolicy(
    val reducedMotion: Boolean,
    val autoAdvanceEnabled: Boolean,
    val enableParallaxAndRotation: Boolean,
    val transitionDurationMs: Int,
    val showExplicitNavButtons: Boolean,
)

fun resolveReplayMotionPolicy(
    reduceMotionPreference: Boolean,
    animatorDurationScale: Float = 1f,
    transitionAnimationScale: Float = 1f,
): ReplayMotionPolicy {
    val reduced = reduceMotionPreference ||
        animatorDurationScale <= 0f ||
        transitionAnimationScale <= 0f
    return ReplayMotionPolicy(
        reducedMotion = reduced,
        autoAdvanceEnabled = !reduced,
        enableParallaxAndRotation = !reduced,
        transitionDurationMs = if (reduced) 180 else 360,
        showExplicitNavButtons = reduced,
    )
}

/**
 * Pure thermal and battery-saver degradation policy for glass and secondary animations.
 */
@Immutable
data class ReplayThermalPolicy(
    val degradeGlass: Boolean,
    val disableSecondaryAnimation: Boolean,
    val isThrottled: Boolean,
)

fun resolveReplayThermalPolicy(
    thermalStatus: Int,
    isPowerSaveMode: Boolean,
    moderateThreshold: Int = 2,
): ReplayThermalPolicy {
    val throttled = thermalStatus >= moderateThreshold || isPowerSaveMode
    return ReplayThermalPolicy(
        degradeGlass = throttled,
        disableSecondaryAnimation = throttled,
        isThrottled = throttled,
    )
}
