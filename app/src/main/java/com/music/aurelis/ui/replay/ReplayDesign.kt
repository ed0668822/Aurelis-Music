// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import android.graphics.Bitmap
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary

/**
 * Unified Apple Music Replay + Spotify Wrapped visual language tokens for Aurelis Replay.
 *
 * Keeps the existing 360 × 640 logical canvas and upper-safe-zone anchoring intact so live
 * stories, PNG posters, and 1080 × 1920 MP4 exports remain pixel-aligned.
 */
internal object ReplayDesign {
    // Logical stage geometry (9:16)
    const val LOGICAL_WIDTH: Float = 360f
    const val LOGICAL_HEIGHT: Float = 640f
    const val BODY_TOP: Float = 56f
    const val BODY_BOTTOM: Float = 568f
    const val UPPER_ANCHOR_BIAS: Float = 0.24f

    // Base & glass surface tokens
    const val OBSIDIAN: Int = 0xFF06070B.toInt()
    const val PURE_WHITE: Int = 0xFFFFFFFF.toInt()

    // Editorial fallback accents
    const val CYAN_GLASS: Int = 0xFF38BDF8.toInt()
    const val SKY_DEEP: Int = 0xFF0EA5E9.toInt()
    const val INDIGO_GLASS: Int = 0xFF6366F1.toInt()
    const val CRIMSON_GLASS: Int = 0xFFFF2D55.toInt()
    const val APPLE_RED: Int = 0xFFFA2D48.toInt()
    const val ROSE_GLASS: Int = 0xFFF43F5E.toInt()
    const val VIOLET_GLASS: Int = 0xFF7C3AED.toInt()
    const val LILAC_GLASS: Int = 0xFFA78BFA.toInt()
    const val GOLD_GLASS: Int = 0xFFFBBF24.toInt()
    const val AMBER_DEEP: Int = 0xFFD97706.toInt()
    const val EMERALD_GLASS: Int = 0xFF34D399.toInt()
    const val TEAL_DEEP: Int = 0xFF10B981.toInt()

    // Glass corner radii (20–28 logical units for cards)
    const val RADIUS_PILL: Float = 14f
    const val RADIUS_CARD_SM: Float = 20f
    const val RADIUS_CARD_MD: Float = 24f
    const val RADIUS_CARD_LG: Float = 28f

    // Typography logical sizes
    const val TYPE_HERO_NUMERAL_MAX: Float = 96f
    const val TYPE_HERO_NUMERAL_MIN: Float = 52f
    const val TYPE_EYEBROW: Float = 9.5f
    const val TYPE_EYEBROW_TRACKING: Float = 0.14f

    // Slow aura motion periods (8–14 seconds) for calm, organic drift
    const val AURA_PERIOD_1_MS: Double = 9_200.0
    const val AURA_PERIOD_2_MS: Double = 11_400.0
    const val AURA_PERIOD_3_MS: Double = 13_600.0
    const val AURA_PERIOD_4_MS: Double = 10_200.0

    data class StageTransform(
        val scale: Float,
        val offsetX: Float,
        val offsetY: Float,
    )

    fun stageTransform(width: Float, height: Float): StageTransform {
        val scale = minOf(width / LOGICAL_WIDTH, height / LOGICAL_HEIGHT)
        val offsetX = (width - LOGICAL_WIDTH * scale) / 2f
        val offsetY = ((height - LOGICAL_HEIGHT * scale) * UPPER_ANCHOR_BIAS).coerceAtLeast(0f)
        return StageTransform(scale = scale, offsetX = offsetX, offsetY = offsetY)
    }

    /**
     * Derived palette for one Replay chapter: vibrant primary accent, complementary secondary,
     * muted atmospheric tone, and deep obsidian-harmonized shadow anchor.
     */
    data class ChapterPalette(
        val accent: Int,
        val vibrant: Int,
        val muted: Int,
        val dominant: Int,
    ) {
        fun auraColors(): IntArray = intArrayOf(vibrant, dominant, muted, accent)
    }

    /** Fallback palette when a chapter has no loaded artwork or Palette extraction yields none. */
    fun fallbackPalette(page: ReplayStoryPage, period: ReplayPeriod): ChapterPalette = when (page) {
        ReplayStoryPage.INTRO -> when (period) {
            ReplayPeriod.THIS_MONTH -> ChapterPalette(CYAN_GLASS, SKY_DEEP, TEAL_DEEP, INDIGO_GLASS)
            ReplayPeriod.ALL_TIME -> ChapterPalette(GOLD_GLASS, AMBER_DEEP, ROSE_GLASS, VIOLET_GLASS)
            else -> ChapterPalette(CRIMSON_GLASS, CRIMSON_GLASS, AMBER_DEEP, VIOLET_GLASS)
        }
        ReplayStoryPage.MINUTES -> ChapterPalette(CYAN_GLASS, SKY_DEEP, EMERALD_GLASS, INDIGO_GLASS)
        ReplayStoryPage.ARTISTS -> ChapterPalette(CRIMSON_GLASS, CRIMSON_GLASS, ROSE_GLASS, VIOLET_GLASS)
        ReplayStoryPage.SONGS -> ChapterPalette(
            accent = when (period) {
                ReplayPeriod.THIS_MONTH -> CYAN_GLASS
                ReplayPeriod.ALL_TIME -> GOLD_GLASS
                else -> CRIMSON_GLASS
            },
            vibrant = INDIGO_GLASS,
            muted = CYAN_GLASS,
            dominant = CRIMSON_GLASS,
        )
        ReplayStoryPage.ALBUMS -> ChapterPalette(GOLD_GLASS, AMBER_DEEP, INDIGO_GLASS, ROSE_GLASS)
        ReplayStoryPage.GENRES -> ChapterPalette(LILAC_GLASS, CYAN_GLASS, ROSE_GLASS, VIOLET_GLASS)
        ReplayStoryPage.ANNUAL_MOMENTS -> ChapterPalette(EMERALD_GLASS, TEAL_DEEP, INDIGO_GLASS, SKY_DEEP)
        ReplayStoryPage.AI_PERSONALITY -> ChapterPalette(LILAC_GLASS, VIOLET_GLASS, CYAN_GLASS, ROSE_GLASS)
        ReplayStoryPage.DISCOVERIES -> ChapterPalette(CYAN_GLASS, EMERALD_GLASS, SKY_DEEP, AMBER_DEEP)
        ReplayStoryPage.SUMMARY -> ChapterPalette(
            accent = ReplayThemeState.selectedSummaryTheme.accent,
            vibrant = ReplayThemeState.selectedSummaryTheme.accent,
            muted = SKY_DEEP,
            dominant = VIOLET_GLASS,
        )
        else -> ChapterPalette(CYAN_GLASS, CRIMSON_GLASS, CYAN_GLASS, VIOLET_GLASS)
    }

    /**
     * Resolves the lead artwork URL associated with each chapter (used both for palette
     * derivation and for cover match-cut detection between adjacent chapters).
     */
    fun leadArtworkUrl(
        summary: ReplaySummary,
        page: ReplayStoryPage,
        insights: ReplayIntelligenceInsights,
    ): String? = when (page) {
        ReplayStoryPage.INTRO,
        ReplayStoryPage.MINUTES,
        ReplayStoryPage.SONGS,
        ReplayStoryPage.SUMMARY,
        -> summary.songs.firstOrNull()?.song?.thumbnailUrl
        ReplayStoryPage.ARTISTS -> summary.artists.firstOrNull()?.artworkUrl
            ?: summary.songs.firstOrNull()?.song?.thumbnailUrl
        ReplayStoryPage.ALBUMS -> summary.albums.firstOrNull()?.artworkUrl
            ?: summary.songs.firstOrNull()?.song?.thumbnailUrl
        ReplayStoryPage.DISCOVERIES -> insights.keyDiscovery?.song?.thumbnailUrl
            ?: summary.songs.firstOrNull()?.song?.thumbnailUrl
        ReplayStoryPage.AI_PERSONALITY -> summary.songs.firstOrNull {
            it.song.videoId == insights.preferredTrackId
        }?.song?.thumbnailUrl ?: summary.songs.firstOrNull()?.song?.thumbnailUrl
        ReplayStoryPage.GENRES,
        ReplayStoryPage.ANNUAL_MOMENTS,
        -> summary.artists.firstOrNull()?.artworkUrl
            ?: summary.songs.firstOrNull()?.song?.thumbnailUrl
        else -> summary.songs.firstOrNull()?.song?.thumbnailUrl
    }

    /**
     * Extracts artwork-derived palettes per chapter with URL-level memoization so each unique
     * cover bitmap is analyzed by [Palette] at most once.
     */
    fun extractChapterPalettes(
        summary: ReplaySummary,
        artwork: Map<String, Bitmap?>,
        insights: ReplayIntelligenceInsights,
    ): Map<ReplayStoryPage, ChapterPalette> {
        val byUrl = HashMap<String, ChapterPalette>()
        val result = HashMap<ReplayStoryPage, ChapterPalette>(ReplayStoryPage.ordered.size)
        val hsl = FloatArray(3)
        var prevSolidHue: Float? = null
        for (page in ReplayStoryPage.ordered) {
            val fallback = fallbackPalette(page, summary.period)
            if (page == ReplayStoryPage.SUMMARY) {
                result[page] = fallback
                continue
            }
            val url = leadArtworkUrl(summary, page, insights)
            val bitmap = url?.let { artwork[it] }
            val basePalette = if (url == null || bitmap == null || bitmap.isRecycled) {
                fallback
            } else {
                byUrl.getOrPut(url) {
                    extractFromBitmap(bitmap, fallback)
                }
            }
            val rawSolid = solidBackground(basePalette, fallback.vibrant)
            val prevHue = prevSolidHue
            val (finalPalette, finalHue) = if (prevHue != null) {
                val (separatedSolid, nextHue) = ensureAdjacentHueSeparation(rawSolid, prevHue, hsl)
                if (separatedSolid != rawSolid) {
                    basePalette.copy(vibrant = separatedSolid) to nextHue
                } else {
                    basePalette to nextHue
                }
            } else {
                ColorUtils.colorToHSL(rawSolid, hsl)
                basePalette to hsl[0]
            }
            prevSolidHue = finalHue
            result[page] = finalPalette
        }
        return result
    }

    /**
     * Computes a saturated, Wrapped-style solid background color from [palette.vibrant].
     * Grayscale artwork falls back to [fallbackArgb]'s hue so chapters stay colorful.
     */
    fun solidBackground(palette: ChapterPalette, fallbackArgb: Int = CRIMSON_GLASS): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(palette.vibrant, hsl)
        if (hsl[1] < 0.12f) {
            ColorUtils.colorToHSL(fallbackArgb, hsl)
        }
        hsl[1] = hsl[1].coerceIn(0.70f, 0.92f)
        hsl[2] = hsl[2].coerceIn(0.38f, 0.50f)
        return ColorUtils.HSLToColor(hsl)
    }

    /** Picks whichever of [PURE_WHITE] or [OBSIDIAN] achieves higher contrast on [bg]. */
    fun onSolid(bg: Int): Int {
        val cWhite = ReplayMotionMath.contrastRatio(PURE_WHITE, bg)
        val cObsidian = ReplayMotionMath.contrastRatio(OBSIDIAN, bg)
        return if (cWhite >= cObsidian) PURE_WHITE else OBSIDIAN
    }

    /** Deterministically rotates a solid chapter hue when it sits within 40° of [prevHue]. */
    internal fun ensureAdjacentHueSeparation(
        solidArgb: Int,
        prevHue: Float,
        hsl: FloatArray,
    ): Pair<Int, Float> {
        ColorUtils.colorToHSL(solidArgb, hsl)
        val raw = ((hsl[0] - prevHue) % 360f + 360f) % 360f
        val dist = minOf(raw, 360f - raw)
        return if (dist < 40f) {
            hsl[0] = (prevHue + 52f) % 360f
            ColorUtils.HSLToColor(hsl) to hsl[0]
        } else {
            solidArgb to hsl[0]
        }
    }

    private fun extractFromBitmap(bitmap: Bitmap, fallback: ChapterPalette): ChapterPalette {
        val palette = runCatching {
            Palette.from(bitmap).maximumColorCount(16).generate()
        }.getOrNull() ?: return fallback

        val rawVibrant = palette.vibrantSwatch?.rgb
            ?: palette.lightVibrantSwatch?.rgb
            ?: palette.dominantSwatch?.rgb
            ?: fallback.vibrant
        val rawDominant = palette.dominantSwatch?.rgb
            ?: palette.darkVibrantSwatch?.rgb
            ?: fallback.dominant
        val rawMuted = palette.mutedSwatch?.rgb
            ?: palette.darkMutedSwatch?.rgb
            ?: palette.lightMutedSwatch?.rgb
            ?: fallback.muted

        val accent = tuneForAccent(rawVibrant)
        val vibrant = tuneForAura(rawVibrant, minLightness = 0.34f, maxLightness = 0.56f)
        val dominant = tuneForAura(rawDominant, minLightness = 0.24f, maxLightness = 0.46f)
        val muted = tuneForAura(rawMuted, minLightness = 0.26f, maxLightness = 0.48f)

        return ChapterPalette(
            accent = accent,
            vibrant = vibrant,
            muted = muted,
            dominant = dominant,
        )
    }

    /** Ensures extracted accent keeps rich saturation and >= 4.5:1 contrast on OBSIDIAN. */
    private fun tuneForAccent(color: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        hsl[1] = hsl[1].coerceIn(0.55f, 0.96f)
        hsl[2] = hsl[2].coerceIn(0.56f, 0.72f)
        var candidate = ColorUtils.HSLToColor(hsl)
        var guard = 0
        while (ReplayMotionMath.contrastRatio(candidate, OBSIDIAN) < 4.5 && guard < 6) {
            hsl[2] = (hsl[2] + 0.05f).coerceAtMost(0.86f)
            candidate = ColorUtils.HSLToColor(hsl)
            guard++
        }
        return candidate
    }

    /** Tunes an artwork color for luminous yet legibility-safe background aura blobs. */
    private fun tuneForAura(color: Int, minLightness: Float, maxLightness: Float): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        hsl[1] = (hsl[1] * 1.18f).coerceIn(0.38f, 0.92f)
        hsl[2] = hsl[2].coerceIn(minLightness, maxLightness)
        return ColorUtils.HSLToColor(hsl)
    }

    /**
     * Extracts up to 3 vibrant/dominant ARGB swatches from the user's top 3 covers
     * (songs, artists, and albums prioritized in order).
     */
    fun extractTopCoverSwatches(
        summary: ReplaySummary,
        artwork: Map<String, Bitmap?>,
    ): List<Int> {
        val candidateUrls = buildList {
            summary.songs.take(3).mapNotNullTo(this) { it.song.thumbnailUrl }
            summary.artists.take(3).mapNotNullTo(this) { it.artworkUrl }
            summary.albums.take(3).mapNotNullTo(this) { it.artworkUrl }
        }.distinct()

        val swatches = ArrayList<Int>(3)
        for (url in candidateUrls) {
            if (swatches.size >= 3) break
            val bitmap = artwork[url] ?: continue
            if (bitmap.isRecycled) continue
            val extracted = runCatching {
                val p = Palette.from(bitmap).maximumColorCount(16).generate()
                p.vibrantSwatch?.rgb
                    ?: p.lightVibrantSwatch?.rgb
                    ?: p.dominantSwatch?.rgb
                    ?: p.mutedSwatch?.rgb
            }.getOrNull()
            if (extracted != null) {
                swatches += extracted
            }
        }
        return swatches
    }

    /**
     * Builds per-chapter adaptive palettes derived from the user's top 3 covers,
     * falling back to `#121218` / `#9E0B2B` / `#F8F7F4` when no artwork swatches are available.
     */
    fun buildAdaptivePalettes(
        summary: ReplaySummary,
        artwork: Map<String, Bitmap?>,
    ): Map<ReplayStoryPage, ReplayAdaptivePalette> {
        val topSwatches = extractTopCoverSwatches(summary, artwork)
        val result = HashMap<ReplayStoryPage, ReplayAdaptivePalette>(ReplayStoryPage.ordered.size)
        for (page in ReplayStoryPage.ordered) {
            val idx = (page.toChapterId().chapterNumber - 1).coerceAtLeast(0)
            result[page] = ReplayAdaptivePalette.fromCoverSwatches(topSwatches, chapterIndex = idx)
        }
        return result
    }
}
