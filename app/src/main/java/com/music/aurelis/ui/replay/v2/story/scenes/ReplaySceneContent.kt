// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.story.scenes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.design.ReplayLayoutTokens
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.intelligence.ReplayEditorialInsight
import com.music.aurelis.ui.replay.v2.motion.ReplayAnimationEngine
import com.music.aurelis.ui.replay.v2.motion.ReplayMotionProfile
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import com.music.aurelis.ui.replay.v2.story.SceneSpec
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Experimental Aurelis "Órbita editorial" canvas scene layer driven purely by elapsedUs. */
@Composable
fun ReplayOrbitBackdrop(
    palette: ReplayPalette,
    profile: ReplayMotionProfile,
    reducedMotion: Boolean,
    elapsedUsProvider: () -> Long,
    durationUs: Long,
    modifier: Modifier = Modifier,
) {
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = palette.background)
        if (!reduceDynamicBlur) {
            val motion = ReplayAnimationEngine.evaluateSceneMotion(
                elapsedUs = elapsedUsProvider(),
                durationUs = durationUs,
                profile = profile,
                reducedMotion = reducedMotion,
            )
            val angle = motion.orbitPhase * 2f * PI.toFloat()
            val driftX = if (profile.allowsBackgroundDrift && !reducedMotion) cos(angle) * size.width * 0.08f else 0f
            val driftY = if (profile.allowsBackgroundDrift && !reducedMotion) sin(angle) * size.height * 0.05f else 0f

            val primaryCenter = Offset(size.width * 0.25f + driftX, size.height * 0.22f + driftY)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(palette.orbPrimary.copy(alpha = 0.72f), Color.Transparent),
                    center = primaryCenter,
                    radius = size.minDimension * 0.92f,
                ),
                radius = size.minDimension * 0.92f,
                center = primaryCenter,
            )

            if (profile.maxOrbitalLayers >= 2) {
                val secondaryCenter = Offset(size.width * 0.78f - driftX * 0.8f, size.height * 0.72f - driftY * 0.8f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.orbSecondary.copy(alpha = 0.64f), Color.Transparent),
                        center = secondaryCenter,
                        radius = size.minDimension * 0.88f,
                    ),
                    radius = size.minDimension * 0.88f,
                    center = secondaryCenter,
                )
            }

            val ringCenter = Offset(size.width * 0.5f, size.height * 0.42f)
            drawCircle(
                color = palette.primaryInk.copy(alpha = 0.055f),
                radius = size.minDimension * 0.42f,
                center = ringCenter,
                style = Stroke(width = 1.25.dp.toPx()),
            )
            if (profile.maxOrbitalLayers >= 2) {
                drawCircle(
                    color = palette.accent.copy(alpha = 0.08f),
                    radius = size.minDimension * 0.56f,
                    center = ringCenter,
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
        }

        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    palette.statusScrim.copy(alpha = 0.76f),
                    palette.statusScrim.copy(alpha = 0.34f),
                    palette.statusScrim.copy(alpha = 0.88f),
                ),
            ),
        )
    }
}

/**
 * Dispatcher routing each [ReplaySceneKind] to its modular scene-family composable.
 */
@Composable
fun ReplaySceneContent(
    scene: SceneSpec,
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    insight: ReplayEditorialInsight,
    profile: ReplayMotionProfile,
    reducedMotion: Boolean,
    elapsedUsProvider: () -> Long,
    onPlayTop: () -> Unit,
    onSavePlaylist: () -> Unit,
    onOpenDashboard: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fontScale = LocalDensity.current.fontScale
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 560.dp)
            .verticalScroll(scrollState)
            .padding(horizontal = ReplayLayoutTokens.PhoneMargin, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        when (scene.kind) {
            ReplaySceneKind.INTRO -> IntroScene(snapshot, palette, fontScale)
            ReplaySceneKind.TIME -> TimeScene(snapshot, palette, fontScale)
            ReplaySceneKind.ACTIVITY -> ActivityScene(snapshot, palette, fontScale)
            ReplaySceneKind.STREAK -> StreakScene(snapshot, palette, fontScale)
            ReplaySceneKind.HOURS -> HoursScene(snapshot, palette)
            ReplaySceneKind.ARTIST -> ArtistSpotlightScene(snapshot, palette, fontScale)
            ReplaySceneKind.TRACK -> TrackSpotlightScene(snapshot, palette, fontScale)
            ReplaySceneKind.ALBUM -> AlbumSpotlightScene(snapshot, palette, fontScale)
            ReplaySceneKind.GENRES -> GenresScene(snapshot, palette)
            ReplaySceneKind.EVOLUTION -> EvolutionScene(snapshot, palette)
            ReplaySceneKind.DISCOVERY -> DiscoveryScene(snapshot, palette, fontScale)
            ReplaySceneKind.COMEBACK -> ComebackScene(snapshot, palette, fontScale)
            ReplaySceneKind.SOURCE -> SourceScene(snapshot, palette)
            ReplaySceneKind.PERSONALITY -> PersonalityScene(snapshot, insight, palette)
            ReplaySceneKind.FINAL -> FinalScene(
                snapshot = snapshot,
                palette = palette,
                onPlayTop = onPlayTop,
                onSavePlaylist = onSavePlaylist,
                onOpenDashboard = onOpenDashboard,
                onExport = onExport,
            )
        }
    }
}
