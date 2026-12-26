// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.ui.theme.rememberArtworkPalette

// Only the five discovery lists provide this state. Player and settings stay outside.
internal val LocalCrimsonList = staticCompositionLocalOf<LazyListState?> { null }
internal val CrimsonAction = Color(0xFFCC193C)

@Composable
internal fun CrimsonList(
    artwork: String?,
    state: LazyListState,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: LazyListScope.() -> Unit,
) {
    val reduced = rememberReducedMotion()
    val red = Color(0xFFFA2D48)
    val tint = if (artwork.isNullOrBlank()) red else {
        val palette = rememberArtworkPalette(imageUrl = artwork, artPx = CARD_ART_PX)
        lerp(red, palette.wash, 0.30f)
    }
    CompositionLocalProvider(LocalCrimsonList provides state) {
        LazyColumn(
            state = state,
            contentPadding = contentPadding,
            verticalArrangement = verticalArrangement,
            modifier = modifier.drawWithCache {
                val limit = 40.dp.toPx()
                val wash = Brush.radialGradient(
                    listOf(tint.copy(alpha = 0.15f), tint.copy(alpha = 0.08f), tint.copy(alpha = 0f)),
                    center = Offset(size.width * 0.76f, 24.dp.toPx()),
                    radius = 430.dp.toPx(),
                )
                onDrawBehind {
                    val shift = if (reduced) 0f else {
                        // Clamp before the first header leaves the viewport.
                        if (state.firstVisibleItemIndex > 0) limit
                        else state.firstVisibleItemScrollOffset.toFloat().coerceAtMost(limit)
                    }
                    translate(top = -shift * 0.18f) { drawRect(wash) }
                }
            },
            content = content,
        )
    }
}

@Composable
internal fun Modifier.crimsonHeading(): Modifier {
    val state = LocalCrimsonList.current ?: return this
    if (rememberReducedMotion()) return this
    return graphicsLayer {
        val fraction = (state.firstVisibleItemScrollOffset / 40.dp.toPx()).coerceIn(0f, 1f)
        transformOrigin = TransformOrigin(0f, 0.5f)
        scaleX = 1f - 0.40f * fraction
        scaleY = scaleX
    }
}
