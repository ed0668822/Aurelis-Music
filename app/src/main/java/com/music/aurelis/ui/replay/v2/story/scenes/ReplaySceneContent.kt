// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.story.scenes

import com.music.aurelis.ui.replay.v2.design.ReplayBrand
import com.music.aurelis.ui.replay.v2.ReplayTimeline
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ScrollState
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
    kind: ReplaySceneKind? = null,
    peakHour: Int? = null,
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
                        radius = size.minDimension * 0.36f,
                    ),
                    radius = size.minDimension * 0.36f,
                    center = secondaryCenter,
                )
            }

            // Keep the centre clear for figures, even on a bright artwork palette.
            val tint = when (kind) {
                ReplaySceneKind.HOURS -> when (peakHour ?: -1) {
                    in 0..5 -> Color(0xFF907BFF)
                    in 6..11 -> Color(0xFFFFBF55)
                    in 12..18 -> Color(0xFFFF805A)
                    else -> palette.chartAccent
                }
                ReplaySceneKind.ARTIST, ReplaySceneKind.DISCOVERY -> palette.chartAccent
                else -> ReplayBrand.Rose
            }
            val travel = if (reducedMotion || !profile.allowsBackgroundDrift) 0f else sin(angle)
            val r = size.minDimension
            val origin = if (kind == ReplaySceneKind.FINAL || kind == ReplaySceneKind.TIME) {
                Offset(size.width, size.height * 1.03f)
            } else Offset(0f, -r * 0.08f)
            repeat(4) { i ->
                drawCircle(
                    color = tint.copy(alpha = 0.42f - i * 0.08f),
                    radius = r * (0.32f + 0.13f * i + travel * 0.035f),
                    center = origin,
                    style = Stroke(r * 0.045f),
                )
            }
        }

        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    palette.statusScrim.copy(alpha = 0.30f),
                    palette.statusScrim.copy(alpha = 0.52f),
                    palette.statusScrim.copy(alpha = 0.36f),
                ),
            ),
        )
    }
}

/** When the artist and track spotlights switch to their ranked list. */
internal const val REPLAY_RANKED_LIST_US = ReplayTimeline.LIST_MS * 1_000L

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
    holder: String = "",
    memberSince: String? = null,
    globalRank: Int? = null,
    scrollState: ScrollState = rememberScrollState(),
) {
    val fontScale = LocalDensity.current.fontScale

    Column(
        modifier = modifier
            .widthIn(max = 560.dp)
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = ReplayLayoutTokens.PhoneMargin, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val artistRank = scene.kind == ReplaySceneKind.ARTIST
        val hasRank = (artistRank && snapshot.artists.size > 1) ||
            (scene.kind == ReplaySceneKind.TRACK && snapshot.tracks.size > 1)
        val showRank = androidx.compose.runtime.remember(scene, hasRank, reducedMotion, elapsedUsProvider) {
            androidx.compose.runtime.derivedStateOf { hasRank && (reducedMotion || elapsedUsProvider() >= REPLAY_RANKED_LIST_US) }
        }
        if (showRank.value) ReplayFive(snapshot, artistRank, palette)
        else when (scene.kind) {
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
                insight = insight,
                snapshot = snapshot,
                palette = palette,
                onPlayTop = onPlayTop,
                onSavePlaylist = onSavePlaylist,
                onOpenDashboard = onOpenDashboard,
                onExport = onExport,
                holder = holder,
                memberSince = memberSince,
                globalRank = globalRank,
            )
        }
    }
}
