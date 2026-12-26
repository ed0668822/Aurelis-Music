// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.player

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.aurelis.R
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.data.model.artworkAt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

// Shared drawing, caching, and share-sheet primitives extracted from legacy Replay
// so LyricsShare keeps identical visual output and behavior independently of Replay v2.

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
    val left = right - SHARE_LOGO_W
    val top = baseline - SHARE_LOGO_H
    logo.setTint(0xE6FFFFFF.toInt())
    logo.setBounds(left.toInt(), top.toInt(), (left + SHARE_LOGO_W).toInt(), (top + SHARE_LOGO_H).toInt())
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

    fun heading(size: Float, color: Int) = paint(heavy, size, color)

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

@Composable
internal fun ShareAction(
    label: String,
    icon: ImageVector,
    accent: Boolean,
    enabled: Boolean,
    plainFill: Color? = null,
    busy: Boolean = false,
    busyLabel: String? = null,
    progress: Int? = null,
    saved: Boolean = false,
    savedLabel: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val background = when {
        accent -> MaterialTheme.colorScheme.primary
        plainFill != null -> plainFill
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val foreground = when {
        accent -> MaterialTheme.colorScheme.onPrimary
        plainFill != null -> Color.White
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (plainFill != null && !accent) {
                    background.copy(alpha = background.alpha * if (enabled) 1f else 0.4f)
                } else {
                    background.copy(alpha = if (enabled) 1f else 0.4f)
                },
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val state = when {
            busy -> ShareActionState.BUSY
            saved -> ShareActionState.SAVED
            else -> ShareActionState.IDLE
        }
        Crossfade(targetState = state, label = "shareAction") { now ->
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (now == ShareActionState.BUSY) {
                    if (progress != null && progress > 0) {
                        CircularProgressIndicator(
                            progress = { progress / 100f },
                            modifier = Modifier.size(17.dp),
                            strokeWidth = 2.dp,
                            color = foreground,
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(17.dp),
                            strokeWidth = 2.dp,
                            color = foreground,
                        )
                    }
                } else {
                    Icon(
                        imageVector = if (now == ShareActionState.SAVED) Icons.Rounded.Check else icon,
                        contentDescription = null,
                        tint = foreground,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when (now) {
                        ShareActionState.BUSY -> busyLabel ?: label
                        ShareActionState.SAVED -> savedLabel ?: label
                        ShareActionState.IDLE -> label
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.W700,
                    color = foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (now == ShareActionState.BUSY && progress != null && progress > 0) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "$progress%",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = foreground,
                    )
                }
            }
        }
    }
}

private enum class ShareActionState { IDLE, BUSY, SAVED }

internal fun sendIntent(uri: Uri): Intent = Intent(Intent.ACTION_SEND)
    .setType(SHARE_MIME_PNG)
    .putExtra(Intent.EXTRA_STREAM, uri)
    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

internal suspend fun cacheForSharing(
    context: Context,
    bitmap: Bitmap,
    fileName: String? = null,
): Uri? = withContext(Dispatchers.IO) {
    runCatching {
        val folder = File(context.cacheDir, SHARE_DIR_NAME).apply { mkdirs() }
        folder.listFiles()
            ?.filter { it.name.startsWith("replay-") && System.currentTimeMillis() - it.lastModified() > 172_800_000L }
            ?.forEach { it.delete() }
        val targetName = fileName ?: ("replay-" + UUID.randomUUID().toString() + ".png")
        val file = File(folder, targetName)
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()
}

internal suspend fun saveToGallery(
    context: Context,
    bitmap: Bitmap,
    label: String,
    prefix: String = "aurelis-replay",
): Boolean = withContext(Dispatchers.IO) {
    val safeLabel = label.replace(Regex("[/\\\\ ]+"), "-").take(100).lowercase(Locale.ROOT)
    val name = "$prefix-$safeLabel.png"
    val resolver = context.contentResolver
    runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, SHARE_MIME_PNG)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/Aurelis",
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("no row")
        try {
            val written = resolver.openOutputStream(uri)?.use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            check(written == true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val published = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                check(resolver.update(uri, published, null, null) == 1)
            }
            true
        } catch (failure: Exception) {
            resolver.delete(uri, null, null)
            throw failure
        }
    }.getOrDefault(false)
}

private const val SHARE_LOGO_W = 66f
private const val SHARE_LOGO_H = 44f
private const val SHARE_MIME_PNG = "image/png"
private const val SHARE_DIR_NAME = "shared"
