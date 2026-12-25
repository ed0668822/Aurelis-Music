// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import android.graphics.Canvas
import android.graphics.Paint
import com.music.aurelis.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// ── 06 · Genres (Proportional Tactile Capsules + Horarios Fallback) ─────

internal fun ReplayScene.drawChapterGenres(
    c: Canvas,
    time: Long,
    audioFrame: ReplayAudioFrame,
    palette: ReplayAdaptivePalette,
    reducedMotion: Boolean,
    activeCapsuleIndex: Int = -1,
) {
    val ink = palette.inkArgb
    val accent = palette.accentArgb
    val cardFill = withAlpha(ink, 0x1E)
    val cardBorder = withAlpha(ink, 0x38)

    if (shouldFallbackGenresToHours(validGenreTrackCount)) {
        drawChapterHorariosFallback(c, time, audioFrame, palette, reducedMotion)
        return
    }

    enter(c, time, 0) { layer ->
        eyebrow(layer, tr(R.string.replay_genres_kicker) + " · " + periodUpper, 22f, 82f, withAlpha(ink, 0xCC))
        val maxTitleW = if (summary.peakHour != null) 236f else 316f
        titleColored(layer, tr(R.string.replay_genres_headline), 22f, 114f, 26f, 2, ink, maxWidth = maxTitleW)
        summary.peakHour?.let { peakH ->
            drawCompactPeakClock(layer, cx = 308f, cy = 114f, radius = 26f, peakHour = peakH, time = time, ink = ink, accent = accent, reducedMotion = reducedMotion)
        }
    }

    val shareList = genreShares.take(4)
    val maxPct = shareList.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
    val shapeColors = intArrayOf(accent, palette.secondaryAccentArgb, roseGlass, emeraldGlass)
    val energyBoost = if (reducedMotion) 0f else audioFrame.rmsEnv.coerceIn(0f, 1f) * 3f

    shareList.forEachIndexed { i, (genreName, pct) ->
        val delayMs = ReplayMotionMath.GENRES_COUNTER_DELAY_MS + i * ReplayMotionMath.STAGGER_MS
        val springP = if (reducedMotion) {
            1f
        } else {
            ReplaySpringMath.evalSpring((time - delayMs).coerceAtLeast(0L) / 1000f, ReplaySpringMath.GlassPill)
                .coerceIn(0f, 1.06f)
        }
        val animP = if (reducedMotion) {
            1f
        } else {
            ReplayMotionMath.counterProgress(
                elapsedMs = time,
                delayMs = delayMs,
                durationMs = ReplayMotionMath.GENRES_COUNTER_DURATION_MS,
            )
        }
        val shownPct = if (reducedMotion) {
            pct.toLong()
        } else {
            ReplayMotionMath.counterValue(
                target = pct.toLong(),
                elapsedMs = time,
                delayMs = delayMs,
                durationMs = ReplayMotionMath.GENRES_COUNTER_DURATION_MS,
            )
        }

        if (springP > 0.01f) {
            val top = 192f + i * 74f
            val capsuleH = 60f
            val isActive = i == activeCapsuleIndex
            val ratio = (pct.toFloat() / maxPct.toFloat()).coerceIn(0.32f, 1f)
            val maxW = 316f
            val ambientBreath = ReplaySpringMath.ambientWave(time, 2_600.0, phaseRad = i * 0.7, reducedMotion = reducedMotion) * 4f
            val targetW = (maxW * (0.48f + 0.52f * ratio) + if (isActive) energyBoost else 0f).coerceAtMost(maxW)
            val currentW = (targetW * animP.coerceAtLeast(0.18f) + ambientBreath).coerceIn(56f, maxW)
            val col = shapeColors[i % shapeColors.size]

            withLayerAlpha(springP.coerceIn(0f, 1f)) {
                val shiftY = if (reducedMotion) 0f else (1f - springP.coerceIn(0f, 1f)) * 18f
                val y0 = top + shiftY
                val y1 = y0 + capsuleH

                glassRect(
                    c,
                    22f,
                    y0,
                    338f,
                    y1,
                    30f,
                    if (isActive) withAlpha(col, 0x3D) else cardFill,
                    if (isActive) accent else cardBorder,
                )

                val fillAlpha = if (i == 0 || isActive) 0x48 else 0x2C
                rect(c, 22f, y0, (22f + currentW).coerceAtLeast(78f), y1, 30f, withAlpha(col, fillAlpha))

                val dotCx = 46f
                val dotCy = y0 + capsuleH / 2f
                reusableFillPaint.color = faded(if (isActive) accent else withAlpha(ink, 0x2E))
                c.drawCircle(dotCx, dotCy, if (isActive) 13f else 11.5f, reusableFillPaint)
                val badgePaint = type.heading(10.5f, if (isActive) pureWhite else ink).apply {
                    textAlign = Paint.Align.CENTER
                }
                c.drawText(if (isActive) "▶" else "${i + 1}", dotCx, dotCy + 3.8f, badgePaint)

                text(c, genreName, 68f, y0 + 27f, 14f, ink, true, 188f)
                val subCaption = if (isActive) "4s" else "#${i + 1}"
                text(c, subCaption, 68f, y0 + 44f, 10f, withAlpha(ink, 0xB8), true, 140f)

                val pctPaint = type.heading(18f, ink).apply {
                    textAlign = Paint.Align.RIGHT
                    fontFeatureSettings = "tnum"
                }
                c.drawText("$shownPct%", 320f, y0 + 36f, pctPaint)
            }
        }
    }

    enter(c, time, 440) { layer ->
        val topArtistName = artists.firstOrNull()?.title
        val caption = if (!topArtistName.isNullOrBlank()) {
            context.getString(R.string.replay_genre_driven_by, topArtistName)
        } else {
            tr(R.string.replay2_genres_count) + ": " + grouped(summary.genres.size.toLong())
        }
        glassRect(layer, 22f, 496f, 338f, 542f, 16f, cardFill, cardBorder)
        text(layer, caption, 36f, 523f, 12f, ink, true, 288f)
    }
}

private fun ReplayScene.drawChapterHorariosFallback(
    c: Canvas,
    time: Long,
    audioFrame: ReplayAudioFrame,
    palette: ReplayAdaptivePalette,
    reducedMotion: Boolean,
) {
    val ink = palette.inkArgb
    val accent = palette.accentArgb
    val cardFill = withAlpha(ink, 0x1E)
    val cardBorder = withAlpha(ink, 0x38)

    enter(c, time, 0) { layer ->
        eyebrow(layer, tr(R.string.replay_v2_moment_peak_hour).uppercase() + " · " + periodUpper, 22f, 82f, withAlpha(ink, 0xCC))
        val peakText = summary.peakHour?.let { formatHour(context, it) } ?: "24H"
        titleColored(layer, peakText, 22f, 124f, 34f, 1, ink)
    }

    val blocks = buildHourlyBlocksForPeak(summary.hourOfDay, summary.peakHour)
    val maxBlock = blocks.maxOfOrNull { it.value }?.coerceAtLeast(1f) ?: 1f
    val pulse = if (reducedMotion) 0f else audioFrame.rmsEnv.coerceIn(0f, 1f) * 6f

    val cx = 180f
    val cy = 246f
    val baseR = 60f
    val revealP = if (reducedMotion) 1f else ReplaySpringMath.evalSpring((time - 100L).coerceAtLeast(0L) / 1000f, ReplaySpringMath.ChapterHero).coerceIn(0f, 1f)
    val sweepHours = if (reducedMotion) 24f else (easeOutCubic(time, 120, 960) * 24f)
    val hourValues = summary.hourOfDay
    val maxHourMs = hourValues.maxOrNull()?.coerceAtLeast(1L)?.toFloat() ?: 1f
    val peakHourIdx = summary.peakHour?.coerceIn(0, 23)
    withLayerAlpha(revealP) {
        // Outer & inner 24-hour clock rings
        reusableStrokePaint.color = faded(withAlpha(ink, 0x24))
        reusableStrokePaint.strokeWidth = 1.4f
        c.drawCircle(cx, cy, baseR, reusableStrokePaint)
        c.drawCircle(cx, cy, baseR + 40f, reusableStrokePaint)

        // 24 hourly illuminated rays around the dial
        for (h in 0 until 24) {
            val lit = if (reducedMotion) 1f else (sweepHours - h).coerceIn(0f, 1f)
            if (lit <= 0.01f) continue
            val angle = (-PI / 2.0) + (h.toDouble() / 24.0) * 2.0 * PI
            val hVal = hourValues.getOrElse(h) { 0L }.toFloat()
            val norm = if (hVal > 0f) (hVal / maxHourMs).coerceIn(0.18f, 1f) else 0.12f
            val isPeakHour = peakHourIdx == h
            val spokeWave = ReplaySpringMath.ambientWave(time, 2_400.0, phaseRad = h * 0.28, reducedMotion = reducedMotion) * if (isPeakHour) 4.8f else 1.8f
            val spokeLen = ((12f + norm * 28f + if (isPeakHour) 8f + pulse else 0f) + spokeWave).coerceAtLeast(8f) * lit
            val x0 = cx + (cos(angle) * (baseR - 3f)).toFloat()
            val y0 = cy + (sin(angle) * (baseR - 3f)).toFloat()
            val x1 = cx + (cos(angle) * (baseR - 3f + spokeLen)).toFloat()
            val y1 = cy + (sin(angle) * (baseR - 3f + spokeLen)).toFloat()

            if (isPeakHour) {
                reusableFillPaint.color = faded(withAlpha(accent, 0x42))
                c.drawCircle(x1, y1, 10f + pulse * 0.5f, reusableFillPaint)
                reusableFillPaint.color = faded(accent)
                c.drawCircle(x1, y1, 4.2f, reusableFillPaint)
            }
            reusableLinePaint.color = faded(if (isPeakHour) accent else withAlpha(ink, (0x38 + (norm * 0x70).toInt()).coerceIn(0x38, 0xC0)))
            reusableLinePaint.strokeWidth = if (isPeakHour) 5.2f else 2.6f
            c.drawLine(x0, y0, x1, y1, reusableLinePaint)
        }

        // Cardinal 24h dial markers (00, 06, 12, 18) inside the dial
        val dialPaint = type.label(8.5f, withAlpha(ink, 0xB8), 0.04f).apply { textAlign = Paint.Align.CENTER }
        c.drawText("00", cx, cy - baseR + 15f, dialPaint)
        c.drawText("12", cx, cy + baseR - 8f, dialPaint)
        c.drawText("06", cx + baseR - 14f, cy + 3f, dialPaint)
        c.drawText("18", cx - baseR + 14f, cy + 3f, dialPaint)

        // Center illuminated peak-hour readout
        val centerText = peakHourIdx?.let { formatHour(context, it) } ?: "24H"
        val centerPaint = type.heading(16f, accent).apply {
            textAlign = Paint.Align.CENTER
            fontFeatureSettings = "tnum"
        }
        c.drawText(ellipsised(centerText, centerPaint, baseR * 1.4f), cx, cy + 5.5f, centerPaint)
    }

    enterPop(c, time, 220) { layer ->
        glassRect(layer, 22f, 366f, 338f, 528f, ReplayDesign.RADIUS_CARD_MD, cardFill, cardBorder)
        val left = 38f
        val right = 322f
        val bottom = 492f
        val maxH = 88f
        val gap = 8f
        val barW = ((right - left) - gap * (blocks.size - 1)) / blocks.size
        val axisPaint = type.label(8.5f, withAlpha(ink, 0xCC), 0.04f).apply { textAlign = Paint.Align.CENTER }
        blocks.forEachIndexed { idx, block ->
            val x = left + idx * (barW + gap)
            val norm = (block.value / maxBlock).coerceIn(0.14f, 1f)
            val grow = if (reducedMotion) 1f else easeOutCubic(time, 260 + idx * 40, 480)
            val h = maxH * norm * grow
            rect(layer, x, bottom - h, x + barW, bottom, 4f, if (block.isPeak) accent else withAlpha(ink, 0x52))
            layer.drawText(block.label, x + barW / 2f, bottom + 18f, axisPaint)
        }
    }
}

private fun ReplayScene.drawCompactPeakClock(
    c: Canvas,
    cx: Float,
    cy: Float,
    radius: Float,
    peakHour: Int,
    time: Long,
    ink: Int,
    accent: Int,
    reducedMotion: Boolean,
) {
    val safePeak = peakHour.coerceIn(0, 23)
    val sweep = if (reducedMotion) 1f else easeOutCubic(time, 120, 760)
    reusableFillPaint.color = faded(withAlpha(obsidian, 0x55))
    c.drawCircle(cx, cy, radius, reusableFillPaint)
    reusableStrokePaint.color = faded(withAlpha(ink, 0x38))
    reusableStrokePaint.strokeWidth = 1.2f
    c.drawCircle(cx, cy, radius, reusableStrokePaint)
    for (h in 0 until 24 step 2) {
        val angle = (-PI / 2.0) + (h.toDouble() / 24.0) * 2.0 * PI
        val isNearPeak = h == (safePeak / 2) * 2
        val inner = radius - if (isNearPeak) 7f else 4f
        val x0 = cx + (cos(angle) * inner).toFloat()
        val y0 = cy + (sin(angle) * inner).toFloat()
        val x1 = cx + (cos(angle) * (radius - 1.5f)).toFloat()
        val y1 = cy + (sin(angle) * (radius - 1.5f)).toFloat()
        reusableLinePaint.color = faded(if (isNearPeak) accent else withAlpha(ink, 0x55))
        reusableLinePaint.strokeWidth = if (isNearPeak) 2.2f else 1.2f
        c.drawLine(x0, y0, x1, y1, reusableLinePaint)
    }
    val peakAngle = (-PI / 2.0) + (safePeak.toDouble() / 24.0) * 2.0 * PI * sweep
    val glowPulse = ReplaySpringMath.ambientWave(time, 2_200.0, reducedMotion = reducedMotion) * 1.4f
    val handX = cx + (cos(peakAngle) * (radius - 6f)).toFloat()
    val handY = cy + (sin(peakAngle) * (radius - 6f)).toFloat()
    reusableLinePaint.color = faded(accent)
    reusableLinePaint.strokeWidth = 2.4f
    c.drawLine(cx, cy, handX, handY, reusableLinePaint)
    reusableFillPaint.color = faded(accent)
    c.drawCircle(handX, handY, (3.2f + glowPulse * 0.5f).coerceAtLeast(2.2f), reusableFillPaint)
    reusableFillPaint.color = faded(ink)
    c.drawCircle(cx, cy, 2.2f, reusableFillPaint)
}

// ── 07 · Annual Moments: Receipt (6 Labels <= 16 chars) + Explicit X-Axis + Tooltip ──

private fun ReplayScene.drawPerforatedDivider(c: Canvas, xStart: Float, xEnd: Float, y: Float, color: Int) {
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

internal fun ReplayScene.drawChapterEvolution(
    c: Canvas,
    time: Long,
    audioFrame: ReplayAudioFrame,
    palette: ReplayAdaptivePalette,
    reducedMotion: Boolean,
    beatWave: Float,
    selectedBarIndex: Int = -1,
) {
    val ink = palette.inkArgb
    val accent = palette.accentArgb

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

    enterPop(c, time, 120) { layer ->
        glassRect(
            layer,
            22f,
            166f,
            338f,
            546f,
            ReplayDesign.RADIUS_CARD_MD,
            withAlpha(obsidian, 0xBD),
            withAlpha(pureWhite, 0x3C),
        )

        val headerLeft = "AURELIS · $periodUpper"
        text(layer, headerLeft, 36f, 190f, 10f, accent, true, 190f)
        val countTag = grouped(summary.totalPlays.toLong()) + " " + tr(R.string.replay_stat_plays).uppercase()
        val rightP = type.label(9f, withAlpha(pureWhite, 0xAA), 0.06f).apply { textAlign = Paint.Align.RIGHT }
        layer.drawText(ellipsised(countTag, rightP, 110f), 324f, 190f, rightP)

        drawPerforatedDivider(layer, 34f, 326f, 202f, withAlpha(pureWhite, 0x2E))

        val rows = moments.take(6)
        val rowSpacing = 34f
        rows.forEachIndexed { idx, (rowLabel, rowValue) ->
            val rowP = if (reducedMotion) {
                1f
            } else {
                ReplayMotionMath.staggerProgress(
                    elapsedMs = time,
                    index = idx,
                    baseDelayMs = 180,
                    stepMs = ReplayMotionMath.STAGGER_MS,
                    durationMs = 460,
                )
            }
            if (rowP > 0.004f) {
                withLayerAlpha(rowP) {
                    val rowY = 226f + idx * rowSpacing
                    val idxStr = "0${idx + 1}"
                    val clampedLabel = formatReceiptLabel(rowLabel, maxChars = 16).uppercase()
                    text(layer, idxStr, 36f, rowY, 9.5f, accent, true, 20f)
                    val labelPaint = type.label(9.2f, withAlpha(pureWhite, 0xC8), 0.04f)
                    layer.drawText(clampedLabel, 58f, rowY, labelPaint)
                    val valPaint = type.heading(11.5f, pureWhite).apply {
                        textAlign = Paint.Align.RIGHT
                        fontFeatureSettings = "tnum"
                    }
                    layer.drawText(ellipsised(rowValue, valPaint, 128f), 324f, rowY, valPaint)
                    if (idx < rows.lastIndex) {
                        reusableLinePaint.color = faded(withAlpha(pureWhite, 0x16))
                        reusableLinePaint.strokeWidth = 0.8f
                        layer.drawLine(36f, rowY + 11f, 324f, rowY + 11f, reusableLinePaint)
                    }
                }
            }
        }

        drawPerforatedDivider(layer, 34f, 326f, 428f, withAlpha(pureWhite, 0x2E))

        text(layer, formatReceiptLabel(tr(R.string.minutes_listened), 16).uppercase(), 36f, 452f, 9.5f, withAlpha(pureWhite, 0xAA), true, 156f)
        val totalVal = "${grouped(summary.minutes)} ${tr(R.string.minutes).uppercase()}"
        val totalP = type.heading(13f, accent).apply {
            textAlign = Paint.Align.RIGHT
            fontFeatureSettings = "tnum"
        }
        layer.drawText(ellipsised(totalVal, totalP, 140f), 324f, 452f, totalP)

        drawReceiptBarcode(
            c = layer,
            time = time,
            accent = accent,
            beatWave = if (reducedMotion) 0f else (beatWave + audioFrame.rmsEnv * 0.35f).coerceAtMost(1.2f),
            reducedMotion = reducedMotion,
            left = 36f,
            right = 324f,
            bottom = 522f,
            maxH = 42f,
            selectedBarIndex = selectedBarIndex,
        )
    }
}

private fun ReplayScene.drawReceiptBarcode(
    c: Canvas,
    time: Long,
    accent: Int,
    beatWave: Float,
    reducedMotion: Boolean,
    left: Float,
    right: Float,
    bottom: Float,
    maxH: Float,
    selectedBarIndex: Int = -1,
) {
    val series = cadenceSeries
    if (series.isEmpty()) return
    val maxVal = series.maxOfOrNull { it.second }?.coerceAtLeast(1f) ?: 1f
    val peakIdx = series.indices.maxByOrNull { series[it].second } ?: 0
    val count = series.size.coerceAtLeast(1)
    val gap = if (count <= 6) 8f else 4.5f
    val barW = ((right - left) - gap * (count - 1)) / count
    val axisFontSize = if (count <= 6) 9f else 7.8f
    val axisPaint = type.label(axisFontSize, withAlpha(pureWhite, 0xB8), 0.02f).apply {
        textAlign = Paint.Align.CENTER
    }

    for (idx in series.indices) {
        val (axisLabel, v) = series[idx]
        val x = left + idx * (barW + gap)
        val norm = if (v <= 0f) 0.12f else (v / maxVal).coerceIn(0.16f, 1f)
        val grow = if (reducedMotion) 1f else easeOutCubic(time, 360 + idx * 35, 520)
        val isSelected = idx == selectedBarIndex
        val isPeak = idx == peakIdx
        val barBreath = ReplaySpringMath.ambientWave(time, 2_600.0, phaseRad = idx * 0.45, reducedMotion = reducedMotion) * 2.5f * grow
        val h = (maxH * norm * grow + (if (isPeak || isSelected) 3f * beatWave else 0f) + barBreath).coerceIn(4f, maxH + 3f)
        val barColor = when {
            isSelected -> pureWhite
            isPeak -> accent
            else -> withAlpha(pureWhite, 0x4A)
        }
        rect(c, x, bottom - h, x + barW, bottom, 3f, barColor)
        if ((isPeak || isSelected) && grow > 0.65f) {
            reusableDotPaint.color = faded(if (isSelected) pureWhite else accent)
            c.drawCircle(x + barW / 2f, (bottom - h - 4.5f).coerceAtLeast(bottom - maxH - 5f), 2.3f, reusableDotPaint)
        }
        c.drawText(axisLabel, x + barW / 2f, bottom + 13f, axisPaint)
    }

    if (selectedBarIndex in series.indices) {
        val (selLabel, selVal) = series[selectedBarIndex]
        val mins = (selVal.toLong().coerceAtLeast(0L) / 60_000L)
        val tipText = "$selLabel · $mins ${tr(R.string.minutes)}"
        val tp = type.label(9.5f, obsidian, 0.04f).apply { textAlign = Paint.Align.CENTER }
        val tipW = (tp.measureText(tipText) + 18f).coerceIn(68f, 168f)
        val barCenterX = left + selectedBarIndex * (barW + gap) + barW / 2f
        val tipLeft = (barCenterX - tipW / 2f).coerceIn(34f, 326f - tipW)
        val tipBottom = bottom - maxH - 6f
        val tipTop = tipBottom - 22f
        rect(c, tipLeft, tipTop, tipLeft + tipW, tipBottom, 11f, pureWhite)
        c.drawText(tipText, tipLeft + tipW / 2f, tipBottom - 7.5f, tp)
    }
}

// ── 08 · AI Personality: 3-Layer Emblem + 3 Verifiable Pills (Zero Invented BPM) ──

internal fun ReplayScene.drawChapterAiPersonality(
    c: Canvas,
    time: Long,
    audioFrame: ReplayAudioFrame,
    palette: ReplayAdaptivePalette,
    reducedMotion: Boolean,
    beatWave: Float,
) {
    val motion = !reducedMotion
    val ink = palette.inkArgb
    val accent = palette.accentArgb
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

    val auraReveal = if (reducedMotion) {
        1f
    } else {
        ReplaySpringMath.evalSpring((time - 40L).coerceAtLeast(0L) / 1000f, ReplaySpringMath.ChapterHero)
            .coerceIn(0f, 1f)
    }
    withLayerAlpha(auraReveal) {
        val arcProgress = if (reducedMotion) 1f else easeOutCubic(time, 80, 1_000)
        val driftDeg = if (motion) sin(time / 2_800.0).toFloat() * 34f else 0f
        val pulse = if (motion) beatWave + audioFrame.rmsEnv * 0.45f else 0f
        reusableArcTrackPaint.color = faded(withAlpha(ink, 0x28))

        drawAudioTwinRing(c, cx, cy, 64f + pulse * 2.2f, insights.explorationScore, arcProgress, -90f + driftDeg * 0.28f, ink)
        drawAudioTwinRing(c, cx, cy, 48f + pulse * 2.6f, insights.rhythmScore, arcProgress, -45f - driftDeg * 0.22f, withAlpha(ink, 0xB8))
        drawAudioTwinRing(c, cx, cy, 32f + pulse * 3.0f, insights.intensityScore, arcProgress, 0f + driftDeg * 0.24f, accent)

        val coreR = 13f + 3.5f * pulse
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

    val pills = buildPersonalityPills(
        meanBpm = insights.meanBpm,
        explorationPercent = insights.explorationPercent,
        distinctSongs = summary.distinctSongs,
        peakHourLabel = insights.peakHourLabel,
        loyaltyLabel = if (summary.distinctArtists > 0) {
            context.replayCount(summary.distinctArtists, R.plurals.replay_artist_count)
        } else null,
    )
    if (pills.isNotEmpty()) {
        val gap = 10f
        val chipW = (316f - gap * (pills.size - 1)) / pills.size
        pills.forEachIndexed { idx, pill ->
            enterPop(c, time, 560 + idx * ReplayMotionMath.STAGGER_MS) { layer ->
                val x = 22f + idx * (chipW + gap)
                glassRect(layer, x, 338f, x + chipW, 366f, ReplayDesign.RADIUS_PILL, cardFill, cardBorder)
                val p = type.body(11f, ink, true).apply { textAlign = Paint.Align.CENTER }
                layer.drawText(ellipsised(pill.text, p, chipW - 14f), x + chipW / 2f, 356f, p)
            }
        }
    }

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

private fun ReplayScene.drawAudioTwinRing(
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
    val sweepDeg = 300f * score * arcProgress
    reusableArcPaint.color = faded(color)
    c.drawArc(reusableOval, startAngle, sweepDeg, false, reusableArcPaint)
    if (sweepDeg > 8f) {
        val tipRad = Math.toRadians((startAngle + sweepDeg).toDouble())
        val tx = cx + (cos(tipRad) * r).toFloat()
        val ty = cy + (sin(tipRad) * r).toFloat()
        reusableDotPaint.color = faded(color)
        c.drawCircle(tx, ty, 3.8f, reusableDotPaint)
    }
}

// ── 09 · Discoveries: Gran Hallazgo + El Regreso (>= 60d) / Primera Canción Fallback ──

internal fun ReplayScene.drawChapterDiscoveries(
    c: Canvas,
    time: Long,
    @Suppress("UNUSED_PARAMETER") audioFrame: ReplayAudioFrame,
    palette: ReplayAdaptivePalette,
    reducedMotion: Boolean,
    solidBg: Int = obsidian,
) {
    val ink = palette.inkArgb
    val cardFill = withAlpha(ink, 0x1F)
    val cardBorder = withAlpha(ink, 0x38)
    val discProgress = if (reducedMotion) {
        1f
    } else {
        ReplayMotionMath.counterProgress(
            elapsedMs = time,
            delayMs = ReplayMotionMath.DISCOVERIES_COUNTER_DELAY_MS,
            durationMs = ReplayMotionMath.DISCOVERIES_COUNTER_DURATION_MS,
        )
    }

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

    val discovery = insights.keyDiscovery ?: summary.songs.firstOrNull()
    if (discovery != null) {
        enterPop(c, time, 180) { layer ->
            glassRect(layer, 22f, 220f, 338f, 414f, ReplayDesign.RADIUS_CARD_MD, cardFill, cardBorder)
            val badge = tr(R.string.replay_key_discovery_badge).uppercase()
            val bw = (type.label(9f, solidBg, 0.08f).measureText(badge) + 20f).coerceIn(88f, 200f)
            rect(layer, 38f, 238f, 38f + bw, 260f, 11f, ink)
            text(layer, badge, 48f, 252.5f, 9f, solidBg, true, bw - 20f)

            animatedPosterCover(
                c = layer,
                url = discovery.song.thumbnailUrl,
                fallback = discovery.song.title,
                x = 38f,
                y = 278f,
                size = 112f,
                rotation = 0f,
                time = time,
                delay = 210,
                borderColor = withAlpha(ink, 0x6A),
            )
            text(layer, discovery.song.title, 164f, 316f, 17f, ink, true, 160f)
            text(layer, discovery.song.artist, 164f, 340f, 12.5f, withAlpha(ink, 0xC8), false, 160f)
            val rankTag = insights.keyDiscoveryRank?.let { " · #$it" }.orEmpty()
            val playsTag = if (discovery.plays > 0) " · ${grouped(discovery.plays.toLong())}×" else ""
            text(layer, formatListening(context, discovery.ms) + playsTag + rankTag, 164f, 370f, 12f, ink, true, 160f)
        }
    }

    val comeback = summary.annual?.comeback
    val secondary = resolveDiscoverySecondary(
        comebackTitle = comeback?.title,
        comebackGapDays = comeback?.gapDays,
        firstSongTitle = summary.annual?.firstSong,
    )
    enter(c, time, 320) { layer ->
        glassRect(layer, 22f, 434f, 338f, 530f, ReplayDesign.RADIUS_CARD_SM, cardFill, cardBorder)
        val comebackGap = secondary?.gapDays
        if (secondary != null && secondary.isComeback && comebackGap != null) {
            val daysLabel = context.replayCount(comebackGap, R.plurals.replay_v2_days_count)
            val comebackDetail = context.getString(R.string.replay_v2_lens_comeback_detail, daysLabel)
            text(layer, tr(R.string.replay_v2_lens_comeback).uppercase(), 38f, 458f, 9.5f, palette.accentArgb, true, 284f)
            text(layer, secondary.title, 38f, 486f, 17f, ink, true, 284f)
            text(layer, comebackDetail, 38f, 510f, 11f, withAlpha(ink, 0xC8), false, 284f)
        } else if (secondary != null) {
            text(layer, tr(R.string.rewind_first_song).uppercase(), 38f, 458f, 9.5f, withAlpha(ink, 0xBF), true, 284f)
            text(layer, secondary.title, 38f, 492f, 17.5f, ink, true, 284f)
            text(layer, periodUpper, 38f, 514f, 10f, withAlpha(ink, 0xA8), true, 284f)
        } else {
            text(layer, tr(R.string.replay_new_voices_label).uppercase(), 38f, 462f, 9.5f, withAlpha(ink, 0xBF), true, 284f)
            text(
                layer,
                context.replayCount(summary.distinctArtists, R.plurals.replay_artist_count),
                38f,
                498f,
                21f,
                ink,
                true,
                284f,
            )
        }
    }
}

// ── 10 · Summary Poster: 9:16 + 2×2 Mosaic + 4 Verified-Contrast Palettes (1600 ms entrance / 1600 ms hold) ──

internal fun ReplayScene.drawChapterSummary(
    c: Canvas,
    time: Long,
    th: ReplaySummaryTheme,
    adaptivePalette: ReplayAdaptivePalette = ReplayAdaptivePalette.FALLBACK,
    reducedMotion: Boolean = false,
) {
    val isAdaptive = th == ReplaySummaryTheme.LIME
    val cardColor = if (isAdaptive) adaptivePalette.cardFillArgb else th.card
    val inkColor = if (isAdaptive) adaptivePalette.inkArgb else th.ink
    val subColor = if (isAdaptive) withAlpha(adaptivePalette.inkArgb, 0xC8) else th.sub
    val pillColor = if (isAdaptive) adaptivePalette.inkArgb else th.pill
    val pillTextColor = if (isAdaptive) adaptivePalette.baseBgArgb else th.pillText
    val accentColor = if (isAdaptive) adaptivePalette.accentArgb else th.accent
    val dividerColor = if (th.isLightSurface) withAlpha(inkColor, 0x28) else withAlpha(pureWhite, 0x2E)
    val coverRimColor = if (th.isLightSurface) withAlpha(inkColor, 0x30) else withAlpha(pureWhite, 0x38)

    val entranceP = if (reducedMotion) {
        1f
    } else {
        ReplaySpringMath.evalSpring((time - 40L).coerceAtLeast(0L) / 1000f, ReplaySpringMath.ChapterHero)
            .coerceIn(0f, 1f)
    }

    withLayerAlpha(entranceP) {
        val floatY = ReplaySpringMath.ambientWave(time, 3_800.0, reducedMotion = reducedMotion) * 3f
        val yShift = if (reducedMotion) 0f else (1f - entranceP) * 18f + floatY
        val saved = c.save()
        c.translate(0f, yShift)

        glassRect(
            c,
            18f,
            74f,
            342f,
            542f,
            ReplayDesign.RADIUS_CARD_LG,
            cardColor,
            withAlpha(accentColor, 0x88),
        )

        val grid = summaryGridRows
        if (grid.size >= 4) {
            val cell = 42f
            val gap = 4f
            for (i in 0 until 4) {
                val row = grid[i]
                val colIdx = i % 2
                val rowIdx = i / 2
                cover(c, row.artworkUrl, row.title, 34f + colIdx * (cell + gap), 92f + rowIdx * (cell + gap), cell)
            }
            reusableCoverBorderPaint.color = faded(coverRimColor)
            reusableRect.set(34f, 92f, 34f + cell * 2f + gap, 92f + cell * 2f + gap)
            c.drawRoundRect(reusableRect, 10f, 10f, reusableCoverBorderPaint)
        } else {
            songs.firstOrNull()?.let {
                animatedPosterCover(c, it.artworkUrl, it.title, 34f, 92f, 88f, 0f, time, 80)
            }
        }

        val archText = insights.archetypeTitle.uppercase()
        val archW = (type.label(8.8f, pillTextColor, 0.08f).measureText(archText) + 18f).coerceIn(88f, 194f)
        rect(c, 134f, 92f, 134f + archW, 114f, 11f, pillColor)
        text(c, archText, 143f, 106.5f, 8.8f, pillTextColor, true, archW - 18f)

        text(c, grouped(summary.minutes), 134f, 150f, 34f, inkColor, true, 192f)

        val equivSummary = formatDurationEquivalent(context, summary.totalMs)
        val holderSuffix = if (holder.isNotBlank()) " · $holder" else ""
        val subLine = equivSummary ?: (tr(R.string.minutes_listened) + holderSuffix)
        text(c, subLine, 134f, 170f, 10.5f, subColor, true, 192f)
        if (equivSummary != null && holder.isNotBlank()) {
            text(c, holder, 134f, 185f, 9.5f, subColor, true, 192f)
        }

        drawPerforatedDivider(c, 34f, 326f, 198f, dividerColor)

        posterListColumn(c, tr(R.string.top_artists), artists.map { it.title }, 34f, 220f, inkColor, subColor)
        posterListColumn(c, tr(R.string.top_songs), songs.map { it.title }, 186f, 220f, inkColor, subColor)

        val topAlbumTitle = albums.firstOrNull()?.title?.takeIf { it.isNotBlank() }
        val topGenreTitle = genres.firstOrNull()?.title?.takeIf { it.isNotBlank() }
        if (topAlbumTitle != null || topGenreTitle != null) {
            drawPerforatedDivider(c, 34f, 326f, 434f, dividerColor)
            if (topAlbumTitle != null) {
                eyebrow(c, tr(R.string.replay_album_number_one), 34f, 456f, subColor)
                text(c, topAlbumTitle, 34f, 476f, 13f, inkColor, true, if (topGenreTitle != null) 140f else 284f)
            }
            if (topGenreTitle != null) {
                val gx = if (topAlbumTitle != null) 186f else 34f
                eyebrow(c, tr(R.string.replay_genre_number_one), gx, 456f, subColor)
                text(c, topGenreTitle, gx, 476f, 13f, inkColor, true, if (topAlbumTitle != null) 140f else 284f)
            }
        }

        val footerPillBg = if (th.isLightSurface) withAlpha(inkColor, 0x14) else withAlpha(obsidian, 0x8E)
        val footerPillText = if (th.isLightSurface) inkColor else pureWhite
        glassRect(c, 34f, 490f, 184f, 516f, ReplayDesign.RADIUS_PILL, footerPillBg, coverRimColor)
        text(c, "AURELIS · $periodUpper", 44f, 507f, 9.5f, footerPillText, true, 130f)
        val endPaint = type.label(9f, subColor, 0.08f).apply { textAlign = Paint.Align.RIGHT }
        c.drawText("100% LOCAL", 326f, 507f, endPaint)

        // Decorative receipt barcode strip along the bottom margin
        val barcodeReveal = if (reducedMotion) 1f else easeOutCubic(time, 320, 460)
        if (barcodeReveal > 0.01f) {
            val barColor = withAlpha(inkColor, if (th.isLightSurface) 0x38 else 0x42)
            val weights = intArrayOf(2, 1, 3, 1, 2, 1, 1, 3, 2, 1, 2, 3, 1, 2, 1, 2, 1, 3, 1, 2, 2, 1, 3, 1, 2, 1, 2, 1)
            var bx = 34f
            val limitX = 34f + (326f - 34f) * barcodeReveal
            var idx = 0
            while (bx < limitX && idx < 72) {
                val w = weights[idx % weights.size] * 1.8f
                val nextX = (bx + w).coerceAtMost(limitX)
                rect(c, bx, 523f, nextX, 533f, 0.8f, barColor)
                bx += w + 2.4f
                idx++
            }
        }

        c.restoreToCount(saved)
    }
}
