// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: GPL-3.0-only

package com.music.aurelis.ui.replay.v2.story

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Size
import com.music.aurelis.data.settings.AppSettings
import kotlin.math.sin

/**
 * The cover of the song playing in this scene, as a soft moving background.
 *
 * The cover is decoded at [BLUR_DECODE_PX] and stretched with bilinear filtering, which blurs it on
 * every Android version without a per-frame blur effect. Motion follows the pausable scene clock.
 */
@Composable
internal fun ReplayMusicBackdrop(
    artworkUrl: String?,
    scrim: Color,
    reducedMotion: Boolean,
    elapsedUsProvider: () -> Long,
    modifier: Modifier = Modifier,
) {
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    if (reduceDynamicBlur) return
    val context = LocalContext.current
    Box(modifier.fillMaxSize().clipToBounds()) {
        Crossfade(targetState = artworkUrl, animationSpec = tween(if (reducedMotion) 0 else 700), label = "replay-music-backdrop") { url ->
            if (url.isNullOrBlank()) return@Crossfade
            val request = remember(context, url) {
                ImageRequest.Builder(context).data(url).size(Size(BLUR_DECODE_PX, BLUR_DECODE_PX)).build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val t = if (reducedMotion) 0f else elapsedUsProvider() / 1_000_000f
                        val scale = 1.3f + 0.08f * sin(t * 0.7f)
                        scaleX = scale
                        scaleY = scale
                        translationX = size.width * 0.05f * sin(t * 0.45f)
                        translationY = size.height * 0.03f * sin(t * 0.3f)
                        alpha = 0.7f
                    },
            )
        }
        // Keeps text readable over bright covers.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to scrim.copy(alpha = 0.72f),
                    0.45f to scrim.copy(alpha = 0.46f),
                    1f to scrim.copy(alpha = 0.86f),
                ),
            ),
        )
    }
}

private const val BLUR_DECODE_PX = 24
