// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import android.graphics.Canvas
import android.graphics.Paint
import com.music.aurelis.R
import com.music.aurelis.data.stats.ReplayPeriod
import kotlin.math.roundToInt
import kotlin.math.sin

// ── 01 · Intro (5200 / 3200 ms): 3 concentric rings + 3-cover fan ──────────

internal fun ReplayScene.drawChapterIntro(
    c: Canvas,
    time: Long,
    audioFrame: ReplayAudioFrame,
    palette: ReplayAdaptivePalette,
    reducedMotion: Boolean,
) {
    val ink = palette.inkArgb
    val accent = palette.accentArgb
    val cardFill = palette.cardFillArgb
    val cardBorder = palette.cardBorderArgb

    // 3 concentric adaptive rings pulsing gently around the cover fan
    val ringCx = 180f
    val ringCy = 252f
    val energyScale = if (reducedMotion) 1f else 1f + audioFrame.rmsEnv.coerceIn(0f, 1f) * 0.06f
    val ringRadii = floatArrayOf(78f, 118f, 162f)
    val ringAlphas = intArrayOf(0x4A, 0x30, 0x1E)
    for (i in ringRadii.indices) {
        val p = if (reducedMotion) {
            1f
        } else {
            ReplaySpringMath.evalSpring(time, delayMs = i * 95, preset = ReplaySpringMath.ChapterHero, reducedMotion = false)
        }
        if (p <= 0.001f) continue
        val breathe = if (reducedMotion) 0f else sin(time / 740.0 - i * 0.85).toFloat() * 3.5f
        chapterRingPaint.strokeWidth = 2.2f - i * 0.4f
        chapterRingPaint.color = faded(withAlpha(if (i == 0) accent else ink, ringAlphas[i]))
        c.drawCircle(ringCx, ringCy, ringRadii[i] * p * energyScale + breathe, chapterRingPaint)
    }

    val listenerTag = if (holder.isNotBlank()) holder.uppercase() else tr(R.string.replay_brand_title).uppercase()
    val pillP = ReplaySpringMath.evalSpring(time, delayMs = 0, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
    if (pillP > 0.001f) {
        withLayerAlpha(pillP.coerceIn(0f, 1f)) {
            val kp = type.label(9.5f, ink, 0.14f).apply { textAlign = Paint.Align.CENTER }
            val w = (kp.measureText(listenerTag) + 30f).coerceIn(116f, 300f)
            val bx = (360f - w) / 2f
            glassRect(c, bx, 68f, bx + w, 92f, ReplayDesign.RADIUS_PILL, cardFill, cardBorder)
            c.drawText(ellipsised(listenerTag, kp, w - 22f), 180f, 83.5f, kp)
        }
    }

    // Editorial period header
    val headerP = ReplaySpringMath.evalSpring(time, delayMs = 70, preset = ReplaySpringMath.ChapterHero, reducedMotion = reducedMotion)
    if (headerP > 0.001f) {
        withLayerAlpha(headerP.coerceIn(0f, 1f)) {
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
            val yOffset = if (reducedMotion) 0f else (1f - headerP) * 14f
            c.drawText(fitted, 180f, heroY + yOffset, heroPaint)
        }
    }

    // 3-cover fan: side covers tilted ±11° behind centered #1 cover
    val collageTop = if (periodUpper.length <= 5) 178f else 166f
    val collageRows = introCollageRows
    if (collageRows.isNotEmpty()) {
        // [x, yOffset, rotationDeg, size, delayMs]
        val slots = arrayOf(
            floatArrayOf(30f, 24f, -11f, 106f, 140f),
            floatArrayOf(224f, 24f, 11f, 106f, 210f),
            floatArrayOf(108f, 0f, 0f, 144f, 260f),
        )
        val ordered = when (collageRows.size) {
            1 -> listOf(2 to collageRows[0])
            2 -> listOf(0 to collageRows[1], 2 to collageRows[0])
            else -> listOf(0 to collageRows[1], 1 to collageRows[2], 2 to collageRows[0])
        }
        for ((slotIdx, row) in ordered) {
            val cfg = slots[slotIdx]
            val delay = cfg[4].toInt()
            val p = ReplaySpringMath.evalSpring(time, delayMs = delay, preset = ReplaySpringMath.ChapterHero, reducedMotion = reducedMotion)
            if (p > 0.001f) {
                val riseOffset = if (reducedMotion) 0f else (1f - p) * 24f
                val rot = if (reducedMotion) cfg[2] else cfg[2] * p.coerceIn(0f, 1.08f)
                animatedPosterCover(
                    c = c,
                    url = row.artworkUrl,
                    fallback = row.title,
                    x = cfg[0],
                    y = collageTop + cfg[1] + riseOffset,
                    size = cfg[3],
                    rotation = rot,
                    time = if (reducedMotion) 2_400L else time,
                    delay = delay,
                    borderColor = if (slotIdx == 2) withAlpha(accent, 0xB8) else withAlpha(ink, 0x48),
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

    drawKineticTitle(c, wrappedIntroTitleLayout, baseY = 392f, time = if (reducedMotion) 2_400L else time, color = ink)

    val subP = ReplaySpringMath.evalSpring(time, delayMs = 420, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
    if (subP > 0.001f) {
        withLayerAlpha(subP.coerceIn(0f, 1f)) {
            glassRect(
                c,
                22f,
                468f,
                338f,
                538f,
                ReplayDesign.RADIUS_CARD_SM,
                cardFill,
                cardBorder,
            )
            wrapped(c, tr(introSubtitleRes), 38f, 496f, 12f, withAlpha(ink, 0xDF), false, 284f, 2)
        }
    }
}

// ── 02 · Minutes (6000 / 3800 ms): CubicBezier(0.16,1,0.3,1), 6% band, 3 columns

internal fun ReplayScene.drawChapterMinutes(
    c: Canvas,
    time: Long,
    @Suppress("UNUSED_PARAMETER") audioFrame: ReplayAudioFrame,
    palette: ReplayAdaptivePalette,
    reducedMotion: Boolean,
) {
    val ink = palette.inkArgb
    val accent = palette.accentArgb

    // Subtle 6% opacity editorial band behind the counter
    val bandAlpha = (0.06f * 255f).roundToInt()
    val bandPaint = type.heading(56f, withAlpha(ink, bandAlpha))
    val word = tr(R.string.minutes_listened).uppercase()
    val bandTime = if (reducedMotion) 0L else time
    ReplayRedStyle.drawMarquee(c, word, bandPaint, baseline = 374f, timeMs = bandTime, direction = -1)
    ReplayRedStyle.drawMarquee(c, word, bandPaint, baseline = 434f, timeMs = bandTime, direction = 1)

    val kickerP = ReplaySpringMath.evalSpring(time, delayMs = 0, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
    if (kickerP > 0.001f) {
        withLayerAlpha(kickerP.coerceIn(0f, 1f)) {
            eyebrow(c, tr(R.string.replay_activity_kicker) + " · " + periodUpper, 22f, 76f, withAlpha(ink, 0xC8))
        }
    }
    drawKineticTitle(c, wrappedMinutesTitleLayout, baseY = 112f, time = if (reducedMotion) 2_400L else time, color = ink)

    val rawCounterT = if (reducedMotion) {
        1f
    } else {
        ReplayMotionMath.clamp01(
            (time - ReplayMotionMath.MINUTES_COUNTER_DELAY_MS).toFloat() /
                ReplayMotionMath.MINUTES_COUNTER_DURATION_MS.toFloat(),
        )
    }
    val countProgress = ReplaySpringMath.easeOutExpoCubic(rawCounterT)

    val heroP = ReplaySpringMath.evalSpring(time, delayMs = 110, preset = ReplaySpringMath.ChapterHero, reducedMotion = reducedMotion)
    val saved = c.save()
    val ambientScale = ReplaySpringMath.ambientWave(time, 3_200.0, reducedMotion = reducedMotion) * 0.015f
    val scale = if (reducedMotion) 1f else (1.18f - 0.18f * heroP.coerceIn(0f, 1.06f)) + ambientScale
    c.scale(scale, scale, 22f, 260f)
    if (heroP > 0.001f) {
        withLayerAlpha(heroP.coerceIn(0f, 1f)) {
            drawOdometerNumber(
                c = c,
                targetValue = summary.minutes,
                progress = countProgress,
                x = 22f,
                baselineY = 262f,
                maxWidth = 316f,
                color = ink,
            )
        }
    }
    c.restoreToCount(saved)

    val detailP = ReplaySpringMath.evalSpring(time, delayMs = 680, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
    if (detailP > 0.001f) {
        withLayerAlpha(detailP.coerceIn(0f, 1f)) {
            formatDurationEquivalent(context, summary.totalMs)?.let {
                text(c, it, 22f, 294f, 15f, ink, true, 316f)
            }
            summary.peakHour?.let {
                val peak = context.getString(R.string.listen_most_around, formatHour(context, it))
                text(c, peak, 22f, 318f, 12f, withAlpha(ink, 0xD0), true, 316f)
            }
        }
    }

    // 3 columns: Plays, Songs, Artists
    val stats = listOf(
        summary.totalPlays.toLong() to tr(R.string.replay_stat_plays),
        summary.distinctSongs.toLong() to tr(R.string.songs),
        summary.distinctArtists.toLong() to tr(R.string.artists),
    )
    stats.forEachIndexed { i, (value, label) ->
        val x = 22f + i * 109f
        val shown = if (countProgress >= 1f) value else (value * countProgress.toDouble()).toLong()
        val colP = ReplaySpringMath.evalSpring(
            elapsedMs = time,
            delayMs = 760 + i * 110,
            preset = ReplaySpringMath.RankStagger,
            reducedMotion = reducedMotion,
        )
        if (colP > 0.001f) {
            val yOff = if (reducedMotion) 0f else (1f - colP) * 14f
            withLayerAlpha(colP.coerceIn(0f, 1f)) {
                rect(c, x, 462f + yOff, x + 98f, 465f + yOff, 1.5f, if (i == 0) accent else withAlpha(ink, 0x80))
                text(c, grouped(shown), x, 498f + yOff, 26f, ink, true, 98f)
                text(c, label, x, 518f + yOff, 11f, withAlpha(ink, 0xC0), false, 98f)
            }
        }
    }
}

// ── 03 · Artists (6800 / 4600 ms): #1 first, then #2..#5; fixes "1..." ──────

internal fun ReplayScene.drawChapterArtists(
    c: Canvas,
    time: Long,
    @Suppress("UNUSED_PARAMETER") audioFrame: ReplayAudioFrame,
    palette: ReplayAdaptivePalette,
    reducedMotion: Boolean,
) {
    val lead = artists.firstOrNull() ?: return
    val ink = palette.inkArgb
    val accent = palette.accentArgb
    val kicker = tr(R.string.replay_top_artist_period_kicker).uppercase()

    val kickerP = ReplaySpringMath.evalSpring(time, delayMs = 0, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
    if (kickerP > 0.001f) {
        withLayerAlpha(kickerP.coerceIn(0f, 1f)) {
            eyebrow(c, kicker, 22f, 76f, withAlpha(ink, 0xC8))
        }
    }

    // #1 lands FIRST with ChapterHero spring and unclipped rank numeral "1"
    val heroP = ReplaySpringMath.evalSpring(time, delayMs = 90, preset = ReplaySpringMath.ChapterHero, reducedMotion = reducedMotion)
    if (heroP > 0.001f) {
        val saved = c.save()
        val floatY = ReplaySpringMath.ambientWave(time, 3_400.0, reducedMotion = reducedMotion) * 3.5f
        val breatheScale = ReplaySpringMath.ambientWave(time, 2_800.0, phaseRad = 0.8, reducedMotion = reducedMotion) * 0.015f
        val scale = if (reducedMotion) 1f else (0.86f + 0.14f * heroP) + breatheScale
        if (floatY != 0f) c.translate(0f, floatY)
        c.scale(scale, scale, 180f, 196f)
        withLayerAlpha(heroP.coerceIn(0f, 1f)) {
            cover(c, lead.artworkUrl, lead.title, 86f, 94f, 188f)
            reusableCoverBorderPaint.color = faded(withAlpha(accent, 0xB8))
            reusableRect.set(86f, 94f, 274f, 282f)
            c.drawRoundRect(reusableRect, 14f, 14f, reusableCoverBorderPaint)
            // Draw rank "1" directly without ellipsizing so it never renders as "1..."
            val rankOnePaint = type.heading(76f, ink).apply {
                fontFeatureSettings = "tnum"
            }
            c.drawText("1", 22f, 282f, rankOnePaint)
        }
        c.restoreToCount(saved)
    }

    val titleP = ReplaySpringMath.evalSpring(time, delayMs = 260, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
    if (titleP > 0.001f) {
        withLayerAlpha(titleP.coerceIn(0f, 1f)) {
            val titlePaint = type.heading(24f, ink).apply { textAlign = Paint.Align.CENTER }
            c.drawText(ellipsised(lead.title, titlePaint, 316f), 180f, 316f, titlePaint)
            lead.subtitle?.let { subText ->
                val subPaint = type.body(12f, withAlpha(ink, 0xC8)).apply { textAlign = Paint.Align.CENTER }
                c.drawText(ellipsised(subText, subPaint, 316f), 180f, 336f, subPaint)
            }
        }
    }

    // #2 to #5 stagger in cleanly after #1 settles
    artists.take(5).drop(1).forEachIndexed { idx, row ->
        val rank = idx + 2
        val delay = 920 + idx * 140
        val p = ReplaySpringMath.evalSpring(time, delayMs = delay, preset = ReplaySpringMath.RankStagger, reducedMotion = reducedMotion)
        if (p > 0.001f) {
            val y = 362f + idx * 50f
            val slideX = if (reducedMotion) 0f else (1f - p) * 28f
            val saved = c.save()
            c.translate(slideX, 0f)
            withLayerAlpha(p.coerceIn(0f, 1f)) {
                val rankPaint = type.heading(22f, withAlpha(ink, 0xD8)).apply {
                    fontFeatureSettings = "tnum"
                }
                c.drawText(rank.toString(), 22f, y + 28f, rankPaint)
                cover(c, row.artworkUrl, row.title, 54f, y, 40f)
                text(c, row.title, 106f, y + 18f, 15f, ink, true, 232f)
                row.subtitle?.let { text(c, it, 106f, y + 35f, 11f, withAlpha(ink, 0xC0), false, 232f) }
            }
            c.restoreToCount(saved)
        }
    }
}

// ── 04 · Songs (6800 / 4600 ms): two acts, 5 micro-bars, fixes "1..." ──────

internal fun ReplayScene.drawChapterSongs(
    c: Canvas,
    time: Long,
    audioFrame: ReplayAudioFrame,
    palette: ReplayAdaptivePalette,
    reducedMotion: Boolean,
) {
    val lead = songs.firstOrNull() ?: return
    val ink = palette.inkArgb
    val accent = palette.accentArgb
    val cardFill = palette.cardFillArgb
    val cardBorder = palette.cardBorderArgb
    val kicker = tr(R.string.replay_top_songs_kicker).uppercase() + " · " + periodUpper

    val kickerP = ReplaySpringMath.evalSpring(time, delayMs = 0, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
    if (kickerP > 0.001f) {
        withLayerAlpha(kickerP.coerceIn(0f, 1f)) {
            eyebrow(c, kicker, 22f, 76f, withAlpha(ink, 0xC8))
        }
    }

    // Two-act choreography:
    // Act 1 (0..1500ms): large #1 spotlight centered.
    // Act 2 (>=1500ms or reducedMotion): #1 glides into compact hero card while #2..#5 enter with 5 micro-bars.
    val act2Progress = if (reducedMotion) {
        1f
    } else {
        ReplaySpringMath.evalSpring(time, delayMs = 1_450, preset = ReplaySpringMath.ChapterHero, reducedMotion = false)
            .coerceIn(0f, 1f)
    }

    val heroEnter = ReplaySpringMath.evalSpring(time, delayMs = 80, preset = ReplaySpringMath.ChapterHero, reducedMotion = reducedMotion)
    if (heroEnter > 0.001f) {
        withLayerAlpha(heroEnter.coerceIn(0f, 1f)) {
            val coverSize = ReplayMotionMath.lerp(184f, 96f, act2Progress)
            val coverX = ReplayMotionMath.lerp(88f, 34f, act2Progress)
            val coverY = ReplayMotionMath.lerp(106f, 102f, act2Progress)

            if (act2Progress > 0.25f) {
                withLayerAlpha(((act2Progress - 0.25f) / 0.75f).coerceIn(0f, 1f)) {
                    glassRect(c, 22f, 90f, 338f, 210f, ReplayDesign.RADIUS_CARD_SM, cardFill, cardBorder)
                }
            }

            cover(c, lead.artworkUrl, lead.title, coverX, coverY, coverSize)
            reusableCoverBorderPaint.color = faded(withAlpha(accent, 0xB8))
            reusableRect.set(coverX, coverY, coverX + coverSize, coverY + coverSize)
            c.drawRoundRect(reusableRect, 14f, 14f, reusableCoverBorderPaint)

            // Act 1 centered title + clean unclipped "1"
            if (act2Progress < 0.85f) {
                val act1Alpha = (1f - act2Progress / 0.85f).coerceIn(0f, 1f)
                withLayerAlpha(act1Alpha) {
                    val rankOnePaint = type.heading(76f, ink).apply { fontFeatureSettings = "tnum" }
                    c.drawText("1", 22f, 290f, rankOnePaint)
                    val titlePaint = type.heading(24f, ink).apply { textAlign = Paint.Align.CENTER }
                    c.drawText(ellipsised(lead.title, titlePaint, 316f), 180f, 330f, titlePaint)
                    lead.subtitle?.let { subText ->
                        val subPaint = type.body(12.5f, withAlpha(ink, 0xC8)).apply { textAlign = Paint.Align.CENTER }
                        c.drawText(ellipsised(subText, subPaint, 316f), 180f, 352f, subPaint)
                    }
                }
            }

            // Act 2 compact #1 metadata beside cover
            if (act2Progress > 0.25f) {
                val act2Alpha = ((act2Progress - 0.25f) / 0.75f).coerceIn(0f, 1f)
                withLayerAlpha(act2Alpha) {
                    val rankBadgePaint = type.heading(26f, accent).apply { fontFeatureSettings = "tnum" }
                    c.drawText("#1", 144f, 128f, rankBadgePaint)
                    text(c, lead.title, 144f, 154f, 16f, ink, true, 180f)
                    lead.subtitle?.let {
                        text(c, it, 144f, 174f, 11.5f, withAlpha(ink, 0xC8), false, 180f)
                    }
                    // #1 proportional micro-bars (full 5 bars)
                    drawSongMicroBars(
                        c = c,
                        x = 144f,
                        y = 186f,
                        ratio = 1f,
                        accent = accent,
                        ink = ink,
                        time = time,
                        rowIdx = 0,
                        audioFrame = audioFrame,
                        reducedMotion = reducedMotion,
                    )
                }
            }
        }
    }

    // Act 2: #2 to #5 rows with 5 proportional micro-bars each
    val maxMs = lead.ms.coerceAtLeast(1L).toFloat()
    songs.take(5).drop(1).forEachIndexed { idx, row ->
        val rank = idx + 2
        val delay = 1_680 + idx * 145
        val p = ReplaySpringMath.evalSpring(time, delayMs = delay, preset = ReplaySpringMath.RankStagger, reducedMotion = reducedMotion)
        if (p > 0.001f) {
            val y = 232f + idx * 78f
            val slideY = if (reducedMotion) 0f else (1f - p) * 18f
            val saved = c.save()
            c.translate(0f, slideY)
            withLayerAlpha(p.coerceIn(0f, 1f)) {
                glassRect(c, 22f, y, 338f, y + 66f, 16f, cardFill, cardBorder)
                val rankPaint = type.heading(20f, withAlpha(ink, 0xD8)).apply { fontFeatureSettings = "tnum" }
                c.drawText(rank.toString(), 34f, y + 40f, rankPaint)
                cover(c, row.artworkUrl, row.title, 60f, y + 11f, 44f)
                text(c, row.title, 116f, y + 27f, 14.5f, ink, true, 166f)
                row.subtitle?.let { text(c, it, 116f, y + 44f, 11f, withAlpha(ink, 0xC0), false, 166f) }
                drawSongMicroBars(
                    c = c,
                    x = 292f,
                    y = y + 22f,
                    ratio = (row.ms.toFloat() / maxMs).coerceIn(0.18f, 1f),
                    accent = accent,
                    ink = ink,
                    time = time,
                    rowIdx = idx + 1,
                    audioFrame = audioFrame,
                    reducedMotion = reducedMotion,
                )
            }
            c.restoreToCount(saved)
        }
    }
}

private fun ReplayScene.drawSongMicroBars(
    c: Canvas,
    x: Float,
    y: Float,
    ratio: Float,
    accent: Int,
    ink: Int,
    time: Long,
    rowIdx: Int,
    audioFrame: ReplayAudioFrame,
    reducedMotion: Boolean,
) {
    val barCount = 5
    val barWidth = 4.5f
    val gap = 3f
    val maxBarHeight = 20f
    val activeBars = (ratio * barCount).roundToInt().coerceIn(1, barCount)
    val energyBoost = if (reducedMotion) 0f else audioFrame.rmsEnv.coerceIn(0f, 1f) * 0.35f

    for (b in 0 until barCount) {
        val bx = x + b * (barWidth + gap)
        val baseFraction = 0.35f + 0.65f * ((b + 1).toFloat() / barCount.toFloat())
        val wave = if (reducedMotion) {
            0f
        } else {
            (sin(time / 340.0 + rowIdx * 1.1 + b * 0.75).toFloat() * 0.14f) * (1f + energyBoost)
        }
        val h = (maxBarHeight * (baseFraction + wave).coerceIn(0.22f, 1f))
        chapterBarPaint.color = faded(if (b < activeBars) accent else withAlpha(ink, 0x38))
        reusableRect.set(bx, y + (maxBarHeight - h), bx + barWidth, y + maxBarHeight)
        c.drawRoundRect(reusableRect, 2.2f, 2.2f, chapterBarPaint)
    }
}

// ── 05 · Albums (6200 / 4000 ms): staggered sleeves + 18°/s vinyl ──────────

internal fun ReplayScene.drawChapterAlbums(
    c: Canvas,
    time: Long,
    audioFrame: ReplayAudioFrame,
    palette: ReplayAdaptivePalette,
    reducedMotion: Boolean,
    visible: Boolean,
) {
    val ink = palette.inkArgb
    val accent = palette.accentArgb
    val cardFill = palette.cardFillArgb
    val cardBorder = palette.cardBorderArgb

    val pillP = ReplaySpringMath.evalSpring(time, delayMs = 0, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
    if (pillP > 0.001f) {
        withLayerAlpha(pillP.coerceIn(0f, 1f)) {
            val kicker = tr(R.string.replay_album_number_one).uppercase()
            val kp = type.label(9.5f, ink, 0.12f)
            val w = (kp.measureText(kicker) + 26f).coerceIn(104f, 240f)
            glassRect(c, 22f, 68f, 22f + w, 92f, ReplayDesign.RADIUS_PILL, cardFill, cardBorder)
            text(c, kicker, 35f, 83.5f, 9.5f, ink, true, w - 26f)
        }
    }

    val lead = albums.firstOrNull() ?: return
    val titleP = ReplaySpringMath.evalSpring(time, delayMs = 70, preset = ReplaySpringMath.ChapterHero, reducedMotion = reducedMotion)
    if (titleP > 0.001f) {
        withLayerAlpha(titleP.coerceIn(0f, 1f)) {
            titleColored(c, lead.title, 22f, 122f, 25f, 2, ink, maxWidth = 316f)
            lead.subtitle?.let { sub ->
                text(c, sub, 22f, 166f, 12.5f, withAlpha(ink, 0xC8), true, 316f)
            }
        }
    }

    // Staggered receding sleeves (#4 -> #3 -> #2 behind #1)
    val stackedSleeves = albums.drop(1).take(3)
    for (stackIdx in stackedSleeves.lastIndex downTo 0) {
        val sleeve = stackedSleeves[stackIdx]
        val depth = stackIdx + 1
        val sleeveP = ReplaySpringMath.evalSpring(
            elapsedMs = time,
            delayMs = 90 + depth * 90,
            preset = ReplaySpringMath.VinylReveal,
            reducedMotion = reducedMotion,
        )
        if (sleeveP <= 0.001f) continue
        val sleeveSize = 166f - depth * 12f
        val sleeveX = 48f + depth * 12f
        val sleeveY = 204f - depth * 13f * sleeveP.coerceIn(0f, 1.06f)
        val dimAlpha = (1f - depth * 0.22f) * sleeveP.coerceIn(0f, 1f)
        withLayerAlpha(dimAlpha) {
            reusableRect.set(sleeveX, sleeveY + 3f, sleeveX + sleeveSize, sleeveY + sleeveSize + 4f)
            reusableShadowPaint.color = faded(withAlpha(obsidian, 0x7A))
            c.drawRoundRect(reusableRect, 14f, 14f, reusableShadowPaint)
            cover(c, sleeve.artworkUrl, sleeve.title, sleeveX, sleeveY, sleeveSize)
            reusableCoverBorderPaint.color = faded(withAlpha(ink, 0x36))
            reusableRect.set(sleeveX, sleeveY, sleeveX + sleeveSize, sleeveY + sleeveSize)
            c.drawRoundRect(reusableRect, 14f, 14f, reusableCoverBorderPaint)
        }
    }

    // Vinyl disc glides out with VinylReveal spring, rotating at 18°/s (still when reducedMotion || !visible)
    val vinylReveal = ReplaySpringMath.evalSpring(
        elapsedMs = time,
        delayMs = 150,
        preset = ReplaySpringMath.VinylReveal,
        reducedMotion = reducedMotion,
    )
    if (vinylReveal > 0.001f) {
        withLayerAlpha(vinylReveal.coerceIn(0f, 1f)) {
            val vinylCx = 164f + vinylReveal * 78f
            val vinylCy = 290f
            val rms = if (reducedMotion) 0f else audioFrame.rmsEnv.coerceIn(0f, 1f)
            val vinylR = 76f * (1f + rms * 0.035f)
            val saved = c.save()
            // Exact 18 degrees/second when active; completely still under reducedMotion
            val spin = if (!reducedMotion && visible) ((time / 1_000f) * 18f) % 360f else 24f
            c.rotate(spin, vinylCx, vinylCy)

            reusableVinylPaint.style = Paint.Style.FILL
            reusableVinylPaint.color = faded(0xF010121C.toInt())
            c.drawCircle(vinylCx, vinylCy, vinylR, reusableVinylPaint)

            // Grooves
            reusableVinylPaint.style = Paint.Style.STROKE
            reusableVinylPaint.strokeWidth = 1.1f
            reusableVinylPaint.color = faded(withAlpha(ink, 0x24))
            c.drawCircle(vinylCx, vinylCy, vinylR * 0.86f, reusableVinylPaint)
            c.drawCircle(vinylCx, vinylCy, vinylR * 0.72f, reusableVinylPaint)
            c.drawCircle(vinylCx, vinylCy, vinylR * 0.58f, reusableVinylPaint)

            // Specular groove highlight arc
            val sheenAlpha = (0x42 + (rms * 0x30).roundToInt()).coerceIn(0x42, 0x88)
            reusableVinylPaint.color = faded(withAlpha(ink, sheenAlpha))
            reusableVinylPaint.strokeWidth = 1.8f
            reusableOval.set(
                vinylCx - vinylR * 0.78f,
                vinylCy - vinylR * 0.78f,
                vinylCx + vinylR * 0.78f,
                vinylCy + vinylR * 0.78f,
            )
            c.drawArc(reusableOval, -38f, 52f, false, reusableVinylPaint)
            c.drawArc(reusableOval, 142f, 52f, false, reusableVinylPaint)

            // Center label & spindle hole
            reusableVinylPaint.style = Paint.Style.FILL
            reusableVinylPaint.color = faded(accent)
            c.drawCircle(vinylCx, vinylCy, 24f * (1f + rms * 0.06f), reusableVinylPaint)
            reusableVinylPaint.color = faded(withAlpha(ink, 0x44))
            c.drawCircle(vinylCx, vinylCy, 14f, reusableVinylPaint)
            reusableVinylPaint.color = faded(obsidian)
            c.drawCircle(vinylCx, vinylCy, 5.5f, reusableVinylPaint)
            c.restoreToCount(saved)
        }
    }

    // #1 front sleeve slides subtly left to frame the emerging record
    val sleeveSlideX = if (reducedMotion) 36f else 48f - vinylReveal.coerceIn(0f, 1.05f) * 12f
    animatedPosterCover(
        c = c,
        url = lead.artworkUrl,
        fallback = lead.title,
        x = sleeveSlideX,
        y = 204f,
        size = 172f,
        rotation = 0f,
        time = if (reducedMotion) 2_400L else time,
        delay = 110,
        borderColor = withAlpha(accent, 0x98),
    )

    // Dual stat cards
    val stat1P = ReplaySpringMath.evalSpring(time, delayMs = 260, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
    if (stat1P > 0.001f) {
        withLayerAlpha(stat1P.coerceIn(0f, 1f)) {
            glassRect(c, 22f, 404f, 174f, 490f, ReplayDesign.RADIUS_CARD_SM, cardFill, cardBorder)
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
            text(c, albumDuration, 36f, 444f, 22f, ink, true, 124f)
            wrapped(c, albumCaption, 36f, 464f, 8.8f, withAlpha(ink, 0xC4), true, 124f, 2)
        }
    }

    val stat2P = ReplaySpringMath.evalSpring(time, delayMs = 340, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
    if (stat2P > 0.001f) {
        withLayerAlpha(stat2P.coerceIn(0f, 1f)) {
            glassRect(c, 186f, 404f, 338f, 490f, ReplayDesign.RADIUS_CARD_SM, cardFill, cardBorder)
            text(c, grouped(summary.distinctAlbums.toLong()), 200f, 444f, 23f, ink, true, 124f)
            wrapped(c, tr(R.string.different_albums).uppercase(), 200f, 464f, 8.8f, withAlpha(ink, 0xC4), true, 124f, 2)
        }
    }

    // Secondary albums shelf preview (#2, #3)
    if (stackedSleeves.isNotEmpty()) {
        val shelfP = ReplaySpringMath.evalSpring(time, delayMs = 420, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
        if (shelfP > 0.001f) {
            withLayerAlpha(shelfP.coerceIn(0f, 1f)) {
                val summaryLine = stackedSleeves.take(2)
                    .mapIndexed { idx, row -> "#${idx + 2} ${row.title}" }
                    .joinToString("  ·  ")
                glassRect(c, 22f, 502f, 338f, 544f, 16f, cardFill, cardBorder)
                text(c, summaryLine, 36f, 527f, 11f, ink, true, 288f)
            }
        }
    }
}
