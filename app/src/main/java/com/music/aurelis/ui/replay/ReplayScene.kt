// SPDX-FileCopyrightText: © 2026 Aurelis
package com.music.aurelis.ui.replay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import com.music.aurelis.R
import com.music.aurelis.data.stats.ReplaySummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Shareable poster colorways for Chapter 10 (Spotify Wrapped-style theme switcher).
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
        bg = 0xFF0A0A0C.toInt(),
        card = 0xFFC8FF3D.toInt(),
        ink = 0xFF0A0A0C.toInt(),
        sub = 0xB80A0A0C.toInt(),
        pill = 0xFF0A0A0C.toInt(),
        pillText = 0xFFC8FF3D.toInt(),
        accent = 0xFFC8FF3D.toInt(),
    ),
    PINK(
        bg = 0xFF14040C.toInt(),
        card = 0xFFFF2E88.toInt(),
        ink = 0xFFFFFFFF.toInt(),
        sub = 0xD2FFFFFF.toInt(),
        pill = 0xFF0A0A0C.toInt(),
        pillText = 0xFFFFFFFF.toInt(),
        accent = 0xFFFF2E88.toInt(),
    ),
    CREAM(
        bg = 0xFF161412.toInt(),
        card = 0xFFF5F1E8.toInt(),
        ink = 0xFF0A0A0C.toInt(),
        sub = 0xB00A0A0C.toInt(),
        pill = 0xFF0A0A0C.toInt(),
        pillText = 0xFFF5F1E8.toInt(),
        accent = 0xFFFF5412.toInt(),
    ),
    VIOLET(
        bg = 0xFF0A0618.toInt(),
        card = 0xFF6D28D9.toInt(),
        ink = 0xFFFFFFFF.toInt(),
        sub = 0xCCFFFFFF.toInt(),
        pill = 0xFFC8FF3D.toInt(),
        pillText = 0xFF0A0A0C.toInt(),
        accent = 0xFFC8FF3D.toInt(),
    ),
}

/** Shared in-session poster colorway so live Replay, PNG poster, and MP4 export stay in sync. */
internal object ReplayThemeState {
    @Volatile
    var selectedSummaryTheme: ReplaySummaryTheme = ReplaySummaryTheme.LIME
}

/**
 * A single 9:16 Spotify Wrapped-inspired editorial Aurelis Replay scene, in logical 360 × 640 units.
 *
 * The live interactive story, share PNG poster, and deterministic MP4 video
 * renderer all share this drawing code with the same scene clock and Aurelis
 * Intelligence insights. No touch state is baked into exported pictures.
 */
/** Peak size of the beat "breathing", as a fraction of the old pump. Low on purpose: it should be felt, not seen. */
private const val BEAT_PULSE_GAIN = 0.45f

internal class ReplayScene(
    private val context: Context,
    private val summary: ReplaySummary,
    private val artwork: Map<String, Bitmap?>,
    private val holder: String = "",
    val insights: ReplayIntelligenceInsights = ReplayIntelligenceBridge.buildInsights(context, summary),
) {
    private val type = Fonts(context)
    val pages = summary.replayPages()
    private val songs = summary.songRows(5)
    private val artists = summary.artistRows(5)
    private val albums = summary.albumRows(5)
    private val genres = summary.genreRows(5)
    private val moments = summary.replayMoments(context)
    private val periodUpper = summary.localizedLabel(context).uppercase()
    private val label = "AURELIS REPLAY · $periodUpper"

    // Spotify Wrapped high-contrast editorial color tokens
    private val pitchBlack = 0xFF0A0A0C.toInt()
    private val pureWhite = Color.WHITE
    private val acidLime = 0xFFC8FF3D.toInt()
    private val spotifyGreen = 0xFF1ED760.toInt()
    private val solarOrange = 0xFFFF5412.toInt()
    private val signalGold = 0xFFFFD60A.toInt()
    private val hotPink = 0xFFFF2E88.toInt()
    private val electricCobalt = 0xFF1D4ED8.toInt()
    private val editorialCream = 0xFFF5F1E8.toInt()
    private val acidYellow = 0xFFFACC15.toInt()
    private val deepEmerald = 0xFF064E3B.toInt()
    private val emeraldGlow = 0xFF10B981.toInt()
    private val ultraViolet = 0xFF6D28D9.toInt()
    private val skyCobalt = 0xFF0284C7.toInt()
    private val skyCyan = 0xFF38BDF8.toInt()

    private val logo = context.getDrawable(R.drawable.ic_logo)?.mutate()?.apply { setTint(Color.WHITE) }

    fun accentColor(page: ReplayStoryPage): Int = when (page) {
        ReplayStoryPage.INTRO -> acidLime
        ReplayStoryPage.MINUTES -> signalGold
        ReplayStoryPage.ARTISTS -> acidLime
        ReplayStoryPage.SONGS -> acidLime
        ReplayStoryPage.ALBUMS -> solarOrange
        ReplayStoryPage.GENRES -> pitchBlack
        ReplayStoryPage.ANNUAL_MOMENTS -> acidLime
        ReplayStoryPage.AI_PERSONALITY -> acidLime
        ReplayStoryPage.DISCOVERIES -> acidLime
        ReplayStoryPage.SUMMARY -> ReplayThemeState.selectedSummaryTheme.accent
        else -> acidLime
    }

    private fun chapterBackdropColor(page: ReplayStoryPage, summaryTheme: ReplaySummaryTheme): Int = when (page) {
        ReplayStoryPage.INTRO -> pitchBlack
        ReplayStoryPage.MINUTES -> solarOrange
        ReplayStoryPage.ARTISTS -> hotPink
        ReplayStoryPage.SONGS -> electricCobalt
        ReplayStoryPage.ALBUMS -> editorialCream
        ReplayStoryPage.GENRES -> acidYellow
        ReplayStoryPage.ANNUAL_MOMENTS -> deepEmerald
        ReplayStoryPage.AI_PERSONALITY -> ultraViolet
        ReplayStoryPage.DISCOVERIES -> skyCobalt
        ReplayStoryPage.SUMMARY -> summaryTheme.bg
        else -> deepEmerald
    }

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
    ) {
        layerAlpha = 1f
        type.alphaScale = 1f
        val time = if (motion) elapsedMs.coerceAtLeast(0L) else 1_800L
        val accent = if (page == ReplayStoryPage.SUMMARY) summaryTheme.accent else accentColor(page)
        val bgColor = chapterBackdropColor(page, summaryTheme)

        // Full-bleed edge-to-edge color-blocked editorial backdrop
        canvas.drawColor(bgColor)

        // Breathing pulse for the background shapes only. Text, numbers and covers
        // never scale with it: that rhythmic rescale read as the content jumping.
        // The pulse runs on the card's own clock, never on the audio position: the
        // audio clock arrives in coarse ticks and switching between the two clocks
        // when playback started shifted the phase and made the shapes snap. It
        // fades in with the card instead of switching on at full strength.
        var pulseBpm = bpmFor(track)
        while (pulseBpm > 110.0) pulseBpm /= 2.0
        val beatPeriodMs = 60_000.0 / pulseBpm
        val beatRamp = easeOutCubic(time, 0, 900)
        val beatWave = if (playing && motion) {
            (0.5 - 0.5 * cos(2.0 * PI * time / beatPeriodMs)).toFloat() * BEAT_PULSE_GAIN * beatRamp
        } else 0f

        // Uniform 1:1 logical scaling (360 x 640) so circles, covers, and type never distort
        val scale = minOf(width / 360f, height / 640f)
        val offsetX = (width - 360f * scale) / 2f
        val offsetY = (height - 640f * scale) / 2f
        val saved = canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)

        // Draw chapter-specific bold editorial background geometry + lightweight milestone particles
        drawChapterGeometry(canvas, page, time, motion, beatWave, summaryTheme)
        if (motion && page in setOf(
                ReplayStoryPage.MINUTES,
                ReplayStoryPage.SONGS,
                ReplayStoryPage.AI_PERSONALITY,
                ReplayStoryPage.DISCOVERIES,
                ReplayStoryPage.SUMMARY,
            )
        ) {
            drawMilestoneParticles(canvas, time, accent, beatWave)
        }

        val body = canvas.save()
        canvas.clipRect(0f, 56f, 360f, 568f)
        when (page) {
            ReplayStoryPage.INTRO -> drawIntro(canvas, time, motion, beatWave)
            ReplayStoryPage.MINUTES -> drawMinutes(canvas, time, beatWave)
            ReplayStoryPage.ARTISTS -> drawArtists(canvas, time, beatWave)
            ReplayStoryPage.SONGS -> drawSongs(canvas, time, beatWave)
            ReplayStoryPage.ALBUMS -> drawAlbums(canvas, time, motion, beatWave)
            ReplayStoryPage.GENRES -> drawGenres(canvas, time, beatWave)
            ReplayStoryPage.ANNUAL_MOMENTS -> drawEvolution(canvas, time, beatWave)
            ReplayStoryPage.AI_PERSONALITY -> drawAiPersonality(canvas, time, motion, beatWave)
            ReplayStoryPage.DISCOVERIES -> drawDiscoveries(canvas, time, beatWave)
            ReplayStoryPage.SUMMARY -> drawSummary(canvas, time, beatWave, summaryTheme)
            else -> drawEvolution(canvas, time, beatWave)
        }
        canvas.restoreToCount(body)

        if (includeNowPlaying) track?.let { nowPlaying(canvas, it, accent, time, playing && motion, beatWave) }
        if (includeProgress) drawSegments(canvas, page, elapsedMs, accent)
        if (includeBrand) drawBrand(canvas, page, time, motion)
        canvas.restoreToCount(saved)
    }

    /** Fixed overlay on the live pager; the watermark never travels with a swipe. */
    fun drawChrome(
        canvas: Canvas,
        width: Float,
        height: Float,
        page: ReplayStoryPage,
        elapsedMs: Long,
        motion: Boolean,
    ) {
        val scale = minOf(width / 360f, height / 640f)
        val offsetX = (width - 360f * scale) / 2f
        val offsetY = (height - 640f * scale) / 2f
        val saved = canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        drawSegments(canvas, page, elapsedMs, accentColor(page))
        drawBrand(canvas, page, elapsedMs, motion)
        canvas.restoreToCount(saved)
    }

    // ── Chapter Editorial Geometry (Spotify Wrapped Pop-Art / Swiss Shapes) ──

    private fun drawChapterGeometry(
        c: Canvas,
        page: ReplayStoryPage,
        time: Long,
        motion: Boolean,
        beatWave: Float,
        summaryTheme: ReplaySummaryTheme,
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val drift = if (motion) sin(time / 1_400.0).toFloat() else 0f
        when (page) {
            ReplayStoryPage.INTRO -> {
                // Rotating acid-lime conic sweep top-right
                val cx = 315f
                val cy = 148f
                val r = 138f + 10f * beatWave
                c.save()
                val rot = if (motion) (time / 42f) % 360f else 25f
                c.rotate(rot, cx, cy)
                p.shader = SweepGradient(
                    cx, cy,
                    intArrayOf(acidLime, spotifyGreen, pitchBlack, acidLime),
                    floatArrayOf(0f, 0.34f, 0.72f, 1f),
                )
                c.drawCircle(cx, cy, r, p)
                p.shader = null
                c.restore()

                // Bold hot-pink circle bottom-left
                p.color = hotPink
                c.drawCircle(24f + drift * 6f, 442f, 118f + 6f * beatWave, p)

                // Tilted kinetic marquee ribbon
                c.save()
                c.rotate(-6.5f, 180f, 344f)
                p.color = acidLime
                c.drawRect(-30f, 328f, 390f, 358f, p)
                p.color = pitchBlack
                p.style = Paint.Style.STROKE
                p.strokeWidth = 2.5f
                c.drawLine(-30f, 328f, 390f, 328f, p)
                c.drawLine(-30f, 358f, 390f, 358f, p)
                p.style = Paint.Style.FILL
                val ribbonText = "AURELIS REPLAY  ✦  $periodUpper  ✦  100% LOCAL  ✦  "
                val tp = type.label(11f, pitchBlack, 0.10f)
                // The loop period is the real width of one repeat, so the wrap
                // is invisible (a hard-coded period made the band jump each cycle).
                val period = tp.measureText(ribbonText).coerceAtLeast(64f)
                val scrollPx = if (motion) (time * 0.045f) % period else 0f
                var rx = -scrollPx
                while (rx < 400f) {
                    c.drawText(ribbonText, rx, 347f, tp)
                    rx += period
                }
                c.restore()
            }

            ReplayStoryPage.MINUTES -> {
                p.color = pitchBlack
                c.drawCircle(332f, 76f + drift * 5f, 96f + 6f * beatWave, p)
                c.save()
                c.rotate(14f + drift * 3f, 30f, 456f)
                p.color = signalGold
                c.drawRoundRect(RectF(-44f, 376f, 118f, 538f), 26f, 26f, p)
                c.restore()
            }

            ReplayStoryPage.ARTISTS -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = 18f
                p.color = withAlpha(pitchBlack, 0x36)
                c.drawCircle(180f, 260f, 152f + 12f * beatWave, p)
                p.strokeWidth = 10f
                p.color = withAlpha(acidLime, 0xD8)
                c.drawCircle(180f, 260f, 114f + 7f * beatWave, p)
                p.style = Paint.Style.FILL
            }

            ReplayStoryPage.SONGS -> {
                c.save()
                c.rotate(13f, 280f, 240f)
                p.color = withAlpha(pitchBlack, 0x5A)
                c.drawRect(195f, -60f, 420f, 680f, p)
                c.restore()
            }

            ReplayStoryPage.ALBUMS -> {
                // Swiss editorial vertical color stripes on right edge
                p.color = solarOrange
                c.drawRect(322f, 0f, 360f, 640f, p)
                p.color = acidLime
                c.drawRect(306f, 0f, 322f, 640f, p)
                p.color = pitchBlack
                p.strokeWidth = 2.5f
                c.drawLine(322f, 0f, 322f, 640f, p)
                c.drawLine(306f, 0f, 306f, 640f, p)
            }

            ReplayStoryPage.GENRES -> {
                p.color = withAlpha(pitchBlack, 0x14)
                c.drawCircle(318f, 108f, 88f + 5f * beatWave, p)
            }

            ReplayStoryPage.ANNUAL_MOMENTS -> {
                p.color = withAlpha(emeraldGlow, 0x52)
                c.drawCircle(24f + drift * 6f, 180f, 116f + 8f * beatWave, p)
            }

            ReplayStoryPage.AI_PERSONALITY -> {
                p.color = withAlpha(pitchBlack, 0x26)
                c.drawCircle(180f, 212f, 136f + 9f * beatWave, p)
            }

            ReplayStoryPage.DISCOVERIES -> {
                p.color = acidLime
                c.drawCircle(328f, 412f + drift * 5f, 94f + 7f * beatWave, p)
            }

            ReplayStoryPage.SUMMARY -> {
                p.color = withAlpha(summaryTheme.accent, 0x24)
                c.drawCircle(310f, 100f, 118f + 8f * beatWave, p)
            }

            else -> Unit
        }
    }

    // ── 01 · Intro: Aurelis Replay ───────────────────────────────────────────

    private fun drawIntro(c: Canvas, time: Long, motion: Boolean, beatWave: Float) {
        var titleTop = 128f
        if (holder.isNotBlank()) {
            enterPop(c, time, 0) { layer ->
                val pillText = holder.uppercase()
                val w = (type.label(10.5f, pitchBlack, 0.08f).measureText(pillText) + 26f).coerceIn(72f, 230f)
                posterRect(layer, 22f, 76f, 22f + w, 102f, 13f, acidLime, pitchBlack, shadowOffset = 3.5f)
                text(layer, pillText, 35f, 93f, 10.5f, pitchBlack, true, w - 26f)
            }
            titleTop = 148f
        } else {
            enterPop(c, time, 0) { layer ->
                val w = (type.label(10.5f, pitchBlack, 0.08f).measureText(label) + 24f).coerceIn(110f, 280f)
                posterRect(layer, 22f, 76f, 22f + w, 102f, 13f, acidLime, pitchBlack, shadowOffset = 3.5f)
                text(layer, label, 34f, 93f, 10f, pitchBlack, true, w - 24f)
            }
            titleTop = 148f
        }

        val introTitleRes = when (summary.period) {
            com.music.aurelis.data.stats.ReplayPeriod.THIS_MONTH -> R.string.replay_intro_monthly_title
            com.music.aurelis.data.stats.ReplayPeriod.THIS_YEAR -> R.string.replay_intro_yearly_title
            com.music.aurelis.data.stats.ReplayPeriod.ALL_TIME -> R.string.replay_intro_all_time_title
            else -> R.string.replay2_intro
        }
        val introSubtitleRes = when (summary.period) {
            com.music.aurelis.data.stats.ReplayPeriod.THIS_MONTH -> R.string.replay_intro_monthly_subtitle
            com.music.aurelis.data.stats.ReplayPeriod.THIS_YEAR -> R.string.replay_intro_yearly_subtitle
            com.music.aurelis.data.stats.ReplayPeriod.ALL_TIME -> R.string.replay_intro_all_time_subtitle
            else -> R.string.replay2_intro_subtitle
        }
        val lines = tr(introTitleRes).split('\n').take(3)
        lines.forEachIndexed { i, line ->
            enter(c, time, 75 + i * 95, rise = 32f) { layer ->
                text(
                    layer,
                    line.uppercase(),
                    22f,
                    titleTop + i * 42f,
                    38f,
                    if (i == lines.lastIndex) acidLime else pureWhite,
                    true,
                    316f,
                )
            }
        }

        // Stacked neo-poster album covers with black border & hard shadow
        collagePoster(c, titleTop + 126f, time, 0.955f, songs)

        enter(c, time, 420, rise = 18f) { layer ->
            posterRect(layer, 22f, 492f, 338f, 548f, 16f, withAlpha(pitchBlack, 0xD8), withAlpha(pureWhite, 0x38), shadowOffset = 0f)
            wrapped(layer, tr(introSubtitleRes), 36f, 514f, 12f, pureWhite, true, 288f, 2)
        }
    }

    // ── 02 · Resumen de Actividad (Solar Orange + Kinetic Odometer) ──────────

    private fun drawMinutes(c: Canvas, time: Long, beatWave: Float) {
        enter(c, time, 0, rise = 20f) { layer ->
            eyebrow(layer, tr(R.string.replay_activity_kicker) + " · " + periodUpper, 22f, 88f, withAlpha(pitchBlack, 0xCC))
            titleColored(layer, tr(R.string.replay2_minutes_title), 22f, 124f, 27f, 2, pitchBlack)
        }

        val countProgress = easeOutCubic(time, 120, 1_150)
        val minutesShown = scaled(summary.minutes, countProgress)

        enterPop(c, time, 120) { layer ->
            posterRect(layer, 22f, 186f, 338f, 356f, 24f, pitchBlack, pitchBlack, shadowOffset = 6f)
            eyebrow(layer, tr(R.string.minutes_listened), 38f, 214f, signalGold)
            val pop = 0.94f + 0.06f * easeOutBack(time, 120, 680)
            val equivText = formatDurationEquivalent(context, summary.totalMs)
            val s = layer.save()
            layer.scale(pop, pop, 38f, 270f)
            text(layer, grouped(minutesShown), 38f, if (equivText != null) 280f else 294f, 56f, pureWhite, true, 284f)
            layer.restoreToCount(s)
            if (equivText != null) {
                text(layer, equivText, 38f, 308f, 13f, pureWhite, true, 284f)
            }
            val peakText = summary.peakHour?.let {
                context.getString(R.string.listen_most_around, formatHour(context, it))
            } ?: periodUpper
            text(layer, peakText, 38f, 336f, 11.5f, acidLime, true, 284f)
        }

        // 3 high-contrast color-blocked editorial stat tiles
        val stats = listOf(
            Triple(grouped(scaled(summary.totalPlays, countProgress).toLong()), tr(R.string.replay_stat_plays), editorialCream),
            Triple(grouped(scaled(summary.distinctSongs, countProgress).toLong()), tr(R.string.songs), acidLime),
            Triple(grouped(scaled(summary.distinctArtists, countProgress).toLong()), tr(R.string.artists), pureWhite),
        )
        val tileW = 98f
        stats.forEachIndexed { i, (valStr, lbl, fill) ->
            enter(c, time, 250 + i * 85, rise = 22f) { layer ->
                val x = 22f + i * (tileW + 11f)
                posterRect(layer, x, 378f, x + tileW, 464f, 16f, fill, pitchBlack, shadowOffset = 4f)
                text(layer, valStr, x + 12f, 418f, 22f, pitchBlack, true, tileW - 24f)
                text(layer, lbl.uppercase(), x + 12f, 444f, 9.5f, withAlpha(pitchBlack, 0xB8), true, tileW - 24f)
            }
        }

        // Bottom mini-covers strip with black frame
        val showcase = (songs + artists).distinctBy { it.artworkUrl ?: it.key }.take(3)
        showcase.forEachIndexed { i, row ->
            animatedPosterCover(c, row.artworkUrl, row.title, 42f + i * 96f, 486f, 64f, (i - 1) * 6f, time, 360 + i * 85)
        }
    }

    // ── 03 · Artista Más Escuchado (Hot Magenta + BPM Pulse Rings) ───────────

    private fun drawArtists(c: Canvas, time: Long, beatWave: Float) {
        enterPop(c, time, 0) { layer ->
            val kickerRes = if (summary.period == com.music.aurelis.data.stats.ReplayPeriod.THIS_YEAR) {
                R.string.replay_top_artist_kicker
            } else {
                R.string.replay_top_artist_period_kicker
            }
            val kicker = tr(kickerRes).uppercase()
            val w = (type.label(10f, acidLime, 0.10f).measureText(kicker) + 22f).coerceIn(96f, 240f)
            posterRect(layer, 22f, 74f, 22f + w, 98f, 8f, pitchBlack, pitchBlack, shadowOffset = 3f)
            text(layer, kicker, 33f, 90f, 10f, acidLime, true, w - 22f)
        }

        val lead = artists.firstOrNull() ?: return
        enter(c, time, 70, rise = 24f) { layer ->
            text(layer, lead.title, 22f, 142f, 36f, pureWhite, true, 316f)
        }

        // BPM-reactive tilted portrait with hard shadow + overlapping Acid Lime % badge
        val artPulse = 1f
        val ps = c.save()
        c.scale(artPulse, artPulse, 180f, 270f)
        animatedPosterCover(c, lead.artworkUrl, lead.title, 86f, 174f, 188f, -3.5f, time, 110)
        c.restoreToCount(ps)

        val sharePct = if (summary.totalMs > 0L) {
            ((lead.ms.toDouble() / summary.totalMs.toDouble()) * 100.0).roundToInt().coerceIn(1, 100)
        } else 0

        if (sharePct > 0) {
            enterPop(c, time, 220) { layer ->
                val shareRes = if (summary.period == com.music.aurelis.data.stats.ReplayPeriod.THIS_YEAR) {
                    R.string.replay_year_share_pct
                } else {
                    R.string.replay_period_share_pct
                }
                val shareTxt = context.getString(shareRes, sharePct)
                val sw = (type.heading(13f, pitchBlack).measureText(shareTxt) + 24f).coerceIn(98f, 220f)
                val sx = (292f - sw).coerceAtLeast(140f)
                posterRect(layer, sx, 344f, sx + sw, 378f, 12f, acidLime, pitchBlack, shadowOffset = 4f)
                text(layer, shareTxt, sx + 12f, 366f, 13f, pitchBlack, true, sw - 24f)
            }
        }

        enter(c, time, 280, rise = 16f) { layer ->
            val listenTxt = formatListening(context, lead.ms)
            val lw = (type.heading(12f, pitchBlack).measureText(listenTxt) + 26f).coerceIn(100f, 260f)
            val lx = (360f - lw) / 2f
            posterRect(layer, lx, 398f, lx + lw, 428f, 15f, pureWhite, pitchBlack, shadowOffset = 3f)
            text(layer, listenTxt, lx + 13f, 417.5f, 12f, pitchBlack, true, lw - 26f)
        }

        // #2 to #4 black runner-up pills
        var x = 22f
        var y = 450f
        artists.drop(1).take(3).forEachIndexed { i, row ->
            val chipText = "#${i + 2}  ${row.title}"
            val w = (type.body(11.5f, pureWhite, true).measureText(chipText) + 24f).coerceIn(64f, 160f)
            if (x + w > 338f) {
                x = 22f
                y += 38f
            }
            if (y < 528f) {
                enter(c, time, 330 + i * 75, rise = 14f) { layer ->
                    posterRect(layer, x, y, x + w, y + 30f, 15f, pitchBlack, pitchBlack, shadowOffset = 0f)
                    text(layer, chipText, x + 12f, y + 19.5f, 11.5f, pureWhite, true, w - 24f)
                }
            }
            x += w + 8f
        }
    }

    // ── 04 · Top 5 Canciones (Electric Cobalt + Bold Neon Cards) ─────────────

    private fun drawSongs(c: Canvas, time: Long, beatWave: Float) {
        enter(c, time, 0, rise = 18f) { layer ->
            eyebrow(layer, tr(R.string.replay_top_songs_kicker) + " · " + periodUpper, 22f, 88f, acidLime)
            titleColored(layer, tr(R.string.replay_top_songs_headline), 22f, 124f, 28f, 2, pureWhite)
        }

        val maxMs = (songs.firstOrNull()?.ms ?: 1L).coerceAtLeast(1L)
        songs.forEachIndexed { i, row ->
            enterSlide(c, time, 120 + i * 78) { layer ->
                val isFirst = i == 0
                val y = if (isFirst) 172f else 256f + (i - 1) * 70f
                val cardH = if (isFirst) 74f else 62f
                val fill = if (isFirst) acidLime else withAlpha(pitchBlack, 0xE8)
                val titleCol = if (isFirst) pitchBlack else pureWhite
                val subCol = if (isFirst) withAlpha(pitchBlack, 0xBC) else withAlpha(pureWhite, 0xB8)
                val rankCol = if (isFirst) pitchBlack else acidLime

                posterRect(layer, 22f, y, 338f, y + cardH, 16f, fill, pitchBlack, shadowOffset = if (isFirst) 5f else 3f)

                val rankStr = (i + 1).toString().padStart(2, '0')
                text(layer, rankStr, 32f, y + cardH * 0.56f, if (isFirst) 15f else 13f, rankCol, true, 26f)

                val artSize = if (isFirst) 48f else 42f
                cover(layer, row.artworkUrl, row.title, 60f, y + (cardH - artSize) / 2f, artSize)

                val textX = 60f + artSize + 10f
                val maxTextW = 326f - textX
                text(layer, row.title, textX, y + if (isFirst) 25f else 22f, if (isFirst) 13.5f else 12.5f, titleCol, true, maxTextW)
                val meta = listOfNotNull(
                    row.subtitle,
                    context.replayCount(row.plays, R.plurals.replay_play_count),
                ).joinToString(" · ")
                text(layer, meta, textX, y + if (isFirst) 42f else 38f, 10f, subCol, false, maxTextW)

                // Animated bold progress bar
                val barY = y + cardH - 13f
                val trackBg = if (isFirst) withAlpha(pitchBlack, 0x32) else withAlpha(pureWhite, 0x24)
                val barFill = if (isFirst) pitchBlack else acidLime
                rect(layer, textX, barY, 326f, barY + 4.5f, 2.5f, trackBg)
                val fraction = (row.ms.toDouble() / maxMs.toDouble()).toFloat().coerceIn(0.10f, 1f)
                val fillW = (326f - textX) * fraction * easeOutCubic(time, 260 + i * 80, 760)
                rect(layer, textX, barY, textX + fillW, barY + 4.5f, 2.5f, barFill)
                if (fillW > 5f && isFirst) {
                    layer.drawCircle(
                        textX + fillW,
                        barY + 2.25f,
                        3.5f + 2f * beatWave,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = faded(pitchBlack) },
                    )
                }
            }
        }
    }

    // ── 05 · Álbumes Favoritos (Swiss Cream + Spinning Vinyl) ────────────────

    private fun drawAlbums(c: Canvas, time: Long, motion: Boolean, beatWave: Float) {
        enterPop(c, time, 0) { layer ->
            val kicker = tr(R.string.replay_album_number_one).uppercase()
            val w = (type.label(10f, pureWhite, 0.10f).measureText(kicker) + 22f).coerceIn(96f, 230f)
            posterRect(layer, 22f, 74f, 22f + w, 98f, 8f, pitchBlack, pitchBlack, shadowOffset = 3f)
            text(layer, kicker, 33f, 90f, 10f, pureWhite, true, w - 22f)
        }

        val lead = albums.firstOrNull()
        if (lead != null) {
            enter(c, time, 75, rise = 22f) { layer ->
                titleColored(layer, lead.title, 22f, 134f, 30f, 2, pitchBlack, maxWidth = 272f)
                lead.subtitle?.let { sub ->
                    text(layer, sub, 22f, 186f, 13.5f, withAlpha(pitchBlack, 0xB8), true, 272f)
                }
            }

            // Rotating vinyl disc peeking out from behind the #1 album sleeve
            val vinylReveal = easeOutCubic(time, 120, 540)
            withLayerAlpha(vinylReveal) {
                val vinylCx = 216f
                val vinylCy = 304f
                val vinylR = 76f + 3f * beatWave
                c.save()
                val spin = if (motion) (time / 24f) % 360f else 30f
                c.rotate(spin, vinylCx, vinylCy)
                val vp = Paint(Paint.ANTI_ALIAS_FLAG)
                vp.color = faded(pitchBlack)
                c.drawCircle(vinylCx, vinylCy, vinylR, vp)
                vp.style = Paint.Style.STROKE
                vp.strokeWidth = 1.2f
                vp.color = faded(withAlpha(pureWhite, 0x26))
                c.drawCircle(vinylCx, vinylCy, vinylR * 0.78f, vp)
                c.drawCircle(vinylCx, vinylCy, vinylR * 0.58f, vp)
                vp.style = Paint.Style.FILL
                vp.color = faded(solarOrange)
                c.drawCircle(vinylCx, vinylCy, 24f, vp)
                vp.color = faded(pitchBlack)
                c.drawCircle(vinylCx, vinylCy, 6f, vp)
                c.restore()
            }

            animatedPosterCover(c, lead.artworkUrl, lead.title, 46f, 214f, 176f, -2f, time, 120)

            // Dual high-contrast bottom cards
            enter(c, time, 260, rise = 20f) { layer ->
                posterRect(layer, 22f, 434f, 154f, 520f, 18f, pitchBlack, pitchBlack, shadowOffset = 4f)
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
                text(layer, albumDuration, 34f, 476f, 24f, acidLime, true, 108f)
                wrapped(layer, albumCaption, 34f, 496f, 9f, withAlpha(pureWhite, 0xC4), true, 108f, 2)
            }
            enter(c, time, 340, rise = 20f) { layer ->
                posterRect(layer, 166f, 434f, 294f, 520f, 18f, pureWhite, pitchBlack, shadowOffset = 4f)
                text(layer, grouped(summary.distinctAlbums.toLong()), 178f, 476f, 26f, pitchBlack, true, 104f)
                wrapped(layer, tr(R.string.different_albums).uppercase(), 178f, 496f, 9f, withAlpha(pitchBlack, 0xB8), true, 104f, 2)
            }
        }
    }

    // ── 06 · Géneros Predominantes (Acid Yellow + Stacked Bold Bars) ─────────

    private fun drawGenres(c: Canvas, time: Long, beatWave: Float) {
        enter(c, time, 0, rise = 20f) { layer ->
            eyebrow(layer, tr(R.string.replay_genres_kicker), 22f, 88f, withAlpha(pitchBlack, 0xC0))
            titleColored(layer, tr(R.string.replay_genres_headline), 22f, 126f, 31f, 2, pitchBlack)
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
        val barColors = listOf(pitchBlack, electricCobalt, hotPink, solarOrange)

        shareList.take(4).forEachIndexed { i, (genreName, pct) ->
            enterSlide(c, time, 130 + i * 90) { layer ->
                val y = 206f + i * 72f
                val animP = easeOutCubic(time, 180 + i * 90, 880)
                val animatedPct = scaled(pct, animP)

                text(layer, "${i + 1}. $genreName", 22f, y + 16f, 14f, pitchBlack, true, 246f)
                val pctPaint = type.heading(16f, pitchBlack).apply { textAlign = Paint.Align.RIGHT }
                layer.drawText("$animatedPct%", 338f, y + 16f, pctPaint)

                // Thick Spotify Wrapped track + bold colored fill
                posterRect(layer, 22f, y + 24f, 338f, y + 54f, 11f, withAlpha(pitchBlack, 0x22), pitchBlack, shadowOffset = 0f)
                val fillFrac = (pct / 100f * 1.95f).coerceIn(0.24f, 1f) * animP
                val fillRight = 25f + (310f * fillFrac).coerceAtLeast(20f)
                rect(layer, 25f, y + 27f, fillRight, y + 51f, 8f, barColors[i % barColors.size])
                if (i == 0 && fillFrac > 0.45f) {
                    val badgeScale = 1f
                    val s = layer.save()
                    layer.scale(badgeScale, badgeScale, 36f, y + 39f)
                    text(layer, tr(R.string.replay_primary_genre_badge).uppercase(), 34f, y + 43f, 9.5f, acidYellow, true, fillRight - 44f)
                    layer.restoreToCount(s)
                }
            }
        }

        // Bottom black banner highlighting top artist
        enter(c, time, 460, rise = 16f) { layer ->
            val topArtistName = artists.firstOrNull()?.title
            val caption = if (!topArtistName.isNullOrBlank()) {
                context.getString(R.string.replay_genre_driven_by, topArtistName)
            } else {
                tr(R.string.replay2_genres_count) + ": " + grouped(summary.genres.size.toLong())
            }
            posterRect(layer, 22f, 500f, 338f, 546f, 15f, pitchBlack, pitchBlack, shadowOffset = 4f)
            text(layer, caption, 36f, 527f, 12f, pureWhite, true, 288f)
        }
    }

    // ── 07 · Evolución y Momentos (Emerald + Rising Monthly Bars) ────────────

    private fun drawEvolution(c: Canvas, time: Long, beatWave: Float) {
        enterPop(c, time, 0) { layer ->
            val kicker = tr(R.string.replay_evolution_kicker).uppercase()
            val w = (type.label(10f, pitchBlack, 0.10f).measureText(kicker) + 22f).coerceIn(96f, 240f)
            posterRect(layer, 22f, 74f, 22f + w, 98f, 12f, acidLime, pitchBlack, shadowOffset = 3f)
            text(layer, kicker, 33f, 90f, 10f, pitchBlack, true, w - 22f)
        }

        enter(c, time, 65, rise = 20f) { layer ->
            val topMonthName = summary.annual?.months?.maxByOrNull { it.milliseconds }?.month?.format(
                java.time.format.DateTimeFormatter.ofPattern("LLLL", context.resources.configuration.locales[0]),
            )
            val headline = if (!topMonthName.isNullOrBlank()) {
                context.getString(R.string.replay_evolution_peak_headline, topMonthName)
            } else {
                tr(R.string.replay2_moments_title)
            }
            titleColored(layer, headline, 22f, 134f, 28f, 2, pureWhite)
        }

        // Bold Black Monthly Bar Evolution Poster Card
        enterPop(c, time, 140) { layer ->
            posterRect(layer, 22f, 202f, 338f, 396f, 22f, pitchBlack, pitchBlack, shadowOffset = 6f)
            text(layer, periodUpper, 38f, 228f, 10.5f, withAlpha(pureWhite, 0xAA), true, 120f)
            val peakLabel = summary.busiestDay?.let {
                formatDay(context, it).uppercase() + " · " + formatListening(context, summary.busiestDayMs)
            } ?: periodUpper
            val peakPaint = type.label(10f, acidLime, 0.06f).apply { textAlign = Paint.Align.RIGHT }
            layer.drawText(ellipsised(peakLabel, peakPaint, 180f), 322f, 228f, peakPaint)

            drawMonthlyBars(layer, time, beatWave)
        }

        // Dual Color-Blocked Cards: Favorite Hour (Acid Lime) + Active Streak / Plays (Solar Orange)
        val peakHourText = summary.peakHour?.let { formatHour(context, it) }
        val streakDays = summary.annual?.longestStreak ?: 0
        val secondLabel = if (streakDays > 1) tr(R.string.replay_active_streak) else tr(R.string.replay_stat_plays)
        val secondValue = if (streakDays > 1) {
            context.getString(R.string.rewind_days, grouped(streakDays.toLong()))
        } else {
            grouped(summary.totalPlays.toLong())
        }

        if (peakHourText != null) {
            enter(c, time, 280, rise = 20f) { layer ->
                posterRect(layer, 22f, 418f, 174f, 522f, 18f, acidLime, pitchBlack, shadowOffset = 4f)
                wrapped(layer, tr(R.string.replay_favorite_hour).uppercase(), 34f, 442f, 9.5f, withAlpha(pitchBlack, 0xB8), true, 128f, 2)
                text(layer, peakHourText, 34f, 492f, 23f, pitchBlack, true, 128f)
            }
            enter(c, time, 355, rise = 20f) { layer ->
                posterRect(layer, 186f, 418f, 338f, 522f, 18f, solarOrange, pitchBlack, shadowOffset = 4f)
                wrapped(layer, secondLabel.uppercase(), 198f, 442f, 9.5f, withAlpha(pureWhite, 0xD8), true, 128f, 2)
                text(layer, secondValue, 198f, 492f, 23f, pureWhite, true, 128f)
            }
        } else {
            enter(c, time, 280, rise = 20f) { layer ->
                posterRect(layer, 22f, 418f, 338f, 522f, 18f, solarOrange, pitchBlack, shadowOffset = 4f)
                wrapped(layer, secondLabel.uppercase(), 38f, 442f, 9.5f, withAlpha(pureWhite, 0xD8), true, 284f, 2)
                text(layer, secondValue, 38f, 492f, 26f, pureWhite, true, 284f)
            }
        }
    }

    private fun drawMonthlyBars(c: Canvas, time: Long, beatWave: Float) {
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
        val bottom = 366f
        val maxH = 114f
        val count = series.size.coerceAtLeast(1)
        val gap = 5f
        val barW = ((right - left) - gap * (count - 1)) / count

        series.forEachIndexed { idx, (lbl, v) ->
            val x = left + idx * (barW + gap)
            val norm = (v / maxVal).coerceIn(0.10f, 1f)
            val grow = easeOutBack(time, 200 + idx * 45, 620).coerceIn(0f, 1.06f)
            val isPeak = idx == peakIdx
            val h = (maxH * norm * grow + (if (isPeak) 5f * beatWave else 0f)).coerceAtMost(maxH + 6f)
            val color = if (isPeak) acidLime else withAlpha(pureWhite, 0xE2)
            rect(c, x, bottom - h, x + barW, bottom, 4f, color)
            val lp = type.label(8.5f, if (isPeak) acidLime else withAlpha(pureWhite, 0xA8), 0.04f).apply {
                textAlign = Paint.Align.CENTER
            }
            c.drawText(lbl, x + barW / 2f, bottom + 15f, lp)
        }
    }

    // ── 08 · Personalidad Musical (Ultraviolet + Aura Sonora Rings) ──────────

    private fun drawAiPersonality(c: Canvas, time: Long, motion: Boolean, beatWave: Float) {
        val cx = 180f
        val cy = 192f

        enterPop(c, time, 0) { layer ->
            val badgeText = "✦  " + tr(R.string.replay_ai_badge).uppercase()
            val w = (type.label(9.5f, acidLime, 0.10f).measureText(badgeText) + 34f).coerceIn(160f, 276f)
            val bx = (360f - w) / 2f
            posterRect(layer, bx, 72f, bx + w, 98f, 13f, pitchBlack, withAlpha(acidLime, 0x88), shadowOffset = 3f)
            val bp = type.label(9.5f, acidLime, 0.10f).apply { textAlign = Paint.Align.CENTER }
            layer.drawText(badgeText, 180f, 88.5f, bp)
            // Live AI pulse indicator dot
            val dotAlpha = if (motion) (140 + 115 * abs(sin(time / 240.0))).toInt().coerceIn(80, 255) else 255
            layer.drawCircle(bx + w - 13f, 85f, 3.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = faded(withAlpha(acidLime, dotAlpha)) })
        }

        // Bold Aura Sonora 3-ring concentric graphic arcs
        val auraReveal = easeOutCubic(time, 40, 480)
        withLayerAlpha(auraReveal) {
            val arcProgress = easeOutCubic(time, 80, 1_000)
            val arcSpecs = listOf(
                Triple(68f, insights.explorationScore, acidLime),
                Triple(52f, insights.rhythmScore, hotPink),
                Triple(36f, insights.intensityScore, skyCyan),
            )
            val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 6.5f
                color = faded(withAlpha(pureWhite, 0x24))
            }
            val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 6.5f
                strokeCap = Paint.Cap.ROUND
            }
            // Smooth oscillation instead of a wrapping angle: (t % 360) * 0.28 jumped ~100° at the wrap.
            val driftDeg = if (motion) sin(time / 2_400.0).toFloat() * 40f else 0f
            arcSpecs.forEachIndexed { idx, (radius, score, col) ->
                val r = radius + beatWave * (2.6f + idx * 0.8f)
                val oval = RectF(cx - r, cy - r, cx + r, cy + r)
                c.drawOval(oval, trackPaint)
                val startAngle = -90f + idx * 45f + driftDeg * (if (idx % 2 == 0) 0.28f else -0.22f)
                val sweep = 300f * score * arcProgress
                arcPaint.color = faded(col)
                c.drawArc(oval, startAngle, sweep, false, arcPaint)
            }

            // BPM-reactive center core
            val coreR = 15f + 5f * beatWave
            c.drawCircle(cx, cy, coreR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = faded(pureWhite) })
        }

        // Live AI typewriter for archetype title (220ms -> 860ms)
        val titleP = if (motion) ((time - 220L).toFloat() / 640f).coerceIn(0f, 1f) else 1f
        val fullTitle = insights.archetypeTitle
        val shownTitle = if (titleP >= 1f) fullTitle else fullTitle.take((fullTitle.length * titleP).toInt().coerceAtLeast(1))
        val narrativeFull = insights.archetypeNarrative
        val narrP = if (motion) ((time - 1_020L).toFloat() / 3_600f).coerceIn(0f, 1f) else 1f
        val isWriting = motion && narrP < 1f
        val cursorOn = !motion || ((time / 340L) % 2L == 0L)

        enterPop(c, time, 140) { layer ->
            val kickerText = if (isWriting) tr(R.string.replay_ai_writing_kicker) else tr(R.string.replay_ai_archetype_kicker)
            val kp = type.label(9.5f, withAlpha(pureWhite, 0xD2), 0.14f).apply { textAlign = Paint.Align.CENTER }
            layer.drawText(kickerText.uppercase(), 180f, 294f, kp)
            val tp = type.heading(28f, pureWhite).apply { textAlign = Paint.Align.CENTER }
            val titleDisplay = if (motion && titleP < 1f && cursorOn) "$shownTitle▌" else shownTitle
            layer.drawText(ellipsised(titleDisplay, tp, 316f), 180f, 329f, tp)
        }

        // Real-data-only Trait Pills (omit synthetic BPM or empty values cleanly)
        val chips = buildList {
            insights.meanBpm?.takeIf { it > 0 }?.let { add(Triple("$it BPM", acidLime, pitchBlack)) }
            insights.explorationPercent.takeIf { it > 0 && summary.distinctSongs > 0 }?.let {
                add(Triple("$it%", hotPink, pureWhite))
            }
            insights.peakHourLabel?.takeIf { it.isNotBlank() }?.let {
                add(Triple(it, pitchBlack, pureWhite))
            }
        }
        if (chips.isNotEmpty()) {
            val gap = 11f
            val chipW = (316f - gap * (chips.size - 1)) / chips.size
            chips.forEachIndexed { idx, (chipLabel, fill, fg) ->
                enterPop(c, time, 780 + idx * 70) { layer ->
                    val x = 22f + idx * (chipW + gap)
                    posterRect(layer, x, 346f, x + chipW, 374f, 14f, fill, pitchBlack, shadowOffset = 3f)
                    val p = type.body(11f, fg, true).apply { textAlign = Paint.Align.CENTER }
                    layer.drawText(ellipsised(chipLabel, p, chipW - 14f), x + chipW / 2f, 364f, p)
                }
            }
        }

        // High-contrast AI Live Synthesis card: streams narrative token-by-token with blinking cursor + neural scanline
        enter(c, time, 320, rise = 18f) { layer ->
            posterRect(layer, 22f, 390f, 338f, 548f, 18f, withAlpha(pitchBlack, 0xF2), pitchBlack, shadowOffset = 5f)

            // Subtle neural scanline sweeping vertically while AI is writing
            if (isWriting) {
                val scanFrac = ((time % 1_900L).toFloat() / 1_900f)
                val scanY = 396f + scanFrac * 140f
                val scanPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = faded(withAlpha(acidLime, 0x22))
                }
                layer.drawRoundRect(24f, scanY, 336f, (scanY + 18f).coerceAtMost(546f), 6f, 6f, scanPaint)
            }

            // Live synthesis header row
            val headerPaint = type.label(9f, withAlpha(acidLime, 0xDC), 0.08f)
            layer.drawText(tr(R.string.replay_ai_live_header), 36f, 412f, headerPaint)
            val statusBadge = if (isWriting) tr(R.string.replay_ai_generating_badge) else tr(R.string.replay_ai_done_badge)
            val badgePaint = type.label(9f, if (isWriting) withAlpha(pureWhite, 0x88) else acidLime, 0.06f).apply {
                textAlign = Paint.Align.RIGHT
            }
            layer.drawText(statusBadge, 324f, 412f, badgePaint)

            // Subtle hairline divider
            layer.drawLine(36f, 420f, 324f, 420f, Paint().apply {
                color = faded(withAlpha(pureWhite, 0x1E))
                strokeWidth = 1f
            })

            // Streamed AI narrative text with blinking Acid Lime cursor
            val shownChars = if (narrP >= 1f) narrativeFull.length else (narrativeFull.length * narrP).toInt()
            val typedText = narrativeFull.take(shownChars) + if (isWriting && cursorOn) "▌" else ""
            if (typedText.isNotEmpty()) {
                wrapped(layer, typedText, 36f, 442f, 12.2f, pureWhite, false, 288f, 5)
            }

            // Bottom AUI 2.0 telemetry fades in smoothly once AI finishes writing
            val telAlpha = if (!motion) 1f else easeOutCubic(time, 4_350, 420)
            if (telAlpha > 0.02f) {
                text(
                    layer,
                    insights.aiStatusLine,
                    36f,
                    534f,
                    9.8f,
                    withAlpha(acidLime, (255 * telAlpha).toInt().coerceIn(0, 255)),
                    true,
                    288f,
                )
            }
        }
    }

    // ── 09 · Descubrimientos Musicales (Sky Cobalt + Lime Spotlight) ─────────

    private fun drawDiscoveries(c: Canvas, time: Long, beatWave: Float) {
        enter(c, time, 0, rise = 20f) { layer ->
            eyebrow(layer, tr(R.string.replay_discoveries_kicker) + " · " + periodUpper, 22f, 88f, withAlpha(pitchBlack, 0xCC))
            val shown = scaled(summary.distinctSongs, easeOutCubic(time, 110, 1_050))
            val pop = 1f
            val s = layer.save()
            layer.scale(pop, pop, 22f, 154f)
            text(layer, grouped(shown.toLong()), 22f, 162f, 62f, pureWhite, true, 316f)
            layer.restoreToCount(s)
            text(layer, tr(R.string.replay_discoveries_songs_suffix), 22f, 192f, 17f, pitchBlack, true, 316f)
        }

        // Key discovery spotlight card
        val discovery = insights.keyDiscovery
        if (discovery != null) {
            enterPop(c, time, 210) { layer ->
                posterRect(layer, 22f, 232f, 338f, 418f, 22f, pitchBlack, pitchBlack, shadowOffset = 6f)
                val badge = tr(R.string.replay_key_discovery_badge).uppercase()
                val bw = (type.label(9.5f, pitchBlack, 0.08f).measureText(badge) + 18f).coerceIn(84f, 190f)
                rect(layer, 38f, 250f, 38f + bw, 272f, 6f, acidLime)
                text(layer, badge, 47f, 265f, 9.5f, pitchBlack, true, bw - 18f)

                animatedPosterCover(layer, discovery.song.thumbnailUrl, discovery.song.title, 38f, 288f, 100f, -2.5f, time, 240, borderColor = acidLime)
                text(layer, discovery.song.title, 152f, 326f, 18f, pureWhite, true, 170f)
                text(layer, discovery.song.artist, 152f, 350f, 13f, withAlpha(pureWhite, 0xB8), false, 170f)
                val rankTag = insights.keyDiscoveryRank?.let { " · #$it" }.orEmpty()
                text(layer, formatListening(context, discovery.ms) + rankTag, 152f, 378f, 12f, skyCyan, true, 170f)
            }
        }

        // Editorial Cream bottom card for new voices
        enter(c, time, 340, rise = 18f) { layer ->
            posterRect(layer, 22f, 444f, 338f, 526f, 18f, editorialCream, pitchBlack, shadowOffset = 4f)
            text(layer, tr(R.string.replay_new_voices_label).uppercase(), 38f, 472f, 10.5f, withAlpha(pitchBlack, 0xB0), true, 284f)
            text(
                layer,
                context.replayCount(summary.distinctArtists, R.plurals.replay_artist_count),
                38f,
                506f,
                22f,
                pitchBlack,
                true,
                284f,
            )
        }
    }

    // ── 10 · Resumen Final Compartible (4-Colorway Spotify Wrapped Poster) ───

    private fun drawSummary(c: Canvas, time: Long, beatWave: Float, th: ReplaySummaryTheme) {
        enterPop(c, time, 40) { layer ->
            // Main shareable poster card
            posterRect(layer, 18f, 78f, 342f, 536f, 26f, th.card, pitchBlack, shadowOffset = 6f)

            // Header: Top Cover + Archetype Pill + Minutes
            songs.firstOrNull()?.let {
                animatedPosterCover(layer, it.artworkUrl, it.title, 34f, 98f, 84f, -2f, time, 80)
            }
            val archText = insights.archetypeTitle.uppercase()
            val archW = (type.label(9f, th.pillText, 0.08f).measureText(archText) + 18f).coerceIn(88f, 196f)
            rect(layer, 130f, 98f, 130f + archW, 120f, 11f, th.pill)
            text(layer, archText, 139f, 112.5f, 9f, th.pillText, true, archW - 18f)

            val minsPop = 1f
            val s = layer.save()
            layer.scale(minsPop, minsPop, 130f, 150f)
            text(layer, grouped(summary.minutes), 130f, 156f, 34f, th.ink, true, 196f)
            layer.restoreToCount(s)

            val equivSummary = formatDurationEquivalent(context, summary.totalMs)
            val holderSuffix = if (holder.isNotBlank()) " · $holder" else ""
            val subLine = if (equivSummary != null) {
                equivSummary
            } else {
                tr(R.string.minutes_listened) + holderSuffix
            }
            text(layer, subLine, 130f, 176f, 10.5f, th.sub, true, 196f)
            if (equivSummary != null && holder.isNotBlank()) {
                text(layer, holder, 130f, 190f, 9.5f, th.sub, true, 196f)
            }

            // Divider line
            val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = faded(withAlpha(th.ink, 0x26))
                strokeWidth = 2f
            }
            layer.drawLine(34f, 200f, 326f, 200f, divPaint)

            // 2-Column Top 5 Artists & Top 5 Songs
            posterListColumn(layer, tr(R.string.top_artists), artists.map { it.title }, 34f, 222f, th.ink, th.sub)
            posterListColumn(layer, tr(R.string.top_songs), songs.map { it.title }, 186f, 222f, th.ink, th.sub)

            // Bottom Divider + Real Top Album / Genre (omitted cleanly when absent)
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

            // Footer Brand Strip inside Poster
            rect(layer, 34f, 494f, 166f, 520f, 8f, pitchBlack)
            text(layer, "AURELIS · $periodUpper", 44f, 511f, 10f, pureWhite, true, 114f)
            val endPaint = type.label(9.5f, th.sub, 0.08f).apply { textAlign = Paint.Align.RIGHT }
            layer.drawText("100% LOCAL", 326f, 511f, endPaint)
        }
    }

    // ── Chrome & Shared Primitives ───────────────────────────────────────────

    private fun drawSegments(canvas: Canvas, page: ReplayStoryPage, elapsedMs: Long, accent: Int) {
        val idx = pages.indexOf(page).coerceAtLeast(0)
        val segment = (334f - (pages.size - 1) * 4f) / pages.size.coerceAtLeast(1)
        val lightBackdrop = page == ReplayStoryPage.ALBUMS || page == ReplayStoryPage.GENRES
        val trackColor = if (lightBackdrop) 0x33000000 else 0x45FFFFFF
        val fillColor = if (lightBackdrop) pitchBlack else pureWhite

        pages.forEachIndexed { i, item ->
            val x = 13f + i * (segment + 4f)
            rect(canvas, x, 12f, x + segment, 15.5f, 2f, trackColor)
            val part = when {
                i < idx -> 1f
                i > idx -> 0f
                else -> (elapsedMs.toFloat() / item.durationMillis()).coerceIn(0f, 1f)
            }
            if (part > 0f) {
                rect(canvas, x, 12f, x + segment * part, 15.5f, 2f, fillColor)
                if (i == idx && part < 0.99f) {
                    canvas.drawCircle(x + segment * part, 13.75f, 2.4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
                }
            }
        }
    }

    private fun drawMilestoneParticles(c: Canvas, time: Long, accent: Int, beatWave: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 14) {
            val seed = (i * 73 + 19) % 100
            val x = 18f + (seed / 100f) * 324f + sin(time / 950.0 + i * 1.1).toFloat() * 8f
            val travel = ((time * (0.018f + (i % 4) * 0.006f) + i * 47f) % 580f)
            val y = 600f - travel
            val r = 1.6f + (i % 3) * 0.9f + beatWave * 0.8f
            // Fade near both ends of the loop so a particle never pops from top to bottom.
            val edge = minOf(travel, 580f - travel).coerceIn(0f, 60f) / 60f
            val alpha = ((60 + ((sin(time / 520.0 + i) + 1.0) * 55).toInt()).coerceIn(30, 175) * edge).toInt()
            p.color = withAlpha(if (i % 2 == 0) accent else pureWhite, alpha)
            c.drawCircle(x, y, r, p)
        }
    }

    private fun drawBrand(canvas: Canvas, page: ReplayStoryPage, time: Long, motion: Boolean) {
        val brandTitle = tr(R.string.replay_brand_title)
        val badgeTitlePaint = type.heading(11.5f, pureWhite)
        val periodPaint = type.label(8.5f, acidLime, 0.06f)
        val titleW = badgeTitlePaint.measureText(brandTitle)
        val periodTag = ellipsised(summary.shortPeriodTag(context), periodPaint, 96f)
        val periodW = periodPaint.measureText(periodTag)
        val pillLeft = 16f
        val pillTop = 24f
        val pillH = 26f
        val pillRight = (pillLeft + 32f + titleW + 10f + periodW + 14f).coerceAtMost(268f)

        // Sleek dark glass pill top-left matching live Aurelis Replay header
        posterRect(
            canvas,
            pillLeft,
            pillTop,
            pillRight,
            pillTop + pillH,
            13f,
            withAlpha(pitchBlack, 0xCC),
            withAlpha(pureWhite, 0x38),
            shadowOffset = 0f,
        )

        // Luminous circular Aurelis icon emblem
        val emblemCx = pillLeft + 14f
        val emblemCy = pillTop + pillH / 2f
        val pulseR = 10f + if (motion) (0.7f * abs(sin(time / 480.0)).toFloat()) else 0f
        canvas.drawCircle(emblemCx, emblemCy, pulseR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = acidLime })
        logo?.apply {
            setTint(pitchBlack)
            alpha = 255
            setBounds((emblemCx - 7f).toInt(), (emblemCy - 4.5f).toInt(), (emblemCx + 7f).toInt(), (emblemCy + 4.5f).toInt())
            draw(canvas)
        }

        canvas.drawText(brandTitle, pillLeft + 29f, pillTop + 17f, badgeTitlePaint)
        val tagX = pillLeft + 29f + titleW + 7f
        if (tagX + periodW + 8f <= pillRight) {
            rect(canvas, tagX - 3f, pillTop + 6f, tagX + periodW + 4f, pillTop + 20f, 5f, withAlpha(pureWhite, 0x22))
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
        val enterP = easeOutCubic(time, 0, 380)
        withLayerAlpha(enterP) {
            val saved = c.save()
            c.translate(0f, (1f - enterP) * 10f)
            posterRect(c, 16f, 572f, 344f, 624f, 18f, withAlpha(pitchBlack, 0xE6), withAlpha(pureWhite, 0x2E), shadowOffset = 0f)
            cover(c, track.song.thumbnailUrl, track.song.title, 24f, 580f, 36f)
            text(c, track.song.title, 70f, 594f, 12f, pureWhite, true, 218f)
            text(c, track.song.artist, 70f, 610f, 10f, withAlpha(pureWhite, 0xB8), false, 218f)
            val eqColor = if (accent == pitchBlack) acidLime else accent
            for (i in 0..4) {
                val h = if (playing) {
                    val s = sin(time / 320.0 + i * 1.25).toFloat()
                    (5f + 16f * s * s + 3f * beatWave).coerceAtMost(22f)
                } else 5f
                rect(c, 300f + i * 6.5f, 598f - h / 2f, 303.5f + i * 6.5f, 598f + h / 2f, 2f, eqColor)
            }
            c.restoreToCount(saved)
        }
    }

    private fun tr(id: Int) = context.getString(id)

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)

    /** Smooth ease-out cubic: even deceleration without front-loading a sudden visual jump. */
    private fun easeOutCubic(t: Long, delay: Int, duration: Int): Float {
        val p = ((t - delay).toFloat() / duration).coerceIn(0f, 1f)
        val inv = 1f - p
        return 1f - inv * inv * inv
    }

    /**
     * Soft landing without overshoot (ease-out cubic). Kept by name so call sites
     * share the same calm editorial deceleration.
     */
    private fun easeOutBack(t: Long, delay: Int, duration: Int): Float = easeOutCubic(t, delay, duration)

    // Current editorial reveal opacity propagated into text, shapes, and artwork without saveLayer stalls.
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

    // Reusable drawing primitives to avoid per-frame allocations and full-viewport saveLayer stalls.
    private val reusableFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val reusableStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val reusableCoverBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f
    }
    private val reusableShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = withAlpha(pitchBlack, 0xD8)
    }
    private val reusableRect = RectF()

    /** Editorial Drift-Fade: smooth opacity reveal with a subtle upward settle. */
    private inline fun enter(c: Canvas, time: Long, delay: Int, rise: Float = 24f, block: (Canvas) -> Unit) {
        val p = easeOutCubic(time, delay, 560)
        if (p <= 0.001f) return
        val saved = c.save()
        c.translate(0f, (1f - p) * rise * 0.42f)
        withLayerAlpha(p) { block(c) }
        c.restoreToCount(saved)
    }

    /**
     * Editorial Float-Fade: replaces the old center-pivot (180, 280) scale pop that
     * pulled off-center badges toward the middle of the screen.
     */
    private inline fun enterPop(c: Canvas, time: Long, delay: Int, block: (Canvas) -> Unit) {
        val p = easeOutCubic(time, delay, 520)
        if (p <= 0.001f) return
        val saved = c.save()
        c.translate(0f, (1f - p) * 10f)
        withLayerAlpha(p) { block(c) }
        c.restoreToCount(saved)
    }

    /** Editorial Glide-Fade: gentle horizontal settle paired with an opacity fade. */
    private inline fun enterSlide(c: Canvas, time: Long, delay: Int, block: (Canvas) -> Unit) {
        val p = easeOutCubic(time, delay, 480)
        if (p <= 0.001f) return
        val saved = c.save()
        c.translate((1f - p) * -18f, 0f)
        withLayerAlpha(p) { block(c) }
        c.restoreToCount(saved)
    }

    private fun eyebrow(c: Canvas, value: String, x: Float, y: Float, color: Int) {
        val paint = type.label(10f, color, 0.12f)
        c.drawText(ellipsised(value.uppercase(), paint, 316f), x, y, paint)
    }

    private fun rect(c: Canvas, x: Float, y: Float, right: Float, bottom: Float, radius: Float, color: Int) {
        if (right <= x || bottom <= y) return
        reusableRect.set(x, y, right, bottom)
        reusableFillPaint.color = faded(color)
        c.drawRoundRect(reusableRect, radius, radius, reusableFillPaint)
    }

    private fun posterRect(
        c: Canvas,
        x: Float,
        y: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        fillColor: Int,
        strokeColor: Int,
        shadowOffset: Float = 4f,
    ) {
        if (right <= x || bottom <= y) return
        if (shadowOffset > 0f) {
            reusableRect.set(x + shadowOffset, y + shadowOffset, right + shadowOffset, bottom + shadowOffset)
            reusableShadowPaint.color = faded(withAlpha(pitchBlack, 0xD8))
            c.drawRoundRect(reusableRect, radius, radius, reusableShadowPaint)
        }
        reusableRect.set(x, y, right, bottom)
        reusableFillPaint.color = faded(fillColor)
        c.drawRoundRect(reusableRect, radius, radius, reusableFillPaint)
        reusableStrokePaint.color = faded(strokeColor)
        c.drawRoundRect(reusableRect, radius, radius, reusableStrokePaint)
    }

    private fun text(c: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean, max: Float) {
        // Tabular digits: a counting number keeps the same width for every digit
        // instead of nudging its right edge each time a 1 turns into a 4.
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
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = faded(0x44FFFFFF)
                style = Paint.Style.STROKE
                strokeWidth = 1f
            }
            c.drawCircle(x + size / 2f, y + size / 2f, size * 0.36f, p)
            c.drawCircle(x + size / 2f, y + size / 2f, size * 0.26f, p)
            p.style = Paint.Style.FILL
            c.drawCircle(x + size / 2f, y + size / 2f, size * 0.10f, p)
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
        borderColor: Int = pitchBlack,
    ) {
        val e = easeOutCubic(time, delay, 540)
        if (e <= 0.001f) return
        // Sway fades in with the entrance so it never kicks in abruptly.
        val sway = sin((time - delay).coerceAtLeast(0L) / 1_100.0).toFloat() * e
        withLayerAlpha(e) {
            val saved = c.save()
            c.translate(0f, (1f - e) * 10f + sway * 2f)
            c.rotate(rotation + (1f - e) * -2.5f + sway * 0.8f, x + size / 2f, y + size / 2f)
            val scale = 0.95f + 0.05f * e
            c.scale(scale, scale, x + size / 2f, y + size / 2f)
            val radius = size * 0.11f
            // Neo-poster hard shadow + crisp border
            reusableRect.set(x + 5f, y + 5f, x + size + 5f, y + size + 5f)
            reusableShadowPaint.color = faded(withAlpha(pitchBlack, 0xD8))
            c.drawRoundRect(reusableRect, radius, radius, reusableShadowPaint)
            cover(c, url, fallback, x, y, size)
            reusableRect.set(x, y, x + size, y + size)
            reusableCoverBorderPaint.color = faded(borderColor)
            c.drawRoundRect(reusableRect, radius, radius, reusableCoverBorderPaint)
            c.restoreToCount(saved)
        }
    }

    private fun collagePoster(c: Canvas, top: Float, time: Long, scale: Float, rows: List<ReplayRow> = songs) {
        val list = (rows + artists).distinctBy { it.artworkUrl ?: it.key }.take(3)
        val positions = listOf(Triple(30f, 22f, -14f), Triple(194f, 24f, 13f), Triple(112f, 0f, -2.5f))
        list.forEachIndexed { i, row ->
            val pos = positions[i]
            val artSize = (if (i == 2) 136f else 112f) * scale
            animatedPosterCover(c, row.artworkUrl, row.title, pos.first, top + pos.second * scale, artSize, pos.third, time, i * 115)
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
    ReplayScene(context, summary, artwork, holder, insights)
}
