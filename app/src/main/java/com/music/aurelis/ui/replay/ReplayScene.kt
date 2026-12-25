// SPDX-FileCopyrightText: © 2026 Aurelis
package com.music.aurelis.ui.replay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.music.aurelis.R
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Optional crossfade descriptor passed to [ReplayScene.draw] so the background aura smoothly
 * blends from the current chapter's artwork palette into [targetPage]'s palette.
 */
internal data class ReplayAuraTransition(
    val targetPage: ReplayStoryPage,
    val progress: Float,
)

/**
 * Shareable Liquid Glass poster colorways for Chapter 10 (keeps existing enum names for API parity).
 */
enum class ReplaySummaryTheme(
    val preset: ReplaySummaryPalettePreset,
    val bg: Int = preset.bgArgb,
    val card: Int = preset.cardArgb,
    val ink: Int = preset.inkArgb,
    val sub: Int = preset.subArgb,
    val pill: Int = preset.pillArgb,
    val pillText: Int = preset.pillTextArgb,
    val accent: Int = preset.accentArgb,
    val isLightSurface: Boolean = preset.isLightSurface,
) {
    /** Adaptativa: adapts to the user's top cover art palette with verified contrast. */
    LIME(preset = ReplaySummaryPalettePreset.ADAPTIVE),
    /** Marfil Claro: warm high-contrast ivory card. */
    CREAM(preset = ReplaySummaryPalettePreset.IVORY_LIGHT),
    /** Grafito Oscuro: deep graphite studio card. */
    VIOLET(preset = ReplaySummaryPalettePreset.GRAPHITE_DARK),
    /** Carmesí Clásico: signature Aurelis crimson poster. */
    PINK(preset = ReplaySummaryPalettePreset.CLASSIC_CRIMSON),
}

/** Shared in-session poster colorway so live Replay, PNG poster, and MP4 export stay in sync. */
internal object ReplayThemeState {
    @Volatile
    var selectedSummaryTheme: ReplaySummaryTheme = ReplaySummaryTheme.LIME
}

/**
 * A single 9:16 Apple Music Replay + Spotify Wrapped fused Aurelis Replay scene, in logical 360 × 640 units.
 *
 * Uses deep obsidian + artwork-derived breathing aura masses, frosted translucent cards with specular rims,
 * a calm specular light sheen, and upper-safe-zone anchored hero artworks.
 */
private const val BEAT_PULSE_GAIN = ReplayMotionMath.BEAT_PULSE_GAIN

internal class ReplayScene(
    internal val context: Context,
    internal val summary: ReplaySummary,
    internal val artwork: Map<String, Bitmap?>,
    internal val holder: String = "",
    val insights: ReplayIntelligenceInsights = ReplayIntelligenceBridge.buildInsights(context, summary),
    private val palettes: Map<ReplayStoryPage, ReplayDesign.ChapterPalette> = emptyMap(),
    private val adaptivePalettes: Map<ReplayStoryPage, ReplayAdaptivePalette> = emptyMap(),
) {
    internal val type = Fonts(context)
    val pages = summary.replayPages()
    internal val songs = summary.songRows(5)
    internal val artists = summary.artistRows(5)
    internal val albums = summary.albumRows(5)
    internal val genres = summary.genreRows(5)
    internal val moments = summary.replayMoments(context)

    fun chapterPalette(page: ReplayStoryPage): ReplayDesign.ChapterPalette =
        palettes[page] ?: ReplayDesign.fallbackPalette(page, summary.period)

    fun adaptivePalette(page: ReplayStoryPage): ReplayAdaptivePalette =
        adaptivePalettes[page] ?: ReplayAdaptivePalette.FALLBACK

    fun leadArtworkUrl(page: ReplayStoryPage): String? =
        ReplayDesign.leadArtworkUrl(summary, page, insights)

    internal val periodUpper = summary.localizedLabel(context).uppercase()

    // Unified palette tokens from ReplayDesign
    internal val obsidian = ReplayDesign.OBSIDIAN
    internal val pureWhite = ReplayDesign.PURE_WHITE
    private val cyanGlass = ReplayDesign.CYAN_GLASS
    private val skyDeep = ReplayDesign.SKY_DEEP
    private val indigoGlass = ReplayDesign.INDIGO_GLASS
    private val crimsonGlass = ReplayDesign.CRIMSON_GLASS
    internal val roseGlass = ReplayDesign.ROSE_GLASS
    private val violetGlass = ReplayDesign.VIOLET_GLASS
    internal val lilacGlass = ReplayDesign.LILAC_GLASS
    private val goldGlass = ReplayDesign.GOLD_GLASS
    private val amberDeep = ReplayDesign.AMBER_DEEP
    internal val emeraldGlass = ReplayDesign.EMERALD_GLASS
    private val tealDeep = ReplayDesign.TEAL_DEEP

    // Hoisted per-instance aura paints, matrices, and gradient caches (zero per-frame allocations)
    private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val auraMatrix = Matrix()
    private val auraStops = floatArrayOf(0f, 0.46f, 1f)
    private val auraColorScratch = IntArray(3)
    private val auraSlotColors = IntArray(4) { 0 }
    private val auraSlotShaders = arrayOfNulls<RadialGradient>(4)
    private val auraBlendedColors = IntArray(4)

    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f,
            0f,
            0f,
            ReplayDesign.LOGICAL_HEIGHT,
            intArrayOf(
                ReplayMotionMath.withAlphaArgb(obsidian, 0x24),
                ReplayMotionMath.withAlphaArgb(obsidian, 0x54),
                ReplayMotionMath.withAlphaArgb(obsidian, 0xC4),
            ),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    private val lightWavePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lightWaveMatrix = Matrix()
    private val lightWaveStops = floatArrayOf(0f, 0.42f, 0.58f, 1f)
    private var lightWaveCachedAccent: Int = 0
    private var lightWaveShader: LinearGradient? = null

    // Wrapped solid chapter colors, wipe path, and cached geometric decoration (zero per-frame allocations)
    private val wrappedHslScratch = FloatArray(3)
    private val wrappedWipePath = Path()
    private val wrappedStarPath = Path()
    private val wrappedDecoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val wrappedSolidByPage: Map<ReplayStoryPage, Int>
    private val wrappedOnSolidByPage: Map<ReplayStoryPage, Int>

    init {
        // Precompute unit 5-point star centered at (0, 0) starting straight up (-90 deg)
        val outerR = 1f
        val innerR = 0.42f
        for (i in 0 until 10) {
            val angle = Math.toRadians((-90.0 + i * 36.0))
            val r = if (i % 2 == 0) outerR else innerR
            val px = (cos(angle) * r).toFloat()
            val py = (sin(angle) * r).toFloat()
            if (i == 0) wrappedStarPath.moveTo(px, py) else wrappedStarPath.lineTo(px, py)
        }
        wrappedStarPath.close()

        val solids = HashMap<ReplayStoryPage, Int>(ReplayStoryPage.ordered.size)
        val onSolids = HashMap<ReplayStoryPage, Int>(ReplayStoryPage.ordered.size)
        var prevHue: Float? = null
        for (p in ReplayStoryPage.ordered) {
            if (p == ReplayStoryPage.SUMMARY) continue
            val fallback = ReplayDesign.fallbackPalette(p, summary.period)
            val rawSolid = ReplayDesign.solidBackground(chapterPalette(p), fallback.vibrant)
            val prev = prevHue
            val (finalSolid, nextHue) = if (prev != null) {
                ReplayDesign.ensureAdjacentHueSeparation(rawSolid, prev, wrappedHslScratch)
            } else {
                androidx.core.graphics.ColorUtils.colorToHSL(rawSolid, wrappedHslScratch)
                rawSolid to wrappedHslScratch[0]
            }
            prevHue = nextHue
            solids[p] = finalSolid
            onSolids[p] = ReplayDesign.onSolid(finalSolid)
        }
        wrappedSolidByPage = solids
        wrappedOnSolidByPage = onSolids
    }

    private fun wrappedChapterBg(
        page: ReplayStoryPage,
        summaryTheme: ReplaySummaryTheme,
        paletteOverride: ReplayAdaptivePalette? = null,
    ): Int =
        if (page == ReplayStoryPage.SUMMARY) {
            if (summaryTheme == ReplaySummaryTheme.LIME) {
                (paletteOverride ?: adaptivePalette(page)).baseBgArgb
            } else {
                summaryTheme.bg
            }
        } else {
            (paletteOverride ?: adaptivePalette(page)).baseBgArgb
        }

    private fun wrappedOnSolid(
        page: ReplayStoryPage,
        paletteOverride: ReplayAdaptivePalette? = null,
    ): Int = (paletteOverride ?: adaptivePalette(page)).inkArgb

    internal data class WrappedKineticWord(
        val text: String,
        val x: Float,
        val lineIndex: Int,
        val wordIndex: Int,
    )

    internal data class WrappedKineticLayout(
        val words: List<WrappedKineticWord>,
        val fontSize: Float,
        val lineHeight: Float,
        val stepMs: Long,
    )

    private fun buildWrappedKineticLayout(
        rawTitle: String,
        preferredSize: Float,
        maxWidth: Float,
        centerAlign: Boolean,
    ): WrappedKineticLayout {
        val normalized = rawTitle.replace('\n', ' ').trim()
        val tokens = normalized.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) {
            return WrappedKineticLayout(emptyList(), preferredSize, preferredSize * 1.1f, 90L)
        }
        var size = preferredSize
        var lines: List<List<String>> = emptyList()
        val measurePaint = type.heading(size, pureWhite)
        while (size >= 26f) {
            measurePaint.textSize = size
            val spaceW = measurePaint.measureText(" ")
            val firstLine = mutableListOf<String>()
            val secondLine = mutableListOf<String>()
            var lineW = 0f
            var onSecond = false
            for (tok in tokens) {
                val tw = measurePaint.measureText(tok)
                val addW = if (lineW == 0f) tw else spaceW + tw
                if (!onSecond && firstLine.isNotEmpty() && lineW + addW > maxWidth) {
                    onSecond = true
                    secondLine += tok
                    lineW = tw
                } else if (onSecond) {
                    secondLine += tok
                    lineW += addW
                } else {
                    firstLine += tok
                    lineW += addW
                }
            }
            lines = if (secondLine.isEmpty()) listOf(firstLine) else listOf(firstLine, secondLine)
            val fits = lines.all { ln ->
                ln.sumOf { measurePaint.measureText(it).toDouble() }.toFloat() +
                    spaceW * (ln.size - 1).coerceAtLeast(0) <= maxWidth
            }
            if (fits || size <= 26f) break
            size -= 2f
        }
        measurePaint.textSize = size
        val spaceW = measurePaint.measureText(" ")
        val built = mutableListOf<WrappedKineticWord>()
        var wIdx = 0
        lines.forEachIndexed { lineIdx, ln ->
            val totalW = ln.sumOf { measurePaint.measureText(it).toDouble() }.toFloat() +
                spaceW * (ln.size - 1).coerceAtLeast(0)
            var cursor = if (centerAlign) (ReplayDesign.LOGICAL_WIDTH - totalW) * 0.5f else 22f
            for (tok in ln) {
                built += WrappedKineticWord(tok, cursor, lineIdx, wIdx)
                cursor += measurePaint.measureText(tok) + spaceW
                wIdx++
            }
        }
        val maxWords = built.size.coerceAtLeast(1)
        // Guarantee last word finishes strictly before 2400 ms (80 + (n-1)*step + 480 <= 2320)
        val step = if (maxWords <= 1) 0L else minOf(90L, 1_760L / (maxWords - 1))
        return WrappedKineticLayout(built, size, size * 1.12f, step)
    }

    internal fun drawKineticTitle(
        c: Canvas,
        layout: WrappedKineticLayout,
        baseY: Float,
        time: Long,
        color: Int,
    ) {
        if (layout.words.isEmpty()) return
        val paint = type.heading(layout.fontSize, color)
        val baseAlpha = paint.alpha
        for (word in layout.words) {
            val delay = 80L + word.wordIndex * layout.stepMs
            val p = ReplayMotionMath.clamp01((time - delay).toFloat() / 480f)
            if (p <= 0.001f) continue
            val yOffset = 28f * (1f - ReplayMotionMath.easeOutBack(p))
            val alpha = ReplayMotionMath.easeOutCubic(p)
            paint.alpha = (baseAlpha * alpha).toInt().coerceIn(0, 255)
            c.drawText(word.text, word.x, baseY + word.lineIndex * layout.lineHeight + yOffset, paint)
        }
        paint.alpha = baseAlpha
    }

    private fun drawWrappedDecoration(
        c: Canvas,
        time: Long,
        ink: Int,
        starCx: Float,
        starCy: Float,
        starRadius: Float,
        circleCx: Float,
        circleCy: Float,
        circleRadius: Float,
    ) {
        wrappedDecoPaint.color = faded(withAlpha(ink, 0x40))
        // Fixed (non-rotated) accent circle
        c.drawCircle(circleCx, circleCy, circleRadius, wrappedDecoPaint)
        // Slowly rotating 5-point star using cached Path
        val saved = c.save()
        c.translate(starCx, starCy)
        c.rotate((time * 0.02f) % 360f)
        c.scale(starRadius, starRadius)
        c.drawPath(wrappedStarPath, wrappedDecoPaint)
        c.restoreToCount(saved)
    }

    internal val wrappedIntroTitleLayout: WrappedKineticLayout by lazy {
        val introTitleRes = when (summary.period) {
            ReplayPeriod.THIS_MONTH -> R.string.replay_intro_monthly_title
            ReplayPeriod.THIS_YEAR -> R.string.replay_intro_yearly_title
            ReplayPeriod.ALL_TIME -> R.string.replay_intro_all_time_title
            else -> R.string.replay2_intro
        }
        buildWrappedKineticLayout(tr(introTitleRes), preferredSize = 36f, maxWidth = 316f, centerAlign = true)
    }

    internal val wrappedMinutesTitleLayout: WrappedKineticLayout by lazy {
        buildWrappedKineticLayout(tr(R.string.replay2_minutes_title), preferredSize = 34f, maxWidth = 316f, centerAlign = false)
    }

    private val wrappedSongsTitleLayout: WrappedKineticLayout by lazy {
        buildWrappedKineticLayout(tr(R.string.replay_top_songs_headline), preferredSize = 34f, maxWidth = 316f, centerAlign = false)
    }

    private val logo = context.getDrawable(R.drawable.ic_logo)?.mutate()?.apply { setTint(Color.WHITE) }

    fun accentColor(page: ReplayStoryPage): Int =
        if (page == ReplayStoryPage.SUMMARY) {
            ReplayThemeState.selectedSummaryTheme.accent
        } else {
            adaptivePalette(page).accentArgb
        }

    private fun resolveAuraColors(
        page: ReplayStoryPage,
        summaryTheme: ReplaySummaryTheme,
        out: IntArray,
    ) {
        if (page == ReplayStoryPage.SUMMARY) {
            out[0] = summaryTheme.accent
            out[1] = violetGlass
            out[2] = skyDeep
            out[3] = summaryTheme.accent
        } else {
            val p = chapterPalette(page)
            out[0] = p.vibrant
            out[1] = p.dominant
            out[2] = p.muted
            out[3] = p.accent
        }
    }

    private val auraTargetScratch = IntArray(4)

    fun bpmFor(track: ReplayTrack?): Double =
        (track?.song?.videoId?.let { insights.trackBpms[it] } ?: insights.meanBpm?.toDouble() ?: 118.0)
            .coerceIn(60.0, 200.0)

    fun description(page: ReplayStoryPage): String = when (page) {
        ReplayStoryPage.INTRO -> listOfNotNull(
            tr(R.string.replay_brand_title),
            periodUpper,
            holder.takeIf { it.isNotBlank() },
        ).joinToString(", ")
        ReplayStoryPage.MINUTES -> listOfNotNull(
            tr(R.string.minutes_listened) + ": " + formatMinutes(summary.totalMs),
            formatDurationEquivalent(context, summary.totalMs),
        ).joinToString(", ")
        ReplayStoryPage.SONGS -> tr(R.string.top_songs) + ": " + songs.joinToString { it.title }
        ReplayStoryPage.ARTISTS -> tr(R.string.top_artists) + ": " + artists.joinToString { it.title }
        ReplayStoryPage.ALBUMS -> tr(R.string.top_albums) + ": " + albums.joinToString { it.title }
        ReplayStoryPage.GENRES -> tr(R.string.top_genres) + ": " + genres.joinToString { it.title }
        ReplayStoryPage.ANNUAL_MOMENTS -> moments.joinToString { it.first + ": " + it.second }
        ReplayStoryPage.AI_PERSONALITY -> insights.archetypeTitle + " — " + insights.archetypeNarrative
        ReplayStoryPage.DISCOVERIES -> tr(R.string.replay_discoveries_kicker) + ": " +
            (insights.keyDiscovery?.song?.title ?: grouped(summary.distinctSongs.toLong()))
        ReplayStoryPage.SUMMARY -> tr(R.string.replay2_summary) + ", " + formatMinutes(summary.totalMs) + " " +
            tr(R.string.minutes) + ", " + insights.archetypeTitle
        else -> tr(R.string.replay2_intro)
    }

    /**
     * Pure deterministic entry point `f(tMs, audioFrame, palette, reducedMotion)` for live
     * Replay chapters, static poster renders, and frame-by-frame video export.
     */
    fun renderFrame(
        canvas: Canvas,
        width: Float,
        height: Float,
        page: ReplayStoryPage,
        tMs: Long,
        audioFrame: ReplayAudioFrame = ReplayAudioFrame.NEUTRAL,
        palette: ReplayAdaptivePalette = adaptivePalette(page),
        reducedMotion: Boolean = false,
        track: ReplayTrack? = null,
        includeProgress: Boolean = true,
        includeBrand: Boolean = true,
        includeNowPlaying: Boolean = true,
        summaryTheme: ReplaySummaryTheme = ReplayThemeState.selectedSummaryTheme,
        transition: ReplayAuraTransition? = null,
        visible: Boolean = true,
    ) {
        draw(
            canvas = canvas,
            width = width,
            height = height,
            page = page,
            elapsedMs = tMs,
            track = track,
            playing = audioFrame.playing,
            motion = !reducedMotion,
            includeProgress = includeProgress,
            includeBrand = includeBrand,
            includeNowPlaying = includeNowPlaying,
            summaryTheme = summaryTheme,
            transition = transition,
            visible = visible,
            audioFrame = audioFrame,
            palette = palette,
            reducedMotion = reducedMotion,
        )
    }

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        page: ReplayStoryPage,
        elapsedMs: Long,
        track: ReplayTrack? = null,
        playing: Boolean = false,
        motion: Boolean = true,
        includeProgress: Boolean = true,
        includeBrand: Boolean = true,
        includeNowPlaying: Boolean = true,
        audioPositionMs: Long = -1L,
        summaryTheme: ReplaySummaryTheme = ReplayThemeState.selectedSummaryTheme,
        transition: ReplayAuraTransition? = null,
        visible: Boolean = true,
        audioFrame: ReplayAudioFrame = ReplayAudioFrame.NEUTRAL,
        palette: ReplayAdaptivePalette? = null,
        reducedMotion: Boolean = !motion,
        selectedMomentBarIndex: Int = -1,
        activeGenreCapsuleIndex: Int = -1,
        secondaryMotion: Boolean = motion,
    ) {
        layerAlpha = 1f
        type.alphaScale = 1f
        val effectiveReducedMotion = reducedMotion || !motion
        val effectiveSecondaryMotion = secondaryMotion && !effectiveReducedMotion
        activeReducedMotion = effectiveReducedMotion
        val effectivePalette = palette ?: adaptivePalette(page)
        val time = if (!effectiveReducedMotion) elapsedMs.coerceAtLeast(0L) else page.heroHoldMillis()
        val baseAccent = if (page == ReplayStoryPage.SUMMARY) summaryTheme.accent else effectivePalette.accentArgb
        val accent = if (transition != null && transition.progress > 0.001f) {
            val targetAccent = if (transition.targetPage == ReplayStoryPage.SUMMARY) {
                summaryTheme.accent
            } else {
                accentColor(transition.targetPage)
            }
            ReplayMotionMath.lerpArgb(baseAccent, targetAccent, transition.progress)
        } else {
            baseAccent
        }

        val incomingBg = wrappedChapterBg(page, summaryTheme, effectivePalette)
        val ink = wrappedOnSolid(page, effectivePalette)
        if (motion && transition != null && transition.progress >= 0.999f) {
            val targetBg = wrappedChapterBg(transition.targetPage, summaryTheme)
            val targetInk = wrappedOnSolid(transition.targetPage)
            canvas.drawColor(targetBg)
            if (includeNowPlaying || includeProgress || includeBrand) {
                val transform = ReplayDesign.stageTransform(width, height)
                val chromeSaved = canvas.save()
                canvas.translate(transform.offsetX, transform.offsetY)
                canvas.scale(transform.scale, transform.scale)
                val beatWave = ReplayMotionMath.beatPulse(time, bpmFor(track), playing, motion)
                if (includeNowPlaying) track?.let { nowPlaying(canvas, it, accent, time, playing && motion, beatWave) }
                if (includeProgress) drawSegments(canvas, transition.targetPage, elapsedMs, accent, targetInk)
                if (includeBrand) drawBrand(canvas, accent, targetInk, targetBg, isSummary = transition.targetPage == ReplayStoryPage.SUMMARY)
                canvas.restoreToCount(chromeSaved)
            }
            return
        }
        val isWiping = motion && transition != null && transition.progress > 0.001f && transition.progress < 0.999f

        // Smooth breathing pulse for ambient aura & #1 highlight (deterministic)
        val beatWave = ReplayMotionMath.beatPulse(time, bpmFor(track), playing, motion)
        val transform = ReplayDesign.stageTransform(width, height)

        // Full-screen circular wipe between outgoing and incoming chapters (covers physical bleed)
        val wipeSaved = if (isWiping && transition != null) {
            canvas.drawColor(wrappedChapterBg(transition.targetPage, summaryTheme))
            val ws = canvas.save()
            val revealProgress = (1f - transition.progress).coerceIn(0f, 1f)
            val radius = ReplayMotionMath.wipeRadius(revealProgress, width, height)
            wrappedWipePath.reset()
            wrappedWipePath.addCircle(width * 0.5f, height * 0.5f, radius, Path.Direction.CW)
            canvas.clipPath(wrappedWipePath)
            canvas.drawColor(incomingBg)
            ws
        } else {
            canvas.drawColor(incomingBg)
            -1
        }

        // Uniform 1:1 logical scaling (360 x 640) anchored toward the upper safe zone so
        // Top artworks NEVER drop downward into the bottom Now Playing bar on tall 20:9 screens.
        val saved = canvas.save()
        canvas.translate(transform.offsetX, transform.offsetY)
        canvas.scale(transform.scale, transform.scale)

        // Solid chapter backdrop + subtle breathing aura blobs
        drawAuraBackdrop(canvas, page, time, effectiveSecondaryMotion, beatWave, summaryTheme, if (isWiping) null else transition)
        if (effectiveSecondaryMotion) {
            drawLiquidGlassLightWave(canvas, time, accent)
        }

        val body = canvas.save()
        canvas.clipRect(0f, ReplayDesign.BODY_TOP, ReplayDesign.LOGICAL_WIDTH, ReplayDesign.BODY_BOTTOM)
        when (page) {
            ReplayStoryPage.INTRO -> drawChapterIntro(canvas, time, audioFrame, effectivePalette, effectiveReducedMotion)
            ReplayStoryPage.MINUTES -> drawChapterMinutes(canvas, time, audioFrame, effectivePalette, effectiveReducedMotion)
            ReplayStoryPage.ARTISTS -> drawChapterArtists(canvas, time, audioFrame, effectivePalette, effectiveReducedMotion)
            ReplayStoryPage.SONGS -> drawChapterSongs(canvas, time, audioFrame, effectivePalette, effectiveReducedMotion)
            ReplayStoryPage.ALBUMS -> drawChapterAlbums(canvas, time, audioFrame, effectivePalette, effectiveReducedMotion, visible)
            ReplayStoryPage.GENRES -> drawChapterGenres(
                c = canvas,
                time = time,
                audioFrame = audioFrame,
                palette = effectivePalette,
                reducedMotion = effectiveReducedMotion,
                activeCapsuleIndex = activeGenreCapsuleIndex,
            )
            ReplayStoryPage.ANNUAL_MOMENTS -> drawChapterEvolution(
                c = canvas,
                time = time,
                audioFrame = audioFrame,
                palette = effectivePalette,
                reducedMotion = effectiveReducedMotion,
                beatWave = beatWave,
                selectedBarIndex = selectedMomentBarIndex,
            )
            ReplayStoryPage.AI_PERSONALITY -> drawChapterAiPersonality(
                c = canvas,
                time = time,
                audioFrame = audioFrame,
                palette = effectivePalette,
                reducedMotion = effectiveReducedMotion,
                beatWave = beatWave,
            )
            ReplayStoryPage.DISCOVERIES -> drawChapterDiscoveries(
                c = canvas,
                time = time,
                audioFrame = audioFrame,
                palette = effectivePalette,
                reducedMotion = effectiveReducedMotion,
                solidBg = incomingBg,
            )
            ReplayStoryPage.SUMMARY -> drawChapterSummary(
                c = canvas,
                time = time,
                th = summaryTheme,
                adaptivePalette = effectivePalette,
                reducedMotion = effectiveReducedMotion,
            )
            else -> drawChapterEvolution(
                c = canvas,
                time = time,
                audioFrame = audioFrame,
                palette = effectivePalette,
                reducedMotion = effectiveReducedMotion,
                beatWave = beatWave,
                selectedBarIndex = selectedMomentBarIndex,
            )
        }
        canvas.restoreToCount(body)
        canvas.restoreToCount(saved)

        if (wipeSaved >= 0) {
            canvas.restoreToCount(wipeSaved)
        }

        val chromeSaved = canvas.save()
        canvas.translate(transform.offsetX, transform.offsetY)
        canvas.scale(transform.scale, transform.scale)
        if (includeNowPlaying) track?.let { nowPlaying(canvas, it, accent, time, playing && motion, beatWave) }
        if (includeProgress) drawSegments(canvas, page, elapsedMs, accent, ink)
        if (includeBrand) drawBrand(canvas, accent, ink, incomingBg, isSummary = page == ReplayStoryPage.SUMMARY)
        canvas.restoreToCount(chromeSaved)
    }

    /** Fixed overlay on the live pager; aligned identically to draw(). */
    fun drawChrome(
        canvas: Canvas,
        width: Float,
        height: Float,
        page: ReplayStoryPage,
        elapsedMs: Long,
        @Suppress("UNUSED_PARAMETER") motion: Boolean,
    ) {
        val transform = ReplayDesign.stageTransform(width, height)
        val saved = canvas.save()
        canvas.translate(transform.offsetX, transform.offsetY)
        canvas.scale(transform.scale, transform.scale)
        val accent = accentColor(page)
        val ink = wrappedOnSolid(page)
        val solidBg = wrappedChapterBg(page, ReplayThemeState.selectedSummaryTheme)
        drawSegments(canvas, page, elapsedMs, accent, ink)
        drawBrand(canvas, accent, ink, solidBg, isSummary = page == ReplayStoryPage.SUMMARY)
        canvas.restoreToCount(saved)
    }

    /** Logical 360×640 bounds of the focal cover for chapters that feature a hero artwork. */
    private fun heroCoverRect(page: ReplayStoryPage): RectF? = when (page) {
        ReplayStoryPage.INTRO -> {
            val top = if (periodUpper.length <= 5) 178f else 166f
            RectF(110f, top, 250f, top + 140f)
        }
        ReplayStoryPage.ARTISTS -> RectF(80f, 96f, 280f, 296f)
        ReplayStoryPage.SONGS -> RectF(80f, 96f, 280f, 296f)
        ReplayStoryPage.ALBUMS -> RectF(36f, 204f, 208f, 376f)
        ReplayStoryPage.DISCOVERIES -> RectF(38f, 280f, 150f, 392f)
        ReplayStoryPage.SUMMARY -> RectF(34f, 92f, 122f, 180f)
        else -> null
    }

    private val cachedHeroRects: Map<ReplayStoryPage, RectF> by lazy {
        ReplayStoryPage.ordered.mapNotNull { p -> heroCoverRect(p)?.let { p to it } }.toMap()
    }

    /**
     * Draws a seamless floating cover match-cut between [fromPage] and [toPage] whenever both
     * chapters share the same lead artwork and have focal artwork anchors. Deterministic and
     * zero-allocation on steady frames.
     */
    fun drawMatchCutOverlay(
        canvas: Canvas,
        width: Float,
        height: Float,
        fromPage: ReplayStoryPage,
        toPage: ReplayStoryPage,
        progress: Float,
    ) {
        val rawT = ReplayMotionMath.clamp01(progress)
        if (rawT <= 0.02f || rawT >= 0.98f) return
        val fromUrl = leadArtworkUrl(fromPage) ?: return
        val toUrl = leadArtworkUrl(toPage) ?: return
        if (fromUrl != toUrl) return
        val bitmap = artwork[fromUrl] ?: return
        if (bitmap.isRecycled) return
        val fromRect = cachedHeroRects[fromPage] ?: return
        val toRect = cachedHeroRects[toPage] ?: return

        val eased = ReplayMotionMath.easeInOutCubic(rawT)
        val bellAlpha = sin(rawT.toDouble() * PI).toFloat().coerceIn(0f, 1f) * 0.88f
        if (bellAlpha <= 0.02f) return

        val left = ReplayMotionMath.lerp(fromRect.left, toRect.left, eased)
        val top = ReplayMotionMath.lerp(fromRect.top, toRect.top, eased)
        val right = ReplayMotionMath.lerp(fromRect.right, toRect.right, eased)
        val bottom = ReplayMotionMath.lerp(fromRect.bottom, toRect.bottom, eased)
        val size = minOf(right - left, bottom - top)
        if (size <= 2f) return

        val transform = ReplayDesign.stageTransform(width, height)
        val saved = canvas.save()
        canvas.translate(transform.offsetX, transform.offsetY)
        canvas.scale(transform.scale, transform.scale)

        val prevAlpha = layerAlpha
        layerAlpha = bellAlpha
        val radius = size * 0.14f
        reusableRect.set(left, top + 4f, left + size, top + size + 6f)
        reusableShadowPaint.color = faded(withAlpha(obsidian, 0x7A))
        canvas.drawRoundRect(reusableRect, radius, radius, reusableShadowPaint)
        drawArtwork(canvas, bitmap, "", left, top, size, circular = false, alpha = bellAlpha)
        reusableCoverBorderPaint.color = faded(withAlpha(pureWhite, 0x66))
        reusableRect.set(left, top, left + size, top + size)
        canvas.drawRoundRect(reusableRect, radius, radius, reusableCoverBorderPaint)
        layerAlpha = prevAlpha

        canvas.restoreToCount(saved)
    }

    // ── Living Artwork-Derived Aura Backdrop (Zero Per-Frame Allocations) ───

    private fun drawAuraBackdrop(
        c: Canvas,
        page: ReplayStoryPage,
        time: Long,
        motion: Boolean,
        beatWave: Float,
        summaryTheme: ReplaySummaryTheme,
        transition: ReplayAuraTransition?,
    ) {
        resolveAuraColors(page, summaryTheme, auraBlendedColors)
        if (transition != null && transition.progress > 0.001f) {
            resolveAuraColors(transition.targetPage, summaryTheme, auraTargetScratch)
            val blendT = ReplayMotionMath.clamp01(transition.progress)
            for (i in 0 until 4) {
                auraBlendedColors[i] = ReplayMotionMath.lerpArgb(auraBlendedColors[i], auraTargetScratch[i], blendT)
            }
        }

        // Slow, organic 8–14 second orbital periods (deterministic function of time)
        val twoPi = 2.0 * PI
        val p1 = if (motion) (time / ReplayDesign.AURA_PERIOD_1_MS) * twoPi else 0.55
        val p2 = if (motion) (time / ReplayDesign.AURA_PERIOD_2_MS) * twoPi else 1.85
        val p3 = if (motion) (time / ReplayDesign.AURA_PERIOD_3_MS) * twoPi else 3.10
        val p4 = if (motion) (time / ReplayDesign.AURA_PERIOD_4_MS) * twoPi else 4.45

        val isSummary = page == ReplayStoryPage.SUMMARY
        if (!isSummary) {
            c.drawColor(wrappedChapterBg(page, summaryTheme))
        }
        val alphaMod = if (isSummary) {
            (212f + beatWave * 42f).toInt().coerceIn(170, 255)
        } else {
            (89f + beatWave * 18f).toInt().coerceIn(72, 115)
        }

        drawAuraBlob(
            c = c,
            slot = 0,
            color = auraBlendedColors[0],
            cx = 64f + (sin(p1) * 44f).toFloat(),
            cy = 108f + (cos(p1) * 34f).toFloat(),
            radius = 228f + beatWave * 22f,
            alpha = alphaMod,
        )
        drawAuraBlob(
            c = c,
            slot = 1,
            color = auraBlendedColors[1],
            cx = 308f + (cos(p2) * 40f).toFloat(),
            cy = 248f + (sin(p2) * 46f).toFloat(),
            radius = 212f + beatWave * 18f,
            alpha = (alphaMod * 0.92f).toInt(),
        )
        drawAuraBlob(
            c = c,
            slot = 2,
            color = auraBlendedColors[2],
            cx = 138f + (sin(p3) * 48f).toFloat(),
            cy = 528f + (cos(p3) * 32f).toFloat(),
            radius = 236f + beatWave * 20f,
            alpha = (alphaMod * 0.88f).toInt(),
        )
        drawAuraBlob(
            c = c,
            slot = 3,
            color = auraBlendedColors[3],
            cx = 264f + (cos(p4) * 34f).toFloat(),
            cy = 448f + (sin(p4) * 36f).toFloat(),
            radius = 164f + beatWave * 16f,
            alpha = (alphaMod * 0.62f).toInt(),
        )

        auraPaint.shader = null
        auraPaint.alpha = 255

        // Keep obsidian vertical vignette only on SUMMARY poster theme
        if (isSummary) {
            c.drawRect(0f, 0f, ReplayDesign.LOGICAL_WIDTH, ReplayDesign.LOGICAL_HEIGHT, vignettePaint)
        }
    }

    private fun drawAuraBlob(
        c: Canvas,
        slot: Int,
        color: Int,
        cx: Float,
        cy: Float,
        radius: Float,
        alpha: Int,
    ) {
        val opaque = color or 0xFF000000.toInt()
        var shader = auraSlotShaders[slot]
        if (shader == null || auraSlotColors[slot] != opaque) {
            auraColorScratch[0] = ReplayMotionMath.withAlphaArgb(opaque, 0xA8)
            auraColorScratch[1] = ReplayMotionMath.withAlphaArgb(opaque, 0x3A)
            auraColorScratch[2] = 0x00000000
            shader = RadialGradient(0f, 0f, 1f, auraColorScratch, auraStops, Shader.TileMode.CLAMP)
            auraSlotShaders[slot] = shader
            auraSlotColors[slot] = opaque
        }
        auraMatrix.setScale(radius, radius)
        auraMatrix.postTranslate(cx, cy)
        shader.setLocalMatrix(auraMatrix)
        auraPaint.shader = shader
        auraPaint.alpha = alpha
        c.drawCircle(cx, cy, radius, auraPaint)
    }

    // ── 01 · Intro: Big Period + Listener + Rising Cover Collage ────────────

    internal val introCollageRows: List<ReplayRow> by lazy {
        (songs + artists).distinctBy { it.artworkUrl ?: it.key }.take(3)
    }

    internal val cadenceSeries: List<Pair<String, Float>> by lazy {
        val effectivePeriod = summary.period.normalizeForReplay()
        val months = summary.annual?.months.orEmpty()
        when (effectivePeriod) {
            ReplayPeriod.THIS_MONTH -> buildMonthlyWeekSeries(
                dailyMs = summary.dailyMs,
                targetYearMonth = summary.targetMonth?.toString(),
            )
            ReplayPeriod.ALL_TIME -> {
                val byYear = months.groupBy { it.month.year }.toSortedMap()
                val labels = buildMomentsXAxisLabels(ReplayMomentsPeriodKind.ALL_TIME, byYear.keys.toList())
                if (byYear.isNotEmpty()) {
                    labels.map { yr ->
                        val yrInt = yr.toIntOrNull()
                        val total = yrInt?.let { byYear[it]?.sumOf { m -> m.milliseconds }?.toFloat() } ?: 0f
                        yr to total
                    }
                } else {
                    val monthByNum = months.associateBy { it.month.monthValue }
                    labels.mapIndexed { idx, lbl ->
                        lbl to (monthByNum[idx + 1]?.milliseconds?.toFloat() ?: 0f)
                    }
                }
            }
            else -> {
                val labels = buildMomentsXAxisLabels(ReplayMomentsPeriodKind.YEARLY)
                val monthByNum = months.associateBy { it.month.monthValue }
                labels.mapIndexed { idx, lbl ->
                    lbl to (monthByNum[idx + 1]?.milliseconds?.toFloat() ?: 0f)
                }
            }
        }
    }

    /** Count of valid genre tracks/plays used for Chapter 6 Horarios fallback (`< 2`). */
    internal val validGenreTrackCount: Int by lazy {
        summary.genres
            .filter { it.title.isNotBlank() && it.ms > 0L }
            .sumOf { it.plays.coerceAtLeast(1) }
    }

    /** Maps a screen tap to a Chapter 7 cadence bar index (`-1` if outside the chart). */
    fun hitTestMomentBar(screenX: Float, screenY: Float, width: Float, height: Float): Int {
        val series = cadenceSeries
        if (series.isEmpty()) return -1
        val transform = ReplayDesign.stageTransform(width, height)
        if (transform.scale <= 0f) return -1
        val lx = (screenX - transform.offsetX) / transform.scale
        val ly = (screenY - transform.offsetY) / transform.scale
        if (lx < 32f || lx > 328f || ly < 468f || ly > 544f) return -1
        val frac = ((lx - 36f) / (324f - 36f)).coerceIn(0f, 0.9999f)
        return (frac * series.size).toInt().coerceIn(0, series.lastIndex)
    }

    /** Maps a screen tap to a Chapter 6 genre capsule index (`0..3`, or `-1` if outside/fallback). */
    fun hitTestGenreCapsule(screenX: Float, screenY: Float, width: Float, height: Float): Int {
        if (shouldFallbackGenresToHours(validGenreTrackCount)) return -1
        val count = genreShares.take(4).size
        if (count == 0) return -1
        val transform = ReplayDesign.stageTransform(width, height)
        if (transform.scale <= 0f) return -1
        val lx = (screenX - transform.offsetX) / transform.scale
        val ly = (screenY - transform.offsetY) / transform.scale
        if (lx < 22f || lx > 338f) return -1
        for (i in 0 until count) {
            val top = 192f + i * 74f
            if (ly in top..(top + 60f)) return i
        }
        return -1
    }

    private val portraitScrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f,
            ReplayDesign.BODY_TOP,
            0f,
            450f,
            intArrayOf(
                ReplayMotionMath.withAlphaArgb(ReplayDesign.OBSIDIAN, 0x38),
                ReplayMotionMath.withAlphaArgb(ReplayDesign.OBSIDIAN, 0x92),
                ReplayMotionMath.withAlphaArgb(ReplayDesign.OBSIDIAN, 0xF0),
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    private val cardFooterScrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f,
            0f,
            0f,
            1f,
            intArrayOf(
                0x0006070B,
                ReplayMotionMath.withAlphaArgb(ReplayDesign.OBSIDIAN, 0xC8),
                ReplayMotionMath.withAlphaArgb(ReplayDesign.OBSIDIAN, 0xF5),
            ),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    private val cardFooterMatrix = Matrix()

    internal fun drawOdometerNumber(
        c: Canvas,
        targetValue: Long,
        progress: Float,
        x: Float,
        baselineY: Float,
        maxWidth: Float,
        color: Int,
    ) {
        val digitCount = targetValue.coerceAtLeast(0L).toString().length
        val fontSize = when {
            digitCount <= 3 -> 74f
            digitCount == 4 -> 66f
            digitCount == 5 -> 58f
            else -> 50f
        }
        val paint = type.heading(fontSize, color).apply {
            fontFeatureSettings = "tnum"
        }
        val fullSample = grouped(targetValue.coerceAtLeast(0L))
        val measuredFull = paint.measureText(fullSample)
        if (measuredFull > maxWidth && measuredFull > 1f) {
            paint.textSize = (fontSize * (maxWidth / measuredFull)).coerceAtLeast(36f)
        }

        val slots = ReplayMotionMath.odometerSlots(targetValue, progress)
        val digitAdvance = paint.measureText("0")
        val sepAdvance = paint.measureText(",")
        val lineHeight = paint.textSize * 1.12f
        val clipTop = baselineY - paint.textSize * 0.96f
        val clipBottom = baselineY + paint.textSize * 0.22f

        val clipSaved = c.save()
        c.clipRect(x - 2f, clipTop, x + maxWidth + 4f, clipBottom)
        var cursorX = x
        val baseAlpha = (paint.alpha).coerceIn(0, 255)
        for (slot in slots) {
            if (slot.isSeparator) {
                paint.alpha = baseAlpha
                c.drawText(slot.symbol.toString(), cursorX, baselineY, paint)
                cursorX += sepAdvance
            } else if (slot.fraction <= 0.001f) {
                paint.alpha = baseAlpha
                c.drawText(slot.currentDigit.toString(), cursorX, baselineY, paint)
                cursorX += digitAdvance
            } else {
                val frac = slot.fraction
                val outY = baselineY - frac * lineHeight
                val inY = outY + lineHeight
                paint.alpha = (baseAlpha * (1f - frac * 0.85f)).toInt().coerceIn(0, 255)
                c.drawText(slot.currentDigit.toString(), cursorX, outY, paint)
                paint.alpha = (baseAlpha * (0.15f + frac * 0.85f)).toInt().coerceIn(0, 255)
                c.drawText(slot.nextDigit.toString(), cursorX, inY, paint)
                cursorX += digitAdvance
            }
        }
        paint.alpha = baseAlpha
        c.restoreToCount(clipSaved)
    }

    // ── 03 · Artists: Apple Full-Height Portrait + Spotify 5-Card Fanned Deck ─

    internal val genreShares: List<Pair<String, Int>> by lazy {
        insights.topGenresWithShare.ifEmpty {
            val topGenres = genres.take(4).filter { it.ms > 0L }
            val totalGenreMs = topGenres.sumOf { it.ms }
            if (totalGenreMs > 0L) {
                topGenres.map { row ->
                    val pct = ((row.ms.toDouble() / totalGenreMs.toDouble()) * 100.0).roundToInt().coerceIn(1, 100)
                    row.title to pct
                }
            } else {
                emptyList()
            }
        }
    }

    internal val summaryGridRows: List<ReplayRow> by lazy {
        (songs + artists + albums).distinctBy { it.artworkUrl ?: it.key }.take(4)
    }

    private fun drawSegments(
        canvas: Canvas,
        page: ReplayStoryPage,
        elapsedMs: Long,
        @Suppress("UNUSED_PARAMETER") accent: Int,
        ink: Int = pureWhite,
    ) {
        val idx = pages.indexOf(page).coerceAtLeast(0)
        val segment = (334f - (pages.size - 1) * 4f) / pages.size.coerceAtLeast(1)

        pages.forEachIndexed { i, item ->
            val x = 13f + i * (segment + 4f)
            rect(canvas, x, 12f, x + segment, 15.2f, 2f, withAlpha(ink, 0x38))
            val part = when {
                i < idx -> 1f
                i > idx -> 0f
                else -> (elapsedMs.toFloat() / item.durationMillis()).coerceIn(0f, 1f)
            }
            if (part > 0f) {
                rect(canvas, x, 12f, x + segment * part, 15.2f, 2f, ink)
                if (i == idx && part < 0.99f) {
                    reusableDotPaint.color = ink
                    canvas.drawCircle(x + segment * part, 13.6f, 2.2f, reusableDotPaint)
                }
            }
        }
    }

    /**
     * Smooth diagonal Liquid Glass light wave gliding continuously across the stage.
     * Uses a cached shader + translation matrix for zero per-frame allocations.
     */
    private fun drawLiquidGlassLightWave(c: Canvas, time: Long, accent: Int) {
        val phase = ((time % 6_400L).toFloat() / 6_400f)
        val sweepX = -220f + phase * 800f
        var shader = lightWaveShader
        if (shader == null || lightWaveCachedAccent != accent) {
            shader = LinearGradient(
                -140f,
                0f,
                140f,
                ReplayDesign.LOGICAL_HEIGHT,
                intArrayOf(
                    0x00FFFFFF,
                    withAlpha(pureWhite, 0x14),
                    withAlpha(accent, 0x1A),
                    0x00FFFFFF,
                ),
                lightWaveStops,
                Shader.TileMode.CLAMP,
            )
            lightWaveShader = shader
            lightWaveCachedAccent = accent
        }
        lightWaveMatrix.setTranslate(sweepX, 0f)
        shader.setLocalMatrix(lightWaveMatrix)
        lightWavePaint.shader = shader
        c.drawRect(0f, 0f, ReplayDesign.LOGICAL_WIDTH, ReplayDesign.LOGICAL_HEIGHT, lightWavePaint)
        lightWavePaint.shader = null
    }

    private fun drawBrand(
        canvas: Canvas,
        accent: Int,
        ink: Int = pureWhite,
        solidBg: Int = obsidian,
        isSummary: Boolean = true,
    ) {
        val brandTitle = tr(R.string.replay_brand_title)
        val textColor = if (isSummary) pureWhite else ink
        val tagColor = if (isSummary) accent else ink
        val badgeTitlePaint = type.heading(11.5f, textColor)
        val periodPaint = type.label(8.5f, tagColor, 0.06f)
        val titleW = badgeTitlePaint.measureText(brandTitle)
        val periodTag = ellipsised(summary.shortPeriodTag(context), periodPaint, 96f)
        val periodW = periodPaint.measureText(periodTag)
        val pillLeft = 16f
        val pillTop = 24f
        val pillH = 26f
        val pillRight = (pillLeft + 32f + titleW + 10f + periodW + 14f).coerceAtMost(268f)

        glassRect(
            canvas,
            pillLeft,
            pillTop,
            pillRight,
            pillTop + pillH,
            13f,
            if (isSummary) withAlpha(obsidian, 0x88) else withAlpha(ink, 0x1F),
            if (isSummary) withAlpha(pureWhite, 0x38) else withAlpha(ink, 0x38),
        )

        val emblemCx = pillLeft + 14f
        val emblemCy = pillTop + pillH / 2f
        reusableDotPaint.color = if (isSummary) accent else ink
        canvas.drawCircle(emblemCx, emblemCy, 9.5f, reusableDotPaint)
        logo?.apply {
            setTint(if (isSummary) obsidian else solidBg)
            alpha = 255
            setBounds((emblemCx - 6.5f).toInt(), (emblemCy - 4.5f).toInt(), (emblemCx + 6.5f).toInt(), (emblemCy + 4.5f).toInt())
            draw(canvas)
        }

        canvas.drawText(brandTitle, pillLeft + 29f, pillTop + 17f, badgeTitlePaint)
        val tagX = pillLeft + 29f + titleW + 7f
        if (tagX + periodW + 8f <= pillRight) {
            rect(canvas, tagX - 3f, pillTop + 6f, tagX + periodW + 4f, pillTop + 20f, 6f, withAlpha(textColor, 0x1E))
            canvas.drawText(periodTag, tagX + 0.5f, pillTop + 16f, periodPaint)
        }
    }

    private fun nowPlaying(
        c: Canvas,
        track: ReplayTrack,
        accent: Int,
        time: Long,
        playing: Boolean,
        beatWave: Float,
    ) {
        val enterP = easeOutCubic(time, 0, ReplayMotionMath.STANDARD_MS)
        withLayerAlpha(enterP) {
            glassRect(c, 16f, 572f, 344f, 624f, ReplayDesign.RADIUS_CARD_SM, withAlpha(obsidian, 0xAA), withAlpha(pureWhite, 0x34))
            cover(c, track.song.thumbnailUrl, track.song.title, 24f, 580f, 36f)
            text(c, track.song.title, 70f, 594f, 12f, pureWhite, true, 218f)
            text(c, track.song.artist, 70f, 610f, 10f, withAlpha(pureWhite, 0xB8), false, 218f)
            for (i in 0..4) {
                val h = if (playing) {
                    val s = sin(time / 320.0 + i * 1.25).toFloat()
                    (5f + 15f * s * s + 2.5f * beatWave).coerceAtMost(21f)
                } else 5f
                rect(c, 300f + i * 6.5f, 598f - h / 2f, 303.5f + i * 6.5f, 598f + h / 2f, 2f, accent)
            }
        }
    }

    internal fun tr(id: Int) = context.getString(id)

    internal fun withAlpha(color: Int, alpha: Int): Int =
        ReplayMotionMath.withAlphaArgb(color, alpha)

    /** Smooth ease-out cubic: calm editorial deceleration without visual jump. */
    internal fun easeOutCubic(t: Long, delay: Int, duration: Int): Float =
        ReplayMotionMath.easeOutCubic(t, delay, duration)

    internal var layerAlpha: Float = 1f
    internal var activeReducedMotion: Boolean = false

    internal fun faded(color: Int): Int {
        if (layerAlpha >= 0.999f) return color
        val a = (((color ushr 24) and 0xFF) * layerAlpha.coerceIn(0f, 1f)).toInt()
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    internal inline fun withLayerAlpha(alpha: Float, block: () -> Unit) {
        val prev = layerAlpha
        val next = (prev * alpha).coerceIn(0f, 1f)
        if (next <= 0.004f) return
        layerAlpha = next
        type.alphaScale = next
        try {
            block()
        } finally {
            layerAlpha = prev
            type.alphaScale = prev
        }
    }

    internal val reusableFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    internal val reusableDotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    internal val reusableLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1f
    }
    internal val reusableVinylPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    internal val chapterRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    internal val chapterBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    internal val reusableArcTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    internal val reusableArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
    }
    private val reusableFallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1f
    }
    internal val reusableStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f
    }
    internal val reusableCoverBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f
    }
    internal val reusableShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = withAlpha(obsidian, 0x55)
    }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenMatrix = Matrix()
    private val sheenUnitShader = LinearGradient(
        0f,
        0f,
        0.65f,
        1f,
        intArrayOf(0x00FFFFFF, 0x36FFFFFF, 0x00FFFFFF),
        floatArrayOf(0f, 0.5f, 1f),
        Shader.TileMode.CLAMP,
    )
    internal val reusableRect = RectF()
    internal val reusableOval = RectF()
    private val reusableBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** Spring-driven vertical rise and opacity reveal (settled immediately under reduced motion). */
    internal inline fun enter(c: Canvas, time: Long, delay: Int, block: (Canvas) -> Unit) {
        if (activeReducedMotion) {
            withLayerAlpha(1f) { block(c) }
            return
        }
        val p = ReplaySpringMath.evalSpring(time, delay, ReplaySpringMath.ChapterHero, reducedMotion = false)
        if (p <= 0.001f) return
        val yOffset = (1f - p) * 20f
        val saved = c.save()
        c.translate(0f, yOffset)
        try {
            withLayerAlpha(p.coerceIn(0f, 1f)) { block(c) }
        } finally {
            c.restoreToCount(saved)
        }
    }

    /** Spring-driven soft scale + rise reveal (settled immediately under reduced motion). */
    internal inline fun enterPop(c: Canvas, time: Long, delay: Int, block: (Canvas) -> Unit) {
        if (activeReducedMotion) {
            withLayerAlpha(1f) { block(c) }
            return
        }
        val p = ReplaySpringMath.evalSpring(time, delay, ReplaySpringMath.GlassPill, reducedMotion = false)
        if (p <= 0.001f) return
        val scale = 0.94f + 0.06f * p
        val yOffset = (1f - p) * 14f
        val saved = c.save()
        c.translate(0f, yOffset)
        c.scale(scale, scale, ReplayDesign.LOGICAL_WIDTH * 0.5f, 300f)
        try {
            withLayerAlpha(p.coerceIn(0f, 1f)) { block(c) }
        } finally {
            c.restoreToCount(saved)
        }
    }

    /** Spring-driven horizontal slide reveal for staggered rows. */
    internal inline fun enterSlide(c: Canvas, time: Long, delay: Int, block: (Canvas) -> Unit) {
        if (activeReducedMotion) {
            withLayerAlpha(1f) { block(c) }
            return
        }
        val p = ReplaySpringMath.evalSpring(time, delay, ReplaySpringMath.RankStagger, reducedMotion = false)
        if (p <= 0.001f) return
        val xOffset = (1f - p) * 24f
        val saved = c.save()
        c.translate(xOffset, 0f)
        try {
            withLayerAlpha(p.coerceIn(0f, 1f)) { block(c) }
        } finally {
            c.restoreToCount(saved)
        }
    }

    internal fun eyebrow(c: Canvas, value: String, x: Float, y: Float, color: Int) {
        val paint = type.label(ReplayDesign.TYPE_EYEBROW, color, ReplayDesign.TYPE_EYEBROW_TRACKING)
        c.drawText(ellipsised(value.uppercase(), paint, 316f), x, y, paint)
    }

    internal fun rect(c: Canvas, x: Float, y: Float, right: Float, bottom: Float, radius: Float, color: Int) {
        if (right <= x || bottom <= y) return
        reusableRect.set(x, y, right, bottom)
        reusableFillPaint.color = faded(color)
        c.drawRoundRect(reusableRect, radius, radius, reusableFillPaint)
    }

    /** Frosted Liquid Glass card with soft diffused shadow, translucent fill, and fine specular rim. */
    internal fun glassRect(
        c: Canvas,
        x: Float,
        y: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        fillColor: Int,
        borderColor: Int,
    ) {
        if (right <= x || bottom <= y) return
        // Soft diffused ambient shadow
        reusableRect.set(x, y + 4f, right, bottom + 6f)
        reusableShadowPaint.color = faded(withAlpha(obsidian, 0x52))
        c.drawRoundRect(reusableRect, radius, radius, reusableShadowPaint)

        // Translucent frosted glass body
        reusableRect.set(x, y, right, bottom)
        reusableFillPaint.color = faded(fillColor)
        c.drawRoundRect(reusableRect, radius, radius, reusableFillPaint)

        // Fine Liquid Glass specular rim
        reusableStrokePaint.color = faded(borderColor)
        c.drawRoundRect(reusableRect, radius, radius, reusableStrokePaint)
    }

    internal fun text(c: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean, max: Float) {
        val paint = (if (bold) type.heading(size, color) else type.body(size, color)).apply {
            fontFeatureSettings = "tnum"
        }
        c.drawText(ellipsised(value, paint, max), x, y, paint)
    }

    internal fun wrapped(
        c: Canvas,
        value: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        bold: Boolean,
        width: Float,
        lines: Int,
    ) {
        val paint = if (bold) type.heading(size, color) else type.body(size, color)
        val words = value.split(Regex("\\s+")).filter { it.isNotBlank() }
        var line = ""
        var row = 0
        for (word in words) {
            val next = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(next) > width && line.isNotEmpty() && row < lines - 1) {
                c.drawText(line, x, y + row * size * 1.24f, paint)
                row++
                line = word
            } else {
                line = next
            }
        }
        c.drawText(ellipsised(line, paint, width), x, y + row * size * 1.24f, paint)
    }

    internal fun titleColored(
        c: Canvas,
        value: String,
        x: Float,
        y: Float,
        size: Float,
        lines: Int,
        color: Int,
        maxWidth: Float = 316f,
    ) {
        if ('\n' in value) {
            value.split('\n').take(lines).forEachIndexed { i, line ->
                text(c, line, x, y + i * size * 1.08f, size, color, true, maxWidth)
            }
        } else {
            wrapped(c, value, x, y, size, color, true, maxWidth, lines)
        }
    }

    internal fun cover(c: Canvas, url: String?, fallback: String, x: Float, y: Float, size: Float) {
        val image = url?.let { artwork[it] }
        drawArtwork(c, image, fallback, x, y, size, false, alpha = layerAlpha)
        if (image == null) {
            reusableFallbackPaint.color = faded(0x44FFFFFF)
            reusableFallbackPaint.style = Paint.Style.STROKE
            c.drawCircle(x + size / 2f, y + size / 2f, size * 0.36f, reusableFallbackPaint)
            c.drawCircle(x + size / 2f, y + size / 2f, size * 0.26f, reusableFallbackPaint)
            reusableFallbackPaint.style = Paint.Style.FILL
            c.drawCircle(x + size / 2f, y + size / 2f, size * 0.10f, reusableFallbackPaint)
        }
    }

    internal fun animatedPosterCover(
        c: Canvas,
        url: String?,
        fallback: String,
        x: Float,
        y: Float,
        size: Float,
        rotation: Float,
        time: Long,
        delay: Int,
        borderColor: Int = withAlpha(pureWhite, 0x55),
    ) {
        val e = if (activeReducedMotion) {
            1f
        } else {
            ReplaySpringMath.evalSpring(time, delay, ReplaySpringMath.ChapterHero, reducedMotion = false)
        }
        if (e <= 0.001f) return
        val floatY = ReplaySpringMath.ambientWave(
            elapsedMs = time,
            periodMs = 3_600.0,
            phaseRad = delay * 0.005,
            reducedMotion = activeReducedMotion,
        ) * 3.5f
        val liftY = if (activeReducedMotion) 0f else (1f - e) * 16f + floatY
        val coverScale = if (activeReducedMotion) 1f else 0.90f + 0.10f * e
        withLayerAlpha(e.coerceIn(0f, 1f)) {
            val saved = c.save()
            val cx = x + size / 2f
            val cy = y + size / 2f
            if (liftY != 0f) c.translate(0f, liftY)
            if (coverScale != 1f) c.scale(coverScale, coverScale, cx, cy)
            if (rotation != 0f) {
                c.rotate(rotation, cx, cy)
            }
            val radius = size * 0.14f
            // Soft elevated Liquid Glass shadow (strictly anchored at x, y — zero downward drop)
            reusableRect.set(x, y + 4f, x + size, y + size + 6f)
            reusableShadowPaint.color = faded(withAlpha(obsidian, 0x72))
            c.drawRoundRect(reusableRect, radius, radius, reusableShadowPaint)
            cover(c, url, fallback, x, y, size)

            // Zero-alloc specular light sheen gliding across the artwork surface
            val sheenPhase = ((time - delay).coerceAtLeast(0L) % 4_200L).toFloat() / 4_200f
            val sheenX = x - size + sheenPhase * (size * 3f)
            sheenMatrix.setScale(size, size)
            sheenMatrix.postTranslate(sheenX, y)
            sheenUnitShader.setLocalMatrix(sheenMatrix)
            sheenPaint.shader = sheenUnitShader
            sheenPaint.alpha = (255f * layerAlpha).toInt().coerceIn(0, 255)
            reusableRect.set(x, y, x + size, y + size)
            c.drawRoundRect(reusableRect, radius, radius, sheenPaint)
            sheenPaint.shader = null
            reusableCoverBorderPaint.color = faded(borderColor)
            c.drawRoundRect(reusableRect, radius, radius, reusableCoverBorderPaint)
            c.restoreToCount(saved)
        }
    }

    internal fun posterListColumn(c: Canvas, label: String, values: List<String>, x: Float, y: Float, ink: Int, sub: Int) {
        eyebrow(c, label, x, y, sub)
        values.take(5).forEachIndexed { i, name ->
            text(c, "${i + 1}  $name", x, y + 26f + i * 32f, 12.5f, ink, true, 140f)
        }
    }
}

internal suspend fun loadReplayScene(
    context: Context,
    summary: ReplaySummary,
    holder: String = "",
    insights: ReplayIntelligenceInsights = ReplayIntelligenceBridge.buildInsights(context, summary),
): ReplayScene = coroutineScope {
    val urls = (summary.songRows(5) + summary.artistRows(5) + summary.albumRows(5))
        .mapNotNull { it.artworkUrl }
        .distinct()
    val artwork = urls.associateWith { url ->
        async(Dispatchers.IO) { withTimeoutOrNull(4_000L) { loadBitmap(context, url) } }
    }.mapValues { it.value.await() }
    val (palettes, adaptivePalettes) = kotlinx.coroutines.withContext(Dispatchers.Default) {
        ReplayDesign.extractChapterPalettes(summary, artwork, insights) to
            ReplayDesign.buildAdaptivePalettes(summary, artwork)
    }
    ReplayScene(context, summary, artwork, holder, insights, palettes, adaptivePalettes)
}
