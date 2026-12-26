// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import com.music.aurelis.R
import java.io.File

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
 * export and per-scene static layer rasterization for Media3 Transformer.
 *
 * Uses licensed project fonts (`plus_jakarta_sans` and `inter`) and strict safe-area bounds.
 */
class AndroidReplayFrameRenderer(context: Context) : ReplayFrameRenderer {

    private val displayTypeface: Typeface =
        runCatching { ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) }.getOrNull()
            ?: Typeface.DEFAULT_BOLD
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
        renderScene(plan, scene, canvasTarget.canvas, canvasTarget.width, canvasTarget.height)
    }

    fun renderSceneToBitmap(
        plan: ReplayRenderPlan,
        scene: ReplayRenderScene,
        width: Int,
        height: Int,
    ): Bitmap {
        val safeW = width and 1.inv()
        val safeH = height and 1.inv()
        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        renderScene(plan, scene, canvas, safeW, safeH)
        return bitmap
    }

    private fun renderScene(
        plan: ReplayRenderPlan,
        scene: ReplayRenderScene,
        canvas: Canvas,
        width: Int,
        height: Int,
    ) {
        val w = width.toFloat()
        val h = height.toFloat()
        val p = plan.palette
        val safeX = w * plan.safeHorizontalFraction
        val safeY = h * plan.safeVerticalFraction
        val contentWidth = (w - safeX * 2f).coerceAtLeast(100f)

        // 1. Background + Órbita editorial ambient halos.
        canvas.drawColor(p.backgroundArgb)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = RadialGradient(
            w * 0.25f,
            h * 0.22f,
            minOf(w, h) * 0.90f,
            intArrayOf(ColorUtils.setAlphaComponent(p.orbPrimaryArgb, 190), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, paint)

        paint.shader = RadialGradient(
            w * 0.78f,
            h * 0.74f,
            minOf(w, h) * 0.85f,
            intArrayOf(ColorUtils.setAlphaComponent(p.orbSecondaryArgb, 170), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // Subtle orbital rings.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = maxOf(1.5f, minOf(w, h) * 0.002f)
        paint.color = ColorUtils.setAlphaComponent(p.primaryInkArgb, 18)
        canvas.drawCircle(w * 0.5f, h * 0.44f, minOf(w, h) * 0.41f, paint)
        paint.color = ColorUtils.setAlphaComponent(p.accentArgb, 26)
        canvas.drawCircle(w * 0.5f, h * 0.44f, minOf(w, h) * 0.54f, paint)
        paint.style = Paint.Style.FILL

        // Adaptive dark scrim for guaranteed readability.
        paint.shader = LinearGradient(
            0f,
            0f,
            0f,
            h,
            intArrayOf(0xAA000000.toInt(), 0x55000000, 0xCC000000.toInt()),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        val isSquare = height <= width * 1.15f
        val scale = minOf(w, h) / 1080f
        var cursorY = safeY + (if (isSquare) 48f else 120f) * scale

        // 2. Kicker label.
        if (scene.kicker.isNotBlank()) {
            val kickerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = bodyTypeface
                textSize = 26f * scale
                color = p.accentArgb
                letterSpacing = 0.14f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(scene.kicker.uppercase(), w * 0.5f, cursorY, kickerPaint)
            cursorY += 54f * scale
        }

        // 3. Staged artwork (if available on disk).
        val artFile = scene.stagedArtworkPath?.let(::File)?.takeIf { it.isFile }
        val artBitmap = artFile?.let { runCatching { BitmapFactory.decodeFile(it.absolutePath) }.getOrNull() }
        if (artBitmap != null) {
            try {
                val artSize = (if (isSquare) 320f else 420f) * scale
                val artX = (w - artSize) * 0.5f
                drawFittedArtwork(canvas, artBitmap, artX, cursorY, artSize, scene.circularArtwork, p.primaryInkArgb)
                cursorY += artSize + 56f * scale
            } finally {
                artBitmap.recycle()
            }
        } else if (!isSquare) {
            cursorY += 96f * scale
        }

        // 4. Headline (wrapped cleanly inside safe bounds).
        if (scene.headline.isNotBlank()) {
            val headlineSize = when {
                scene.headline.length <= 10 -> 92f * scale
                scene.headline.length <= 22 -> 68f * scale
                else -> 52f * scale
            }
            val headlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create(displayTypeface, Typeface.BOLD)
                textSize = headlineSize
                color = p.primaryInkArgb
            }
            val layout = StaticLayout.Builder
                .obtain(scene.headline, 0, scene.headline.length, headlinePaint, contentWidth.toInt())
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(3)
                .setIncludePad(false)
                .build()
            canvas.save()
            canvas.translate(safeX, cursorY)
            layout.draw(canvas)
            canvas.restore()
            cursorY += layout.height.toFloat() + 28f * scale
        }

        // 5. Subtitle + optional detail.
        if (scene.subtitle.isNotBlank()) {
            val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = bodyTypeface
                textSize = 34f * scale
                color = p.secondaryInkArgb
            }
            val subLayout = StaticLayout.Builder
                .obtain(scene.subtitle, 0, scene.subtitle.length, subPaint, contentWidth.toInt())
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(2)
                .setIncludePad(false)
                .build()
            canvas.save()
            canvas.translate(safeX, cursorY)
            subLayout.draw(canvas)
            canvas.restore()
            cursorY += subLayout.height.toFloat() + 24f * scale
        }

        scene.detail?.takeIf { it.isNotBlank() }?.let { detail ->
            val detailPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = bodyTypeface
                textSize = 28f * scale
                color = p.accentArgb
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(detail, w * 0.5f, cursorY + 12f * scale, detailPaint)
            cursorY += 48f * scale
        }

        // 6. Optional data bars (genres, hours, evolution).
        if (scene.bars.isNotEmpty()) {
            cursorY += 20f * scale
            val maxBottom = h - safeY - 88f * scale
            if (scene.bars.size <= 5) {
                val barH = 22f * scale
                val rowGap = 62f * scale
                val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = bodyTypeface
                    textSize = 28f * scale
                    color = p.primaryInkArgb
                }
                val valPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = bodyTypeface
                    textSize = 24f * scale
                    color = p.secondaryInkArgb
                    textAlign = Paint.Align.RIGHT
                }
                scene.bars.take(5).forEachIndexed { idx, item ->
                    if (cursorY + rowGap > maxBottom) return@forEachIndexed
                    canvas.drawText(item.label, safeX, cursorY, labelPaint)
                    if (item.valueText.isNotBlank()) {
                        canvas.drawText(item.valueText, w - safeX, cursorY, valPaint)
                    }
                    val trackTop = cursorY + 14f * scale
                    barPaint.color = ColorUtils.setAlphaComponent(p.surfaceArgb, 230)
                    canvas.drawRoundRect(RectF(safeX, trackTop, w - safeX, trackTop + barH), barH / 2f, barH / 2f, barPaint)
                    barPaint.color = if (idx == 0) p.accentArgb else p.chartAccentArgb
                    val fillW = (contentWidth * item.fraction.coerceIn(0f, 1f)).coerceAtLeast(barH)
                    canvas.drawRoundRect(RectF(safeX, trackTop, safeX + fillW, trackTop + barH), barH / 2f, barH / 2f, barPaint)
                    cursorY += rowGap + 24f * scale
                }
            } else {
                // Compact histogram for 24h bins or evolution intervals.
                val chartH = minOf(220f * scale, (maxBottom - cursorY).coerceAtLeast(80f * scale))
                val count = scene.bars.size
                val slotW = contentWidth / count.toFloat()
                val barW = slotW * 0.68f
                val gap = (slotW - barW) * 0.5f
                val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                val peakFrac = scene.bars.maxOf { it.fraction }
                scene.bars.forEachIndexed { idx, item ->
                    val bh = (chartH * item.fraction.coerceIn(0f, 1f)).coerceAtLeast(6f * scale)
                    val left = safeX + idx * slotW + gap
                    val top = cursorY + chartH - bh
                    barPaint.color = if (item.fraction == peakFrac && peakFrac > 0f) p.accentArgb else p.chartAccentArgb
                    canvas.drawRoundRect(RectF(left, top, left + barW, cursorY + chartH), barW / 2f, barW / 2f, barPaint)
                }
            }
        }

        // 7. Discrete brand watermark inside bottom safe margin.
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = bodyTypeface
            textSize = 22f * scale
            color = ColorUtils.setAlphaComponent(p.secondaryInkArgb, 210)
            letterSpacing = 0.20f
            textAlign = Paint.Align.CENTER
        }
        val footerText = "${plan.brandMark} · ${plan.periodLabel.uppercase()}"
        canvas.drawText(footerText, w * 0.5f, h - safeY * 0.62f, footerPaint)
    }

    private fun drawFittedArtwork(
        canvas: Canvas,
        bitmap: Bitmap,
        x: Float,
        y: Float,
        size: Float,
        circular: Boolean,
        borderColor: Int,
    ) {
        val radius = if (circular) size / 2f else size * 0.10f
        val rect = RectF(x, y, x + size, y + size)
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
        paint.color = ColorUtils.setAlphaComponent(borderColor, 50)
        canvas.drawRoundRect(rect, radius, radius, paint)
    }
}
