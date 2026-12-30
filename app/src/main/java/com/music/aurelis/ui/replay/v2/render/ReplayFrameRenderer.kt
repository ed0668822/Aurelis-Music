// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.render

import com.music.aurelis.ui.replay.v2.design.ReplayBrand
import com.music.aurelis.ui.replay.v2.ReplayTimeline
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import com.music.aurelis.R
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

sealed interface ReplayDrawTarget {
    class AndroidCanvas(
        val canvas: Canvas,
        val width: Int,
        val height: Int,
    ) : ReplayDrawTarget
}

interface ReplayFrameRenderer {
    fun render(
        plan: ReplayRenderPlan,
        presentationTimeUs: Long,
        target: ReplayDrawTarget,
    )
}

/**
 * Single logical Experimental Aurelis ("Órbita editorial") offscreen renderer shared by PNG
 * export, live preview, and per-scene static layer rasterization for Media3 Transformer.
 *
 * Uses licensed project fonts (`sf_pro_display_heavy`, `plus_jakarta_sans`, `inter`) and strict
 * safe-area bounds so exported scenes match on-screen Replay cards.
 */
class AndroidReplayFrameRenderer(context: Context) : ReplayFrameRenderer {

    private val displayTypeface: Typeface =
        runCatching { ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) }.getOrNull()
            ?: Typeface.DEFAULT_BOLD
    private val heavyDisplayTypeface: Typeface =
        runCatching { ResourcesCompat.getFont(context, R.font.sf_pro_display_heavy) }.getOrNull()
            ?: displayTypeface
    private val bodyTypeface: Typeface =
        runCatching { ResourcesCompat.getFont(context, R.font.inter) }.getOrNull()
            ?: Typeface.DEFAULT

    override fun render(
        plan: ReplayRenderPlan,
        presentationTimeUs: Long,
        target: ReplayDrawTarget,
    ) {
        val canvasTarget = target as? ReplayDrawTarget.AndroidCanvas ?: return
        val scene = plan.sceneAt(presentationTimeUs)
        renderScene(plan, scene, canvasTarget.canvas, canvasTarget.width, canvasTarget.height, emptyMap())
    }

    fun renderSceneToBitmap(
        plan: ReplayRenderPlan,
        scene: ReplayRenderScene,
        width: Int,
        height: Int,
        inMemoryArtworks: Map<String, Bitmap> = emptyMap(),
    ): Bitmap {
        val safeW = (width and 1.inv()).coerceAtLeast(2)
        val safeH = (height and 1.inv()).coerceAtLeast(2)
        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        renderScene(plan, scene, canvas, safeW, safeH, inMemoryArtworks)
        return bitmap
    }

    internal fun drawCountdown(
        plan: ReplayRenderPlan, scene: ReplayRenderScene, canvas: Canvas, elapsed: Float, cover: Bitmap?,
        w: Float = canvas.width.toFloat(),
        h: Float = canvas.height.toFloat(),
    ) {
        val p = plan.palette
        val unit = minOf(w, h)
        val t = if (plan.reduceMotion) 1f else ReplayTimeline.handoff(elapsed)
        val x = w * 0.09f
        val y = h * 0.23f
        val pitch = h * 0.127f
        val thumb = minOf(unit * 0.16f, pitch * 0.82f)
        canvas.drawRect(0f, 0f, w, h, Paint().apply { color = p.backgroundArgb or Color.BLACK })
        val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = heavyDisplayTypeface
            textSize = unit * 0.048f
            color = p.accentArgb
        }
        val endX = x + unit * 0.092f
        val size = unit * 0.43f * (1f - t) + thumb * t
        val artX = (w - size) * 0.5f * (1f - t) + endX * t
        val artY = (h * 0.40f - size * 0.5f) * (1f - t) + y * t
        val titles = scene.countdownTitles
        ink.alpha = (255 * t).toInt()
        canvas.drawText(android.text.TextUtils.ellipsize(scene.kicker, ink, w - x * 2f,
            android.text.TextUtils.TruncateAt.END).toString(), x, h * 0.16f, ink)
        titles.forEachIndexed { index, title ->
            val cue = ReplayTimeline.cue(titles.lastIndex - index)
            val enter = when {
                elapsed < cue -> 0f
                plan.reduceMotion -> 1f
                else -> ReplayTimeline.ease(elapsed, cue, 380L)
            }
            if (enter > 0f) {
                val baseline = y + pitch * index + thumb * 0.65f
                ink.color = ReplayBrand.RoseArgb.toInt()
                ink.alpha = (255f * enter).toInt()
                canvas.drawText((index + 1).toString(), x, baseline, ink)
                val left = endX + (if (index == 0) thumb + unit * 0.04f else 0f) + unit * 0.08f * (1f - enter)
                ink.color = p.primaryInkArgb
                ink.alpha = (255f * enter).toInt()
                canvas.drawText(android.text.TextUtils.ellipsize(title, ink, w - left - x,
                    android.text.TextUtils.TruncateAt.END).toString(), left, baseline, ink)
            }
        }
        drawArtworkOrPlaceholder(canvas, cover, artX, artY, size, scene.circularArtwork,
            p.surfaceElevatedArgb, p.dividerArgb)
    }

    internal fun drawDataFrame(plan: ReplayRenderPlan, scene: ReplayRenderScene, canvas: Canvas) {
        renderScene(plan, scene, canvas, canvas.width, canvas.height, emptyMap())
    }

    private fun renderScene(
        plan: ReplayRenderPlan,
        scene: ReplayRenderScene,
        canvas: Canvas,
        width: Int,
        height: Int,
        inMemoryArtworks: Map<String, Bitmap>,
    ) {
        val w = width.toFloat()
        val h = height.toFloat()
        val p = plan.palette
        val safeX = w * plan.safeHorizontalFraction
        val safeY = h * plan.safeVerticalFraction
        val contentWidth = (w - safeX * 2f).coerceAtLeast(100f)
        val isSquare = height <= width * 1.15f
        val scale = minOf(w, h) / 1080f
        val maxBottom = h - safeY - 76f * scale

        // 1. Opaque background + Órbita editorial ambient halos (respecting reduceDynamicBlur).
        canvas.drawColor(p.backgroundArgb or 0xFF000000.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (!p.reduceDynamicBlur) {
            paint.shader = RadialGradient(
                w * 0.25f,
                h * 0.22f,
                minOf(w, h) * 0.90f,
                intArrayOf(ColorUtils.setAlphaComponent(p.orbPrimaryArgb, 195), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w, h, paint)

            paint.shader = RadialGradient(
                w * 0.78f,
                h * 0.74f,
                minOf(w, h) * 0.85f,
                intArrayOf(ColorUtils.setAlphaComponent(p.orbSecondaryArgb, 175), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.shader = null
        }

        // Same edge rings as the summary poster and the story backdrop.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = minOf(w, h) * 0.045f
        val lower = scene.kindName == ReplaySceneKind.TIME.name || scene.kindName == ReplaySceneKind.FINAL.name
        repeat(4) { band ->
            paint.color = ColorUtils.setAlphaComponent(ReplayBrand.RoseArgb.toInt(), 108 - 20 * band)
            canvas.drawCircle(if (lower) w else 0f, if (lower) h * 1.03f else -w * 0.08f,
                w * (0.32f + band * 0.13f), paint)
        }
        paint.alpha = 255
        paint.style = Paint.Style.FILL

        // Soft adaptive scrim for legibility without crushing scenes to black.
        val scrimEdge = ColorUtils.setAlphaComponent(p.statusScrimArgb, 140)
        val scrimMid = ColorUtils.setAlphaComponent(p.statusScrimArgb, 48)
        paint.shader = LinearGradient(
            0f,
            0f,
            0f,
            h,
            intArrayOf(scrimEdge, scrimMid, scrimEdge),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        val kind = ReplaySceneKind.entries.firstOrNull { it.name == scene.kindName }
        val cursorY = safeY + (if (isSquare) 56f else 112f) * scale

        when (kind) {
            ReplaySceneKind.INTRO -> renderIntro(canvas, plan, scene, safeX, contentWidth, w, cursorY, maxBottom, scale, isSquare, inMemoryArtworks)
            ReplaySceneKind.HOURS -> renderHours(canvas, plan, scene, safeX, contentWidth, w, cursorY, maxBottom, scale, isSquare)
            ReplaySceneKind.EVOLUTION -> renderEvolution(canvas, plan, scene, safeX, contentWidth, w, cursorY, maxBottom, scale, isSquare)
            ReplaySceneKind.ACTIVITY, ReplaySceneKind.STREAK -> renderDayGridScene(
                canvas, plan, scene, safeX, contentWidth, w, cursorY, maxBottom, scale, isSquare,
                highlightColor = if (kind == ReplaySceneKind.ACTIVITY) p.primaryInkArgb else p.accentArgb,
                baseColor = if (kind == ReplaySceneKind.ACTIVITY) p.accentArgb else p.chartAccentArgb,
            )
            ReplaySceneKind.GENRES -> renderGenres(canvas, plan, scene, safeX, contentWidth, w, cursorY, maxBottom, scale, isSquare)
            ReplaySceneKind.ARTIST, ReplaySceneKind.TRACK, ReplaySceneKind.ALBUM, ReplaySceneKind.COMEBACK ->
                renderSpotlight(canvas, plan, scene, kind, safeX, contentWidth, w, cursorY, maxBottom, scale, isSquare, inMemoryArtworks)
            ReplaySceneKind.DISCOVERY -> renderDiscovery(canvas, plan, scene, safeX, contentWidth, w, cursorY, maxBottom, scale, isSquare, inMemoryArtworks)
            ReplaySceneKind.SOURCE -> renderSource(canvas, plan, scene, safeX, contentWidth, w, cursorY, maxBottom, scale, isSquare)
            ReplaySceneKind.PERSONALITY -> renderPersonality(canvas, plan, scene, safeX, contentWidth, w, cursorY, maxBottom, scale, isSquare)
            ReplaySceneKind.FINAL -> renderFinal(canvas, plan, scene, safeX, contentWidth, w, cursorY, maxBottom, scale, isSquare, inMemoryArtworks)
            else -> renderGeneric(canvas, plan, scene, safeX, contentWidth, w, cursorY, maxBottom, scale, isSquare, inMemoryArtworks)
        }

        // Discrete brand watermark inside bottom safe margin.
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = bodyTypeface
            textSize = 25f * scale
            color = p.secondaryInkArgb
            letterSpacing = 0.12f
            textAlign = Paint.Align.CENTER
        }
        val footerText = "${plan.brandMark} · ${plan.periodLabel.uppercase()}"
        val footer = TextUtils.ellipsize(footerText, footerPaint, contentWidth, TextUtils.TruncateAt.END)
        canvas.drawText(footer.toString(), w * 0.5f, h - safeY * 0.62f, footerPaint)
    }

    private fun renderIntro(
        canvas: Canvas,
        plan: ReplayRenderPlan,
        scene: ReplayRenderScene,
        safeX: Float,
        contentWidth: Float,
        w: Float,
        startY: Float,
        maxBottom: Float,
        scale: Float,
        isSquare: Boolean,
        inMemory: Map<String, Bitmap>,
    ) {
        val p = plan.palette
        var y = startY + (if (isSquare) 12f else 90f) * scale
        y = drawKicker(canvas, scene.kicker, w, y, scale, p.accentArgb)

        val heroBoxH = (if (isSquare) 460f else 620f) * scale
        val heroCenterY = y + heroBoxH * 0.5f
        val mosaicBitmaps = loadArtList(scene.extraArtworkUrls, scene.stagedExtraArtworkPaths, inMemory, limit = 9)
        try {
            if (mosaicBitmaps.isNotEmpty()) {
                drawCoverMosaic(canvas, mosaicBitmaps.map { it.first }, w * 0.5f, heroCenterY, contentWidth * 1.15f, heroBoxH, scale, p.surfaceElevatedArgb, p.dividerArgb)
                val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        w * 0.5f,
                        heroCenterY,
                        maxOf(contentWidth, heroBoxH) * 0.55f,
                        intArrayOf(0xBF000000.toInt(), 0x5E000000, Color.TRANSPARENT),
                        floatArrayOf(0f, 0.62f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(safeX - 24f * scale, y, w - safeX + 24f * scale, y + heroBoxH, scrim)
            } else {
                val (heroBmp, rec) = resolveBitmap(scene.artworkUrl, scene.stagedArtworkPath, inMemory)
                try {
                    drawOrbitalRings(canvas, w * 0.5f, heroCenterY, heroBoxH * 0.36f, p.accentArgb, scale)
                    val artSize = (if (isSquare) 260f else 360f) * scale
                    drawArtworkOrPlaceholder(canvas, heroBmp, (w - artSize) * 0.5f, heroCenterY - artSize * 0.5f, artSize, false, p.surfaceElevatedArgb, p.dividerArgb)
                } finally {
                    if (rec) heroBmp?.recycle()
                }
            }
        } finally {
            mosaicBitmaps.forEach { (bmp, shouldRecycle) -> if (shouldRecycle) bmp.recycle() }
        }

        val heroTextSize = when {
            scene.headline.length <= 6 -> 118f * scale
            scene.headline.length <= 12 -> 92f * scale
            else -> 68f * scale
        }
        drawCenteredText(
            canvas = canvas,
            text = scene.headline,
            safeX = safeX,
            width = contentWidth,
            topY = heroCenterY - heroTextSize * 0.62f,
            size = heroTextSize,
            color = p.primaryInkArgb,
            typeface = heavyDisplayTypeface,
            maxLines = 2,
            shadowColor = 0xA8000000.toInt(),
        )
        y += heroBoxH + 40f * scale
        if (y < maxBottom) {
            drawCenteredText(canvas, scene.subtitle, safeX, contentWidth, y, 36f * scale, p.secondaryInkArgb, bodyTypeface, maxLines = 2)
        }
    }

    private fun renderHours(
        canvas: Canvas,
        plan: ReplayRenderPlan,
        scene: ReplayRenderScene,
        safeX: Float,
        contentWidth: Float,
        w: Float,
        startY: Float,
        maxBottom: Float,
        scale: Float,
        isSquare: Boolean,
    ) {
        val p = plan.palette
        var y = startY + (if (isSquare) 8f else 56f) * scale
        y = drawKicker(canvas, scene.kicker, w, y, scale, p.accentArgb)

        val clockDiameter = minOf(contentWidth * 0.84f, if (isSquare) 460f * scale else 640f * scale)
        val cx = w * 0.5f
        val cy = y + clockDiameter * 0.5f + 16f * scale
        val outer = clockDiameter * 0.48f
        val inner = outer * 0.42f
        val peak = scene.peakHourIndex
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        val bins = if (scene.bars.size == 24) scene.bars else List(24) { RenderBarItem(it.toString(), "", 0f) }
        for (hr in 0 until 24) {
            val frac = bins[hr].fraction.coerceIn(0f, 1f)
            val angle = (hr / 24f) * 2f * PI.toFloat() - PI.toFloat() / 2f
            val length = (outer - inner) * (0.12f + 0.88f * frac)
            val isPeak = peak != null && hr == peak
            linePaint.color = if (isPeak) p.accentArgb else ColorUtils.setAlphaComponent(p.primaryInkArgb, 128)
            linePaint.strokeWidth = (if (isPeak) 18f else 10f) * scale
            canvas.drawLine(
                cx + cos(angle) * inner,
                cy + sin(angle) * inner,
                cx + cos(angle) * (inner + length),
                cy + sin(angle) * (inner + length),
                linePaint,
            )
        }

        if (scene.headline.isNotBlank()) {
            val peakSize = (if (isSquare) 56f else 72f) * scale
            drawCenteredText(canvas, scene.headline, cx - inner * 0.9f, inner * 1.8f, cy - peakSize * 0.55f, peakSize, p.primaryInkArgb, heavyDisplayTypeface, maxLines = 1)
        }

        y = cy + outer + 42f * scale
        if (scene.subtitle.isNotBlank() && y < maxBottom) {
            y = drawCenteredText(canvas, scene.subtitle, safeX, contentWidth, y, 36f * scale, p.accentArgb, Typeface.create(bodyTypeface, Typeface.BOLD), maxLines = 2) + 20f * scale
        }
        if (y + 32f * scale < maxBottom) {
            val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = bodyTypeface
                textSize = 24f * scale
                color = p.secondaryInkArgb
                textAlign = Paint.Align.CENTER
            }
            val ticks = listOf("00:00", "06:00", "12:00", "18:00", "23:00")
            val spanW = contentWidth * 0.86f
            val left = (w - spanW) * 0.5f
            ticks.forEachIndexed { idx, txt ->
                val tx = left + (spanW * idx.toFloat() / (ticks.size - 1).toFloat())
                canvas.drawText(txt, tx, y + 20f * scale, labelPaint)
            }
            y += 50f * scale
        }
        scene.detail?.takeIf { it.isNotBlank() && y < maxBottom }?.let { detail ->
            drawCenteredText(canvas, detail, safeX, contentWidth, y, 28f * scale, p.secondaryInkArgb, bodyTypeface, maxLines = 1)
        }
    }

    private fun renderEvolution(
        canvas: Canvas,
        plan: ReplayRenderPlan,
        scene: ReplayRenderScene,
        safeX: Float,
        contentWidth: Float,
        w: Float,
        startY: Float,
        maxBottom: Float,
        scale: Float,
        isSquare: Boolean,
    ) {
        val p = plan.palette
        var y = startY + (if (isSquare) 20f else 110f) * scale
        y = drawKicker(canvas, scene.kicker, w, y, scale, p.accentArgb) + 24f * scale

        val pts = scene.bars
        val chartH = (if (isSquare) 280f else 420f) * scale
        if (pts.size >= 2) {
            val maxFrac = pts.maxOf { it.fraction }.coerceAtLeast(0.01f)
            val pad = 28f * scale
            val usableH = (chartH - pad * 2f).coerceAtLeast(40f)
            val stepX = contentWidth / (pts.size - 1).coerceAtLeast(1)
            val path = Path()
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            pts.forEachIndexed { idx, point ->
                val px = safeX + idx * stepX
                val py = y + chartH - pad - (point.fraction.coerceIn(0f, 1f) / maxFrac) * usableH
                if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = p.accentArgb
                style = Paint.Style.STROKE
                strokeWidth = 8f * scale
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            canvas.drawPath(path, linePaint)
            pts.forEachIndexed { idx, point ->
                val px = safeX + idx * stepX
                val py = y + chartH - pad - (point.fraction.coerceIn(0f, 1f) / maxFrac) * usableH
                val isPeak = point.fraction >= maxFrac - 0.0001f
                dotPaint.color = if (isPeak) p.accentArgb else p.chartAccentArgb
                canvas.drawCircle(px, py, (if (isPeak) 13f else 8f) * scale, dotPaint)
            }
            y += chartH + 24f * scale
        }

        if (scene.subtitle.isNotBlank() && y < maxBottom) {
            val parts = scene.subtitle.split(" → ")
            if (parts.size == 2) {
                val endPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = bodyTypeface
                    textSize = 28f * scale
                    color = p.secondaryInkArgb
                }
                endPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(parts[0], safeX, y + 20f * scale, endPaint)
                endPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(parts[1], w - safeX, y + 20f * scale, endPaint)
                y += 64f * scale
            } else {
                y = drawCenteredText(canvas, scene.subtitle, safeX, contentWidth, y, 28f * scale, p.secondaryInkArgb, bodyTypeface, maxLines = 1) + 28f * scale
            }
        }
        val title = scene.noteCardTitle
        val value = scene.noteCardValue
        if (!title.isNullOrBlank() && !value.isNullOrBlank() && y + 100f * scale < maxBottom) {
            drawNoteCard(canvas, safeX, y, contentWidth, title, value, p, scale)
        }
    }

    private fun renderDayGridScene(
        canvas: Canvas,
        plan: ReplayRenderPlan,
        scene: ReplayRenderScene,
        safeX: Float,
        contentWidth: Float,
        w: Float,
        startY: Float,
        maxBottom: Float,
        scale: Float,
        isSquare: Boolean,
        highlightColor: Int,
        baseColor: Int,
    ) {
        val p = plan.palette
        var y = startY + (if (isSquare) 12f else 90f) * scale
        y = drawKicker(canvas, scene.kicker, w, y, scale, p.accentArgb)

        val heroSize = when {
            scene.headline.length <= 4 -> (if (isSquare) 128f else 156f) * scale
            scene.headline.length <= 10 -> (if (isSquare) 96f else 118f) * scale
            else -> 68f * scale
        }
        y = drawCenteredText(canvas, scene.headline, safeX, contentWidth, y, heroSize, p.primaryInkArgb, heavyDisplayTypeface, maxLines = 2) + 12f * scale
        if (scene.subtitle.isNotBlank()) {
            y = drawCenteredText(canvas, scene.subtitle, safeX, contentWidth, y, 36f * scale, p.secondaryInkArgb, bodyTypeface, maxLines = 2) + 32f * scale
        }

        if (scene.dayGridCells.isNotEmpty() && scene.dayGridCols > 0) {
            val gridH = (if (isSquare) 240f else 340f) * scale
            drawDayGrid(canvas, safeX, y, contentWidth, gridH, scene.dayGridCells, scene.dayGridCols, highlightColor, baseColor)
            y += gridH + 34f * scale
        }

        val noteTitle = scene.noteCardTitle
        val noteValue = scene.noteCardValue
        if (!noteTitle.isNullOrBlank() && !noteValue.isNullOrBlank() && y + 100f * scale < maxBottom) {
            drawNoteCard(canvas, safeX, y, contentWidth, noteTitle, noteValue, p, scale)
        } else {
            scene.detail?.takeIf { it.isNotBlank() && y < maxBottom }?.let { detail ->
                drawCenteredText(canvas, detail, safeX, contentWidth, y, 28f * scale, p.accentArgb, bodyTypeface, maxLines = 2)
            }
        }
    }

    private fun renderGenres(
        canvas: Canvas,
        plan: ReplayRenderPlan,
        scene: ReplayRenderScene,
        safeX: Float,
        contentWidth: Float,
        w: Float,
        startY: Float,
        maxBottom: Float,
        scale: Float,
        isSquare: Boolean,
    ) {
        val p = plan.palette
        var y = startY + (if (isSquare) 16f else 110f) * scale
        y = drawKicker(canvas, scene.kicker, w, y, scale, p.accentArgb) + 36f * scale

        if (scene.bars.isEmpty()) {
            drawCenteredText(canvas, scene.headline, safeX, contentWidth, y + 60f * scale, 64f * scale, p.primaryInkArgb, displayTypeface, maxLines = 2)
            return
        }

        val barH = (if (isSquare) 24f else 28f) * scale
        val rowStep = (if (isSquare) 104f else 132f) * scale
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(bodyTypeface, Typeface.BOLD)
            textSize = 32f * scale
        }
        val valPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = bodyTypeface
            textSize = 28f * scale
            color = p.secondaryInkArgb
            textAlign = Paint.Align.RIGHT
        }

        scene.bars.take(5).forEachIndexed { idx, item ->
            if (y + rowStep * 0.7f > maxBottom) return@forEachIndexed
            labelPaint.color = if (idx == 0) p.accentArgb else p.primaryInkArgb
            val maxLabelW = (contentWidth * if (item.valueText.isNotBlank()) 0.78f else 0.98f)
            val ellipsized = TextUtils.ellipsize(item.label, labelPaint, maxLabelW, TextUtils.TruncateAt.END).toString()
            canvas.drawText(ellipsized, safeX, y + 28f * scale, labelPaint)
            if (item.valueText.isNotBlank()) {
                canvas.drawText(item.valueText, w - safeX, y + 28f * scale, valPaint)
            }
            val trackTop = y + 48f * scale
            barPaint.color = ColorUtils.setAlphaComponent(p.surfaceElevatedArgb, 235)
            canvas.drawRoundRect(RectF(safeX, trackTop, w - safeX, trackTop + barH), barH * 0.5f, barH * 0.5f, barPaint)
            barPaint.color = if (idx == 0) p.accentArgb else p.chartAccentArgb
            val fillW = (contentWidth * item.fraction.coerceIn(0f, 1f)).coerceAtLeast(barH)
            canvas.drawRoundRect(RectF(safeX, trackTop, safeX + fillW, trackTop + barH), barH * 0.5f, barH * 0.5f, barPaint)
            y += rowStep
        }
    }

    private fun renderSpotlight(
        canvas: Canvas,
        plan: ReplayRenderPlan,
        scene: ReplayRenderScene,
        kind: ReplaySceneKind,
        safeX: Float,
        contentWidth: Float,
        w: Float,
        startY: Float,
        maxBottom: Float,
        scale: Float,
        isSquare: Boolean,
        inMemory: Map<String, Bitmap>,
    ) {
        val p = plan.palette
        var y = startY + (if (isSquare) 8f else 70f) * scale
        y = drawKicker(canvas, scene.kicker, w, y, scale, p.accentArgb) + 18f * scale

        val artSize = when (kind) {
            ReplaySceneKind.ALBUM -> (if (isSquare) 290f else 400f) * scale
            ReplaySceneKind.COMEBACK -> (if (isSquare) 250f else 330f) * scale
            else -> (if (isSquare) 320f else 460f) * scale
        }
        val ringCenterY = y + artSize * 0.5f + 22f * scale
        drawOrbitalRings(canvas, w * 0.5f, ringCenterY, artSize * 0.56f, p.accentArgb, scale)

        if (kind == ReplaySceneKind.TRACK) {
            val cx = w * 0.5f + artSize * 0.21f
            val radius = artSize * 0.46f
            val vinyl = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(16, 16, 20) }
            canvas.drawCircle(cx, ringCenterY, radius, vinyl)
            vinyl.style = Paint.Style.STROKE
            vinyl.strokeWidth = scale
            vinyl.color = Color.argb(44, 255, 255, 255)
            repeat(25) { canvas.drawCircle(cx, ringCenterY, radius * (0.36f + it * 0.026f), vinyl) }
            vinyl.style = Paint.Style.FILL
            vinyl.color = p.accentArgb
            canvas.drawCircle(cx, ringCenterY, radius * 0.31f, vinyl)
        }
        val (mainBmp, recMain) = resolveBitmap(scene.artworkUrl, scene.stagedArtworkPath, inMemory)
        try {
            drawArtworkOrPlaceholder(
                canvas = canvas,
                bitmap = mainBmp,
                x = (w - artSize) * 0.5f - if (kind == ReplaySceneKind.TRACK) artSize * 0.13f else 0f,
                y = ringCenterY - artSize * 0.5f,
                size = artSize,
                circular = scene.circularArtwork,
                placeholderBg = p.surfaceElevatedArgb,
                borderColor = p.dividerArgb,
            )
        } finally {
            if (recMain) mainBmp?.recycle()
        }
        y = ringCenterY + artSize * 0.5f + 44f * scale

        if (kind == ReplaySceneKind.ALBUM) {
            val extras = loadArtList(scene.extraArtworkUrls, scene.stagedExtraArtworkPaths, inMemory, limit = 3)
            if (extras.isNotEmpty()) {
                try {
                    val thumb = (if (isSquare) 96f else 128f) * scale
                    val gap = 22f * scale
                    val totalRowW = extras.size * thumb + (extras.size - 1) * gap
                    var rx = (w - totalRowW) * 0.5f
                    extras.forEach { (bmp, _) ->
                        drawArtworkOrPlaceholder(canvas, bmp, rx, y, thumb, false, p.surfaceElevatedArgb, p.dividerArgb)
                        rx += thumb + gap
                    }
                    y += thumb + 34f * scale
                } finally {
                    extras.forEach { (bmp, shouldRecycle) -> if (shouldRecycle) bmp.recycle() }
                }
            }
        }

        if (kind == ReplaySceneKind.COMEBACK) {
            y = drawCenteredText(canvas, scene.headline, safeX, contentWidth, y, (if (isSquare) 74f else 92f) * scale, p.primaryInkArgb, heavyDisplayTypeface, maxLines = 1) + 14f * scale
            scene.secondaryHeadline?.takeIf { it.isNotBlank() && y < maxBottom }?.let { songTitle ->
                y = drawCenteredText(canvas, songTitle, safeX, contentWidth, y, (if (isSquare) 46f else 56f) * scale, p.primaryInkArgb, displayTypeface, maxLines = 2) + 10f * scale
            }
            if (scene.subtitle.isNotBlank() && y < maxBottom) {
                y = drawCenteredText(canvas, scene.subtitle, safeX, contentWidth, y, 32f * scale, p.secondaryInkArgb, bodyTypeface, maxLines = 1) + 14f * scale
            }
            scene.detail?.takeIf { it.isNotBlank() && y < maxBottom }?.let { range ->
                drawCenteredText(canvas, range, safeX, contentWidth, y, 28f * scale, p.accentArgb, bodyTypeface, maxLines = 1)
            }
            return
        }

        if (scene.headline.isNotBlank() && y < maxBottom) {
            val hSize = when {
                scene.headline.length <= 12 -> (if (isSquare) 56f else 72f) * scale
                scene.headline.length <= 24 -> (if (isSquare) 48f else 58f) * scale
                else -> 44f * scale
            }
            y = drawCenteredText(canvas, scene.headline, safeX, contentWidth, y, hSize, p.primaryInkArgb, displayTypeface, maxLines = 3) + 14f * scale
        }
        if (scene.subtitle.isNotBlank() && y < maxBottom) {
            val subColor = if (kind == ReplaySceneKind.TRACK) p.secondaryInkArgb else p.accentArgb
            val subFace = if (kind == ReplaySceneKind.TRACK) bodyTypeface else Typeface.create(bodyTypeface, Typeface.BOLD)
            y = drawCenteredText(canvas, scene.subtitle, safeX, contentWidth, y, 34f * scale, subColor, subFace, maxLines = 2) + 12f * scale
        }
        scene.detail?.takeIf { it.isNotBlank() && y < maxBottom }?.let { detail ->
            drawCenteredText(canvas, detail, safeX, contentWidth, y, 30f * scale, p.accentArgb, Typeface.create(bodyTypeface, Typeface.BOLD), maxLines = 1)
        }
    }

    private fun renderDiscovery(
        canvas: Canvas,
        plan: ReplayRenderPlan,
        scene: ReplayRenderScene,
        safeX: Float,
        contentWidth: Float,
        w: Float,
        startY: Float,
        maxBottom: Float,
        scale: Float,
        isSquare: Boolean,
        inMemory: Map<String, Bitmap>,
    ) {
        val p = plan.palette
        var y = startY + (if (isSquare) 16f else 110f) * scale
        y = drawKicker(canvas, scene.kicker, w, y, scale, p.accentArgb) + 20f * scale

        val ringSize = (if (isSquare) 260f else 360f) * scale
        val cy = y + ringSize * 0.5f
        drawOrbitalRings(canvas, w * 0.5f, cy, ringSize * 0.45f, p.accentArgb, scale)
        val numSize = when {
            scene.headline.length <= 4 -> (if (isSquare) 112f else 144f) * scale
            else -> (if (isSquare) 72f else 90f) * scale
        }
        drawCenteredText(canvas, scene.headline, safeX, contentWidth, cy - numSize * 0.58f, numSize, p.primaryInkArgb, heavyDisplayTypeface, maxLines = 1)
        y = cy + ringSize * 0.5f + 24f * scale

        if (scene.subtitle.isNotBlank() && y < maxBottom) {
            y = drawCenteredText(canvas, scene.subtitle, safeX, contentWidth, y, 36f * scale, p.secondaryInkArgb, bodyTypeface, maxLines = 2) + 32f * scale
        }

        val avatars = loadArtList(scene.extraArtworkUrls, scene.stagedExtraArtworkPaths, inMemory, limit = 4)
        if (avatars.isNotEmpty() && y + 100f * scale < maxBottom) {
            try {
                val sz = (if (isSquare) 96f else 120f) * scale
                val gap = 22f * scale
                val totalW = avatars.size * sz + (avatars.size - 1) * gap
                var rx = (w - totalW) * 0.5f
                avatars.forEach { (bmp, _) ->
                    drawArtworkOrPlaceholder(canvas, bmp, rx, y, sz, true, p.surfaceElevatedArgb, p.dividerArgb)
                    rx += sz + gap
                }
                y += sz + 28f * scale
            } finally {
                avatars.forEach { (bmp, shouldRecycle) -> if (shouldRecycle) bmp.recycle() }
            }
        }
        scene.detail?.takeIf { it.isNotBlank() && y < maxBottom }?.let { names ->
            drawCenteredText(canvas, names, safeX, contentWidth, y, 30f * scale, p.primaryInkArgb, bodyTypeface, maxLines = 2)
        }
    }

    private fun renderSource(
        canvas: Canvas,
        plan: ReplayRenderPlan,
        scene: ReplayRenderScene,
        safeX: Float,
        contentWidth: Float,
        w: Float,
        startY: Float,
        maxBottom: Float,
        scale: Float,
        isSquare: Boolean,
    ) {
        val p = plan.palette
        var y = startY + (if (isSquare) 32f else 160f) * scale
        y = drawKicker(canvas, scene.kicker, w, y, scale, p.accentArgb) + 40f * scale

        val t1 = scene.noteCardTitle
        val v1 = scene.noteCardValue
        val t2 = scene.secondaryNoteTitle
        val v2 = scene.secondaryNoteValue
        if (!t1.isNullOrBlank() && !v1.isNullOrBlank()) {
            y += drawNoteCard(canvas, safeX, y, contentWidth, t1, v1, p, scale) + 28f * scale
            if (!t2.isNullOrBlank() && !v2.isNullOrBlank() && y < maxBottom) {
                y += drawNoteCard(canvas, safeX, y, contentWidth, t2, v2, p, scale) + 32f * scale
            }
            scene.detail?.takeIf { it.isNotBlank() && y < maxBottom }?.let { hybrid ->
                drawCenteredText(canvas, hybrid, safeX, contentWidth, y, 28f * scale, p.secondaryInkArgb, bodyTypeface, maxLines = 2)
            }
        } else {
            if (scene.headline.isNotBlank()) {
                y = drawCenteredText(canvas, scene.headline, safeX, contentWidth, y, 60f * scale, p.primaryInkArgb, displayTypeface, maxLines = 2) + 24f * scale
            }
            if (scene.subtitle.isNotBlank()) {
                drawCenteredText(canvas, scene.subtitle, safeX, contentWidth, y, 36f * scale, p.secondaryInkArgb, bodyTypeface, maxLines = 2)
            }
        }
    }

    private fun renderPersonality(
        canvas: Canvas,
        plan: ReplayRenderPlan,
        scene: ReplayRenderScene,
        safeX: Float,
        contentWidth: Float,
        w: Float,
        startY: Float,
        maxBottom: Float,
        scale: Float,
        isSquare: Boolean,
    ) {
        val p = plan.palette
        var y = startY + (if (isSquare) 48f else 200f) * scale
        y = drawKicker(canvas, scene.kicker, w, y, scale, p.accentArgb) + 40f * scale
        y = drawCenteredText(canvas, scene.headline, safeX, contentWidth, y, (if (isSquare) 66f else 82f) * scale, p.primaryInkArgb, displayTypeface, maxLines = 3) + 28f * scale
        if (scene.subtitle.isNotBlank() && y < maxBottom) {
            y = drawCenteredText(canvas, scene.subtitle, safeX, contentWidth, y, 34f * scale, p.secondaryInkArgb, bodyTypeface, maxLines = 2) + 42f * scale
        }
        val title = scene.noteCardTitle
        val value = scene.noteCardValue
        if (!title.isNullOrBlank() && !value.isNullOrBlank() && y + 100f * scale < maxBottom) {
            drawNoteCard(canvas, safeX, y, contentWidth, title, value, p, scale)
        }
    }

    private fun renderFinal(
        canvas: Canvas,
        plan: ReplayRenderPlan,
        scene: ReplayRenderScene,
        safeX: Float,
        contentWidth: Float,
        w: Float,
        startY: Float,
        maxBottom: Float,
        scale: Float,
        isSquare: Boolean,
        inMemory: Map<String, Bitmap>,
    ) {
        val p = plan.palette
        var y = startY + (if (isSquare) 10f else 80f) * scale
        val (leadBmp, recLead) = resolveBitmap(scene.artworkUrl, scene.stagedArtworkPath, inMemory)
        try {
            val artSize = (if (isSquare) 144f else 188f) * scale
            val hasArt = leadBmp != null
            if (hasArt) {
                val gap = 30f * scale
                val colW = (contentWidth - artSize - gap).coerceAtLeast(220f * scale)
                drawArtworkOrPlaceholder(canvas, leadBmp, safeX, y, artSize, scene.circularArtwork, p.surfaceElevatedArgb, p.dividerArgb)
                val tx = safeX + artSize + gap
                var ty = y + 10f * scale
                val kp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = Typeface.create(bodyTypeface, Typeface.BOLD)
                    textSize = 24f * scale
                    color = p.accentArgb
                    letterSpacing = 0.14f
                }
                val period = TextUtils.ellipsize(scene.kicker.uppercase(), kp, colW, TextUtils.TruncateAt.END)
                canvas.drawText(period.toString(), tx, ty + 20f * scale, kp)
                ty += 38f * scale
                ty += drawLeftText(canvas, scene.headline, tx, colW, ty, (if (isSquare) 46f else 54f) * scale, p.primaryInkArgb, displayTypeface, maxLines = 2) + 8f * scale
                if (scene.subtitle.isNotBlank()) {
                    drawLeftText(canvas, scene.subtitle, tx, colW, ty, 42f * scale, ReplayBrand.RoseArgb.toInt(), heavyDisplayTypeface, maxLines = 1)
                }
                y += maxOf(artSize, ty - y + 48f * scale) + 42f * scale
            } else {
                y = drawKicker(canvas, scene.kicker, w, y, scale, p.accentArgb)
                y = drawCenteredText(canvas, scene.headline, safeX, contentWidth, y, 60f * scale, p.primaryInkArgb, displayTypeface, maxLines = 2) + 12f * scale
                if (scene.subtitle.isNotBlank()) {
                    y = drawCenteredText(canvas, scene.subtitle, safeX, contentWidth, y, 42f * scale, p.accentArgb, Typeface.create(displayTypeface, Typeface.BOLD), maxLines = 1) + 34f * scale
                }
            }
        } finally {
            if (recLead) leadBmp?.recycle()
        }

        if (scene.summaryColumns.isNotEmpty() && y + 160f * scale < maxBottom) {
            val cols = scene.summaryColumns.take(2)
            val cardPad = 28f * scale
            val rowH = (if (isSquare) 48f else 78f) * scale
            val maxItems = cols.maxOf { it.items.take(5).size }
            val cardH = minOf(cardPad * 2f + 46f * scale + maxItems * rowH, maxBottom - y)
            val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ColorUtils.setAlphaComponent(p.surfaceArgb, 224)
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = p.dividerArgb
                style = Paint.Style.STROKE
                strokeWidth = maxOf(1.5f, 2f * scale)
            }
            val cardRect = RectF(safeX, y, w - safeX, y + cardH)
            canvas.drawRoundRect(cardRect, 34f * scale, 34f * scale, cardPaint)
            canvas.drawRoundRect(cardRect, 34f * scale, 34f * scale, borderPaint)

            val colGap = 28f * scale
            val colW = (contentWidth - cardPad * 2f - colGap * (cols.size - 1)) / cols.size.toFloat()
            val headPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create(bodyTypeface, Typeface.BOLD)
                textSize = 23f * scale
                color = p.secondaryInkArgb
            }
            val numPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = heavyDisplayTypeface
                textSize = 26f * scale
                color = ReplayBrand.RoseArgb.toInt()
            }
            val itemPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create(bodyTypeface, Typeface.BOLD)
                textSize = (if (isSquare) 26f else 32f) * scale
                color = p.primaryInkArgb
            }
            cols.forEachIndexed { cIdx, column ->
                val cx = safeX + cardPad + cIdx * (colW + colGap)
                var cy = y + cardPad + 20f * scale
                val headingText = TextUtils.ellipsize(column.title, headPaint, colW, TextUtils.TruncateAt.END).toString()
                canvas.drawText(headingText, cx, cy, headPaint)
                cy += (if (isSquare) 40f else 58f) * scale
                column.items.take(5).forEachIndexed { rIdx, name ->
                    if (cy + 16f * scale > y + cardH) return@forEachIndexed
                    canvas.drawText("${rIdx + 1}", cx, cy, numPaint)
                    val trimmed = TextUtils.ellipsize(name, itemPaint, colW - 36f * scale, TextUtils.TruncateAt.END).toString()
                    canvas.drawText(trimmed, cx + 36f * scale, cy, itemPaint)
                    cy += rowH
                }
            }
        } else {
            scene.detail?.takeIf { it.isNotBlank() && y < maxBottom }?.let { detail ->
                drawCenteredText(canvas, detail, safeX, contentWidth, y, 32f * scale, p.secondaryInkArgb, bodyTypeface, maxLines = 1)
            }
        }
    }

    private fun renderGeneric(
        canvas: Canvas,
        plan: ReplayRenderPlan,
        scene: ReplayRenderScene,
        safeX: Float,
        contentWidth: Float,
        w: Float,
        startY: Float,
        maxBottom: Float,
        scale: Float,
        isSquare: Boolean,
        inMemory: Map<String, Bitmap>,
    ) {
        val p = plan.palette
        var y = startY + (if (isSquare) 24f else 120f) * scale
        y = drawKicker(canvas, scene.kicker, w, y, scale, p.accentArgb) + 20f * scale

        val (bmp, rec) = resolveBitmap(scene.artworkUrl, scene.stagedArtworkPath, inMemory)
        if (bmp != null) {
            try {
                val sz = (if (isSquare) 260f else 360f) * scale
                drawArtworkOrPlaceholder(canvas, bmp, (w - sz) * 0.5f, y, sz, scene.circularArtwork, p.surfaceElevatedArgb, p.dividerArgb)
                y += sz + 42f * scale
            } finally {
                if (rec) bmp.recycle()
            }
        } else {
            val ringR = (if (isSquare) 120f else 180f) * scale
            drawOrbitalRings(canvas, w * 0.5f, y + ringR, ringR, p.accentArgb, scale)
            y += 40f * scale
        }

        if (scene.headline.isNotBlank() && y < maxBottom) {
            val hSize = when {
                scene.headline.length <= 10 -> (if (isSquare) 96f else 124f) * scale
                scene.headline.length <= 22 -> (if (isSquare) 66f else 82f) * scale
                else -> 54f * scale
            }
            y = drawCenteredText(canvas, scene.headline, safeX, contentWidth, y, hSize, p.primaryInkArgb, heavyDisplayTypeface, maxLines = 3) + 18f * scale
        }
        scene.secondaryHeadline?.takeIf { it.isNotBlank() && y < maxBottom }?.let { sec ->
            y = drawCenteredText(canvas, sec, safeX, contentWidth, y, 40f * scale, p.accentArgb, displayTypeface, maxLines = 1) + 16f * scale
        }
        if (scene.subtitle.isNotBlank() && y < maxBottom) {
            y = drawCenteredText(canvas, scene.subtitle, safeX, contentWidth, y, 36f * scale, p.secondaryInkArgb, bodyTypeface, maxLines = 2) + 16f * scale
        }
        scene.detail?.takeIf { it.isNotBlank() && y < maxBottom }?.let { detail ->
            drawCenteredText(canvas, detail, safeX, contentWidth, y, 30f * scale, p.accentArgb, bodyTypeface, maxLines = 2)
        }
    }

    private fun drawKicker(
        canvas: Canvas,
        text: String,
        w: Float,
        y: Float,
        scale: Float,
        color: Int,
    ): Float {
        if (text.isBlank()) return y
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(bodyTypeface, Typeface.BOLD)
            textSize = 26f * scale
            this.color = color
            letterSpacing = 0.14f
            textAlign = Paint.Align.CENTER
        }
        val label = TextUtils.ellipsize(text.uppercase(), paint, w * 0.9f, TextUtils.TruncateAt.END)
        canvas.drawText(label.toString(), w * 0.5f, y + 24f * scale, paint)
        return y + 58f * scale
    }

    private fun drawCenteredText(
        canvas: Canvas,
        text: String,
        safeX: Float,
        width: Float,
        topY: Float,
        size: Float,
        color: Int,
        typeface: Typeface,
        maxLines: Int,
        shadowColor: Int = Color.TRANSPARENT,
    ): Float {
        if (text.isBlank() || width <= 4f) return topY
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = size
            this.color = color
            if (shadowColor != Color.TRANSPARENT) {
                setShadowLayer(size * 0.22f, 0f, size * 0.06f, shadowColor)
            }
        }
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, width.toInt())
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .build()
        canvas.save()
        canvas.translate(safeX, topY)
        layout.draw(canvas)
        canvas.restore()
        return topY + layout.height.toFloat()
    }

    private fun drawLeftText(
        canvas: Canvas,
        text: String,
        x: Float,
        width: Float,
        topY: Float,
        size: Float,
        color: Int,
        typeface: Typeface,
        maxLines: Int,
    ): Float {
        if (text.isBlank() || width <= 4f) return 0f
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = size
            this.color = color
        }
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, width.toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .build()
        canvas.save()
        canvas.translate(x, topY)
        layout.draw(canvas)
        canvas.restore()
        return layout.height.toFloat()
    }

    private fun drawNoteCard(
        canvas: Canvas,
        x: Float,
        y: Float,
        width: Float,
        title: String,
        value: String,
        palette: FrozenRenderPalette,
        scale: Float,
    ): Float {
        val padX = 32f * scale
        val padY = 24f * scale
        val innerW = (width - padX * 2f).coerceAtLeast(100f)
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = bodyTypeface
            textSize = 26f * scale
            color = palette.secondaryInkArgb
        }
        val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(bodyTypeface, Typeface.BOLD)
            textSize = 34f * scale
            color = palette.primaryInkArgb
        }
        val titleLayout = StaticLayout.Builder
            .obtain(title, 0, title.length, titlePaint, innerW.toInt())
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(1)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .build()
        val valueLayout = StaticLayout.Builder
            .obtain(value, 0, value.length, valuePaint, innerW.toInt())
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .build()
        val cardH = padY * 2f + titleLayout.height + 10f * scale + valueLayout.height
        val rect = RectF(x, y, x + width, y + cardH)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(palette.surfaceArgb, 236)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.dividerArgb
            style = Paint.Style.STROKE
            strokeWidth = maxOf(1.5f, 2f * scale)
        }
        canvas.drawRoundRect(rect, 32f * scale, 32f * scale, bgPaint)
        canvas.drawRoundRect(rect, 32f * scale, 32f * scale, borderPaint)

        canvas.save()
        canvas.translate(x + padX, y + padY)
        titleLayout.draw(canvas)
        canvas.translate(0f, titleLayout.height + 10f * scale)
        valueLayout.draw(canvas)
        canvas.restore()
        return cardH
    }

    private fun drawDayGrid(
        canvas: Canvas,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        cells: List<RenderDayCell>,
        cols: Int,
        highlightColor: Int,
        baseColor: Int,
    ) {
        val safeCols = cols.coerceAtLeast(1)
        val rows = ((cells.size + safeCols - 1) / safeCols).coerceAtLeast(1)
        val cell = minOf(width / safeCols.toFloat(), height / rows.toFloat())
        val gap = cell * 0.18f
        val box = (cell - gap).coerceAtLeast(2f)
        val offsetX = x + (width - safeCols * cell) * 0.5f
        val offsetY = y + (height - rows * cell) * 0.5f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        cells.forEachIndexed { idx, item ->
            val r = idx / safeCols
            val c = idx % safeCols
            val cx = offsetX + c * cell
            val cy = offsetY + r * cell
            paint.color = when {
                item.highlighted -> highlightColor
                item.intensity > 0f -> ColorUtils.setAlphaComponent(baseColor, (item.intensity.coerceIn(0f, 1f) * 255f).toInt())
                else -> 0x18FFFFFF
            }
            canvas.drawRoundRect(RectF(cx, cy, cx + box, cy + box), box * 0.28f, box * 0.28f, paint)
        }
    }

    private fun drawOrbitalRings(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        accentColor: Int,
        scale: Float,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = maxOf(1.5f, 2.5f * scale)
            color = ColorUtils.setAlphaComponent(accentColor, 84)
        }
        canvas.drawCircle(cx, cy, radius, paint)
        paint.color = ColorUtils.setAlphaComponent(accentColor, 42)
        canvas.drawCircle(cx, cy, radius * 1.18f, paint)
    }

    private fun drawCoverMosaic(
        canvas: Canvas,
        bitmaps: List<Bitmap>,
        cx: Float,
        cy: Float,
        width: Float,
        height: Float,
        scale: Float,
        placeholderBg: Int,
        borderColor: Int,
    ) {
        canvas.save()
        canvas.clipRect(cx - width * 0.5f, cy - height * 0.5f, cx + width * 0.5f, cy + height * 0.5f)
        canvas.rotate(-9f, cx, cy)
        val tile = 160f * scale
        val gap = 18f * scale
        val rows = 3
        val cols = 6
        val totalW = cols * tile + (cols - 1) * gap
        val totalH = rows * tile + (rows - 1) * gap
        val startX = cx - totalW * 0.5f
        val startY = cy - totalH * 0.5f
        val alphaLayer = Paint().apply { alpha = 148 }
        canvas.saveLayer(cx - width, cy - height, cx + width, cy + height, alphaLayer)
        var i = 0
        for (r in 0 until rows) {
            val rowOffset = if (r % 2 == 0) -28f * scale else 28f * scale
            for (c in 0 until cols) {
                val bmp = bitmaps[i % bitmaps.size]
                i++
                val tx = startX + c * (tile + gap) + rowOffset
                val ty = startY + r * (tile + gap)
                drawArtworkOrPlaceholder(canvas, bmp, tx, ty, tile, false, placeholderBg, borderColor)
            }
        }
        canvas.restore()
        canvas.restore()
    }

    private fun drawArtworkOrPlaceholder(
        canvas: Canvas,
        bitmap: Bitmap?,
        x: Float,
        y: Float,
        size: Float,
        circular: Boolean,
        placeholderBg: Int,
        borderColor: Int,
    ) {
        val radius = if (circular) size / 2f else size * 0.12f
        val rect = RectF(x, y, x + size, y + size)
        if (bitmap != null && !bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0) {
            val scaleFactor = size / minOf(bitmap.width, bitmap.height).toFloat()
            val matrix = Matrix().apply {
                setScale(scaleFactor, scaleFactor)
                postTranslate(
                    x - (bitmap.width * scaleFactor - size) * 0.5f,
                    y - (bitmap.height * scaleFactor - size) * 0.5f,
                )
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(matrix)
                }
            }
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = ColorUtils.setAlphaComponent(borderColor, 72)
            canvas.drawRoundRect(rect, radius, radius, paint)
        } else {
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = placeholderBg }
            canvas.drawRoundRect(rect, radius, radius, bg)
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = borderColor
            }
            canvas.drawRoundRect(rect, radius, radius, stroke)
            val inner = size * 0.18f
            canvas.drawCircle(x + size * 0.5f, y + size * 0.5f, inner, stroke)
        }
    }

    private fun resolveBitmap(
        url: String?,
        stagedPath: String?,
        inMemory: Map<String, Bitmap>,
    ): Pair<Bitmap?, Boolean> {
        if (!url.isNullOrBlank()) {
            inMemory[url]?.takeIf { !it.isRecycled }?.let { return it to false }
        }
        val artFile = stagedPath?.let(::File)?.takeIf { it.isFile }
        val decoded = artFile?.let { runCatching { BitmapFactory.decodeFile(it.absolutePath) }.getOrNull() }
        return decoded to (decoded != null)
    }

    private fun loadArtList(
        urls: List<String>,
        stagedPaths: List<String>,
        inMemory: Map<String, Bitmap>,
        limit: Int,
    ): List<Pair<Bitmap, Boolean>> = buildList {
        val count = maxOf(urls.size, stagedPaths.size).coerceAtMost(limit)
        for (i in 0 until count) {
            val url = urls.getOrNull(i)
            val path = stagedPaths.getOrNull(i)
            val (bmp, shouldRecycle) = resolveBitmap(url, path, inMemory)
            if (bmp != null) add(bmp to shouldRecycle)
        }
    }
}
