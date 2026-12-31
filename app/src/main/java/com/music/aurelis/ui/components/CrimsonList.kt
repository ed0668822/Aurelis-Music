// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.ui.components

import androidx.compose.animation.core.EaseInOut
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.ui.theme.rememberArtworkPalette
import com.music.aurelis.ui.theme.stableStatusBarInsets

// Only the five discovery lists provide this state. Player and settings stay outside.
internal val LocalCrimsonList = staticCompositionLocalOf<LazyListState?> { null }
internal val LocalCrimsonTopBarActionsWidth = compositionLocalOf { 44.dp }
internal val CrimsonAction = Color(0xFFCC193C)

/**
 * Pure draw/layout-phase helper returning how far item 0 has scrolled past the top.
 * Never invoke directly inside a `@Composable` composition body.
 */
internal fun crimsonScrollPx(state: LazyListState, maxPx: Float): Float {
    val first = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }
    if (first != null) {
        return (-first.offset).toFloat().coerceIn(0f, maxPx)
    }
    return if (state.firstVisibleItemIndex > 0) maxPx
    else state.firstVisibleItemScrollOffset.toFloat().coerceIn(0f, maxPx)
}

@Composable
internal fun CrimsonList(
    artwork: String?,
    state: LazyListState,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    homeWash: Boolean = false,
    header: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val reduced = rememberCatalogReducedMotion()
    val red = if (homeWash) Color(0xFF88425A) else CrimsonAction
    val tint = if (artwork.isNullOrBlank()) red else {
        val palette = rememberArtworkPalette(imageUrl = artwork, artPx = CARD_ART_PX)
        lerp(red, palette.wash, if (homeWash) 0.82f else 0.65f)
    }
    val direction = LocalLayoutDirection.current
    val density = LocalDensity.current
    val statusTopDp = stableStatusBarInsets().asPaddingValues().calculateTopPadding()
    val fallbackHeaderDp = statusTopDp + TopBarContentHeight + 8.dp
    var measuredHeaderPx by remember { mutableIntStateOf(0) }
    val headerHeightDp = if (measuredHeaderPx > 0) {
        with(density) { measuredHeaderPx.toDp() }
    } else {
        fallbackHeaderDp
    }
    val isScrolled by remember(state) {
        derivedStateOf {
            val first = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }
            if (first != null) first.offset < 0
            else state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0
        }
    }

    // Home owns a visibility-aware clock. Reuse it rather than starting one per cover.
    val shimmer = LocalShimmerProgress.current ?: rememberShimmerClock(active = true, reducedMotion = reduced)
    CompositionLocalProvider(
        LocalCrimsonList provides state,
        LocalCatalogReducedMotion provides reduced,
        LocalShimmerProgress provides shimmer,
        LocalPlayingBarsMotion provides (LocalPlayingBarsMotion.current && !reduced),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val limit = 48.dp.toPx()
                    val wash = Brush.radialGradient(
                        listOf(
                            tint.copy(alpha = if (homeWash) 0.26f else 0.10f),
                            tint.copy(alpha = if (homeWash) 0.08f else 0.04f),
                            tint.copy(alpha = 0f),
                        ),
                        center = Offset(size.width * 0.72f, statusTopDp.toPx() + 24.dp.toPx()),
                        radius = 430.dp.toPx(),
                    )
                    onDrawBehind {
                        val shift = if (reduced) 0f else crimsonScrollPx(state, limit)
                        translate(top = -shift * 0.18f) { drawRect(wash) }
                    }
                },
        ) {
            LazyColumn(
                state = state,
                contentPadding = PaddingValues(
                    start = contentPadding.calculateStartPadding(direction),
                    top = if (header != null) headerHeightDp + 4.dp else contentPadding.calculateTopPadding(),
                    end = contentPadding.calculateEndPadding(direction),
                    bottom = contentPadding.calculateBottomPadding() + 20.dp,
                ),
                verticalArrangement = verticalArrangement,
                modifier = modifier.then(
                    if (header != null) {
                        Modifier
                            .graphicsLayer {
                                compositingStrategy = if (isScrolled) {
                                    CompositingStrategy.Offscreen
                                } else {
                                    CompositingStrategy.Auto
                                }
                            }
                            .drawWithCache {
                                val hPx = if (measuredHeaderPx > 0) measuredHeaderPx.toFloat() else fallbackHeaderDp.toPx()
                                val fadeStart = (hPx - 8.dp.toPx()).coerceAtLeast(0f)
                                val fadeEnd = hPx + 12.dp.toPx()
                                val fullMask = Brush.verticalGradient(
                                    colorStops = Array(9) { i ->
                                        val t = i / 8f
                                        t to Color.Black.copy(alpha = EaseInOut.transform(t))
                                    },
                                    startY = fadeStart,
                                    endY = fadeEnd,
                                )
                                val rampPx = 16.dp.toPx()
                                onDrawWithContent {
                                    drawContent()
                                    val fadePx = crimsonScrollPx(state, rampPx)
                                    if (fadePx > 0.5f) {
                                        val strength = (fadePx / rampPx).coerceIn(0f, 1f)
                                        val brush = if (strength >= 0.999f) {
                                            fullMask
                                        } else {
                                            val minAlpha = 1f - strength
                                            Brush.verticalGradient(
                                                colorStops = Array(9) { i ->
                                                    val t = i / 8f
                                                    t to Color.Black.copy(alpha = minAlpha + (1f - minAlpha) * EaseInOut.transform(t))
                                                },
                                                startY = fadeStart,
                                                endY = fadeEnd,
                                            )
                                        }
                                        drawRect(brush = brush, blendMode = BlendMode.DstIn)
                                    }
                                }
                            }
                    } else {
                        Modifier
                    },
                ),
                content = content,
            )
            if (header != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .onSizeChanged { size ->
                            if (measuredHeaderPx != size.height) {
                                measuredHeaderPx = size.height
                            }
                        }
                        .scrollable(
                            state = state,
                            orientation = Orientation.Vertical,
                            reverseDirection = ScrollableDefaults.reverseDirection(
                                layoutDirection = direction,
                                orientation = Orientation.Vertical,
                                reverseScrolling = false,
                            ),
                            flingBehavior = ScrollableDefaults.flingBehavior(),
                        )
                        .windowInsetsPadding(stableStatusBarInsets()),
                ) {
                    header()
                }
            }
        }
    }
}

@Composable
internal fun Modifier.crimsonHeading(): Modifier {
    val state = LocalCrimsonList.current ?: return this
    if (rememberReducedMotion() || LocalDensity.current.fontScale >= 1.3f) return this
    val pivot = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else 0f
    return graphicsLayer {
        val range = 56.dp.toPx()
        val fraction = (crimsonScrollPx(state, range) / range).coerceIn(0f, 1f)
        transformOrigin = TransformOrigin(pivot, 0.5f)
        val scale = 1f - 0.22f * fraction
        scaleX = scale
        scaleY = scale
    }
}
