// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import android.graphics.Canvas
import android.graphics.Paint
import com.music.aurelis.R
import com.music.aurelis.data.stats.ReplayPeriod
import kotlin.math.roundToInt
import kotlin.math.sin

// ── 01 · Intro (Portada): Giant Year + Spinning Cover Fan ───────────────────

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

    // Monumental giant year / period header scaling in smoothly
    val headerP = ReplaySpringMath.evalSpring(time, delayMs = 60, preset = ReplaySpringMath.ChapterHero, reducedMotion = reducedMotion)
    if (headerP > 0.001f) {
        val saved = c.save()
        val heroY = if (periodUpper.length <= 5) 160f else 142f
        val heroScale = if (reducedMotion) 1f else 0.82f + 0.18f * headerP
        val yOffset = if (reducedMotion) 0f else (1f - headerP) * 18f
        c.scale(heroScale, heroScale, 180f, heroY - 22f)
        withLayerAlpha(headerP.coerceIn(0f, 1f)) {
            val heroSize = when {
                periodUpper.length <= 5 -> 76f
                periodUpper.length <= 10 -> 46f
                else -> 32f
            }
            val heroPaint = type.heading(heroSize, ink).apply {
                textAlign = Paint.Align.CENTER
                fontFeatureSettings = "tnum"
            }
            val fitted = ellipsised(periodUpper, heroPaint, 324f)
            c.drawText(fitted, 180f, heroY + yOffset, heroPaint)
        }
        c.restoreToCount(saved)
    }

    // 3-cover fan: covers swoop & spin into place (-34° -> -11°, +34° -> +11°, -18° -> 0°)
    val collageTop = if (periodUpper.length <= 5) 182f else 166f
    val collageRows = introCollageRows
    if (collageRows.isNotEmpty()) {
        // [x, yOffset, targetRotDeg, startRotDeg, entryDx, size, delayMs]
        val slots = arrayOf(
            floatArrayOf(30f, 24f, -11f, -38f, -44f, 106f, 140f),
            floatArrayOf(224f, 24f, 11f, 38f, 44f, 106f, 210f),
            floatArrayOf(108f, 0f, 0f, -18f, 0f, 144f, 280f),
        )
        val ordered = when (collageRows.size) {
            1 -> listOf(2 to collageRows[0])
            2 -> listOf(0 to collageRows[1], 2 to collageRows[0])
            else -> listOf(0 to collageRows[1], 1 to collageRows[2], 2 to collageRows[0])
        }
        for ((slotIdx, row) in ordered) {
            val cfg = slots[slotIdx]
            val delay = cfg[6].toInt()
            val p = ReplaySpringMath.evalSpring(time, delayMs = delay, preset = ReplaySpringMath.ChapterHero, reducedMotion = reducedMotion)
            if (p > 0.001f) {
                val t = p.coerceIn(0f, 1.06f)
                val riseOffset = if (reducedMotion) 0f else (1f - p) * 28f
                val entryDx = if (reducedMotion) 0f else (1f - p) * cfg[4]
                val spinAngle = if (reducedMotion) {
                    cfg[2]
                } else {
                    cfg[3] + (cfg[2] - cfg[3]) * t + ReplaySpringMath.ambientWave(time, 4_200.0, slotIdx * 1.1, false) * 1.4f
                }
                animatedPosterCover(
                    c = c,
                    url = row.artworkUrl,
                    fallback = row.title,
                    x = cfg[0] + entryDx,
                    y = collageTop + cfg[1] + riseOffset,
                    size = cfg[5],
                    rotation = spinAngle,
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

// ── 02 · Minutes: Giant Counter + Kinetic Marquee Backdrop ──────────────────

internal fun ReplayScene.drawChapterMinutes(
    c: Canvas,
    time: Long,
    @Suppress("UNUSED_PARAMETER") audioFrame: ReplayAudioFrame,
    palette: ReplayAdaptivePalette,
    reducedMotion: Boolean,
) {
    val ink = palette.inkArgb
    val accent = palette.accentArgb

    // Layered opposing kinetic text bands behind the counter
    val bandAlpha = (0.075f * 255f).roundToInt()
    val bandPaint = type.heading(54f, withAlpha(ink, bandAlpha))
    val word = tr(R.string.minutes_listened).uppercase()
    val bandTime = if (reducedMotion) 0L else time
    ReplayRedStyle.drawMarquee(c, word, bandPaint, baseline = 314f, timeMs = bandTime, direction = 1)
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

// ── 03 · Artists: Countdown 5 -> 4 -> 3 -> 2 -> #1 Hero Photo Expands ───────

internal fun ReplayScene.drawChapterArtists(
    c: Canvas,
    time: Long,
    audioFrame: ReplayAudioFrame,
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

    // Countdown #5 -> #4 -> #3 -> #2 climb into place first (140, 320, 500, 680 ms)
    val secondary = artists.take(5).drop(1)
    for (idx in secondary.lastIndex downTo 0) {
        val row = secondary[idx]
        val rank = idx + 2
        val countdownStep = (secondary.lastIndex - idx).coerceAtLeast(0)
        val delay = 140 + countdownStep * 180
        val p = ReplaySpringMath.evalSpring(time, delayMs = delay, preset = ReplaySpringMath.RankStagger, reducedMotion = reducedMotion)
        if (p > 0.001f) {
            val y = 362f + idx * 50f
            val slideX = if (reducedMotion) 0f else (1f - p) * 28f
            val slideY = if (reducedMotion) 0f else (1f - p) * 14f
            val saved = c.save()
            c.translate(slideX, slideY)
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

    // #1 arrives at the climax of the countdown and its photo expands from compact to hero spotlight
    val heroDelay = 140 + secondary.size * 180 + 160
    val heroP = ReplaySpringMath.evalSpring(time, delayMs = heroDelay, preset = ReplaySpringMath.ChapterHero, reducedMotion = reducedMotion)
    if (heroP > 0.001f) {
        val t = if (reducedMotion) 1f else heroP.coerceIn(0f, 1.06f)
        val expandedSize = if (reducedMotion) 188f else ReplayMotionMath.lerp(88f, 188f, t.coerceIn(0f, 1f))
        val coverX = 180f - expandedSize * 0.5f
        val coverY = 188f - expandedSize * 0.5f
        val floatY = ReplaySpringMath.ambientWave(time, 3_400.0, reducedMotion = reducedMotion) * 3.5f
        val breatheScale = ReplaySpringMath.ambientWave(time, 2_800.0, phaseRad = 0.8, reducedMotion = reducedMotion) * 0.015f
        val audioBoost = if (reducedMotion) 0f else audioFrame.rmsEnv.coerceIn(0f, 1f) * 0.025f

        val saved = c.save()
        if (floatY != 0f) c.translate(0f, floatY)
        val scale = if (reducedMotion) 1f else 1f + breatheScale + audioBoost
        c.scale(scale, scale, 180f, 188f)
        withLayerAlpha(heroP.coerceIn(0f, 1f)) {
            // Luminous accent halo behind expanding #1 portrait
            chapterRingPaint.strokeWidth = 2.4f
            chapterRingPaint.color = faded(withAlpha(accent, 0x66))
            c.drawCircle(180f, 188f, expandedSize * 0.58f, chapterRingPaint)

            cover(c, lead.artworkUrl, lead.title, coverX, coverY, expandedSize)
            reusableCoverBorderPaint.color = faded(withAlpha(accent, 0xC8))
            reusableRect.set(coverX, coverY, coverX + expandedSize, coverY + expandedSize)
            c.drawRoundRect(reusableRect, 16f, 16f, reusableCoverBorderPaint)

            val rankOnePaint = type.heading(76f, ink).apply {
                fontFeatureSettings = "tnum"
            }
            c.drawText("1", 22f, 282f, rankOnePaint)
        }
        c.restoreToCount(saved)
    }

    val titleP = ReplaySpringMath.evalSpring(time, delayMs = heroDelay + 180, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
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
}

// ── 04 · Songs: Top 5 List Rises -> #1 Expands into Protagonist Spotlight ───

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
    // Act 1 (0..1150 ms): Top 5 list rises smoothly from bottom to top (#5 -> #1).
    // Act 2 (>= 1150 ms or reducedMotion): #1 expands into the protagonist hero card while #2..#5 settle below.
    val spotlightP = if (reducedMotion) {
        1f
    } else {
        ReplaySpringMath.evalSpring(time, delayMs = 1_150, preset = ReplaySpringMath.ChapterHero, reducedMotion = false)
            .coerceIn(0f, 1f)
    }

    val maxMs = lead.ms.coerceAtLeast(1L).toFloat()
    val others = songs.take(5).drop(1)

    // #2 to #5 rise in Act 1 bottom-to-top, then glide slightly downward to frame the #1 protagonist card
    for (idx in others.lastIndex downTo 0) {
        val row = others[idx]
        val rank = idx + 2
        val riseOrder = others.lastIndex - idx
        val delay = 120 + riseOrder * 95
        val p = ReplaySpringMath.evalSpring(time, delayMs = delay, preset = ReplaySpringMath.RankStagger, reducedMotion = reducedMotion)
        if (p > 0.001f) {
            val compactY = 176f + idx * 74f
            val settledY = 232f + idx * 78f
            val y = ReplayMotionMath.lerp(compactY, settledY, spotlightP)
            val riseY = if (reducedMotion) 0f else (1f - p) * 34f
            val saved = c.save()
            c.translate(0f, riseY)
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

    // #1 rises at the top of the list (500 ms) and expands into the glowing protagonist card in Act 2
    val leadEnter = ReplaySpringMath.evalSpring(time, delayMs = 500, preset = ReplaySpringMath.ChapterHero, reducedMotion = reducedMotion)
    if (leadEnter > 0.001f) {
        val enterRiseY = if (reducedMotion) 0f else (1f - leadEnter) * 28f
        val cardTop = ReplayMotionMath.lerp(100f, 90f, spotlightP)
        val cardBottom = ReplayMotionMath.lerp(166f, 214f, spotlightP)
        val coverSize = ReplayMotionMath.lerp(46f, 98f, spotlightP)
        val coverX = ReplayMotionMath.lerp(56f, 34f, spotlightP)
        val coverY = ReplayMotionMath.lerp(110f, 102f, spotlightP)

        val saved = c.save()
        if (enterRiseY != 0f) c.translate(0f, enterRiseY)
        withLayerAlpha(leadEnter.coerceIn(0f, 1f)) {
            val borderCol = ReplayMotionMath.lerpArgb(cardBorder, withAlpha(accent, 0xD4), spotlightP)
            glassRect(c, 22f, cardTop, 338f, cardBottom, ReplayDesign.RADIUS_CARD_SM, cardFill, borderCol)

            cover(c, lead.artworkUrl, lead.title, coverX, coverY, coverSize)
            reusableCoverBorderPaint.color = faded(withAlpha(accent, 0xC8))
            reusableRect.set(coverX, coverY, coverX + coverSize, coverY + coverSize)
            c.drawRoundRect(reusableRect, 14f, 14f, reusableCoverBorderPaint)

            if (spotlightP < 0.45f) {
                val listAlpha = (1f - spotlightP / 0.45f).coerceIn(0f, 1f)
                withLayerAlpha(listAlpha) {
                    val rankPaint = type.heading(22f, accent).apply { fontFeatureSettings = "tnum" }
                    c.drawText("1", 34f, cardTop + 40f, rankPaint)
                    text(c, lead.title, 114f, cardTop + 28f, 15f, ink, true, 168f)
                    lead.subtitle?.let { text(c, it, 114f, cardTop + 45f, 11f, withAlpha(ink, 0xC0), false, 168f) }
                }
            }

            if (spotlightP > 0.22f) {
                val heroAlpha = ((spotlightP - 0.22f) / 0.78f).coerceIn(0f, 1f)
                withLayerAlpha(heroAlpha) {
                    val rankBadgePaint = type.heading(26f, accent).apply { fontFeatureSettings = "tnum" }
                    c.drawText("#1", 146f, 128f, rankBadgePaint)
                    text(c, lead.title, 146f, 154f, 16.5f, ink, true, 178f)
                    lead.subtitle?.let {
                        text(c, it, 146f, 174f, 11.5f, withAlpha(ink, 0xC8), false, 178f)
                    }
                    drawSongMicroBars(
                        c = c,
                        x = 146f,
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
        c.restoreToCount(saved)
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

// ── 05 · Albums: Vinyl Crate Search -> #1 Pulled Out + Spinning Record ──────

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

    // Subtle vinyl crate base framing the record stack
    val crateP = ReplaySpringMath.evalSpring(time, delayMs = 60, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
    if (crateP > 0.001f) {
        withLayerAlpha(crateP.coerceIn(0f, 1f)) {
            glassRect(c, 22f, 344f, 338f, 392f, 16f, withAlpha(obsidian, 0x58), cardBorder)
        }
    }

    // Crate-flip search pass through receding sleeves (#4 -> #3 -> #2 behind #1)
    val stackedSleeves = albums.drop(1).take(3)
    for (stackIdx in stackedSleeves.lastIndex downTo 0) {
        val sleeve = stackedSleeves[stackIdx]
        val depth = stackIdx + 1
        val flipDelay = 100 + (stackedSleeves.lastIndex - stackIdx) * 95
        val sleeveP = ReplaySpringMath.evalSpring(
            elapsedMs = time,
            delayMs = flipDelay,
            preset = ReplaySpringMath.VinylReveal,
            reducedMotion = reducedMotion,
        )
        if (sleeveP <= 0.001f) continue
        // Brief upward flip impulse while searching the crate, then settles tucked behind #1
        val searchBump = if (reducedMotion) {
            0f
        } else {
            val local = ((time - flipDelay).coerceIn(0L, 420L)).toFloat() / 420f
            sin(local * kotlin.math.PI).toFloat() * 14f
        }
        val sleeveSize = 166f - depth * 12f
        val sleeveX = 48f + depth * 12f
        val sleeveY = 204f - depth * 13f * sleeveP.coerceIn(0f, 1.06f) - searchBump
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

    // Vinyl disc glides out after #1 is found, rotating smoothly at 28°/s (still when reducedMotion || !visible)
    val vinylReveal = ReplaySpringMath.evalSpring(
        elapsedMs = time,
        delayMs = 560,
        preset = ReplaySpringMath.VinylReveal,
        reducedMotion = reducedMotion,
    )
    if (vinylReveal > 0.001f) {
        withLayerAlpha(vinylReveal.coerceIn(0f, 1f)) {
            val vinylCx = 162f + vinylReveal * 82f
            val vinylCy = 288f
            val rms = if (reducedMotion) 0f else audioFrame.rmsEnv.coerceIn(0f, 1f)
            val vinylR = 76f * (1f + rms * 0.035f)
            val saved = c.save()
            val spin = if (!reducedMotion && visible) ((time / 1_000f) * 28f) % 360f else 24f
            c.rotate(spin, vinylCx, vinylCy)

            reusableVinylPaint.style = Paint.Style.FILL
            reusableVinylPaint.color = faded(0xF010121C.toInt())
            c.drawCircle(vinylCx, vinylCy, vinylR, reusableVinylPaint)

            // Grooves
            reusableVinylPaint.style = Paint.Style.STROKE
            reusableVinylPaint.strokeWidth = 1.1f
            reusableVinylPaint.color = faded(withAlpha(ink, 0x26))
            c.drawCircle(vinylCx, vinylCy, vinylR * 0.86f, reusableVinylPaint)
            c.drawCircle(vinylCx, vinylCy, vinylR * 0.72f, reusableVinylPaint)
            c.drawCircle(vinylCx, vinylCy, vinylR * 0.58f, reusableVinylPaint)

            // Specular groove highlight arcs
            val sheenAlpha = (0x4A + (rms * 0x30).roundToInt()).coerceIn(0x4A, 0x90)
            reusableVinylPaint.color = faded(withAlpha(ink, sheenAlpha))
            reusableVinylPaint.strokeWidth = 2.0f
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

    // #1 front sleeve pulls forward from the crate and slides left to frame the emerging record
    val sleevePull = ReplaySpringMath.evalSpring(
        elapsedMs = time,
        delayMs = 360,
        preset = ReplaySpringMath.ChapterHero,
        reducedMotion = reducedMotion,
    )
    val sleeveSlideX = if (reducedMotion) 36f else 52f - vinylReveal.coerceIn(0f, 1.05f) * 16f
    val sleeveLiftY = if (reducedMotion) 202f else 218f - sleevePull.coerceIn(0f, 1.05f) * 16f
    animatedPosterCover(
        c = c,
        url = lead.artworkUrl,
        fallback = lead.title,
        x = sleeveSlideX,
        y = sleeveLiftY,
        size = 172f,
        rotation = 0f,
        time = if (reducedMotion) 2_400L else time,
        delay = 360,
        borderColor = withAlpha(accent, 0x98),
    )

    // Dual stat cards
    val stat1P = ReplaySpringMath.evalSpring(time, delayMs = 620, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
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

    val stat2P = ReplaySpringMath.evalSpring(time, delayMs = 700, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
    if (stat2P > 0.001f) {
        withLayerAlpha(stat2P.coerceIn(0f, 1f)) {
            glassRect(c, 186f, 404f, 338f, 490f, ReplayDesign.RADIUS_CARD_SM, cardFill, cardBorder)
            text(c, grouped(summary.distinctAlbums.toLong()), 200f, 444f, 23f, ink, true, 124f)
            wrapped(c, tr(R.string.different_albums).uppercase(), 200f, 464f, 8.8f, withAlpha(ink, 0xC4), true, 124f, 2)
        }
    }

    // Secondary albums shelf preview (#2, #3)
    if (stackedSleeves.isNotEmpty()) {
        val shelfP = ReplaySpringMath.evalSpring(time, delayMs = 780, preset = ReplaySpringMath.GlassPill, reducedMotion = reducedMotion)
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
