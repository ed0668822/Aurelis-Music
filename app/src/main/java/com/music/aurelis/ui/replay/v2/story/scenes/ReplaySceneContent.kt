// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.story.scenes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.ui.replay.v2.data.Coverage
import com.music.aurelis.ui.replay.v2.data.ReplayRow
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.design.ReplayLayoutTokens
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens
import com.music.aurelis.ui.replay.v2.intelligence.ReplayEditorialInsight
import com.music.aurelis.ui.replay.v2.motion.ReplayAnimationEngine
import com.music.aurelis.ui.replay.v2.motion.ReplayMotionProfile
import com.music.aurelis.ui.replay.v2.motion.SceneMotionValues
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
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = palette.background)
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

        // Subtle orbital editorial rings (never mimicking a fake data chart).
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

        // Adaptive bottom/top scrim guaranteeing crisp text legibility.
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
    val density = LocalDensity.current
    val durationUs = scene.durationMs * 1_000L
    val scrollState = rememberScrollState()
    val fontScale = density.fontScale

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 560.dp)
            .verticalScroll(scrollState)
            .padding(horizontal = ReplayLayoutTokens.PhoneMargin, vertical = 16.dp)
            .graphicsLayer {
                val motion = ReplayAnimationEngine.evaluateSceneMotion(
                    elapsedUs = elapsedUsProvider(),
                    durationUs = durationUs,
                    profile = profile,
                    reducedMotion = reducedMotion,
                )
                alpha = motion.transitionAlpha
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        when (scene.kind) {
            ReplaySceneKind.INTRO -> IntroScene(snapshot, palette, profile, reducedMotion, elapsedUsProvider, durationUs, fontScale)
            ReplaySceneKind.TIME -> TimeScene(snapshot, palette, fontScale)
            ReplaySceneKind.ACTIVITY -> ActivityScene(snapshot, palette, fontScale)
            ReplaySceneKind.ARTIST -> EntityHeroScene(
                kicker = stringResource(R.string.replay_v2_scene_artist_kicker),
                row = snapshot.artists.firstOrNull(),
                circular = true,
                palette = palette,
                profile = profile,
                reducedMotion = reducedMotion,
                elapsedUsProvider = elapsedUsProvider,
                durationUs = durationUs,
                fontScale = fontScale,
            )
            ReplaySceneKind.TRACK -> EntityHeroScene(
                kicker = stringResource(R.string.replay_v2_scene_track_kicker),
                row = snapshot.tracks.firstOrNull(),
                circular = false,
                palette = palette,
                profile = profile,
                reducedMotion = reducedMotion,
                elapsedUsProvider = elapsedUsProvider,
                durationUs = durationUs,
                fontScale = fontScale,
            )
            ReplaySceneKind.ALBUM -> AlbumFanScene(snapshot.albums.take(3), palette)
            ReplaySceneKind.GENRES -> GenresScene(snapshot, palette, profile, reducedMotion, elapsedUsProvider, durationUs)
            ReplaySceneKind.HOURS -> HoursScene(snapshot, palette)
            ReplaySceneKind.EVOLUTION -> EvolutionScene(snapshot, palette)
            ReplaySceneKind.DISCOVERY -> DiscoveryScene(snapshot, palette, fontScale)
            ReplaySceneKind.COMEBACK -> ComebackScene(snapshot, palette, fontScale)
            ReplaySceneKind.STREAK -> StreakScene(snapshot, palette, fontScale)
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

@Composable
private fun KickerLabel(text: String, palette: ReplayPalette) {
    Text(
        text = text.uppercase(),
        color = palette.accent,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = ReplayTypographyTokens.labelSize(),
        letterSpacing = 1.6.sp,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun IntroScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    profile: ReplayMotionProfile,
    reducedMotion: Boolean,
    elapsedUsProvider: () -> Long,
    durationUs: Long,
    fontScale: Float,
) {
    val context = LocalContext.current
    val periodLabel = ReplayFormatters.formatPeriodLabel(context, snapshot.period)
    KickerLabel(stringResource(R.string.replay_v2_editorial_brand), palette)
    Spacer(Modifier.height(20.dp))
    val heroArt = snapshot.hero?.artworkUrl
    if (!heroArt.isNullOrBlank()) {
        Box(
            modifier = Modifier
                .size(216.dp)
                .graphicsLayer {
                    val m = ReplayAnimationEngine.evaluateSceneMotion(elapsedUsProvider(), durationUs, profile, reducedMotion)
                    scaleX = m.artworkScale
                    scaleY = m.artworkScale
                    alpha = m.artworkAlpha
                    translationY = m.parallaxDp.dp.toPx() * 0.4f
                    rotationZ = m.parallaxRotationDeg * 0.6f
                }
                .clip(RoundedCornerShape(ReplayLayoutTokens.ArtworkRadius))
                .border(1.dp, palette.divider, RoundedCornerShape(ReplayLayoutTokens.ArtworkRadius)),
        ) {
            AsyncImage(
                model = heroArt,
                contentDescription = snapshot.hero.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.height(28.dp))
    }
    Text(
        text = periodLabel,
        color = palette.primaryInk,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = ReplayTypographyTokens.heroFigureSize(periodLabel.length, fontScale),
        textAlign = TextAlign.Center,
        lineHeight = 58.sp,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(12.dp))
    Text(
        text = stringResource(R.string.replay_v2_scene_intro_subtitle),
        color = palette.secondaryInk,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.bodySize(large = true),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun TimeScene(snapshot: ReplaySnapshot, palette: ReplayPalette, fontScale: Float) {
    val context = LocalContext.current
    val totalMs = snapshot.totalMs.value ?: 0L
    val formatted = ReplayFormatters.formatDuration(context, totalMs)
    KickerLabel(stringResource(R.string.replay_v2_scene_time_kicker), palette)
    Spacer(Modifier.height(24.dp))
    Text(
        text = formatted,
        color = palette.primaryInk,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = ReplayTypographyTokens.heroFigureSize(formatted.length, fontScale),
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(14.dp))
    val qualifiedMs = snapshot.qualifiedMs.value ?: 0L
    val plays = snapshot.plays.value ?: 0L
    Text(
        text = if (plays > 0L) {
            context.resources.getQuantityString(
                R.plurals.replay_v2_plays_count,
                plays.toInt().coerceAtLeast(1),
                ReplayFormatters.formatCount(plays),
            )
        } else {
            stringResource(R.string.replay_v2_recorded_only_note)
        },
        color = palette.secondaryInk,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.bodySize(large = true),
        textAlign = TextAlign.Center,
    )
    if (qualifiedMs in 1L until totalMs) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(
                R.string.replay_v2_qualified_time_note,
                ReplayFormatters.formatDuration(context, qualifiedMs),
            ),
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.labelSize(),
            textAlign = TextAlign.Center,
        )
    }
    if (snapshot.totalMs.coverage == Coverage.PARTIAL) {
        Spacer(Modifier.height(12.dp))
        CoverageBadge(snapshot.totalMs.coverage, palette)
    }
}

@Composable
private fun ActivityScene(snapshot: ReplaySnapshot, palette: ReplayPalette, fontScale: Float) {
    val context = LocalContext.current
    val activeDays = snapshot.days.value?.values?.count { it > 0L } ?: 0
    KickerLabel(stringResource(R.string.replay_v2_scene_activity_kicker), palette)
    Spacer(Modifier.height(20.dp))
    val numberText = ReplayFormatters.formatCount(activeDays.toLong())
    Text(
        text = numberText,
        color = palette.primaryInk,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = ReplayTypographyTokens.heroFigureSize(numberText.length, fontScale),
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = context.resources.getQuantityString(R.plurals.replay_v2_days_count, activeDays.coerceAtLeast(1), activeDays),
        color = palette.secondaryInk,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.bodySize(large = true),
    )
    snapshot.busiestDay?.let { busiest ->
        Spacer(Modifier.height(20.dp))
        SurfaceNoteCard(
            title = stringResource(R.string.replay_v2_moment_top_day),
            value = "${ReplayFormatters.formatShortDate(busiest)} · ${ReplayFormatters.formatDuration(context, snapshot.busiestDayMs)}",
            palette = palette,
        )
    }
    if (snapshot.days.coverage == Coverage.PARTIAL) {
        Spacer(Modifier.height(12.dp))
        CoverageBadge(snapshot.days.coverage, palette)
    }
}

@Composable
private fun EntityHeroScene(
    kicker: String,
    row: ReplayRow?,
    circular: Boolean,
    palette: ReplayPalette,
    profile: ReplayMotionProfile,
    reducedMotion: Boolean,
    elapsedUsProvider: () -> Long,
    durationUs: Long,
    fontScale: Float,
) {
    if (row == null) return
    val context = LocalContext.current
    KickerLabel(kicker, palette)
    Spacer(Modifier.height(24.dp))
    val shape = if (circular) CircleShape else RoundedCornerShape(ReplayLayoutTokens.ArtworkRadius)
    Box(
        modifier = Modifier
            .size(228.dp)
            .graphicsLayer {
                val m = ReplayAnimationEngine.evaluateSceneMotion(elapsedUsProvider(), durationUs, profile, reducedMotion)
                scaleX = m.artworkScale
                scaleY = m.artworkScale
                alpha = m.artworkAlpha
                translationY = m.parallaxDp.dp.toPx() * 0.5f
                rotationZ = m.parallaxRotationDeg
            }
            .clip(shape)
            .background(palette.surfaceElevated)
            .border(1.dp, palette.divider, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (!row.artworkUrl.isNullOrBlank()) {
            AsyncImage(
                model = row.artworkUrl,
                contentDescription = row.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Album,
                contentDescription = null,
                tint = palette.secondaryInk,
                modifier = Modifier.size(64.dp),
            )
        }
    }
    Spacer(Modifier.height(28.dp))
    Text(
        text = row.title,
        color = palette.primaryInk,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = ReplayTypographyTokens.titleSize(compact = fontScale > 1.3f),
        textAlign = TextAlign.Center,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.semantics { heading() },
    )
    row.subtitle?.takeIf { it.isNotBlank() }?.let { sub ->
        Spacer(Modifier.height(6.dp))
        Text(
            text = sub,
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.bodySize(large = true),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Spacer(Modifier.height(14.dp))
    val playsText = context.resources.getQuantityString(
        R.plurals.replay_v2_plays_count,
        row.plays.coerceAtLeast(1),
        ReplayFormatters.formatCount(row.plays.toLong()),
    )
    Text(
        text = "$playsText · ${ReplayFormatters.formatDuration(context, row.ms)}",
        color = palette.accent,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = ReplayTypographyTokens.bodySize(),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun AlbumFanScene(albums: List<ReplayRow>, palette: ReplayPalette) {
    val context = LocalContext.current
    KickerLabel(stringResource(R.string.replay_v2_scene_album_kicker), palette)
    Spacer(Modifier.height(24.dp))
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        albums.forEachIndexed { idx, album ->
            val cardSize = if (idx == 0) 132.dp else 92.dp
            Box(
                modifier = Modifier
                    .size(cardSize)
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.surfaceElevated)
                    .border(1.dp, palette.divider, RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (!album.artworkUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = album.artworkUrl,
                        contentDescription = album.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(Icons.Rounded.Album, contentDescription = null, tint = palette.secondaryInk, modifier = Modifier.size(36.dp))
                }
            }
        }
    }
    Spacer(Modifier.height(24.dp))
    albums.firstOrNull()?.let { lead ->
        Text(
            text = lead.title,
            color = palette.primaryInk,
            fontFamily = ReplayTypographyTokens.DisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = ReplayTypographyTokens.titleSize(),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = ReplayFormatters.formatDuration(context, lead.ms),
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.bodySize(),
        )
    }
}

@Composable
private fun GenresScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    profile: ReplayMotionProfile,
    reducedMotion: Boolean,
    elapsedUsProvider: () -> Long,
    durationUs: Long,
) {
    val genres = snapshot.genres.value.orEmpty().take(5)
    val maxMs = genres.maxOfOrNull { it.ms }?.coerceAtLeast(1L) ?: 1L
    KickerLabel(stringResource(R.string.replay_v2_scene_genres_kicker), palette)
    Spacer(Modifier.height(20.dp))
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
        genres.forEachIndexed { idx, genre ->
            val share = (genre.ms.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = genre.title,
                        color = palette.primaryInk,
                        fontFamily = ReplayTypographyTokens.BodyFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = ReplayTypographyTokens.bodySize(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    val pct = snapshot.genreCoverage.sharePercentOf(genre.ms)
                    if (pct != null) {
                        Text(
                            text = "${pct.toInt()}%",
                            color = palette.secondaryInk,
                            fontFamily = ReplayTypographyTokens.BodyFamily,
                            fontSize = ReplayTypographyTokens.labelSize(),
                        )
                    }
                }
                Canvas(modifier = Modifier.fillMaxWidth().height(10.dp)) {
                    val m = ReplayAnimationEngine.evaluateSceneMotion(elapsedUsProvider(), durationUs, profile, reducedMotion)
                    val p = m.barProgress(idx, elapsedUsProvider() / 1_000f, reducedMotion)
                    drawRoundRect(
                        color = palette.surfaceElevated,
                        cornerRadius = CornerRadius(size.height / 2f),
                        size = size,
                    )
                    drawRoundRect(
                        color = if (idx == 0) palette.accent else palette.chartAccent,
                        cornerRadius = CornerRadius(size.height / 2f),
                        size = Size(size.width * share * p, size.height),
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    CoverageBadge(snapshot.genres.coverage, palette)
}

@Composable
private fun HoursScene(snapshot: ReplaySnapshot, palette: ReplayPalette) {
    val context = LocalContext.current
    val bins = snapshot.hours.value ?: return
    val peak = snapshot.peakHour
    val maxBin = bins.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    KickerLabel(stringResource(R.string.replay_v2_scene_hours_kicker), palette)
    Spacer(Modifier.height(16.dp))
    if (peak != null) {
        Text(
            text = ReplayFormatters.formatHourOfDay(peak),
            color = palette.primaryInk,
            fontFamily = ReplayTypographyTokens.DisplayFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 64.sp,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.replay_v2_moment_peak_hour),
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.bodySize(),
        )
    }
    Spacer(Modifier.height(24.dp))
    val a11yDesc = stringResource(R.string.replay_v2_hours_chart_desc)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(132.dp)
            .semantics { contentDescription = a11yDesc },
    ) {
        val barWidth = (size.width / 24f) * 0.68f
        val gap = (size.width / 24f) * 0.32f
        bins.forEachIndexed { idx, value ->
            val h = ((value.toFloat() / maxBin.toFloat()) * size.height).coerceAtLeast(if (value > 0L) 6.dp.toPx() else 2.dp.toPx())
            drawRoundRect(
                color = if (idx == peak) palette.accent else palette.chartAccent.copy(alpha = 0.72f),
                topLeft = Offset(idx * (barWidth + gap), size.height - h),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(0, 6, 12, 18, 23).forEach { hr ->
            Text(
                text = ReplayFormatters.formatHourOfDay(hr),
                color = palette.secondaryInk,
                fontFamily = ReplayTypographyTokens.BodyFamily,
                fontSize = 11.sp,
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    Text(
        text = ReplayFormatters.formatDuration(context, bins.sumOf { it }),
        color = palette.secondaryInk,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.labelSize(),
    )
}

@Composable
private fun EvolutionScene(snapshot: ReplaySnapshot, palette: ReplayPalette) {
    val points = snapshot.evolution.value.orEmpty()
    if (points.size < 2) return
    val maxMs = points.maxOfOrNull { it.ms }?.coerceAtLeast(1L) ?: 1L
    KickerLabel(stringResource(R.string.replay_v2_scene_evolution_kicker), palette)
    Spacer(Modifier.height(20.dp))
    val a11yDesc = stringResource(R.string.replay_v2_evolution_chart_desc)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(160.dp)
            .semantics { contentDescription = a11yDesc },
    ) {
        val stepX = size.width / (points.size - 1).coerceAtLeast(1)
        val path = Path()
        points.forEachIndexed { idx, point ->
            val x = idx * stepX
            val y = size.height - ((point.ms.toFloat() / maxMs.toFloat()) * (size.height - 16.dp.toPx())) - 8.dp.toPx()
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            drawCircle(
                color = if (point.ms == maxMs) palette.accent else palette.chartAccent,
                radius = if (point.ms == maxMs) 5.dp.toPx() else 3.dp.toPx(),
                center = Offset(x, y),
            )
        }
        drawPath(
            path = path,
            color = palette.accent,
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
        )
    }
    Spacer(Modifier.height(10.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            text = points.first().key,
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.labelSize(),
        )
        Text(
            text = points.last().key,
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.labelSize(),
        )
    }
}

@Composable
private fun DiscoveryScene(snapshot: ReplaySnapshot, palette: ReplayPalette, fontScale: Float) {
    val context = LocalContext.current
    val discovery = snapshot.discovery.value ?: return
    KickerLabel(stringResource(R.string.replay_v2_lens_discovery), palette)
    Spacer(Modifier.height(18.dp))
    val num = ReplayFormatters.formatCount(discovery.newArtistCount.toLong())
    Text(
        text = num,
        color = palette.primaryInk,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = ReplayTypographyTokens.heroFigureSize(num.length, fontScale),
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = context.resources.getQuantityString(
            R.plurals.replay_v2_artists_count,
            discovery.newArtistCount.coerceAtLeast(1),
            num,
        ),
        color = palette.secondaryInk,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.bodySize(large = true),
    )
    if (discovery.newArtists.isNotEmpty()) {
        Spacer(Modifier.height(20.dp))
        Text(
            text = discovery.newArtists.take(4).joinToString(" · ") { it.title },
            color = palette.primaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontWeight = FontWeight.Medium,
            fontSize = ReplayTypographyTokens.bodySize(),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ComebackScene(snapshot: ReplaySnapshot, palette: ReplayPalette, fontScale: Float) {
    val comeback = snapshot.comeback.value ?: return
    KickerLabel(stringResource(R.string.replay_v2_lens_comeback), palette)
    Spacer(Modifier.height(18.dp))
    val gapText = ReplayFormatters.formatCount(comeback.gapDays.toLong())
    Text(
        text = stringResource(R.string.replay_v2_comeback_days, gapText),
        color = palette.primaryInk,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = ReplayTypographyTokens.heroFigureSize(gapText.length + 2, fontScale),
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(12.dp))
    Text(
        text = comeback.title,
        color = palette.primaryInk,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = ReplayTypographyTokens.titleSize(compact = true),
        textAlign = TextAlign.Center,
    )
    comeback.artist?.let { artist ->
        Spacer(Modifier.height(4.dp))
        Text(
            text = artist,
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.bodySize(),
        )
    }
    Spacer(Modifier.height(12.dp))
    Text(
        text = "${ReplayFormatters.formatShortDate(comeback.previousDate)} → ${ReplayFormatters.formatShortDate(comeback.returnDate)}",
        color = palette.accent,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.labelSize(),
    )
}

@Composable
private fun StreakScene(snapshot: ReplaySnapshot, palette: ReplayPalette, fontScale: Float) {
    val context = LocalContext.current
    val streak = snapshot.streak.value ?: return
    KickerLabel(stringResource(R.string.replay_v2_moment_best_streak), palette)
    Spacer(Modifier.height(20.dp))
    val num = ReplayFormatters.formatCount(streak.days.toLong())
    Text(
        text = num,
        color = palette.primaryInk,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = ReplayTypographyTokens.heroFigureSize(num.length, fontScale),
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = context.resources.getQuantityString(R.plurals.replay_v2_days_count, streak.days, streak.days),
        color = palette.secondaryInk,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.bodySize(large = true),
    )
    Spacer(Modifier.height(14.dp))
    Text(
        text = "${ReplayFormatters.formatShortDate(streak.startDate)} – ${ReplayFormatters.formatShortDate(streak.endDate)}",
        color = palette.accent,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.labelSize(),
    )
}

@Composable
private fun SourceScene(snapshot: ReplaySnapshot, palette: ReplayPalette) {
    val context = LocalContext.current
    val src = snapshot.source.value ?: return
    val total = src.totalMs.coerceAtLeast(1L).toFloat()
    KickerLabel(stringResource(R.string.replay_v2_receipt_sources_heading), palette)
    Spacer(Modifier.height(24.dp))
    SurfaceNoteCard(
        title = stringResource(R.string.replay_v2_receipt_source_local),
        value = "${ReplayFormatters.formatDuration(context, src.localMs)} · ${((src.localMs / total) * 100f).toInt()}%",
        palette = palette,
    )
    Spacer(Modifier.height(12.dp))
    SurfaceNoteCard(
        title = stringResource(R.string.replay_v2_receipt_source_streaming),
        value = "${ReplayFormatters.formatDuration(context, src.streamingMs)} · ${((src.streamingMs / total) * 100f).toInt()}%",
        palette = palette,
    )
    if (src.hasHybridClassification) {
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.replay_v2_source_hybrid_note),
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.labelSize(),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PersonalityScene(
    snapshot: ReplaySnapshot,
    insight: ReplayEditorialInsight,
    palette: ReplayPalette,
) {
    val context = LocalContext.current
    KickerLabel(stringResource(R.string.replay_v2_scene_profile_kicker), palette)
    Spacer(Modifier.height(20.dp))
    val title = ReplayFormatters.formatArchetype(context, insight.archetypeKey)
    Text(
        text = title,
        color = palette.primaryInk,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = ReplayTypographyTokens.titleSize(),
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(12.dp))
    Text(
        text = stringResource(
            if (insight.isLocalRuleFallback) R.string.replay_v2_profile_local_rules else R.string.replay_v2_profile_local_aui,
        ),
        color = palette.secondaryInk,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.bodySize(),
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(18.dp))
    SurfaceNoteCard(
        title = stringResource(R.string.replay_v2_profile_evidence_label),
        value = stringResource(R.string.replay_v2_profile_signals_count, snapshot.personalitySignals.size),
        palette = palette,
    )
}

@Composable
private fun FinalScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    onPlayTop: () -> Unit,
    onSavePlaylist: () -> Unit,
    onOpenDashboard: () -> Unit,
    onExport: () -> Unit,
) {
    val context = LocalContext.current
    KickerLabel(ReplayFormatters.formatPeriodLabel(context, snapshot.period), palette)
    Spacer(Modifier.height(14.dp))
    Text(
        text = stringResource(R.string.replay_v2_scene_final_title),
        color = palette.primaryInk,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = ReplayTypographyTokens.titleSize(),
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = ReplayFormatters.formatDuration(context, snapshot.totalMs.value ?: 0L),
        color = palette.accent,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
    )
    Spacer(Modifier.height(28.dp))
    val hasPlayable = snapshot.playableTracks.isNotEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        if (hasPlayable) {
            Button(
                onClick = onPlayTop,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentInk),
                shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
                modifier = Modifier.fillMaxWidth().heightIn(min = ReplayLayoutTokens.MinTouchTarget),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.replay_v2_action_play_top), fontFamily = ReplayTypographyTokens.BodyFamily, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onSavePlaylist,
                shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
                modifier = Modifier.fillMaxWidth().heightIn(min = ReplayLayoutTokens.MinTouchTarget),
            ) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, tint = palette.primaryInk)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.replay_v2_save_playlist), color = palette.primaryInk, fontFamily = ReplayTypographyTokens.BodyFamily)
            }
        }
        OutlinedButton(
            onClick = onOpenDashboard,
            shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
            modifier = Modifier.fillMaxWidth().heightIn(min = ReplayLayoutTokens.MinTouchTarget),
        ) {
            Icon(Icons.Rounded.Explore, contentDescription = null, tint = palette.primaryInk)
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.replay_v2_action_explore), color = palette.primaryInk, fontFamily = ReplayTypographyTokens.BodyFamily)
        }
        OutlinedButton(
            onClick = onExport,
            shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
            modifier = Modifier.fillMaxWidth().heightIn(min = ReplayLayoutTokens.MinTouchTarget),
        ) {
            Icon(Icons.Rounded.IosShare, contentDescription = null, tint = palette.primaryInk)
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.replay_v2_action_export), color = palette.primaryInk, fontFamily = ReplayTypographyTokens.BodyFamily)
        }
    }
}

@Composable
internal fun SurfaceNoteCard(
    title: String,
    value: String,
    palette: ReplayPalette,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.surface.copy(alpha = 0.92f))
            .border(1.dp, palette.divider, RoundedCornerShape(18.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.labelSize(),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            color = palette.primaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = ReplayTypographyTokens.bodySize(),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun CoverageBadge(coverage: Coverage, palette: ReplayPalette) {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(ReplayLayoutTokens.PillRadius))
            .background(palette.surfaceElevated)
            .border(1.dp, palette.divider, RoundedCornerShape(ReplayLayoutTokens.PillRadius))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = ReplayFormatters.formatCoverageBadge(context, coverage),
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
