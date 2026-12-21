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
    val bg: Int,
    val card: Int,
    val ink: Int,
    val sub: Int,
    val pill: Int,
    val pillText: Int,
    val accent: Int,
) {
    LIME(
        bg = 0xFF06070B.toInt(),
        card = 0x26FFFFFF,
        ink = 0xFFFFFFFF.toInt(),
        sub = 0xB8FFFFFF.toInt(),
        pill = 0xFFFFFFFF.toInt(),
        pillText = 0xFF06070B.toInt(),
        accent = 0xFF38BDF8.toInt(),
    ),
    PINK(
        bg = 0xFF14070C.toInt(),
        card = 0x28FF2D55,
        ink = 0xFFFFFFFF.toInt(),
        sub = 0xCCFFFFFF.toInt(),
        pill = 0xFFFFFFFF.toInt(),
        pillText = 0xFF06070B.toInt(),
        accent = 0xFFFF2D55.toInt(),
    ),
    CREAM(
        bg = 0xFF120D06.toInt(),
        card = 0x28D97706,
        ink = 0xFFFFFFFF.toInt(),
        sub = 0xCCFFFFFF.toInt(),
        pill = 0xFFFBBF24.toInt(),
        pillText = 0xFF06070B.toInt(),
        accent = 0xFFFBBF24.toInt(),
    ),
    VIOLET(
        bg = 0xFF0A0618.toInt(),
        card = 0x287C3AED,
        ink = 0xFFFFFFFF.toInt(),
        sub = 0xCCFFFFFF.toInt(),
        pill = 0xFFFFFFFF.toInt(),
        pillText = 0xFF06070B.toInt(),
        accent = 0xFFA78BFA.toInt(),
    ),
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
    private val context: Context,
    private val summary: ReplaySummary,
    private val artwork: Map<String, Bitmap?>,
    private val holder: String = "",
    val insights: ReplayIntelligenceInsights = ReplayIntelligenceBridge.buildInsights(context, summary),
    private val palettes: Map<ReplayStoryPage, ReplayDesign.ChapterPalette> = emptyMap(),
) {
    private val type = Fonts(context)
    val pages = summary.replayPages()
    private val songs = summary.songRows(5)
    private val artists = summary.artistRows(5)
    private val albums = summary.albumRows(5)
    private val genres = summary.genreRows(5)
    private val moments = summary.replayMoments(context)

    fun chapterPalette(page: ReplayStoryPage): ReplayDesign.ChapterPalette =
        palettes[page] ?: ReplayDesign.fallbackPalette(page, summary.period)

    fun leadArtworkUrl(page: ReplayStoryPage): String? =
        ReplayDesign.leadArtworkUrl(summary, page, insights)

    private val periodUpper = summary.localizedLabel(context).uppercase()

    // Unified palette tokens from ReplayDesign
    private val obsidian = ReplayDesign.OBSIDIAN
    private val pureWhite = ReplayDesign.PURE_WHITE
    private val cyanGlass = ReplayDesign.CYAN_GLASS
    private val skyDeep = ReplayDesign.SKY_DEEP
    private val indigoGlass = ReplayDesign.INDIGO_GLASS
    private val crimsonGlass = ReplayDesign.CRIMSON_GLASS
    private val roseGlass = ReplayDesign.ROSE_GLASS
    private val violetGlass = ReplayDesign.VIOLET_GLASS
    private val lilacGlass = ReplayDesign.LILAC_GLASS
    private val goldGlass = ReplayDesign.GOLD_GLASS
    private val amberDeep = ReplayDesign.AMBER_DEEP
    private val emeraldGlass = ReplayDesign.EMERALD_GLASS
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

    private fun wrappedChapterBg(page: ReplayStoryPage, summaryTheme: ReplaySummaryTheme): Int =
        if (page == ReplayStoryPage.SUMMARY) {
            summaryTheme.bg
        } else {
            wrappedSolidByPage[page] ?: ReplayDesign.solidBackground(
                chapterPalette(page),
                ReplayDesign.fallbackPalette(page, summary.period).vibrant,
            )
        }

    private fun wrappedOnSolid(page: ReplayStoryPage): Int =
        if (page == ReplayStoryPage.SUMMARY) pureWhite else wrappedOnSolidByPage[page] ?: pureWhite

    private data class WrappedKineticWord(
        val text: String,
        val x: Float,
        val lineIndex: Int,
        val wordIndex: Int,
    )

    private data class WrappedKineticLayout(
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

    private fun drawKineticTitle(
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

    private val wrappedIntroTitleLayout: WrappedKineticLayout by lazy {
        val introTitleRes = when (summary.period) {
            ReplayPeriod.THIS_MONTH -> R.string.replay_intro_monthly_title
            ReplayPeriod.THIS_YEAR -> R.string.replay_intro_yearly_title
            ReplayPeriod.ALL_TIME -> R.string.replay_intro_all_time_title
            else -> R.string.replay2_intro
        }
        buildWrappedKineticLayout(tr(introTitleRes), preferredSize = 36f, maxWidth = 316f, centerAlign = true)
    }

    private val wrappedMinutesTitleLayout: WrappedKineticLayout by lazy {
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
            chapterPalette(page).accent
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
    ) {
        layerAlpha = 1f
        type.alphaScale = 1f
        val time = if (motion) elapsedMs.coerceAtLeast(0L) else 2_400L
        val baseAccent = if (page == ReplayStoryPage.SUMMARY) summaryTheme.accent else accentColor(page)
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

        val incomingBg = wrappedChapterBg(page, summaryTheme)
        val ink = wrappedOnSolid(page)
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
        drawAuraBackdrop(canvas, page, time, motion, beatWave, summaryTheme, if (isWiping) null else transition)
        if (motion) {
            drawLiquidGlassLightWave(canvas, time, accent)
        }

        val body = canvas.save()
        canvas.clipRect(0f, ReplayDesign.BODY_TOP, ReplayDesign.LOGICAL_WIDTH, ReplayDesign.BODY_BOTTOM)
        when (page) {
            ReplayStoryPage.INTRO -> drawIntro(canvas, time, accent, ink)
            ReplayStoryPage.MINUTES -> drawMinutes(canvas, time, accent, ink)
            ReplayStoryPage.ARTISTS -> drawArtists(canvas, time, accent, ink, incomingBg)
            ReplayStoryPage.SONGS -> drawSongs(canvas, time, accent, beatWave, track, audioPositionMs, ink, incomingBg)
            ReplayStoryPage.ALBUMS -> drawAlbums(canvas, time, motion, visible, accent, ink)
            ReplayStoryPage.GENRES -> drawGenres(canvas, time, accent, ink)
            ReplayStoryPage.ANNUAL_MOMENTS -> drawEvolution(canvas, time, accent, beatWave, ink)
            ReplayStoryPage.AI_PERSONALITY -> drawAiPersonality(canvas, time, motion, accent, beatWave, ink)
            ReplayStoryPage.DISCOVERIES -> drawDiscoveries(canvas, time, accent, ink, incomingBg)
            ReplayStoryPage.SUMMARY -> drawSummary(canvas, time, summaryTheme)
            else -> drawEvolution(canvas, time, accent, beatWave, ink)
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
        ReplayStoryPage.ARTISTS -> RectF(94f, 126f, 266f, 298f)
        ReplayStoryPage.SONGS -> RectF(36f, 164f, 126f, 254f)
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

    private val introCollageRows: List<ReplayRow> by lazy {
        (songs + artists).distinctBy { it.artworkUrl ?: it.key }.take(3)
    }

    private val cadenceSeries: List<Pair<String, Float>> by lazy {
        val locale = context.resources.configuration.locales[0]
        val months = summary.annual?.months.orEmpty()
        when {
            months.size > 12 -> {
                val byYear = months.groupBy { it.month.year }
                    .toSortedMap()
                    .map { (yr, list) -> yr.toString() to list.sumOf { it.milliseconds }.toFloat() }
                if (byYear.size >= 2) {
                    byYear
                } else {
                    months.takeLast(12).map {
                        val lbl = it.month.format(java.time.format.DateTimeFormatter.ofPattern("MMMMM", locale)).uppercase(locale)
                        lbl to it.milliseconds.toFloat()
                    }
                }
            }
            months.size >= 3 -> months.map {
                val lbl = it.month.format(java.time.format.DateTimeFormatter.ofPattern("MMMMM", locale)).uppercase(locale)
                lbl to it.milliseconds.toFloat()
            }
            else -> summary.hourOfDay.chunked(3).mapIndexed { idx, chunk -> "${idx * 3}h" to chunk.sum().toFloat() }
        }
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

    private fun drawIntro(c: Canvas, time: Long, accent: Int, ink: Int = pureWhite) {
        val cardFill = withAlpha(ink, 0x1F)
        val cardBorder = withAlpha(ink, 0x38)
        drawWrappedDecoration(
            c = c,
            time = time,
            ink = ink,
            starCx = 308f,
            starCy = 112f,
            starRadius = 30f,
            circleCx = 46f,
            circleCy = 354f,
            circleRadius = 42f,
        )

        val listenerTag = if (holder.isNotBlank()) holder.uppercase() else tr(R.string.replay_brand_title).uppercase()
        enterPop(c, time, 0) { layer ->
            val kp = type.label(9.5f, ink, 0.14f).apply { textAlign = Paint.Align.CENTER }
            val w = (kp.measureText(listenerTag) + 30f).coerceIn(116f, 300f)
            val bx = (360f - w) / 2f
            glassRect(layer, bx, 68f, bx + w, 92f, ReplayDesign.RADIUS_PILL, cardFill, cardBorder)
            layer.drawText(ellipsised(listenerTag, kp, w - 22f), 180f, 83.5f, kp)
        }

        // Massive editorial period header (Apple Music Replay hero scale)
        enter(c, time, ReplayMotionMath.STAGGER_MS) { layer ->
            val heroSize = when {
                periodUpper.length <= 5 -> 68f
                periodUpper.length <= 10 -> 44f
                else -> 32f
            }
            val heroPaint = type.heading(heroSize, ink).apply {
                textAlign = Paint.Align.CENTER
                fontFeatureSettings = "tnum"
            }
            val fitted = ellipsised(periodUpper, heroPaint, 320f)
            val heroY = if (periodUpper.length <= 5) 156f else 142f
            layer.drawText(fitted, 180f, heroY, heroPaint)
        }

        // Rising collage of covers — rises calmly from below into upper-center hero position
        val collageTop = if (periodUpper.length <= 5) 178f else 166f
        val collageRows = introCollageRows
        if (collageRows.isNotEmpty()) {
            // Draw side covers first, then #1 lead cover centered in front
            val slots = arrayOf(
                floatArrayOf(34f, 26f, -9f, 104f, 120f),
                floatArrayOf(222f, 28f, 9f, 104f, 190f),
                floatArrayOf(110f, 0f, 0f, 140f, 240f),
            )
            val ordered = when (collageRows.size) {
                1 -> listOf(2 to collageRows[0])
                2 -> listOf(0 to collageRows[1], 2 to collageRows[0])
                else -> listOf(0 to collageRows[1], 1 to collageRows[2], 2 to collageRows[0])
            }
            for ((slotIdx, row) in ordered) {
                val cfg = slots[slotIdx]
                val delay = cfg[4].toInt()
                val riseP = easeOutCubic(time, delay, ReplayMotionMath.EMPHASIS_MS)
                if (riseP > 0.001f) {
                    val riseOffset = (1f - riseP) * 28f
                    animatedPosterCover(
                        c = c,
                        url = row.artworkUrl,
                        fallback = row.title,
                        x = cfg[0],
                        y = collageTop + cfg[1] + riseOffset,
                        size = cfg[3],
                        rotation = cfg[2],
                        time = time,
                        delay = delay,
                        borderColor = if (slotIdx == 2) withAlpha(accent, 0x99) else withAlpha(pureWhite, 0x48),
                    )
                }
            }
        }

        val introSubtitleRes = when (summary.period) {
            ReplayPeriod.THIS_MONTH -> R.string.replay_intro_monthly_subtitle
            ReplayPeriod.THIS_YEAR -> R.string.replay_intro_yearly_subtitle
            ReplayPeriod.ALL_TIME -> R.string.replay_intro_all_time_subtitle
            else -> R.string.replay2_intro_subtitle
        }

        drawKineticTitle(c, wrappedIntroTitleLayout, baseY = 392f, time = time, color = ink)

        enter(c, time, 420) { layer ->
            glassRect(
                layer,
                22f,
                468f,
                338f,
                538f,
                ReplayDesign.RADIUS_CARD_SM,
                cardFill,
                cardBorder,
            )
            wrapped(layer, tr(introSubtitleRes), 38f, 496f, 12f, withAlpha(ink, 0xDF), false, 284f, 2)
        }
    }

    // ── 02 · Minutes: Rolling Odometer + Equivalence + Mini Cadence Bars ────

    private fun drawMinutes(c: Canvas, time: Long, @Suppress("UNUSED_PARAMETER") accent: Int, ink: Int = pureWhite) {
        val cardFill = withAlpha(ink, 0x1F)
        val cardBorder = withAlpha(ink, 0x38)
        drawWrappedDecoration(
            c = c,
            time = time,
            ink = ink,
            starCx = 312f,
            starCy = 98f,
            starRadius = 26f,
            circleCx = 36f,
            circleCy = 526f,
            circleRadius = 38f,
        )

        enter(c, time, 0) { layer ->
            eyebrow(layer, tr(R.string.replay_activity_kicker) + " · " + periodUpper, 22f, 76f, withAlpha(ink, 0xC8))
        }
        drawKineticTitle(c, wrappedMinutesTitleLayout, baseY = 108f, time = time, color = ink)

        val countProgress = ReplayMotionMath.counterProgress(
            elapsedMs = time,
            delayMs = ReplayMotionMath.MINUTES_COUNTER_DELAY_MS,
            durationMs = ReplayMotionMath.MINUTES_COUNTER_DURATION_MS,
        )

        enterPop(c, time, ReplayMotionMath.STAGGER_MS) { layer ->
            glassRect(
                layer,
                22f,
                164f,
                338f,
                326f,
                ReplayDesign.RADIUS_CARD_MD,
                cardFill,
                cardBorder,
            )
            eyebrow(layer, tr(R.string.minutes_listened), 38f, 190f, withAlpha(ink, 0xC8))

            val equivText = formatDurationEquivalent(context, summary.totalMs)
            val odoBaseline = if (equivText != null) 258f else 270f
            drawOdometerNumber(
                c = layer,
                targetValue = summary.minutes,
                progress = countProgress,
                x = 38f,
                baselineY = odoBaseline,
                maxWidth = 284f,
                color = ink,
            )
            if (equivText != null) {
                text(layer, equivText, 38f, 288f, 13f, withAlpha(ink, 0xDF), true, 284f)
            }
            val peakText = summary.peakHour?.let {
                context.getString(R.string.listen_most_around, formatHour(context, it))
            } ?: periodUpper
            text(layer, peakText, 38f, 311f, 11f, ink, true, 284f)
        }

        // 3 compact stat tiles synced to the same counter curve
        val playsShown = ReplayMotionMath.counterValue(
            summary.totalPlays.toLong(),
            time,
            ReplayMotionMath.MINUTES_COUNTER_DELAY_MS,
            ReplayMotionMath.MINUTES_COUNTER_DURATION_MS,
        )
        val songsShown = ReplayMotionMath.counterValue(
            summary.distinctSongs.toLong(),
            time,
            ReplayMotionMath.MINUTES_COUNTER_DELAY_MS,
            ReplayMotionMath.MINUTES_COUNTER_DURATION_MS,
        )
        val artistsShown = ReplayMotionMath.counterValue(
            summary.distinctArtists.toLong(),
            time,
            ReplayMotionMath.MINUTES_COUNTER_DELAY_MS,
            ReplayMotionMath.MINUTES_COUNTER_DURATION_MS,
        )
        val tileW = 98f
        drawStatTile(c, time, 220, 22f, 342f, tileW, grouped(playsShown), tr(R.string.replay_stat_plays), ink, cardFill, cardBorder)
        drawStatTile(c, time, 300, 22f + tileW + 11f, 342f, tileW, grouped(songsShown), tr(R.string.songs), ink, cardFill, cardBorder)
        drawStatTile(c, time, 380, 22f + 2f * (tileW + 11f), 342f, tileW, grouped(artistsShown), tr(R.string.artists), ink, cardFill, cardBorder)

        // Mini monthly / hourly cadence sparkline card at bottom
        enter(c, time, 340) { layer ->
            glassRect(
                layer,
                22f,
                428f,
                338f,
                544f,
                ReplayDesign.RADIUS_CARD_SM,
                cardFill,
                cardBorder,
            )
            eyebrow(layer, periodUpper, 36f, 450f, withAlpha(ink, 0xBF))
            drawCompactCadenceBars(layer, time, ink, left = 36f, right = 324f, bottom = 520f, maxH = 54f, ink = ink)
        }
    }

    private fun drawStatTile(
        c: Canvas,
        time: Long,
        delay: Int,
        x: Float,
        y: Float,
        w: Float,
        valueText: String,
        labelText: String,
        valueColor: Int,
        cardFill: Int = withAlpha(pureWhite, 0x18),
        cardBorder: Int = withAlpha(pureWhite, 0x32),
    ) {
        enter(c, time, delay) { layer ->
            glassRect(layer, x, y, x + w, y + 72f, 18f, cardFill, cardBorder)
            text(layer, valueText, x + 12f, y + 36f, 20f, valueColor, true, w - 24f)
            text(layer, labelText.uppercase(), x + 12f, y + 58f, 8.5f, withAlpha(valueColor, 0xBF), true, w - 24f)
        }
    }

    /**
     * Draws a crisp rolling odometer counter where each numeric wheel smoothly rolls vertically
     * within a clipped slot band while thousands separators remain rock-steady.
     */
    private fun drawOdometerNumber(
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

    private fun drawCompactCadenceBars(
        c: Canvas,
        time: Long,
        accent: Int,
        left: Float,
        right: Float,
        bottom: Float,
        maxH: Float,
        ink: Int = pureWhite,
    ) {
        val series = cadenceSeries
        if (series.isEmpty() || series.all { it.second <= 0f }) return
        val maxVal = series.maxOfOrNull { it.second }?.coerceAtLeast(1f) ?: 1f
        val peakIdx = series.indices.maxByOrNull { series[it].second } ?: 0
        val count = series.size.coerceAtLeast(1)
        val gap = 4f
        val barW = ((right - left) - gap * (count - 1)) / count
        for (idx in series.indices) {
            val (lbl, v) = series[idx]
            val x = left + idx * (barW + gap)
            val norm = (v / maxVal).coerceIn(0.14f, 1f)
            val grow = easeOutCubic(time, 380 + idx * 35, 560)
            val isPeak = idx == peakIdx
            val h = maxH * norm * grow
            rect(c, x, bottom - h, x + barW, bottom, 3.5f, if (isPeak) accent else withAlpha(ink, 0x4E))
            val lp = type.label(7.5f, if (isPeak) ink else withAlpha(ink, 0xA8), 0.04f).apply {
                textAlign = Paint.Align.CENTER
            }
            c.drawText(lbl, x + barW / 2f, bottom + 13f, lp)
        }
    }

    // ── 03 · Artists: Apple Full-Height Portrait + Spotify 5-Card Fanned Deck ─

    private fun drawArtists(
        c: Canvas,
        time: Long,
        accent: Int,
        ink: Int = pureWhite,
        solidBg: Int = obsidian,
    ) {
        val lead = artists.firstOrNull() ?: return
        val cardFill = withAlpha(ink, 0x1F)
        val cardBorder = withAlpha(ink, 0x38)

        // Atmospheric softened artist portrait behind the card deck
        val portraitReveal = easeOutCubic(time, 0, ReplayMotionMath.EMPHASIS_MS)
        lead.artworkUrl?.let { url ->
            artwork[url]?.let { bmp ->
                if (!bmp.isRecycled && portraitReveal > 0.01f) {
                    val saved = c.save()
                    c.clipRect(0f, ReplayDesign.BODY_TOP, ReplayDesign.LOGICAL_WIDTH, 452f)
                    val targetW = ReplayDesign.LOGICAL_WIDTH * 1.12f
                    val scale = maxOf(targetW / bmp.width.toFloat(), 410f / bmp.height.toFloat())
                    val drawW = bmp.width * scale
                    val drawH = bmp.height * scale
                    val dx = (ReplayDesign.LOGICAL_WIDTH - drawW) / 2f
                    val dy = ReplayDesign.BODY_TOP - (drawH - 396f) * 0.25f
                    reusableRect.set(dx, dy, dx + drawW, dy + drawH)
                    reusableBitmapPaint.alpha = (portraitReveal * 48f).toInt().coerceIn(0, 255)
                    c.drawBitmap(bmp, null, reusableRect, reusableBitmapPaint)
                    reusableBitmapPaint.alpha = 255
                    c.restoreToCount(saved)
                }
            }
        }

        enterPop(c, time, 0) { layer ->
            val kickerRes = if (summary.period == ReplayPeriod.THIS_YEAR) {
                R.string.replay_top_artist_kicker
            } else {
                R.string.replay_top_artist_period_kicker
            }
            val kicker = tr(kickerRes).uppercase()
            val kp = type.label(9.5f, ink, 0.12f).apply { textAlign = Paint.Align.CENTER }
            val w = (kp.measureText(kicker) + 28f).coerceIn(108f, 268f)
            val bx = (360f - w) / 2f
            glassRect(layer, bx, 68f, bx + w, 92f, ReplayDesign.RADIUS_PILL, cardFill, cardBorder)
            layer.drawText(ellipsised(kicker, kp, w - 20f), 180f, 83.5f, kp)
        }

        // Countdown #5 -> #1 fanned deck preserving Z-order; #1 drawn last at scale 1.08
        val deck = artists.take(5)
        val count = deck.size
        val deckConfigs = arrayOf(
            // rankIndex -> [dx, dy, angleDeg, targetScale]
            floatArrayOf(0f, 0f, 0f, 1.08f),       // #1 front hero
            floatArrayOf(58f, 14f, 11f, 0.86f),    // #2 mid right
            floatArrayOf(-58f, 14f, -11f, 0.86f),  // #3 mid left
            floatArrayOf(96f, 28f, 19f, 0.76f),    // #4 far right
            floatArrayOf(-96f, 28f, -19f, 0.76f),  // #5 far left
        )
        val cardW = 192f
        val cardH = 262f
        val baseLeft = (ReplayDesign.LOGICAL_WIDTH - cardW) / 2f
        val baseTop = 116f

        for (r in count downTo 1) {
            val rankIdx = r - 1
            val i = count - r
            val row = deck[rankIdx]
            val cfg = deckConfigs[rankIdx]
            val p = ReplayMotionMath.staggerProgress(time, i, baseDelayMs = 100, stepMs = 320, durationMs = 480)
            if (p <= 0.001f) continue
            val isHero = r == 1
            val cardAlpha = p * if (isHero) 1f else 0.94f
            val tx = cfg[0] * p
            val ty = cfg[1] * p + (1f - p) * 28f
            val angle = cfg[2] * p
            val sc = if (isHero) {
                ReplayMotionMath.lerp(0.90f, 1.08f, p)
            } else {
                cfg[3] * (0.90f + 0.10f * p)
            }

            withLayerAlpha(cardAlpha) {
                val saved = c.save()
                val pivotX = baseLeft + cardW / 2f + tx
                val pivotY = baseTop + cardH / 2f + ty
                c.translate(tx, ty)
                if (angle != 0f) c.rotate(angle, pivotX - tx, pivotY - ty)
                if (sc != 1f) c.scale(sc, sc, pivotX - tx, pivotY - ty)

                drawArtistDeckCard(
                    c = c,
                    row = row,
                    rank = r,
                    isHero = isHero,
                    x = baseLeft,
                    y = baseTop,
                    w = cardW,
                    h = cardH,
                    accent = accent,
                    ink = ink,
                    solidBg = solidBg,
                )
                c.restoreToCount(saved)
            }
        }

        // Runner-up list (#2..#5) synced to the same #5 -> #1 countdown
        val runners = deck.drop(1)
        if (runners.isNotEmpty()) {
            val colW = 152f
            runners.forEachIndexed { idx, row ->
                val rank = idx + 2
                val countdownIdx = count - rank
                val p = ReplayMotionMath.staggerProgress(time, countdownIdx, baseDelayMs = 100, stepMs = 320, durationMs = 480)
                if (p > 0.001f) {
                    val col = idx % 2
                    val rowIdx = idx / 2
                    val rx = 22f + col * (colW + 12f)
                    val ry = 416f + rowIdx * 62f
                    withLayerAlpha(p) {
                        glassRect(c, rx, ry, rx + colW, ry + 52f, 16f, cardFill, cardBorder)
                        cover(c, row.artworkUrl, row.title, rx + 8f, ry + 8f, 36f)
                        text(c, "#$rank ${row.title}", rx + 50f, ry + 24f, 11f, ink, true, colW - 58f)
                        text(c, formatListening(context, row.ms), rx + 50f, ry + 40f, 9.5f, withAlpha(ink, 0xBF), false, colW - 58f)
                    }
                }
            }
        }
    }

    private fun drawArtistDeckCard(
        c: Canvas,
        row: ReplayRow,
        rank: Int,
        isHero: Boolean,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        accent: Int,
        ink: Int = pureWhite,
        solidBg: Int = obsidian,
    ) {
        val radius = ReplayDesign.RADIUS_CARD_MD
        val fill = if (isHero) withAlpha(obsidian, 0xCC) else withAlpha(obsidian, 0xB8)
        val border = if (isHero) withAlpha(accent, 0xAA) else withAlpha(pureWhite, 0x3A)
        glassRect(c, x, y, x + w, y + h, radius, fill, border)

        // Portrait artwork filling upper portion of card
        val artMargin = 10f
        val artSize = w - artMargin * 2f
        cover(c, row.artworkUrl, row.title, x + artMargin, y + artMargin, artSize)

        // Smooth bottom gradient scrim inside card for guaranteed text contrast
        val scrimTop = y + artMargin + artSize * 0.52f
        val scrimH = (y + h) - scrimTop
        cardFooterMatrix.setScale(1f, scrimH)
        cardFooterMatrix.postTranslate(x, scrimTop)
        cardFooterScrimPaint.shader?.setLocalMatrix(cardFooterMatrix)
        cardFooterScrimPaint.alpha = (255f * layerAlpha).toInt().coerceIn(0, 255)
        reusableRect.set(x + 1f, scrimTop, x + w - 1f, y + h - 1f)
        c.drawRoundRect(reusableRect, radius - 2f, radius - 2f, cardFooterScrimPaint)

        // Rank badge top-left inside card (#1 chip uses onSolid bg + solidBg text)
        val badgeText = "#$rank"
        val bp = type.label(10f, if (isHero) solidBg else pureWhite, 0.06f).apply { textAlign = Paint.Align.CENTER }
        val badgeW = 34f
        rect(
            c,
            x + 16f,
            y + 16f,
            x + 16f + badgeW,
            y + 36f,
            10f,
            if (isHero) ink else withAlpha(obsidian, 0xB8),
        )
        c.drawText(badgeText, x + 16f + badgeW / 2f, y + 29.5f, bp)

        // Artist name & listening minutes on card footer
        val nameY = y + h - 42f
        text(c, row.title, x + 14f, nameY, if (isHero) 17.5f else 14f, pureWhite, true, w - 28f)
        val listenTxt = formatListening(context, row.ms)
        val sharePct = if (isHero && summary.totalMs > 0L) {
            ((row.ms.toDouble() / summary.totalMs.toDouble()) * 100.0).roundToInt().coerceIn(1, 100)
        } else 0
        val meta = if (isHero && sharePct > 0) {
            val shareRes = if (summary.period == ReplayPeriod.THIS_YEAR) {
                R.string.replay_year_share_pct
            } else {
                R.string.replay_period_share_pct
            }
            "$listenTxt · ${context.getString(shareRes, sharePct)}"
        } else {
            listenTxt
        }
        text(c, meta, x + 14f, nameY + 20f, 10.5f, if (isHero) accent else withAlpha(pureWhite, 0xC4), true, w - 28f)
    }

    // ── 04 · Top 5 Songs: Beat-Pulsing #1 Hero + Live Audio Bar + Large Ranks ─

    private fun drawSongs(
        c: Canvas,
        time: Long,
        @Suppress("UNUSED_PARAMETER") accent: Int,
        beatWave: Float,
        track: ReplayTrack?,
        audioPositionMs: Long,
        ink: Int = pureWhite,
        solidBg: Int = obsidian,
    ) {
        val cardFill = withAlpha(ink, 0x1F)
        val cardBorder = withAlpha(ink, 0x38)

        enter(c, time, 0) { layer ->
            eyebrow(layer, tr(R.string.replay_top_songs_kicker) + " · " + periodUpper, 22f, 76f, withAlpha(ink, 0xC8))
        }
        drawKineticTitle(c, wrappedSongsTitleLayout, baseY = 108f, time = time, color = ink)

        val count = minOf(5, songs.size)
        val maxMs = (songs.firstOrNull()?.ms ?: 1L).coerceAtLeast(1L)

        // Draw #5 -> #2 first so #1 renders on top during its countdown reveal
        for (r in count downTo 2) {
            val row = songs[r - 1]
            val idx = r - 2
            val i = count - r
            val p = ReplayMotionMath.staggerProgress(time, i, baseDelayMs = 100, stepMs = 320, durationMs = 480)
            if (p <= 0.001f) continue
            withLayerAlpha(p) {
                val y = 282f + idx * 67f
                val cardH = 59f
                glassRect(c, 22f, y, 338f, y + cardH, 18f, cardFill, cardBorder)

                val rankPaint = type.heading(22f, ink).apply {
                    textAlign = Paint.Align.CENTER
                    fontFeatureSettings = "tnum"
                }
                c.drawText(r.toString(), 40f, y + 37f, rankPaint)

                val artSize = 42f
                cover(c, row.artworkUrl, row.title, 60f, y + (cardH - artSize) / 2f, artSize)

                val textX = 112f
                val maxTextW = 324f - textX
                text(c, row.title, textX, y + 23f, 12.5f, ink, true, maxTextW)
                val meta = listOfNotNull(
                    row.subtitle,
                    context.replayCount(row.plays, R.plurals.replay_play_count),
                ).joinToString(" · ")
                text(c, meta, textX, y + 39f, 9.8f, withAlpha(ink, 0xBF), false, maxTextW)

                val barY = y + cardH - 11f
                rect(c, textX, barY, 324f, barY + 3.5f, 2f, withAlpha(ink, 0x24))
                val fraction = (row.ms.toDouble() / maxMs.toDouble()).toFloat().coerceIn(0.14f, 1f)
                val fillW = (324f - textX) * fraction * p
                rect(c, textX, barY, textX + fillW, barY + 3.5f, 2f, ink)
            }
        }

        // #1 drawn last at scale 1.08 with chip bg = onSolid, text = solidBg
        val lead = songs.firstOrNull()
        if (lead != null && count >= 1) {
            val heroIdx = count - 1
            val p = ReplayMotionMath.staggerProgress(time, heroIdx, baseDelayMs = 100, stepMs = 320, durationMs = 480)
            if (p > 0.001f) {
                val left = 28f
                val right = 332f
                val y = 156f
                val cardH = 116f
                val scale = ReplayMotionMath.lerp(0.92f, 1.08f, p)
                withLayerAlpha(p) {
                    val saved = c.save()
                    c.scale(scale, scale, (left + right) * 0.5f, y + cardH * 0.5f)
                    glassRect(
                        c,
                        left,
                        y,
                        right,
                        y + cardH,
                        ReplayDesign.RADIUS_CARD_MD,
                        cardFill,
                        withAlpha(ink, 0x58),
                    )

                    val artSize = 86f
                    val artX = left + 12f
                    val artY = y + (cardH - artSize) / 2f
                    val beatScale = 1f + beatWave * 0.045f
                    val artSaved = c.save()
                    if (beatScale != 1f) {
                        c.scale(beatScale, beatScale, artX + artSize / 2f, artY + artSize / 2f)
                    }
                    cover(c, lead.artworkUrl, lead.title, artX, artY, artSize)
                    reusableCoverBorderPaint.color = faded(withAlpha(ink, 0x66))
                    reusableRect.set(artX, artY, artX + artSize, artY + artSize)
                    c.drawRoundRect(reusableRect, artSize * 0.12f, artSize * 0.12f, reusableCoverBorderPaint)
                    c.restoreToCount(artSaved)

                    val textX = artX + artSize + 12f
                    val barRight = right - 14f
                    val maxTextW = barRight - textX
                    rect(c, textX, y + 14f, textX + 34f, y + 32f, 9f, ink)
                    val badgeP = type.label(9.5f, solidBg, 0.06f).apply { textAlign = Paint.Align.CENTER }
                    c.drawText("#1", textX + 17f, y + 26.5f, badgeP)

                    val playsText = context.replayCount(lead.plays, R.plurals.replay_play_count)
                    text(c, playsText, textX + 42f, y + 26.5f, 10f, withAlpha(ink, 0xDF), true, maxTextW - 42f)

                    text(c, lead.title, textX, y + 54f, 16f, ink, true, maxTextW)
                    lead.subtitle?.let { artistName ->
                        text(c, artistName, textX, y + 73f, 11.5f, withAlpha(ink, 0xDF), false, maxTextW)
                    }

                    val barY = y + cardH - 20f
                    val barW = barRight - textX
                    rect(c, textX, barY, barRight, barY + 5f, 2.5f, withAlpha(ink, 0x2A))
                    val audioFrac = if (audioPositionMs >= 0L) {
                        val startOffset = track?.startMs?.coerceAtLeast(0L) ?: 0L
                        val previewElapsed = if (audioPositionMs >= startOffset) {
                            audioPositionMs - startOffset
                        } else {
                            audioPositionMs
                        }
                        (previewElapsed.toFloat() / REPLAY_PREVIEW_WINDOW_MS.toFloat()).coerceIn(0.06f, 1f)
                    } else {
                        easeOutCubic(time, 220, 740).coerceIn(0.08f, 1f)
                    }
                    val fillW = barW * audioFrac
                    rect(c, textX, barY, textX + fillW, barY + 5f, 2.5f, ink)
                    if (fillW > 4f) {
                        reusableDotPaint.color = faded(ink)
                        c.drawCircle(textX + fillW, barY + 2.5f, 3.8f + 1.4f * beatWave, reusableDotPaint)
                    }
                    c.restoreToCount(saved)
                }
            }
        }
    }

    // ── 05 · Albums: Spotify Vinyl Crate (Stacked Sleeves + Sliding Disc) ───

    private fun drawAlbums(c: Canvas, time: Long, motion: Boolean, visible: Boolean, accent: Int, ink: Int = pureWhite) {
        val cardFill = withAlpha(ink, 0x1F)
        val cardBorder = withAlpha(ink, 0x38)
        enterPop(c, time, 0) { layer ->
            val kicker = tr(R.string.replay_album_number_one).uppercase()
            val kp = type.label(9.5f, ink, 0.12f)
            val w = (kp.measureText(kicker) + 26f).coerceIn(104f, 240f)
            glassRect(layer, 22f, 68f, 22f + w, 92f, ReplayDesign.RADIUS_PILL, cardFill, cardBorder)
            text(layer, kicker, 35f, 83.5f, 9.5f, ink, true, w - 26f)
        }

        val lead = albums.firstOrNull() ?: return
        enter(c, time, ReplayMotionMath.STAGGER_MS) { layer ->
            titleColored(layer, lead.title, 22f, 122f, 25f, 2, ink, maxWidth = 316f)
            lead.subtitle?.let { sub ->
                text(layer, sub, 22f, 166f, 12.5f, withAlpha(ink, 0xC8), true, 316f)
            }
        }

        // Stacked vinyl sleeves in gentle receding perspective (#4 -> #3 -> #2 behind #1)
        val crateReveal = easeOutCubic(time, 80, ReplayMotionMath.EMPHASIS_MS)
        val stackedSleeves = albums.drop(1).take(3)
        for (stackIdx in stackedSleeves.lastIndex downTo 0) {
            val sleeve = stackedSleeves[stackIdx]
            val depth = stackIdx + 1 // 1 = directly behind #1, 3 = furthest back
            val sleeveSize = 166f - depth * 12f
            val sleeveX = 48f + depth * 12f
            val sleeveY = 204f - depth * 13f * crateReveal
            val dimAlpha = (1f - depth * 0.22f) * crateReveal
            withLayerAlpha(dimAlpha) {
                reusableRect.set(sleeveX, sleeveY + 3f, sleeveX + sleeveSize, sleeveY + sleeveSize + 4f)
                reusableShadowPaint.color = faded(withAlpha(obsidian, 0x7A))
                c.drawRoundRect(reusableRect, 14f, 14f, reusableShadowPaint)
                cover(c, sleeve.artworkUrl, sleeve.title, sleeveX, sleeveY, sleeveSize)
                reusableCoverBorderPaint.color = faded(withAlpha(pureWhite, 0x36))
                reusableRect.set(sleeveX, sleeveY, sleeveX + sleeveSize, sleeveY + sleeveSize)
                c.drawRoundRect(reusableRect, 14f, 14f, reusableCoverBorderPaint)
            }
        }

        // Vinyl disc glides out to the right as #1 sleeve settles; spins slowly ONLY when motion && visible
        val vinylReveal = easeOutCubic(time, 140, 640)
        withLayerAlpha(vinylReveal) {
            val vinylCx = 164f + vinylReveal * 78f
            val vinylCy = 290f
            val vinylR = 76f
            val saved = c.save()
            val spin = if (motion && visible) (time / 38f) % 360f else 28f
            c.rotate(spin, vinylCx, vinylCy)

            reusableVinylPaint.style = Paint.Style.FILL
            reusableVinylPaint.color = faded(0xF010121C.toInt())
            c.drawCircle(vinylCx, vinylCy, vinylR, reusableVinylPaint)

            // Grooves
            reusableVinylPaint.style = Paint.Style.STROKE
            reusableVinylPaint.strokeWidth = 1.1f
            reusableVinylPaint.color = faded(withAlpha(pureWhite, 0x24))
            c.drawCircle(vinylCx, vinylCy, vinylR * 0.86f, reusableVinylPaint)
            c.drawCircle(vinylCx, vinylCy, vinylR * 0.72f, reusableVinylPaint)
            c.drawCircle(vinylCx, vinylCy, vinylR * 0.58f, reusableVinylPaint)
            // Subtle specular groove highlight arc so rotation reads cleanly
            reusableVinylPaint.color = faded(withAlpha(pureWhite, 0x42))
            reusableVinylPaint.strokeWidth = 1.8f
            reusableOval.set(vinylCx - vinylR * 0.78f, vinylCy - vinylR * 0.78f, vinylCx + vinylR * 0.78f, vinylCy + vinylR * 0.78f)
            c.drawArc(reusableOval, -38f, 52f, false, reusableVinylPaint)
            c.drawArc(reusableOval, 142f, 52f, false, reusableVinylPaint)

            // Center label & spindle hole
            reusableVinylPaint.style = Paint.Style.FILL
            reusableVinylPaint.color = faded(accent)
            c.drawCircle(vinylCx, vinylCy, 24f, reusableVinylPaint)
            reusableVinylPaint.color = faded(withAlpha(pureWhite, 0x44))
            c.drawCircle(vinylCx, vinylCy, 14f, reusableVinylPaint)
            reusableVinylPaint.color = faded(obsidian)
            c.drawCircle(vinylCx, vinylCy, 5.5f, reusableVinylPaint)
            c.restoreToCount(saved)
        }

        // #1 front sleeve slides subtly left to frame the emerging record
        val sleeveSlideX = 48f - vinylReveal * 12f
        animatedPosterCover(
            c = c,
            url = lead.artworkUrl,
            fallback = lead.title,
            x = sleeveSlideX,
            y = 204f,
            size = 172f,
            rotation = 0f,
            time = time,
            delay = 110,
            borderColor = withAlpha(accent, 0x8A),
        )

        // Dual Liquid Glass stat cards
        enter(c, time, 260) { layer ->
            glassRect(layer, 22f, 404f, 174f, 490f, ReplayDesign.RADIUS_CARD_SM, cardFill, cardBorder)
            val albumDuration = if (lead.ms >= 60L * 60_000L) {
                formatListening(context, lead.ms)
            } else {
                formatMinutes(lead.ms)
            }
            val albumCaption = if (lead.ms >= 60L * 60_000L) {
                "${formatMinutes(lead.ms)} ${tr(R.string.minutes)}".uppercase()
            } else {
                tr(R.string.minutes_listened).uppercase()
            }
            text(layer, albumDuration, 36f, 444f, 22f, ink, true, 124f)
            wrapped(layer, albumCaption, 36f, 464f, 8.8f, withAlpha(ink, 0xC4), true, 124f, 2)
        }
        enter(c, time, 340) { layer ->
            glassRect(layer, 186f, 404f, 338f, 490f, ReplayDesign.RADIUS_CARD_SM, cardFill, cardBorder)
            text(layer, grouped(summary.distinctAlbums.toLong()), 200f, 444f, 23f, ink, true, 124f)
            wrapped(layer, tr(R.string.different_albums).uppercase(), 200f, 464f, 8.8f, withAlpha(ink, 0xC4), true, 124f, 2)
        }

        // Secondary albums shelf preview (#2, #3)
        if (stackedSleeves.isNotEmpty()) {
            enter(c, time, 400) { layer ->
                val summaryLine = stackedSleeves.take(2)
                    .mapIndexed { idx, row -> "#${idx + 2} ${row.title}" }
                    .joinToString("  ·  ")
                glassRect(layer, 22f, 502f, 338f, 544f, 16f, cardFill, cardBorder)
                text(layer, summaryLine, 36f, 527f, 11f, ink, true, 288f)
            }
        }
    }

    // ── 06 · Genres: Proportional Sonic Shapes + Animated Percentages ───────

    private val genreShares: List<Pair<String, Int>> by lazy {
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

    private fun drawGenres(c: Canvas, time: Long, accent: Int, ink: Int = pureWhite) {
        val cardFill = withAlpha(ink, 0x1F)
        val cardBorder = withAlpha(ink, 0x38)
        enter(c, time, 0) { layer ->
            eyebrow(layer, tr(R.string.replay_genres_kicker) + " · " + periodUpper, 22f, 82f, withAlpha(ink, 0xC8))
            titleColored(layer, tr(R.string.replay_genres_headline), 22f, 114f, 26f, 2, ink)
        }

        val shareList = genreShares.take(4)
        val palette = chapterPalette(ReplayStoryPage.GENRES)
        val shapeColors = intArrayOf(accent, palette.vibrant, roseGlass, emeraldGlass)

        // Proportional sonic cluster (top half): #1 large dominant shape + proportional satellites
        if (shareList.isNotEmpty()) {
            val maxPct = shareList.maxOf { it.second }.coerceAtLeast(1)
            val centers = arrayOf(
                floatArrayOf(114f, 228f, 64f),
                floatArrayOf(254f, 198f, 44f),
                floatArrayOf(270f, 280f, 36f),
                floatArrayOf(196f, 294f, 30f),
            )
            for (i in shareList.indices) {
                val (genreName, pct) = shareList[i]
                val cfg = centers[i]
                val animP = ReplayMotionMath.counterProgress(
                    elapsedMs = time,
                    delayMs = ReplayMotionMath.GENRES_COUNTER_DELAY_MS + i * 60,
                    durationMs = ReplayMotionMath.GENRES_COUNTER_DURATION_MS,
                )
                val shownPct = ReplayMotionMath.counterValue(
                    target = pct.toLong(),
                    elapsedMs = time,
                    delayMs = ReplayMotionMath.GENRES_COUNTER_DELAY_MS + i * 60,
                    durationMs = ReplayMotionMath.GENRES_COUNTER_DURATION_MS,
                )
                if (animP > 0.01f) {
                    val ratio = (pct.toFloat() / maxPct.toFloat()).coerceIn(0.45f, 1f)
                    val radius = (cfg[2] * (0.72f + 0.28f * ratio)) * (0.40f + 0.60f * animP)
                    val col = shapeColors[i % shapeColors.size]
                    withLayerAlpha(animP) {
                        reusableFillPaint.color = faded(withAlpha(ink, if (i == 0) 0x2B else 0x1F))
                        c.drawCircle(cfg[0], cfg[1], radius, reusableFillPaint)
                        reusableStrokePaint.color = faded(withAlpha(ink, 0x7A))
                        c.drawCircle(cfg[0], cfg[1], radius, reusableStrokePaint)

                        val pctP = type.heading(if (i == 0) 24f else 15f, ink).apply {
                            textAlign = Paint.Align.CENTER
                            fontFeatureSettings = "tnum"
                        }
                        c.drawText("$shownPct%", cfg[0], cfg[1] + (if (i == 0) 2f else 5f), pctP)
                        if (i == 0) {
                            val nameP = type.label(9f, withAlpha(ink, 0xE6), 0.08f).apply {
                                textAlign = Paint.Align.CENTER
                            }
                            c.drawText(ellipsised(genreName.uppercase(), nameP, radius * 1.65f), cfg[0], cfg[1] + 20f, nameP)
                        }
                    }
                }
            }
        }

        // Proportional horizontal breakdown rows (synced with counter haptics)
        shareList.forEachIndexed { i, (genreName, pct) ->
            val delay = ReplayMotionMath.GENRES_COUNTER_DELAY_MS + i * ReplayMotionMath.STAGGER_MS
            enterSlide(c, time, delay) { layer ->
                val y = 342f + i * 38f
                val animP = ReplayMotionMath.counterProgress(
                    elapsedMs = time,
                    delayMs = ReplayMotionMath.GENRES_COUNTER_DELAY_MS,
                    durationMs = ReplayMotionMath.GENRES_COUNTER_DURATION_MS,
                )
                val animatedPct = ReplayMotionMath.counterValue(
                    target = pct.toLong(),
                    elapsedMs = time,
                    delayMs = ReplayMotionMath.GENRES_COUNTER_DELAY_MS,
                    durationMs = ReplayMotionMath.GENRES_COUNTER_DURATION_MS,
                )
                val col = shapeColors[i % shapeColors.size]

                text(layer, "${i + 1}. $genreName", 22f, y + 13f, 12f, ink, true, 248f)
                val pctPaint = type.heading(13f, withAlpha(ink, 0xE2)).apply {
                    textAlign = Paint.Align.RIGHT
                    fontFeatureSettings = "tnum"
                }
                layer.drawText("$animatedPct%", 338f, y + 13f, pctPaint)

                rect(layer, 22f, y + 20f, 338f, y + 30f, 5f, withAlpha(ink, 0x22))
                val fillFrac = (pct / 100f * 1.85f).coerceIn(0.18f, 1f) * animP
                val fillRight = 22f + (316f * fillFrac).coerceAtLeast(16f)
                rect(layer, 22f, y + 20f, fillRight, y + 30f, 5f, if (i == 0) ink else col)
            }
        }

        enter(c, time, 440) { layer ->
            val topArtistName = artists.firstOrNull()?.title
            val caption = if (!topArtistName.isNullOrBlank()) {
                context.getString(R.string.replay_genre_driven_by, topArtistName)
            } else {
                tr(R.string.replay2_genres_count) + ": " + grouped(summary.genres.size.toLong())
            }
            glassRect(layer, 22f, 500f, 338f, 544f, 16f, cardFill, cardBorder)
            text(layer, caption, 36f, 526f, 12f, ink, true, 288f)
        }
    }

    // ── 07 · Annual Moments: Spotify-Style Receipt Ticket (Line-by-Line) ────

    private fun drawPerforatedDivider(c: Canvas, xStart: Float, xEnd: Float, y: Float, color: Int) {
        reusableLinePaint.color = faded(color)
        reusableLinePaint.strokeWidth = 1.1f
        var x = xStart
        val dash = 5f
        val gap = 4.5f
        while (x < xEnd) {
            val end = (x + dash).coerceAtMost(xEnd)
            c.drawLine(x, y, end, y, reusableLinePaint)
            x += dash + gap
        }
    }

    private fun drawEvolution(c: Canvas, time: Long, accent: Int, beatWave: Float, ink: Int = pureWhite) {
        enterPop(c, time, 0) { layer ->
            val kicker = tr(R.string.replay_evolution_kicker).uppercase()
            val kp = type.label(9.5f, ink, 0.12f)
            val w = (kp.measureText(kicker) + 26f).coerceIn(104f, 240f)
            glassRect(layer, 22f, 68f, 22f + w, 92f, ReplayDesign.RADIUS_PILL, withAlpha(ink, 0x1F), withAlpha(ink, 0x38))
            text(layer, kicker, 35f, 83.5f, 9.5f, ink, true, w - 26f)
        }

        enter(c, time, ReplayMotionMath.STAGGER_MS) { layer ->
            val topMonthName = summary.annual?.months?.maxByOrNull { it.milliseconds }?.month?.format(
                java.time.format.DateTimeFormatter.ofPattern("LLLL", context.resources.configuration.locales[0]),
            )
            val headline = if (!topMonthName.isNullOrBlank()) {
                context.getString(R.string.replay_evolution_peak_headline, topMonthName)
            } else {
                tr(R.string.replay2_moments_title)
            }
            titleColored(layer, headline, 22f, 122f, 23f, 2, ink)
        }

        // Translucent Receipt Card with header, perforated divider, staggered rows, and rhythm barcode
        enterPop(c, time, 120) { layer ->
            glassRect(
                layer,
                22f,
                168f,
                338f,
                544f,
                ReplayDesign.RADIUS_CARD_MD,
                withAlpha(obsidian, 0xB8),
                withAlpha(pureWhite, 0x3C),
            )

            // Receipt header
            val headerLeft = "AURELIS · $periodUpper"
            text(layer, headerLeft, 36f, 194f, 10f, accent, true, 190f)
            val countTag = grouped(summary.totalPlays.toLong()) + " " + tr(R.string.replay_stat_plays).uppercase()
            val rightP = type.label(9f, withAlpha(pureWhite, 0xAA), 0.06f).apply { textAlign = Paint.Align.RIGHT }
            layer.drawText(ellipsised(countTag, rightP, 110f), 324f, 194f, rightP)

            drawPerforatedDivider(layer, 34f, 326f, 206f, withAlpha(pureWhite, 0x2E))

            // Line-by-line receipt items
            val rows = moments.take(6)
            val rowSpacing = 36f
            rows.forEachIndexed { idx, (rowLabel, rowValue) ->
                val rowP = ReplayMotionMath.staggerProgress(
                    elapsedMs = time,
                    index = idx,
                    baseDelayMs = 180,
                    stepMs = ReplayMotionMath.STAGGER_MS,
                    durationMs = 460,
                )
                if (rowP > 0.004f) {
                    withLayerAlpha(rowP) {
                        val rowY = 232f + idx * rowSpacing
                        val idxStr = "0${idx + 1}"
                        text(layer, idxStr, 36f, rowY, 9.5f, accent, true, 20f)
                        text(layer, rowLabel.uppercase(), 58f, rowY, 9.5f, withAlpha(pureWhite, 0xB8), true, 124f)
                        val valPaint = type.heading(11.5f, pureWhite).apply {
                            textAlign = Paint.Align.RIGHT
                            fontFeatureSettings = "tnum"
                        }
                        layer.drawText(ellipsised(rowValue, valPaint, 134f), 324f, rowY, valPaint)
                        if (idx < rows.lastIndex) {
                            reusableLinePaint.color = faded(withAlpha(pureWhite, 0x16))
                            reusableLinePaint.strokeWidth = 0.8f
                            layer.drawLine(36f, rowY + 12f, 324f, rowY + 12f, reusableLinePaint)
                        }
                    }
                }
            }

            // Second perforated divider + rhythm barcode footer
            drawPerforatedDivider(layer, 34f, 326f, 444f, withAlpha(pureWhite, 0x2E))

            // Receipt total row
            text(layer, tr(R.string.minutes_listened).uppercase(), 36f, 468f, 9.5f, withAlpha(pureWhite, 0xAA), true, 156f)
            val totalVal = "${grouped(summary.minutes)} ${tr(R.string.minutes).uppercase()}"
            val totalP = type.heading(13f, accent).apply {
                textAlign = Paint.Align.RIGHT
                fontFeatureSettings = "tnum"
            }
            layer.drawText(ellipsised(totalVal, totalP, 140f), 324f, 468f, totalP)

            // Cadence rhythm barcode along bottom of receipt
            drawReceiptBarcode(layer, time, accent, beatWave, left = 36f, right = 324f, bottom = 528f, maxH = 44f)
        }
    }

    private fun drawReceiptBarcode(
        c: Canvas,
        time: Long,
        accent: Int,
        beatWave: Float,
        left: Float,
        right: Float,
        bottom: Float,
        maxH: Float,
    ) {
        val series = cadenceSeries
        if (series.isEmpty() || series.all { it.second <= 0f }) return
        val maxVal = series.maxOfOrNull { it.second }?.coerceAtLeast(1f) ?: 1f
        val peakIdx = series.indices.maxByOrNull { series[it].second } ?: 0
        val count = series.size.coerceAtLeast(1)
        val gap = 4.5f
        val barW = ((right - left) - gap * (count - 1)) / count
        for (idx in series.indices) {
            val (_, v) = series[idx]
            val x = left + idx * (barW + gap)
            val norm = (v / maxVal).coerceIn(0.16f, 1f)
            val grow = easeOutCubic(time, 360 + idx * 35, 520)
            val isPeak = idx == peakIdx
            val h = (maxH * norm * grow + if (isPeak) 3f * beatWave else 0f).coerceAtMost(maxH + 3f)
            rect(c, x, bottom - h, x + barW, bottom, 3f, if (isPeak) accent else withAlpha(pureWhite, 0x46))
        }
    }

    // ── 08 · AI Personality: Audio Twin Archetype Card (Zero-Alloc) ─────────

    private fun drawAiPersonality(c: Canvas, time: Long, motion: Boolean, accent: Int, beatWave: Float, ink: Int = pureWhite) {
        val cx = 180f
        val cy = 188f
        val cardFill = withAlpha(ink, 0x1F)
        val cardBorder = withAlpha(ink, 0x38)

        enterPop(c, time, 0) { layer ->
            val badgeText = "✦  " + tr(R.string.replay_ai_badge).uppercase()
            val bp = type.label(9.5f, ink, 0.10f).apply { textAlign = Paint.Align.CENTER }
            val w = (bp.measureText(badgeText) + 34f).coerceIn(160f, 276f)
            val bx = (360f - w) / 2f
            glassRect(layer, bx, 68f, bx + w, 94f, ReplayDesign.RADIUS_PILL, cardFill, cardBorder)
            layer.drawText(badgeText, 180f, 84.5f, bp)
            reusableDotPaint.color = faded(ink)
            layer.drawCircle(bx + w - 13f, 81f, 3.0f, reusableDotPaint)
        }

        // Concentric Audio Twin aura rings (hoisted paints & RectF — zero per-frame allocations)
        val auraReveal = easeOutCubic(time, 40, 480)
        withLayerAlpha(auraReveal) {
            val arcProgress = easeOutCubic(time, 80, 1_000)
            val palette = chapterPalette(ReplayStoryPage.AI_PERSONALITY)
            val driftDeg = if (motion) sin(time / 2_800.0).toFloat() * 34f else 0f
            reusableArcTrackPaint.color = faded(withAlpha(ink, 0x28))

            drawAudioTwinRing(c, cx, cy, 64f + beatWave * 2.2f, insights.explorationScore, arcProgress, -90f + driftDeg * 0.28f, ink)
            drawAudioTwinRing(c, cx, cy, 48f + beatWave * 2.6f, insights.rhythmScore, arcProgress, -45f - driftDeg * 0.22f, withAlpha(ink, 0xB8))
            drawAudioTwinRing(c, cx, cy, 32f + beatWave * 3.0f, insights.intensityScore, arcProgress, 0f + driftDeg * 0.24f, palette.accent)

            val coreR = 13f + 3.5f * beatWave
            reusableDotPaint.color = faded(ink)
            c.drawCircle(cx, cy, coreR, reusableDotPaint)
        }

        val titleP = if (motion) ((time - 200L).toFloat() / 620f).coerceIn(0f, 1f) else 1f
        val fullTitle = insights.archetypeTitle
        val shownTitle = if (titleP >= 1f) fullTitle else fullTitle.take((fullTitle.length * titleP).toInt().coerceAtLeast(1))
        val narrativeFull = insights.archetypeNarrative
        val narrP = if (motion) ((time - 960L).toFloat() / 3_400f).coerceIn(0f, 1f) else 1f
        val isWriting = motion && narrP < 1f

        enterPop(c, time, 120) { layer ->
            val kickerText = if (isWriting) tr(R.string.replay_ai_writing_kicker) else tr(R.string.replay_ai_archetype_kicker)
            val kp = type.label(9.5f, withAlpha(ink, 0xCC), 0.14f).apply { textAlign = Paint.Align.CENTER }
            layer.drawText(kickerText.uppercase(), 180f, 286f, kp)
            val tp = type.heading(26f, ink).apply { textAlign = Paint.Align.CENTER }
            layer.drawText(ellipsised(shownTitle, tp, 316f), 180f, 320f, tp)
        }

        // Real-data-only Audio Twin trait pills
        val chips = buildList {
            insights.meanBpm?.takeIf { it > 0 }?.let { add("$it BPM" to accent) }
            insights.explorationPercent.takeIf { it > 0 && summary.distinctSongs > 0 }?.let { add("$it%" to roseGlass) }
            insights.peakHourLabel?.takeIf { it.isNotBlank() }?.let { add(it to lilacGlass) }
        }
        if (chips.isNotEmpty()) {
            val gap = 10f
            val chipW = (316f - gap * (chips.size - 1)) / chips.size
            chips.forEachIndexed { idx, (chipLabel, _) ->
                enterPop(c, time, 560 + idx * ReplayMotionMath.STAGGER_MS) { layer ->
                    val x = 22f + idx * (chipW + gap)
                    glassRect(layer, x, 338f, x + chipW, 366f, ReplayDesign.RADIUS_PILL, cardFill, cardBorder)
                    val p = type.body(11f, ink, true).apply { textAlign = Paint.Align.CENTER }
                    layer.drawText(ellipsised(chipLabel, p, chipW - 14f), x + chipW / 2f, 356f, p)
                }
            }
        }

        // Audio Twin synthesis card (hoisted divider paint)
        enter(c, time, 280) { layer ->
            glassRect(layer, 22f, 384f, 338f, 544f, ReplayDesign.RADIUS_CARD_SM, cardFill, cardBorder)

            val headerPaint = type.label(9f, withAlpha(ink, 0xDF), 0.08f)
            layer.drawText(tr(R.string.replay_ai_live_header), 36f, 406f, headerPaint)
            val statusBadge = if (isWriting) tr(R.string.replay_ai_generating_badge) else tr(R.string.replay_ai_done_badge)
            val badgePaint = type.label(9f, if (isWriting) withAlpha(ink, 0x88) else ink, 0.06f).apply {
                textAlign = Paint.Align.RIGHT
            }
            layer.drawText(statusBadge, 324f, 406f, badgePaint)

            reusableLinePaint.color = faded(withAlpha(ink, 0x28))
            reusableLinePaint.strokeWidth = 1f
            layer.drawLine(36f, 416f, 324f, 416f, reusableLinePaint)

            val shownChars = if (narrP >= 1f) narrativeFull.length else (narrativeFull.length * narrP).toInt()
            val typedText = narrativeFull.take(shownChars)
            if (typedText.isNotEmpty()) {
                wrapped(layer, typedText, 36f, 438f, 12f, ink, false, 288f, 5)
            }

            val telAlpha = if (!motion) 1f else easeOutCubic(time, 4_200, 420)
            if (telAlpha > 0.02f) {
                text(
                    layer,
                    insights.aiStatusLine,
                    36f,
                    528f,
                    9.5f,
                    withAlpha(ink, (235 * telAlpha).toInt().coerceIn(0, 255)),
                    true,
                    288f,
                )
            }
        }
    }

    private fun drawAudioTwinRing(
        c: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        score: Float,
        arcProgress: Float,
        startAngle: Float,
        color: Int,
    ) {
        reusableOval.set(cx - r, cy - r, cx + r, cy + r)
        c.drawOval(reusableOval, reusableArcTrackPaint)
        reusableArcPaint.color = faded(color)
        c.drawArc(reusableOval, startAngle, 300f * score * arcProgress, false, reusableArcPaint)
    }

    // ── 09 · Discoveries: Rolling Odometer + Key Discovery Spotlight ────────

    private fun drawDiscoveries(
        c: Canvas,
        time: Long,
        @Suppress("UNUSED_PARAMETER") accent: Int,
        ink: Int = pureWhite,
        solidBg: Int = obsidian,
    ) {
        val cardFill = withAlpha(ink, 0x1F)
        val cardBorder = withAlpha(ink, 0x38)
        val discProgress = ReplayMotionMath.counterProgress(
            elapsedMs = time,
            delayMs = ReplayMotionMath.DISCOVERIES_COUNTER_DELAY_MS,
            durationMs = ReplayMotionMath.DISCOVERIES_COUNTER_DURATION_MS,
        )
        enter(c, time, 0) { layer ->
            eyebrow(layer, tr(R.string.replay_discoveries_kicker) + " · " + periodUpper, 22f, 84f, withAlpha(ink, 0xC8))
            drawOdometerNumber(
                c = layer,
                targetValue = summary.distinctSongs.toLong(),
                progress = discProgress,
                x = 22f,
                baselineY = 158f,
                maxWidth = 316f,
                color = ink,
            )
            text(layer, tr(R.string.replay_discoveries_songs_suffix), 22f, 188f, 15.5f, withAlpha(ink, 0xDF), true, 316f)
        }

        val discovery = insights.keyDiscovery
        if (discovery != null) {
            enterPop(c, time, 180) { layer ->
                glassRect(layer, 22f, 222f, 338f, 418f, ReplayDesign.RADIUS_CARD_MD, cardFill, cardBorder)
                val badge = tr(R.string.replay_key_discovery_badge).uppercase()
                val bw = (type.label(9f, solidBg, 0.08f).measureText(badge) + 20f).coerceIn(88f, 200f)
                rect(layer, 38f, 240f, 38f + bw, 262f, 11f, ink)
                text(layer, badge, 48f, 254.5f, 9f, solidBg, true, bw - 20f)

                animatedPosterCover(
                    c = layer,
                    url = discovery.song.thumbnailUrl,
                    fallback = discovery.song.title,
                    x = 38f,
                    y = 280f,
                    size = 112f,
                    rotation = 0f,
                    time = time,
                    delay = 210,
                    borderColor = withAlpha(ink, 0x6A),
                )
                text(layer, discovery.song.title, 164f, 318f, 17f, ink, true, 160f)
                text(layer, discovery.song.artist, 164f, 342f, 12.5f, withAlpha(ink, 0xC8), false, 160f)
                val rankTag = insights.keyDiscoveryRank?.let { " · #$it" }.orEmpty()
                text(layer, formatListening(context, discovery.ms) + rankTag, 164f, 372f, 12f, ink, true, 160f)
            }
        }

        enter(c, time, 320) { layer ->
            glassRect(layer, 22f, 442f, 338f, 528f, ReplayDesign.RADIUS_CARD_SM, cardFill, cardBorder)
            text(layer, tr(R.string.replay_new_voices_label).uppercase(), 38f, 470f, 9.5f, withAlpha(ink, 0xBF), true, 284f)
            text(
                layer,
                context.replayCount(summary.distinctArtists, R.plurals.replay_artist_count),
                38f,
                506f,
                21f,
                ink,
                true,
                284f,
            )
        }
    }

    // ── 10 · Summary Poster: Shareable Receipt + Clean 2×2 Cover Grid ───────

    private val summaryGridRows: List<ReplayRow> by lazy {
        (songs + artists + albums).distinctBy { it.artworkUrl ?: it.key }.take(4)
    }

    private fun drawSummary(c: Canvas, time: Long, th: ReplaySummaryTheme) {
        enterPop(c, time, 40) { layer ->
            glassRect(
                layer,
                18f,
                74f,
                342f,
                542f,
                ReplayDesign.RADIUS_CARD_LG,
                th.card,
                withAlpha(th.accent, 0x82),
            )

            // Clean 2×2 cover mosaic (or single hero cover if only 1 artwork exists)
            val grid = summaryGridRows
            if (grid.size >= 4) {
                val cell = 42f
                val gap = 4f
                for (i in 0 until 4) {
                    val row = grid[i]
                    val colIdx = i % 2
                    val rowIdx = i / 2
                    cover(layer, row.artworkUrl, row.title, 34f + colIdx * (cell + gap), 92f + rowIdx * (cell + gap), cell)
                }
                reusableCoverBorderPaint.color = faded(withAlpha(pureWhite, 0x38))
                reusableRect.set(34f, 92f, 34f + cell * 2f + gap, 92f + cell * 2f + gap)
                layer.drawRoundRect(reusableRect, 10f, 10f, reusableCoverBorderPaint)
            } else {
                songs.firstOrNull()?.let {
                    animatedPosterCover(layer, it.artworkUrl, it.title, 34f, 92f, 88f, 0f, time, 80)
                }
            }

            val archText = insights.archetypeTitle.uppercase()
            val archW = (type.label(8.8f, th.pillText, 0.08f).measureText(archText) + 18f).coerceIn(88f, 194f)
            rect(layer, 134f, 92f, 134f + archW, 114f, 11f, th.pill)
            text(layer, archText, 143f, 106.5f, 8.8f, th.pillText, true, archW - 18f)

            text(layer, grouped(summary.minutes), 134f, 150f, 34f, th.ink, true, 192f)

            val equivSummary = formatDurationEquivalent(context, summary.totalMs)
            val holderSuffix = if (holder.isNotBlank()) " · $holder" else ""
            val subLine = equivSummary ?: (tr(R.string.minutes_listened) + holderSuffix)
            text(layer, subLine, 134f, 170f, 10.5f, th.sub, true, 192f)
            if (equivSummary != null && holder.isNotBlank()) {
                text(layer, holder, 134f, 185f, 9.5f, th.sub, true, 192f)
            }

            // Receipt perforated separator 1
            drawPerforatedDivider(layer, 34f, 326f, 198f, withAlpha(pureWhite, 0x2E))

            posterListColumn(layer, tr(R.string.top_artists), artists.map { it.title }, 34f, 220f, th.ink, th.sub)
            posterListColumn(layer, tr(R.string.top_songs), songs.map { it.title }, 186f, 220f, th.ink, th.sub)

            val topAlbumTitle = albums.firstOrNull()?.title?.takeIf { it.isNotBlank() }
            val topGenreTitle = genres.firstOrNull()?.title?.takeIf { it.isNotBlank() }
            if (topAlbumTitle != null || topGenreTitle != null) {
                drawPerforatedDivider(layer, 34f, 326f, 434f, withAlpha(pureWhite, 0x2E))
                if (topAlbumTitle != null) {
                    eyebrow(layer, tr(R.string.replay_album_number_one), 34f, 456f, th.sub)
                    text(layer, topAlbumTitle, 34f, 476f, 13f, th.ink, true, if (topGenreTitle != null) 140f else 284f)
                }
                if (topGenreTitle != null) {
                    val gx = if (topAlbumTitle != null) 186f else 34f
                    eyebrow(layer, tr(R.string.replay_genre_number_one), gx, 456f, th.sub)
                    text(layer, topGenreTitle, gx, 476f, 13f, th.ink, true, if (topAlbumTitle != null) 140f else 284f)
                }
            }

            glassRect(layer, 34f, 496f, 184f, 524f, ReplayDesign.RADIUS_PILL, withAlpha(obsidian, 0x8E), withAlpha(pureWhite, 0x32))
            text(layer, "AURELIS · $periodUpper", 44f, 514f, 9.5f, pureWhite, true, 130f)
            val endPaint = type.label(9f, th.sub, 0.08f).apply { textAlign = Paint.Align.RIGHT }
            layer.drawText("100% LOCAL", 326f, 514f, endPaint)
        }
    }

    // ── Chrome & Liquid Glass Primitives ────────────────────────────────────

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

    private fun tr(id: Int) = context.getString(id)

    private fun withAlpha(color: Int, alpha: Int): Int =
        ReplayMotionMath.withAlphaArgb(color, alpha)

    /** Smooth ease-out cubic: calm editorial deceleration without visual jump. */
    private fun easeOutCubic(t: Long, delay: Int, duration: Int): Float =
        ReplayMotionMath.easeOutCubic(t, delay, duration)

    private var layerAlpha: Float = 1f

    private fun faded(color: Int): Int {
        if (layerAlpha >= 0.999f) return color
        val a = (((color ushr 24) and 0xFF) * layerAlpha.coerceIn(0f, 1f)).toInt()
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    private inline fun withLayerAlpha(alpha: Float, block: () -> Unit) {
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

    private val reusableFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val reusableDotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val reusableLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1f
    }
    private val reusableVinylPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val reusableArcTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val reusableArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
    }
    private val reusableFallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1f
    }
    private val reusableStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f
    }
    private val reusableCoverBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f
    }
    private val reusableShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
    private val reusableRect = RectF()
    private val reusableOval = RectF()
    private val reusableBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** Liquid Glass Crystallize Reveal: smooth opacity reveal with zero vertical jump. */
    private inline fun enter(c: Canvas, time: Long, delay: Int, block: (Canvas) -> Unit) {
        val p = easeOutCubic(time, delay, ReplayMotionMath.EMPHASIS_MS)
        if (p <= 0.001f) return
        withLayerAlpha(p) { block(c) }
    }

    /** Liquid Glass Soft Focus Reveal: smooth opacity focus with zero bounce or jump. */
    private inline fun enterPop(c: Canvas, time: Long, delay: Int, block: (Canvas) -> Unit) {
        val p = easeOutCubic(time, delay, ReplayMotionMath.EMPHASIS_MS)
        if (p <= 0.001f) return
        withLayerAlpha(p) { block(c) }
    }

    /** Liquid Glass Calm Fade: smooth row reveal with zero horizontal or vertical jump. */
    private inline fun enterSlide(c: Canvas, time: Long, delay: Int, block: (Canvas) -> Unit) {
        val p = easeOutCubic(time, delay, 500)
        if (p <= 0.001f) return
        withLayerAlpha(p) { block(c) }
    }

    private fun eyebrow(c: Canvas, value: String, x: Float, y: Float, color: Int) {
        val paint = type.label(ReplayDesign.TYPE_EYEBROW, color, ReplayDesign.TYPE_EYEBROW_TRACKING)
        c.drawText(ellipsised(value.uppercase(), paint, 316f), x, y, paint)
    }

    private fun rect(c: Canvas, x: Float, y: Float, right: Float, bottom: Float, radius: Float, color: Int) {
        if (right <= x || bottom <= y) return
        reusableRect.set(x, y, right, bottom)
        reusableFillPaint.color = faded(color)
        c.drawRoundRect(reusableRect, radius, radius, reusableFillPaint)
    }

    /** Frosted Liquid Glass card with soft diffused shadow, translucent fill, and fine specular rim. */
    private fun glassRect(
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

    private fun text(c: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean, max: Float) {
        val paint = (if (bold) type.heading(size, color) else type.body(size, color)).apply {
            fontFeatureSettings = "tnum"
        }
        c.drawText(ellipsised(value, paint, max), x, y, paint)
    }

    private fun wrapped(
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

    private fun titleColored(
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

    private fun cover(c: Canvas, url: String?, fallback: String, x: Float, y: Float, size: Float) {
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

    private fun animatedPosterCover(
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
        val e = easeOutCubic(time, delay, ReplayMotionMath.EMPHASIS_MS)
        if (e <= 0.001f) return
        withLayerAlpha(e) {
            val saved = c.save()
            if (rotation != 0f) {
                c.rotate(rotation, x + size / 2f, y + size / 2f)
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

    private fun posterListColumn(c: Canvas, label: String, values: List<String>, x: Float, y: Float, ink: Int, sub: Int) {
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
    val palettes = kotlinx.coroutines.withContext(Dispatchers.Default) {
        ReplayDesign.extractChapterPalettes(summary, artwork, insights)
    }
    ReplayScene(context, summary, artwork, holder, insights, palettes)
}
