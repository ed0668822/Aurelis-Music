// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.design

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.aurelis.ui.theme.LocalAmoledTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Plain color swatch representation so palette extraction logic stays pure JVM-testable. */
data class PaletteSwatchSample(
    val argb: Int,
    val population: Int,
)

/**
 * Resolves an Experimental Aurelis [ReplayPalette] from real artwork swatches.
 *
 * Monochrome covers protect any genuine chromatic accent with >= 2% presence; if none exists,
 * returns the honest neutral palette without attributing a fabricated color to the cover.
 */
object ArtworkPaletteResolver {
    private const val MAX_CACHE_ENTRIES = 24
    private const val MIN_ACCENT_POPULATION_SHARE = 0.02f
    private const val MIN_CHROMATIC_SATURATION = 0.22f

    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, ReplayPalette>(MAX_CACHE_ENTRIES + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ReplayPalette>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    fun cacheSizeForTest(): Int = synchronized(cacheLock) { cache.size }

    fun clearCache() {
        synchronized(cacheLock) {
            cache.clear()
        }
    }

    fun getCached(cacheKey: String): ReplayPalette? = synchronized(cacheLock) { cache[cacheKey] }

    fun putCached(cacheKey: String, palette: ReplayPalette) {
        synchronized(cacheLock) {
            cache[cacheKey] = palette
        }
    }

    fun buildCacheKey(artworkUrl: String, revision: String, amoled: Boolean): String =
        "$artworkUrl|$revision|amoled=$amoled"

    fun resolvePaletteFromSwatches(
        swatches: List<PaletteSwatchSample>,
        amoled: Boolean,
    ): ReplayPalette {
        val valid = swatches.filter { it.population > 0 }
        if (valid.isEmpty()) return ReplayDefaultPalettes.neutral(amoled)
        val totalPopulation = valid.sumOf { it.population.toLong() }.coerceAtLeast(1L).toFloat()

        val hsl = FloatArray(3)
        val chromatic = valid
            .mapNotNull { sample ->
                argbToHsl(sample.argb, hsl)
                val share = sample.population.toFloat() / totalPopulation
                if (hsl[1] >= MIN_CHROMATIC_SATURATION && share >= MIN_ACCENT_POPULATION_SHARE) {
                    Triple(sample, hsl[1], share)
                } else {
                    null
                }
            }
            .sortedWith(compareByDescending<Triple<PaletteSwatchSample, Float, Float>> { it.third * (0.6f + it.second) })

        val neutralBase = ReplayDefaultPalettes.neutral(amoled)
        if (chromatic.isEmpty()) {
            return neutralBase
        }

        val primarySeed = chromatic.first().first.argb
        val secondarySeed = chromatic.getOrNull(1)?.first?.argb ?: shiftHue(primarySeed, 32f)

        val primaryHsl = FloatArray(3).also { argbToHsl(primarySeed, it) }
        val secondaryHsl = FloatArray(3).also { argbToHsl(secondarySeed, it) }

        val bg = if (amoled) {
            Color(0xFF000000)
        } else {
            val bgHsl = floatArrayOf(primaryHsl[0], (primaryHsl[1] * 0.42f).coerceIn(0.10f, 0.34f), 0.06f)
            Color(hslToArgb(bgHsl))
        }
        val surface = Color(
            hslToArgb(
                floatArrayOf(primaryHsl[0], (primaryHsl[1] * 0.36f).coerceIn(0.08f, 0.30f), if (amoled) 0.06f else 0.11f),
            ),
        )
        val elevated = Color(
            hslToArgb(
                floatArrayOf(primaryHsl[0], (primaryHsl[1] * 0.32f).coerceIn(0.08f, 0.28f), if (amoled) 0.11f else 0.16f),
            ),
        )

        val rawAccent = Color(
            hslToArgb(
                floatArrayOf(primaryHsl[0], primaryHsl[1].coerceIn(0.32f, 0.78f), primaryHsl[2].coerceIn(0.56f, 0.74f)),
            ),
        )
        val accent = ReplayContrast.ensureMinContrast(rawAccent, bg, ReplayContrast.MIN_LARGE_TEXT_OR_ICON)
        val accentInk = ReplayContrast.bestInkOn(accent)

        val rawChartAccent = Color(
            hslToArgb(
                floatArrayOf(secondaryHsl[0], secondaryHsl[1].coerceIn(0.30f, 0.72f), secondaryHsl[2].coerceIn(0.55f, 0.76f)),
            ),
        )
        val chartAccent = ReplayContrast.ensureMinContrast(rawChartAccent, surface, ReplayContrast.MIN_LARGE_TEXT_OR_ICON)

        val primaryInk = ReplayContrast.ensureMinContrast(Color(0xFFF5F7FA), bg, ReplayContrast.MIN_NORMAL_TEXT)
        val secondaryInk = ReplayContrast.ensureMinContrast(Color(0xFFBAC3D1), bg, ReplayContrast.MIN_NORMAL_TEXT)
        val orbPrimary = Color(
            hslToArgb(
                floatArrayOf(primaryHsl[0], (primaryHsl[1] * 0.65f).coerceIn(0.18f, 0.62f), 0.28f),
            ),
        )
        val orbSecondary = Color(
            hslToArgb(
                floatArrayOf(secondaryHsl[0], (secondaryHsl[1] * 0.55f).coerceIn(0.15f, 0.56f), 0.20f),
            ),
        )
        val scrimAlpha = ReplayContrast.adaptiveScrimAlpha(orbPrimary)

        return ReplayPalette(
            background = bg,
            surface = surface,
            surfaceElevated = elevated,
            primaryInk = primaryInk,
            secondaryInk = secondaryInk,
            accent = accent,
            accentInk = accentInk,
            chartAccent = chartAccent,
            divider = Color.White.copy(alpha = 0.16f),
            statusScrim = Color.Black.copy(alpha = scrimAlpha),
            orbPrimary = orbPrimary,
            orbSecondary = orbSecondary,
            derivedFromArtwork = true,
            isAmoled = amoled,
        )
    }

    fun extractFromBitmap(bitmap: Bitmap, amoled: Boolean): ReplayPalette {
        val generated = runCatching {
            Palette.from(bitmap).maximumColorCount(24).generate()
        }.getOrNull() ?: return ReplayDefaultPalettes.neutral(amoled)
        val samples = generated.swatches.map { swatch ->
            PaletteSwatchSample(argb = swatch.rgb, population = swatch.population)
        }
        return resolvePaletteFromSwatches(samples, amoled)
    }

    private fun shiftHue(argb: Int, degrees: Float): Int {
        val hsl = FloatArray(3)
        argbToHsl(argb, hsl)
        hsl[0] = (hsl[0] + degrees + 360f) % 360f
        return hslToArgb(hsl)
    }

    /** Pure Kotlin RGB-to-HSL conversion avoiding android.graphics.Color in JVM unit tests. */
    internal fun argbToHsl(argb: Int, outHsl: FloatArray) {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f

        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC

        val l = (maxC + minC) * 0.5f
        val h: Float
        val s: Float
        if (delta == 0f) {
            h = 0f
            s = 0f
        } else {
            s = if (l < 0.5f) delta / (maxC + minC) else delta / (2f - maxC - minC)
            val rawH = when (maxC) {
                r -> ((g - b) / delta) % 6f
                g -> ((b - r) / delta) + 2f
                else -> ((r - g) / delta) + 4f
            } * 60f
            h = if (rawH < 0f) rawH + 360f else rawH
        }
        outHsl[0] = h.coerceIn(0f, 360f)
        outHsl[1] = s.coerceIn(0f, 1f)
        outHsl[2] = l.coerceIn(0f, 1f)
    }

    /** Pure Kotlin HSL-to-ARGB conversion avoiding android.graphics.Color in JVM unit tests. */
    internal fun hslToArgb(hsl: FloatArray): Int {
        val h = ((hsl[0] % 360f) + 360f) % 360f
        val s = hsl[1].coerceIn(0f, 1f)
        val l = hsl[2].coerceIn(0f, 1f)

        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c * 0.5f

        val (rp, gp, bp) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((rp + m).coerceIn(0f, 1f) * 255f).roundToInt()
        val g = ((gp + m).coerceIn(0f, 1f) * 255f).roundToInt()
        val b = ((bp + m).coerceIn(0f, 1f) * 255f).roundToInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    @Suppress("unused")
    internal fun previewColorArgb(color: Color): Int = color.toArgb()
}

@Composable
fun rememberReplayPalette(
    artworkUrl: String?,
    revision: String = "v1",
): ReplayPalette {
    val context = LocalContext.current
    val amoled = LocalAmoledTheme.current
    val fallback = remember(amoled) { ReplayDefaultPalettes.neutral(amoled) }
    val cacheKey = remember(artworkUrl, revision, amoled) {
        artworkUrl?.takeIf { it.isNotBlank() }?.let { ArtworkPaletteResolver.buildCacheKey(it, revision, amoled) }
    }
    var palette by remember(cacheKey, fallback) {
        mutableStateOf(cacheKey?.let { ArtworkPaletteResolver.getCached(it) } ?: fallback)
    }

    LaunchedEffect(cacheKey, artworkUrl, amoled) {
        val url = artworkUrl?.takeIf { it.isNotBlank() } ?: run {
            palette = fallback
            return@LaunchedEffect
        }
        val key = cacheKey ?: return@LaunchedEffect
        ArtworkPaletteResolver.getCached(key)?.let { cached ->
            palette = cached
            return@LaunchedEffect
        }
        val resolved = try {
            withContext(Dispatchers.IO) {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .size(160)
                    .allowHardware(false)
                    .build()
                val bitmap = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)
                    ?.image
                    ?.toBitmap()
                    ?: return@withContext fallback
                ArtworkPaletteResolver.extractFromBitmap(bitmap, amoled)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            fallback
        }
        ArtworkPaletteResolver.putCached(key, resolved)
        palette = resolved
    }
    return palette
}
