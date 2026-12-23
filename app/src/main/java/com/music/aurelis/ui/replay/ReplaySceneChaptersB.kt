// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import android.graphics.Canvas
import android.graphics.Paint
import com.music.aurelis.R
import com.music.aurelis.data.stats.ReplayPeriod
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal fun ReplayScene.drawChapterGenres(c: Canvas, time: Long, accent: Int, ink: Int = pureWhite) {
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

internal fun ReplayScene.drawChapterEvolution(c: Canvas, time: Long, accent: Int, beatWave: Float, ink: Int = pureWhite) {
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

private fun ReplayScene.drawReceiptBarcode(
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

internal fun ReplayScene.drawChapterAiPersonality(c: Canvas, time: Long, motion: Boolean, accent: Int, beatWave: Float, ink: Int = pureWhite) {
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
    reusableArcPaint.color = faded(color)
    c.drawArc(reusableOval, startAngle, 300f * score * arcProgress, false, reusableArcPaint)
}

// ── 09 · Discoveries: Rolling Odometer + Key Discovery Spotlight ────────

internal fun ReplayScene.drawChapterDiscoveries(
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


internal fun ReplayScene.drawChapterSummary(c: Canvas, time: Long, th: ReplaySummaryTheme) {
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

