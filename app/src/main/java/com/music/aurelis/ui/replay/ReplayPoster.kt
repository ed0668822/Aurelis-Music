// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.aurelis.R
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.data.model.artworkAt
import com.music.aurelis.data.stats.ReplaySummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * The Replay as one picture, drawn to a bitmap you can send (1080 × 1920, 9:16).
 */
suspend fun renderReplayPoster(
    context: Context,
    summary: ReplaySummary,
    holder: String,
    memberSince: String?,
    /** Which story card to draw, or null for the whole Replay. */
    page: ReplayStoryPage? = null,
    summaryTheme: ReplaySummaryTheme = ReplayThemeState.selectedSummaryTheme,
): Bitmap {
    val scene = loadReplayScene(context, summary, holder)
    val selected = when (page) {
        null -> ReplayStoryPage.SUMMARY
        ReplayStoryPage.HABITS, ReplayStoryPage.ANNUAL_MONTHS_FIRST, ReplayStoryPage.ANNUAL_MONTHS_SECOND -> ReplayStoryPage.ANNUAL_MOMENTS
        else -> page
    }
    val footerText = replayPosterFooterLabel(summary.localizedLabel(context))
    val posterFonts = Fonts(context)
    return withContext(Dispatchers.Default) {
        Bitmap.createBitmap(POSTER_W, POSTER_H, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            scene.draw(
                canvas = canvas,
                width = POSTER_W.toFloat(),
                height = POSTER_H.toFloat(),
                page = selected,
                elapsedMs = selected.heroHoldMillis(),
                motion = false,
                includeProgress = false,
                includeBrand = false,
                includeNowPlaying = false,
                summaryTheme = summaryTheme,
                reducedMotion = true,
            )
            drawPosterFooter(canvas, posterFonts, footerText)
        }
    }
}

internal fun replayPosterFooterLabel(periodLabel: String): String {
    val normalized = periodLabel.trim().uppercase(Locale.ROOT)
    return if (normalized.isEmpty()) "AURELIS" else "AURELIS · $normalized"
}

private fun drawPosterFooter(canvas: Canvas, fonts: Fonts, label: String) {
    val paint = fonts.label(24f, 0xCCFFFFFF.toInt(), tracking = 0.16f).apply {
        textAlign = Paint.Align.CENTER
    }
    canvas.drawText(label, POSTER_W / 2f, POSTER_H - 52f, paint)
}

// ── Background ──────────────────────────────────────────────────────────────

internal fun drawBackdrop(
    canvas: Canvas,
    lead: Bitmap?,
    hue: Float,
    height: Float = POSTER_H.toFloat(),
) {
    val colors = paletteOf(lead).map { rotated(it, hue) }
    canvas.drawColor(dimmed(colors.first()))

    val anchors = listOf(
        0.20f to 0.16f,
        0.84f to 0.22f,
        0.76f to 0.66f,
        0.18f to 0.78f,
    )
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    colors.forEachIndexed { index, color ->
        val (fx, fy) = anchors[index]
        val cx = POSTER_W * fx
        val cy = height * fy
        val radius = POSTER_W * 0.95f
        paint.shader = RadialGradient(
            cx,
            cy,
            radius,
            intArrayOf(
                ColorUtils.setAlphaComponent(color, 210),
                ColorUtils.setAlphaComponent(color, 0),
            ),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, radius, paint)
    }
    paint.shader = null

    paint.shader = android.graphics.LinearGradient(
        0f,
        0f,
        0f,
        height,
        intArrayOf(0x8C000000.toInt(), 0x59000000, 0xCC000000.toInt()),
        floatArrayOf(0f, 0.42f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, POSTER_W.toFloat(), height, paint)
    paint.shader = null
}

internal fun paletteOf(bitmap: Bitmap?): List<Int> {
    val fallback = listOf(0xFF3A1C71.toInt(), 0xFFD76D77.toInt(), 0xFF2B5876.toInt(), 0xFFFFAF7B.toInt())
    val source = bitmap ?: return fallback
    val swatches = runCatching {
        Palette.from(source).maximumColorCount(24).generate().swatches
            .sortedByDescending { it.population }
            .map { it.rgb }
    }.getOrNull().orEmpty()
    if (swatches.isEmpty()) return fallback
    return (swatches + fallback).take(4).map(::tuned)
}

private fun rotated(color: Int, degrees: Float): Int {
    if (degrees == 0f) return color
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(color, hsl)
    hsl[0] = (hsl[0] + degrees) % 360f
    return ColorUtils.HSLToColor(hsl)
}

private fun tuned(color: Int): Int {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(color, hsl)
    hsl[1] = (hsl[1] * 1.35f).coerceAtMost(1f)
    hsl[2] = hsl[2].coerceIn(0.28f, 0.58f)
    return ColorUtils.HSLToColor(hsl)
}

private fun dimmed(color: Int): Int {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(color, hsl)
    hsl[2] = 0.10f
    return ColorUtils.HSLToColor(hsl)
}

// ── Pieces ──────────────────────────────────────────────────────────────────

internal fun drawArtwork(
    canvas: Canvas,
    bitmap: Bitmap?,
    fallback: String,
    x: Float,
    y: Float,
    size: Float,
    circular: Boolean,
    alpha: Float = 1f,
) {
    val paintAlpha = (alpha.coerceIn(0f, 1f) * 255f).toInt()
    if (paintAlpha <= 0) return
    val bounds = RectF(x, y, x + size, y + size)
    val radius = if (circular) size / 2f else size * 0.10f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    if (bitmap != null) {
        val scale = size / minOf(bitmap.width, bitmap.height).toFloat()
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(
                x - (bitmap.width * scale - size) / 2f,
                y - (bitmap.height * scale - size) / 2f,
            )
        }
        paint.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            .apply { setLocalMatrix(matrix) }
        paint.alpha = paintAlpha
        canvas.drawRoundRect(bounds, radius, radius, paint)
        paint.shader = null
    } else {
        val hue = (fallback.hashCode().toFloat() % 360f + 360f) % 360f
        paint.color = ColorUtils.HSLToColor(floatArrayOf(hue, 0.55f, 0.45f))
        paint.alpha = paintAlpha
        canvas.drawRoundRect(bounds, radius, radius, paint)
    }
}

internal fun drawLogo(canvas: Canvas, context: Context, right: Float, baseline: Float) {
    val logo = runCatching {
        ResourcesCompat.getDrawable(context.resources, R.drawable.ic_logo, null)
    }.getOrNull() ?: return
    val left = right - LOGO_W
    val top = baseline - LOGO_H
    logo.setTint(0xE6FFFFFF.toInt())
    logo.setBounds(left.toInt(), top.toInt(), (left + LOGO_W).toInt(), (top + LOGO_H).toInt())
    logo.draw(canvas)
}

internal fun ellipsised(text: String, paint: Paint, width: Float): String {
    if (paint.measureText(text) <= width) return text
    var end = text.length
    while (end > 1 && paint.measureText(text.take(end) + "…") > width) end--
    return text.take(end).trimEnd() + "…"
}

internal class Fonts(context: Context) {
    private val heavy = font(context, R.font.sf_pro_display_heavy) ?: Typeface.DEFAULT_BOLD
    private val semibold = font(context, R.font.sf_pro_display_semibold) ?: Typeface.DEFAULT_BOLD
    private val regular = font(context, R.font.sf_pro_display_regular) ?: Typeface.DEFAULT

    /** Optional opacity multiplier applied to every created text paint without allocating saveLayer buffers. */
    var alphaScale: Float = 1f

    fun heading(size: Float, color: Int) =
        paint(heavy, size, color).apply { letterSpacing = HEADING_TRACKING }

    fun body(size: Float, color: Int, bold: Boolean = false) =
        paint(if (bold) semibold else regular, size, color)

    fun label(size: Float, color: Int, tracking: Float = 0.10f) =
        paint(semibold, size, color).apply { letterSpacing = tracking }

    private fun paint(face: Typeface, size: Float, color: Int) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = face
            textSize = size
            this.color = if (alphaScale >= 0.999f) {
                color
            } else {
                val a = (((color ushr 24) and 0xFF) * alphaScale.coerceIn(0f, 1f)).toInt()
                (color and 0x00FFFFFF) or (a shl 24)
            }
        }

    private fun font(context: Context, id: Int): Typeface? =
        runCatching { ResourcesCompat.getFont(context, id) }.getOrNull()
}

internal suspend fun loadBitmap(context: Context, url: String): Bitmap? = runCatching {
    val request = ImageRequest.Builder(context)
        .data(url.artworkAt(CARD_ART_PX))
        .allowHardware(false)
        .build()
    (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
}.getOrNull()

private const val HEADING_TRACKING = -0.025f

internal const val POSTER_W = 1080
internal const val POSTER_H = 1920
private const val LOGO_W = 66f
private const val LOGO_H = 44f
