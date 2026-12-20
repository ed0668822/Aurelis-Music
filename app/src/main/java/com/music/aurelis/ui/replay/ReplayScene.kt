// SPDX-FileCopyrightText: © 2026 Aurelis
package com.music.aurelis.ui.replay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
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
    private val label = "AURELIS REPLAY · $periodUpper"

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
        ReplayStoryPage.MINUTES -> tr(R.string.minutes_listened) + ": " + formatMinutes(summary.totalMs)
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
    ) {
        layerAlpha = 1f
        type.alphaScale = 1f
        val time = if (motion) elapsedMs.coerceAtLeast(0L) else 1_800L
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

        // Deep Obsidian base (crossfades smoothly into Summary colorway when transitioning)
        val baseBg = if (page == ReplayStoryPage.SUMMARY) summaryTheme.bg else obsidian
        val resolvedBg = if (transition != null && transition.progress > 0.001f) {
            val targetBg = if (transition.targetPage == ReplayStoryPage.SUMMARY) summaryTheme.bg else obsidian
            ReplayMotionMath.lerpArgb(baseBg, targetBg, transition.progress)
        } else {
            baseBg
        }
        canvas.drawColor(resolvedBg)

        // Smooth breathing pulse for ambient aura & #1 highlight (deterministic)
        val beatWave = ReplayMotionMath.beatPulse(time, bpmFor(track), playing, motion)

        // Uniform 1:1 logical scaling (360 x 640) anchored toward the upper safe zone so
        // Top artworks NEVER drop downward into the bottom Now Playing bar on tall 20:9 screens.
        val transform = ReplayDesign.stageTransform(width, height)
        val saved = canvas.save()
        canvas.translate(transform.offsetX, transform.offsetY)
        canvas.scale(transform.scale, transform.scale)

        // Artwork-derived breathing multi-mass aura + calm specular sheen
        drawAuraBackdrop(canvas, page, time, motion, beatWave, summaryTheme, transition)
        if (motion) {
            drawLiquidGlassLightWave(canvas, time, accent)
        }

        val body = canvas.save()
        canvas.clipRect(0f, ReplayDesign.BODY_TOP, ReplayDesign.LOGICAL_WIDTH, ReplayDesign.BODY_BOTTOM)
        when (page) {
            ReplayStoryPage.INTRO -> drawIntro(canvas, time, accent)
            ReplayStoryPage.MINUTES -> drawMinutes(canvas, time, accent)
            ReplayStoryPage.ARTISTS -> drawArtists(canvas, time, accent)
            ReplayStoryPage.SONGS -> drawSongs(canvas, time, accent, beatWave)
            ReplayStoryPage.ALBUMS -> drawAlbums(canvas, time, motion, accent)
            ReplayStoryPage.GENRES -> drawGenres(canvas, time)
            ReplayStoryPage.ANNUAL_MOMENTS -> drawEvolution(canvas, time, accent, beatWave)
            ReplayStoryPage.AI_PERSONALITY -> drawAiPersonality(canvas, time, motion, accent, beatWave)
            ReplayStoryPage.DISCOVERIES -> drawDiscoveries(canvas, time, accent)
            ReplayStoryPage.SUMMARY -> drawSummary(canvas, time, summaryTheme)
            else -> drawEvolution(canvas, time, accent, beatWave)
        }
        canvas.restoreToCount(body)

        if (includeNowPlaying) track?.let { nowPlaying(canvas, it, accent, time, playing && motion, beatWave) }
        if (includeProgress) drawSegments(canvas, page, elapsedMs, accent)
        if (includeBrand) drawBrand(canvas, accent)
        canvas.restoreToCount(saved)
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
        drawSegments(canvas, page, elapsedMs, accent)
        drawBrand(canvas, accent)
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

        val alphaMod = (212f + beatWave * 42f).toInt().coerceIn(170, 255)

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

        // Hoisted obsidian vertical vignette for crisp WCAG contrast across all chapters
        c.drawRect(0f, 0f, ReplayDesign.LOGICAL_WIDTH, ReplayDesign.LOGICAL_HEIGHT, vignettePaint)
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

    // ── 01 · Intro: Liquid Glass Period Edition ─────────────────────────────

    private fun drawIntro(c: Canvas, time: Long, accent: Int) {
        val kickerText = if (holder.isNotBlank()) {
            "${holder.uppercase()} · $periodUpper"
        } else {
            label
        }
        enterPop(c, time, 0) { layer ->
            val w = (type.label(9.5f, pureWhite, 0.10f).measureText(kickerText) + 26f).coerceIn(110f, 300f)
            val bx = (360f - w) / 2f
            glassRect(layer, bx, 74f, bx + w, 98f, 12f, withAlpha(accent, 0x34), withAlpha(accent, 0x88))
            val kp = type.label(9.5f, pureWhite, 0.10f).apply { textAlign = Paint.Align.CENTER }
            layer.drawText(ellipsised(kickerText, kp, w - 20f), 180f, 89.5f, kp)
        }

        val introTitleRes = when (summary.period) {
            ReplayPeriod.THIS_MONTH -> R.string.replay_intro_monthly_title
            ReplayPeriod.THIS_YEAR -> R.string.replay_intro_yearly_title
            ReplayPeriod.ALL_TIME -> R.string.replay_intro_all_time_title
            else -> R.string.replay2_intro
        }
        val introSubtitleRes = when (summary.period) {
            ReplayPeriod.THIS_MONTH -> R.string.replay_intro_monthly_subtitle
            ReplayPeriod.THIS_YEAR -> R.string.replay_intro_yearly_subtitle
            ReplayPeriod.ALL_TIME -> R.string.replay_intro_all_time_subtitle
            else -> R.string.replay2_intro_subtitle
        }

        // Stacked Liquid Glass album covers (upper-center, zero downward drop)
        collagePoster(c, 124f, time, 0.94f, songs)

        val lines = tr(introTitleRes).split('\n').take(3)
        lines.forEachIndexed { i, line ->
            enter(c, time, 90 + i * 85) { layer ->
                val tp = type.heading(32f, if (i == lines.lastIndex) accent else pureWhite).apply {
                    textAlign = Paint.Align.CENTER
                }
                layer.drawText(ellipsised(line, tp, 316f), 180f, 356f + i * 38f, tp)
            }
        }

        enter(c, time, 360) { layer ->
            glassRect(layer, 22f, 474f, 338f, 540f, 20f, withAlpha(pureWhite, 0x1A), withAlpha(pureWhite, 0x36))
            wrapped(layer, tr(introSubtitleRes), 38f, 500f, 12f, withAlpha(pureWhite, 0xDE), false, 284f, 2)
        }
    }

    // ── 02 · Resumen de Actividad (Liquid Glass Counter Card) ───────────────

    private fun drawMinutes(c: Canvas, time: Long, accent: Int) {
        enter(c, time, 0) { layer ->
            eyebrow(layer, tr(R.string.replay_activity_kicker) + " · " + periodUpper, 22f, 88f, accent)
            titleColored(layer, tr(R.string.replay2_minutes_title), 22f, 124f, 26f, 2, pureWhite)
        }

        val countProgress = easeOutCubic(time, 100, 1_150)
        val minutesShown = scaled(summary.minutes, countProgress)

        enterPop(c, time, 110) { layer ->
            glassRect(layer, 22f, 178f, 338f, 344f, 26f, withAlpha(pureWhite, 0x22), withAlpha(pureWhite, 0x48))
            eyebrow(layer, tr(R.string.minutes_listened), 38f, 206f, accent)
            val equivText = formatDurationEquivalent(context, summary.totalMs)
            text(layer, grouped(minutesShown), 38f, if (equivText != null) 268f else 284f, 54f, pureWhite, true, 284f)
            if (equivText != null) {
                text(layer, equivText, 38f, 298f, 13f, withAlpha(pureWhite, 0xDC), true, 284f)
            }
            val peakText = summary.peakHour?.let {
                context.getString(R.string.listen_most_around, formatHour(context, it))
            } ?: periodUpper
            text(layer, peakText, 38f, 326f, 11.5f, accent, true, 284f)
        }

        // 3 Liquid Glass stat tiles
        val stats = listOf(
            Triple(grouped(scaled(summary.totalPlays, countProgress).toLong()), tr(R.string.replay_stat_plays), accent),
            Triple(grouped(scaled(summary.distinctSongs, countProgress).toLong()), tr(R.string.songs), pureWhite),
            Triple(grouped(scaled(summary.distinctArtists, countProgress).toLong()), tr(R.string.artists), pureWhite),
        )
        val tileW = 98f
        stats.forEachIndexed { i, (valStr, lbl, valCol) ->
            enter(c, time, 220 + i * 75) { layer ->
                val x = 22f + i * (tileW + 11f)
                glassRect(layer, x, 366f, x + tileW, 448f, 18f, withAlpha(pureWhite, 0x18), withAlpha(pureWhite, 0x34))
                text(layer, valStr, x + 12f, 404f, 21f, valCol, true, tileW - 24f)
                text(layer, lbl.uppercase(), x + 12f, 430f, 9f, withAlpha(pureWhite, 0xAA), true, tileW - 24f)
            }
        }

        // Bottom mini-covers strip with Liquid Glass rim
        val showcase = (songs + artists).distinctBy { it.artworkUrl ?: it.key }.take(3)
        showcase.forEachIndexed { i, row ->
            animatedPosterCover(c, row.artworkUrl, row.title, 42f + i * 96f, 472f, 64f, 0f, time, 320 + i * 70)
        }
    }

    // ── 03 · Artista Más Escuchado (Upper-Anchored Hero Art) ────────────────

    private fun drawArtists(c: Canvas, time: Long, accent: Int) {
        enterPop(c, time, 0) { layer ->
            val kickerRes = if (summary.period == ReplayPeriod.THIS_YEAR) {
                R.string.replay_top_artist_kicker
            } else {
                R.string.replay_top_artist_period_kicker
            }
            val kicker = tr(kickerRes).uppercase()
            val w = (type.label(9.5f, pureWhite, 0.10f).measureText(kicker) + 26f).coerceIn(104f, 260f)
            val bx = (360f - w) / 2f
            glassRect(layer, bx, 72f, bx + w, 96f, 12f, withAlpha(accent, 0x34), withAlpha(accent, 0x82))
            val kp = type.label(9.5f, pureWhite, 0.10f).apply { textAlign = Paint.Align.CENTER }
            layer.drawText(ellipsised(kicker, kp, w - 20f), 180f, 87.5f, kp)
        }

        val lead = artists.firstOrNull() ?: return

        // Upper-center anchored Top Artist cover (NEVER drops downward)
        animatedPosterCover(c, lead.artworkUrl, lead.title, 90f, 114f, 180f, 0f, time, 90, borderColor = withAlpha(pureWhite, 0x66))

        enter(c, time, 140) { layer ->
            val tp = type.heading(30f, pureWhite).apply { textAlign = Paint.Align.CENTER }
            layer.drawText(ellipsised(lead.title, tp, 316f), 180f, 336f, tp)
        }

        val sharePct = if (summary.totalMs > 0L) {
            ((lead.ms.toDouble() / summary.totalMs.toDouble()) * 100.0).roundToInt().coerceIn(1, 100)
        } else 0

        enter(c, time, 210) { layer ->
            val listenTxt = formatListening(context, lead.ms)
            val sharePart = if (sharePct > 0) {
                val shareRes = if (summary.period == ReplayPeriod.THIS_YEAR) {
                    R.string.replay_year_share_pct
                } else {
                    R.string.replay_period_share_pct
                }
                " · " + context.getString(shareRes, sharePct)
            } else ""
            val meta = listenTxt + sharePart
            val mw = (type.body(12f, pureWhite, true).measureText(meta) + 28f).coerceIn(110f, 300f)
            val mx = (360f - mw) / 2f
            glassRect(layer, mx, 354f, mx + mw, 384f, 15f, withAlpha(pureWhite, 0x1E), withAlpha(pureWhite, 0x42))
            val mp = type.body(12f, pureWhite, true).apply { textAlign = Paint.Align.CENTER }
            layer.drawText(ellipsised(meta, mp, mw - 20f), 180f, 373.5f, mp)
        }

        // #2 to #4 Liquid Glass runner-up pills
        var x = 22f
        var y = 414f
        artists.drop(1).take(3).forEachIndexed { i, row ->
            val chipText = "#${i + 2}  ${row.title}"
            val w = (type.body(11.5f, pureWhite, true).measureText(chipText) + 24f).coerceIn(72f, 160f)
            if (x + w > 338f) {
                x = 22f
                y += 40f
            }
            if (y < 528f) {
                enter(c, time, 280 + i * 65) { layer ->
                    glassRect(layer, x, y, x + w, y + 32f, 16f, withAlpha(pureWhite, 0x16), withAlpha(pureWhite, 0x32))
                    text(layer, chipText, x + 12f, y + 20.5f, 11.5f, pureWhite, true, w - 24f)
                }
            }
            x += w + 8f
        }
    }

    // ── 04 · Top 5 Canciones (Liquid Glass Rows, Strictly Top-Aligned) ──────

    private fun drawSongs(c: Canvas, time: Long, accent: Int, beatWave: Float) {
        enter(c, time, 0) { layer ->
            eyebrow(layer, tr(R.string.replay_top_songs_kicker) + " · " + periodUpper, 22f, 84f, accent)
            titleColored(layer, tr(R.string.replay_top_songs_headline), 22f, 118f, 26f, 2, pureWhite)
        }

        val maxMs = (songs.firstOrNull()?.ms ?: 1L).coerceAtLeast(1L)
        songs.forEachIndexed { i, row ->
            enterSlide(c, time, 100 + i * 65) { layer ->
                val isFirst = i == 0
                val y = if (isFirst) 154f else 236f + (i - 1) * 68f
                val cardH = if (isFirst) 74f else 60f
                val fill = if (isFirst) withAlpha(accent, 0x34) else withAlpha(pureWhite, 0x16)
                val border = if (isFirst) withAlpha(accent, 0x82) else withAlpha(pureWhite, 0x32)

                glassRect(layer, 22f, y, 338f, y + cardH, 18f, fill, border)

                val rankStr = "#${i + 1}"
                text(layer, rankStr, 32f, y + cardH * 0.56f, if (isFirst) 14f else 12.5f, if (isFirst) pureWhite else accent, true, 26f)

                val artSize = if (isFirst) 48f else 42f
                cover(layer, row.artworkUrl, row.title, 60f, y + (cardH - artSize) / 2f, artSize)

                val textX = 60f + artSize + 10f
                val maxTextW = 326f - textX
                text(layer, row.title, textX, y + if (isFirst) 25f else 22f, if (isFirst) 13.5f else 12.5f, pureWhite, true, maxTextW)
                val meta = listOfNotNull(
                    row.subtitle,
                    context.replayCount(row.plays, R.plurals.replay_play_count),
                ).joinToString(" · ")
                text(layer, meta, textX, y + if (isFirst) 42f else 38f, 10f, withAlpha(pureWhite, 0xB8), false, maxTextW)

                // Smooth Liquid Glass progress bar
                val barY = y + cardH - 13f
                rect(layer, textX, barY, 326f, barY + 4f, 2f, withAlpha(pureWhite, 0x22))
                val fraction = (row.ms.toDouble() / maxMs.toDouble()).toFloat().coerceIn(0.12f, 1f)
                val fillW = (326f - textX) * fraction * easeOutCubic(time, 220 + i * 70, 740)
                rect(layer, textX, barY, textX + fillW, barY + 4f, 2f, if (isFirst) pureWhite else accent)
                if (fillW > 5f && isFirst) {
                    layer.drawCircle(
                        textX + fillW,
                        barY + 2f,
                        3.2f + 1.5f * beatWave,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = faded(pureWhite) },
                    )
                }
            }
        }
    }

    // ── 05 · Álbumes Favoritos (Obsidian Liquid Glass + Spinning Vinyl) ─────

    private fun drawAlbums(c: Canvas, time: Long, motion: Boolean, accent: Int) {
        enterPop(c, time, 0) { layer ->
            val kicker = tr(R.string.replay_album_number_one).uppercase()
            val w = (type.label(9.5f, pureWhite, 0.10f).measureText(kicker) + 26f).coerceIn(104f, 240f)
            glassRect(layer, 22f, 72f, 22f + w, 96f, 12f, withAlpha(accent, 0x34), withAlpha(accent, 0x82))
            text(layer, kicker, 35f, 87.5f, 9.5f, pureWhite, true, w - 26f)
        }

        val lead = albums.firstOrNull() ?: return
        enter(c, time, 75) { layer ->
            titleColored(layer, lead.title, 22f, 128f, 27f, 2, pureWhite, maxWidth = 316f)
            lead.subtitle?.let { sub ->
                text(layer, sub, 22f, 174f, 13f, withAlpha(pureWhite, 0xB8), true, 316f)
            }
        }

        // Translucent dark vinyl disc peeking behind the #1 album sleeve
        val vinylReveal = easeOutCubic(time, 110, 540)
        withLayerAlpha(vinylReveal) {
            val vinylCx = 216f
            val vinylCy = 278f
            val vinylR = 76f
            c.save()
            val spin = if (motion) (time / 24f) % 360f else 30f
            c.rotate(spin, vinylCx, vinylCy)
            val vp = Paint(Paint.ANTI_ALIAS_FLAG)
            vp.color = faded(0xE810121C.toInt())
            c.drawCircle(vinylCx, vinylCy, vinylR, vp)
            vp.style = Paint.Style.STROKE
            vp.strokeWidth = 1.2f
            vp.color = faded(withAlpha(pureWhite, 0x28))
            c.drawCircle(vinylCx, vinylCy, vinylR * 0.78f, vp)
            c.drawCircle(vinylCx, vinylCy, vinylR * 0.58f, vp)
            vp.style = Paint.Style.FILL
            vp.color = faded(accent)
            c.drawCircle(vinylCx, vinylCy, 24f, vp)
            vp.color = faded(obsidian)
            c.drawCircle(vinylCx, vinylCy, 6f, vp)
            c.restore()
        }

        animatedPosterCover(c, lead.artworkUrl, lead.title, 46f, 190f, 176f, 0f, time, 110)

        // Dual Liquid Glass bottom cards
        enter(c, time, 240) { layer ->
            glassRect(layer, 22f, 420f, 174f, 514f, 20f, withAlpha(pureWhite, 0x1C), withAlpha(accent, 0x58))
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
            text(layer, albumDuration, 36f, 464f, 23f, accent, true, 124f)
            wrapped(layer, albumCaption, 36f, 486f, 9f, withAlpha(pureWhite, 0xB8), true, 124f, 2)
        }
        enter(c, time, 310) { layer ->
            glassRect(layer, 186f, 420f, 338f, 514f, 20f, withAlpha(pureWhite, 0x16), withAlpha(pureWhite, 0x36))
            text(layer, grouped(summary.distinctAlbums.toLong()), 200f, 464f, 25f, pureWhite, true, 124f)
            wrapped(layer, tr(R.string.different_albums).uppercase(), 200f, 486f, 9f, withAlpha(pureWhite, 0xB8), true, 124f, 2)
        }
    }

    // ── 06 · Géneros Predominantes (Liquid Glass Pill Bars) ─────────────────

    private fun drawGenres(c: Canvas, time: Long) {
        enter(c, time, 0) { layer ->
            eyebrow(layer, tr(R.string.replay_genres_kicker), 22f, 88f, lilacGlass)
            titleColored(layer, tr(R.string.replay_genres_headline), 22f, 124f, 28f, 2, pureWhite)
        }

        val shareList = insights.topGenresWithShare.ifEmpty {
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
        val barColors = listOf(cyanGlass, roseGlass, lilacGlass, emeraldGlass)

        shareList.take(4).forEachIndexed { i, (genreName, pct) ->
            enterSlide(c, time, 110 + i * 80) { layer ->
                val y = 204f + i * 70f
                val animP = easeOutCubic(time, 160 + i * 80, 860)
                val animatedPct = scaled(pct, animP)

                text(layer, "${i + 1}. $genreName", 22f, y + 16f, 13.5f, pureWhite, true, 246f)
                val pctPaint = type.heading(15f, withAlpha(pureWhite, 0xDC)).apply { textAlign = Paint.Align.RIGHT }
                layer.drawText("$animatedPct%", 338f, y + 16f, pctPaint)

                glassRect(layer, 22f, y + 26f, 338f, y + 46f, 10f, withAlpha(pureWhite, 0x16), withAlpha(pureWhite, 0x28))
                val fillFrac = (pct / 100f * 1.90f).coerceIn(0.22f, 1f) * animP
                val fillRight = 24f + (312f * fillFrac).coerceAtLeast(18f)
                rect(layer, 24f, y + 28f, fillRight, y + 44f, 8f, barColors[i % barColors.size])
            }
        }

        enter(c, time, 420) { layer ->
            val topArtistName = artists.firstOrNull()?.title
            val caption = if (!topArtistName.isNullOrBlank()) {
                context.getString(R.string.replay_genre_driven_by, topArtistName)
            } else {
                tr(R.string.replay2_genres_count) + ": " + grouped(summary.genres.size.toLong())
            }
            glassRect(layer, 22f, 496f, 338f, 542f, 16f, withAlpha(pureWhite, 0x18), withAlpha(pureWhite, 0x32))
            text(layer, caption, 36f, 523f, 12f, pureWhite, true, 288f)
        }
    }

    // ── 07 · Evolución y Momentos (Liquid Glass Bars) ───────────────────────

    private fun drawEvolution(c: Canvas, time: Long, accent: Int, beatWave: Float) {
        enterPop(c, time, 0) { layer ->
            val kicker = tr(R.string.replay_evolution_kicker).uppercase()
            val w = (type.label(9.5f, pureWhite, 0.10f).measureText(kicker) + 26f).coerceIn(104f, 240f)
            glassRect(layer, 22f, 72f, 22f + w, 96f, 12f, withAlpha(accent, 0x34), withAlpha(accent, 0x82))
            text(layer, kicker, 35f, 87.5f, 9.5f, pureWhite, true, w - 26f)
        }

        enter(c, time, 65) { layer ->
            val topMonthName = summary.annual?.months?.maxByOrNull { it.milliseconds }?.month?.format(
                java.time.format.DateTimeFormatter.ofPattern("LLLL", context.resources.configuration.locales[0]),
            )
            val headline = if (!topMonthName.isNullOrBlank()) {
                context.getString(R.string.replay_evolution_peak_headline, topMonthName)
            } else {
                tr(R.string.replay2_moments_title)
            }
            titleColored(layer, headline, 22f, 130f, 26f, 2, pureWhite)
        }

        enterPop(c, time, 120) { layer ->
            glassRect(layer, 22f, 198f, 338f, 392f, 22f, withAlpha(pureWhite, 0x18), withAlpha(pureWhite, 0x36))
            text(layer, periodUpper, 38f, 224f, 10f, withAlpha(pureWhite, 0xAA), true, 120f)
            val peakLabel = summary.busiestDay?.let {
                formatDay(context, it).uppercase() + " · " + formatListening(context, summary.busiestDayMs)
            } ?: periodUpper
            val peakPaint = type.label(9.5f, accent, 0.06f).apply { textAlign = Paint.Align.RIGHT }
            layer.drawText(ellipsised(peakLabel, peakPaint, 180f), 322f, 224f, peakPaint)

            drawMonthlyBars(layer, time, accent, beatWave)
        }

        val peakHourText = summary.peakHour?.let { formatHour(context, it) }
        val streakDays = summary.annual?.longestStreak ?: 0
        val secondLabel = if (streakDays > 1) tr(R.string.replay_active_streak) else tr(R.string.replay_stat_plays)
        val secondValue = if (streakDays > 1) {
            context.getString(R.string.rewind_days, grouped(streakDays.toLong()))
        } else {
            grouped(summary.totalPlays.toLong())
        }

        if (peakHourText != null) {
            enter(c, time, 250) { layer ->
                glassRect(layer, 22f, 414f, 174f, 516f, 20f, withAlpha(accent, 0x22), withAlpha(accent, 0x62))
                wrapped(layer, tr(R.string.replay_favorite_hour).uppercase(), 34f, 438f, 9f, withAlpha(pureWhite, 0xB8), true, 128f, 2)
                text(layer, peakHourText, 34f, 488f, 22f, pureWhite, true, 128f)
            }
            enter(c, time, 320) { layer ->
                glassRect(layer, 186f, 414f, 338f, 516f, 20f, withAlpha(pureWhite, 0x18), withAlpha(pureWhite, 0x36))
                wrapped(layer, secondLabel.uppercase(), 198f, 438f, 9f, withAlpha(pureWhite, 0xB8), true, 128f, 2)
                text(layer, secondValue, 198f, 488f, 22f, accent, true, 128f)
            }
        } else {
            enter(c, time, 250) { layer ->
                glassRect(layer, 22f, 414f, 338f, 516f, 20f, withAlpha(pureWhite, 0x18), withAlpha(pureWhite, 0x36))
                wrapped(layer, secondLabel.uppercase(), 38f, 438f, 9.5f, withAlpha(pureWhite, 0xB8), true, 284f, 2)
                text(layer, secondValue, 38f, 488f, 26f, accent, true, 284f)
            }
        }
    }

    private fun drawMonthlyBars(c: Canvas, time: Long, accent: Int, beatWave: Float) {
        val locale = context.resources.configuration.locales[0]
        val months = summary.annual?.months.orEmpty()
        val series: List<Pair<String, Float>> = when {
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
        if (series.isEmpty() || series.all { it.second <= 0f }) return

        val maxVal = series.maxOfOrNull { it.second }?.coerceAtLeast(1f) ?: 1f
        val peakIdx = series.indices.maxByOrNull { series[it].second } ?: 0
        val left = 36f
        val right = 324f
        val bottom = 362f
        val maxH = 112f
        val count = series.size.coerceAtLeast(1)
        val gap = 5f
        val barW = ((right - left) - gap * (count - 1)) / count

        series.forEachIndexed { idx, (lbl, v) ->
            val x = left + idx * (barW + gap)
            val norm = (v / maxVal).coerceIn(0.10f, 1f)
            val grow = easeOutCubic(time, 180 + idx * 40, 620).coerceIn(0f, 1f)
            val isPeak = idx == peakIdx
            val h = (maxH * norm * grow + (if (isPeak) 4f * beatWave else 0f)).coerceAtMost(maxH + 4f)
            val color = if (isPeak) accent else withAlpha(pureWhite, 0x55)
            rect(c, x, bottom - h, x + barW, bottom, 4f, color)
            val lp = type.label(8.5f, if (isPeak) accent else withAlpha(pureWhite, 0xA8), 0.04f).apply {
                textAlign = Paint.Align.CENTER
            }
            c.drawText(lbl, x + barW / 2f, bottom + 15f, lp)
        }
    }

    // ── 08 · Personalidad Musical (Liquid Glass Aura Rings) ─────────────────

    private fun drawAiPersonality(c: Canvas, time: Long, motion: Boolean, accent: Int, beatWave: Float) {
        val cx = 180f
        val cy = 190f

        enterPop(c, time, 0) { layer ->
            val badgeText = "✦  " + tr(R.string.replay_ai_badge).uppercase()
            val w = (type.label(9.5f, pureWhite, 0.10f).measureText(badgeText) + 34f).coerceIn(160f, 276f)
            val bx = (360f - w) / 2f
            glassRect(layer, bx, 72f, bx + w, 98f, 13f, withAlpha(accent, 0x30), withAlpha(accent, 0x80))
            val bp = type.label(9.5f, pureWhite, 0.10f).apply { textAlign = Paint.Align.CENTER }
            layer.drawText(badgeText, 180f, 88.5f, bp)
            // Steady Liquid Glass AI indicator dot (zero blinking)
            layer.drawCircle(bx + w - 13f, 85f, 3.0f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = faded(accent) })
        }

        // Concentric Aura Sonora Liquid Glass rings
        val auraReveal = easeOutCubic(time, 40, 480)
        withLayerAlpha(auraReveal) {
            val arcProgress = easeOutCubic(time, 80, 1_000)
            val arcSpecs = listOf(
                Triple(66f, insights.explorationScore, cyanGlass),
                Triple(50f, insights.rhythmScore, roseGlass),
                Triple(34f, insights.intensityScore, lilacGlass),
            )
            val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 6f
                color = faded(withAlpha(pureWhite, 0x22))
            }
            val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 6f
                strokeCap = Paint.Cap.ROUND
            }
            val driftDeg = if (motion) sin(time / 2_400.0).toFloat() * 40f else 0f
            arcSpecs.forEachIndexed { idx, (radius, score, col) ->
                val r = radius + beatWave * (2.2f + idx * 0.6f)
                val oval = RectF(cx - r, cy - r, cx + r, cy + r)
                c.drawOval(oval, trackPaint)
                val startAngle = -90f + idx * 45f + driftDeg * (if (idx % 2 == 0) 0.28f else -0.22f)
                val sweep = 300f * score * arcProgress
                arcPaint.color = faded(col)
                c.drawArc(oval, startAngle, sweep, false, arcPaint)
            }

            val coreR = 14f + 4f * beatWave
            c.drawCircle(cx, cy, coreR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = faded(pureWhite) })
        }

        val titleP = if (motion) ((time - 200L).toFloat() / 620f).coerceIn(0f, 1f) else 1f
        val fullTitle = insights.archetypeTitle
        val shownTitle = if (titleP >= 1f) fullTitle else fullTitle.take((fullTitle.length * titleP).toInt().coerceAtLeast(1))
        val narrativeFull = insights.archetypeNarrative
        val narrP = if (motion) ((time - 960L).toFloat() / 3_400f).coerceIn(0f, 1f) else 1f
        val isWriting = motion && narrP < 1f

        enterPop(c, time, 120) { layer ->
            val kickerText = if (isWriting) tr(R.string.replay_ai_writing_kicker) else tr(R.string.replay_ai_archetype_kicker)
            val kp = type.label(9.5f, withAlpha(pureWhite, 0xCC), 0.14f).apply { textAlign = Paint.Align.CENTER }
            layer.drawText(kickerText.uppercase(), 180f, 290f, kp)
            val tp = type.heading(26f, pureWhite).apply { textAlign = Paint.Align.CENTER }
            layer.drawText(ellipsised(shownTitle, tp, 316f), 180f, 324f, tp)
        }

        // Real-data-only Liquid Glass Trait Pills
        val chips = buildList {
            insights.meanBpm?.takeIf { it > 0 }?.let { add("$it BPM" to cyanGlass) }
            insights.explorationPercent.takeIf { it > 0 && summary.distinctSongs > 0 }?.let { add("$it%" to roseGlass) }
            insights.peakHourLabel?.takeIf { it.isNotBlank() }?.let { add(it to lilacGlass) }
        }
        if (chips.isNotEmpty()) {
            val gap = 10f
            val chipW = (316f - gap * (chips.size - 1)) / chips.size
            chips.forEachIndexed { idx, (chipLabel, tint) ->
                enterPop(c, time, 640 + idx * 65) { layer ->
                    val x = 22f + idx * (chipW + gap)
                    glassRect(layer, x, 342f, x + chipW, 370f, 14f, withAlpha(tint, 0x30), withAlpha(tint, 0x7A))
                    val p = type.body(11f, pureWhite, true).apply { textAlign = Paint.Align.CENTER }
                    layer.drawText(ellipsised(chipLabel, p, chipW - 14f), x + chipW / 2f, 360f, p)
                }
            }
        }

        // Liquid Glass Synthesis card (zero blinking cursor)
        enter(c, time, 280) { layer ->
            glassRect(layer, 22f, 386f, 338f, 544f, 20f, withAlpha(pureWhite, 0x18), withAlpha(pureWhite, 0x34))

            val headerPaint = type.label(9f, accent, 0.08f)
            layer.drawText(tr(R.string.replay_ai_live_header), 36f, 408f, headerPaint)
            val statusBadge = if (isWriting) tr(R.string.replay_ai_generating_badge) else tr(R.string.replay_ai_done_badge)
            val badgePaint = type.label(9f, if (isWriting) withAlpha(pureWhite, 0x88) else emeraldGlass, 0.06f).apply {
                textAlign = Paint.Align.RIGHT
            }
            layer.drawText(statusBadge, 324f, 408f, badgePaint)

            layer.drawLine(36f, 418f, 324f, 418f, Paint().apply {
                color = faded(withAlpha(pureWhite, 0x22))
                strokeWidth = 1f
            })

            val shownChars = if (narrP >= 1f) narrativeFull.length else (narrativeFull.length * narrP).toInt()
            val typedText = narrativeFull.take(shownChars)
            if (typedText.isNotEmpty()) {
                wrapped(layer, typedText, 36f, 440f, 12f, pureWhite, false, 288f, 5)
            }

            val telAlpha = if (!motion) 1f else easeOutCubic(time, 4_200, 420)
            if (telAlpha > 0.02f) {
                text(
                    layer,
                    insights.aiStatusLine,
                    36f,
                    530f,
                    9.5f,
                    withAlpha(accent, (255 * telAlpha).toInt().coerceIn(0, 255)),
                    true,
                    288f,
                )
            }
        }
    }

    // ── 09 · Descubrimientos Musicales (Liquid Glass Spotlight) ─────────────

    private fun drawDiscoveries(c: Canvas, time: Long, accent: Int) {
        enter(c, time, 0) { layer ->
            eyebrow(layer, tr(R.string.replay_discoveries_kicker) + " · " + periodUpper, 22f, 88f, accent)
            val shown = scaled(summary.distinctSongs, easeOutCubic(time, 100, 1_000))
            text(layer, grouped(shown.toLong()), 22f, 160f, 58f, pureWhite, true, 316f)
            text(layer, tr(R.string.replay_discoveries_songs_suffix), 22f, 190f, 16f, withAlpha(pureWhite, 0xCC), true, 316f)
        }

        val discovery = insights.keyDiscovery
        if (discovery != null) {
            enterPop(c, time, 180) { layer ->
                glassRect(layer, 22f, 228f, 338f, 412f, 24f, withAlpha(pureWhite, 0x1C), withAlpha(accent, 0x62))
                val badge = tr(R.string.replay_key_discovery_badge).uppercase()
                val bw = (type.label(9f, obsidian, 0.08f).measureText(badge) + 18f).coerceIn(84f, 190f)
                rect(layer, 38f, 246f, 38f + bw, 268f, 11f, accent)
                text(layer, badge, 47f, 260.5f, 9f, obsidian, true, bw - 18f)

                animatedPosterCover(layer, discovery.song.thumbnailUrl, discovery.song.title, 38f, 284f, 100f, 0f, time, 210, borderColor = withAlpha(pureWhite, 0x55))
                text(layer, discovery.song.title, 152f, 322f, 17f, pureWhite, true, 170f)
                text(layer, discovery.song.artist, 152f, 346f, 12.5f, withAlpha(pureWhite, 0xB8), false, 170f)
                val rankTag = insights.keyDiscoveryRank?.let { " · #$it" }.orEmpty()
                text(layer, formatListening(context, discovery.ms) + rankTag, 152f, 374f, 12f, accent, true, 170f)
            }
        }

        enter(c, time, 310) { layer ->
            glassRect(layer, 22f, 438f, 338f, 520f, 20f, withAlpha(pureWhite, 0x16), withAlpha(pureWhite, 0x34))
            text(layer, tr(R.string.replay_new_voices_label).uppercase(), 38f, 466f, 10f, withAlpha(pureWhite, 0xA8), true, 284f)
            text(
                layer,
                context.replayCount(summary.distinctArtists, R.plurals.replay_artist_count),
                38f,
                500f,
                21f,
                pureWhite,
                true,
                284f,
            )
        }
    }

    // ── 10 · Resumen Final Compartible (Liquid Glass Poster Card) ───────────

    private fun drawSummary(c: Canvas, time: Long, th: ReplaySummaryTheme) {
        enterPop(c, time, 40) { layer ->
            glassRect(layer, 18f, 78f, 342f, 536f, 28f, th.card, withAlpha(th.accent, 0x7A))

            songs.firstOrNull()?.let {
                animatedPosterCover(layer, it.artworkUrl, it.title, 34f, 98f, 84f, 0f, time, 80)
            }
            val archText = insights.archetypeTitle.uppercase()
            val archW = (type.label(9f, th.pillText, 0.08f).measureText(archText) + 18f).coerceIn(88f, 196f)
            rect(layer, 130f, 98f, 130f + archW, 120f, 11f, th.pill)
            text(layer, archText, 139f, 112.5f, 9f, th.pillText, true, archW - 18f)

            text(layer, grouped(summary.minutes), 130f, 156f, 34f, th.ink, true, 196f)

            val equivSummary = formatDurationEquivalent(context, summary.totalMs)
            val holderSuffix = if (holder.isNotBlank()) " · $holder" else ""
            val subLine = equivSummary ?: (tr(R.string.minutes_listened) + holderSuffix)
            text(layer, subLine, 130f, 176f, 10.5f, th.sub, true, 196f)
            if (equivSummary != null && holder.isNotBlank()) {
                text(layer, holder, 130f, 190f, 9.5f, th.sub, true, 196f)
            }

            val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = faded(withAlpha(pureWhite, 0x26))
                strokeWidth = 1.2f
            }
            layer.drawLine(34f, 200f, 326f, 200f, divPaint)

            posterListColumn(layer, tr(R.string.top_artists), artists.map { it.title }, 34f, 222f, th.ink, th.sub)
            posterListColumn(layer, tr(R.string.top_songs), songs.map { it.title }, 186f, 222f, th.ink, th.sub)

            val topAlbumTitle = albums.firstOrNull()?.title?.takeIf { it.isNotBlank() }
            val topGenreTitle = genres.firstOrNull()?.title?.takeIf { it.isNotBlank() }
            if (topAlbumTitle != null || topGenreTitle != null) {
                layer.drawLine(34f, 434f, 326f, 434f, divPaint)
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

            glassRect(layer, 34f, 494f, 180f, 520f, 13f, withAlpha(obsidian, 0x88), withAlpha(pureWhite, 0x2E))
            text(layer, "AURELIS · $periodUpper", 44f, 511f, 9.5f, pureWhite, true, 128f)
            val endPaint = type.label(9f, th.sub, 0.08f).apply { textAlign = Paint.Align.RIGHT }
            layer.drawText("100% LOCAL", 326f, 511f, endPaint)
        }
    }

    // ── Chrome & Liquid Glass Primitives ────────────────────────────────────

    private fun drawSegments(canvas: Canvas, page: ReplayStoryPage, elapsedMs: Long, accent: Int) {
        val idx = pages.indexOf(page).coerceAtLeast(0)
        val segment = (334f - (pages.size - 1) * 4f) / pages.size.coerceAtLeast(1)

        pages.forEachIndexed { i, item ->
            val x = 13f + i * (segment + 4f)
            rect(canvas, x, 12f, x + segment, 15.2f, 2f, 0x38FFFFFF)
            val part = when {
                i < idx -> 1f
                i > idx -> 0f
                else -> (elapsedMs.toFloat() / item.durationMillis()).coerceIn(0f, 1f)
            }
            if (part > 0f) {
                rect(canvas, x, 12f, x + segment * part, 15.2f, 2f, pureWhite)
                if (i == idx && part < 0.99f) {
                    reusableDotPaint.color = accent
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

    private fun drawBrand(canvas: Canvas, accent: Int) {
        val brandTitle = tr(R.string.replay_brand_title)
        val badgeTitlePaint = type.heading(11.5f, pureWhite)
        val periodPaint = type.label(8.5f, accent, 0.06f)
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
            withAlpha(obsidian, 0x88),
            withAlpha(pureWhite, 0x38),
        )

        val emblemCx = pillLeft + 14f
        val emblemCy = pillTop + pillH / 2f
        reusableDotPaint.color = accent
        canvas.drawCircle(emblemCx, emblemCy, 9.5f, reusableDotPaint)
        logo?.apply {
            setTint(obsidian)
            alpha = 255
            setBounds((emblemCx - 6.5f).toInt(), (emblemCy - 4.5f).toInt(), (emblemCx + 6.5f).toInt(), (emblemCy + 4.5f).toInt())
            draw(canvas)
        }

        canvas.drawText(brandTitle, pillLeft + 29f, pillTop + 17f, badgeTitlePaint)
        val tagX = pillLeft + 29f + titleW + 7f
        if (tagX + periodW + 8f <= pillRight) {
            rect(canvas, tagX - 3f, pillTop + 6f, tagX + periodW + 4f, pillTop + 20f, 6f, withAlpha(pureWhite, 0x1E))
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

    private fun collagePoster(c: Canvas, top: Float, time: Long, scale: Float, rows: List<ReplayRow> = songs) {
        val list = (rows + artists).distinctBy { it.artworkUrl ?: it.key }.take(3)
        val positions = listOf(Triple(36f, 20f, -10f), Triple(198f, 22f, 10f), Triple(112f, 0f, 0f))
        list.forEachIndexed { i, row ->
            val pos = positions[i]
            val artSize = (if (i == 2) 136f else 108f) * scale
            animatedPosterCover(c, row.artworkUrl, row.title, pos.first, top + pos.second * scale, artSize, pos.third, time, i * 100)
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
