// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.model.ROW_ART_PX
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.artworkAt
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.ui.components.CompactHairlineDivider
import com.music.aurelis.ui.components.PAGE_GUTTER
import com.music.aurelis.ui.components.liquidGlassRim
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.haptics.rememberHaptics
import com.music.aurelis.ui.icons.AurelisIcons
import com.music.aurelis.ui.player.MeshGradientBackground
import com.music.aurelis.ui.player.rememberArtworkColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlin.math.absoluteValue

private val ObsidianBase = Color(ReplayDesign.OBSIDIAN)
private val CrimsonGlass = Color(ReplayDesign.CRIMSON_GLASS)
private val GoldGlass = Color(ReplayDesign.GOLD_GLASS)
private val AmberDeep = Color(ReplayDesign.AMBER_DEEP)
private val EmeraldGlass = Color(ReplayDesign.EMERALD_GLASS)

/**
 * Ensures an artwork-extracted Compose color achieves crisp legibility against [ObsidianBase]
 * so the Replay Hub shares the exact same vibrant accent language as the stories.
 */
private fun Color.tunedForReplayHub(fallback: Color): Color {
    val argb = (
        (0xFF shl 24) or
            ((red * 255f).toInt().coerceIn(0, 255) shl 16) or
            ((green * 255f).toInt().coerceIn(0, 255) shl 8) or
            (blue * 255f).toInt().coerceIn(0, 255)
        )
    if (ReplayMotionMath.contrastRatio(argb, ReplayDesign.OBSIDIAN) >= 4.5) return this
    val boosted = androidx.compose.ui.graphics.lerp(this, Color.White, 0.38f)
    val boostedArgb = (
        (0xFF shl 24) or
            ((boosted.red * 255f).toInt().coerceIn(0, 255) shl 16) or
            ((boosted.green * 255f).toInt().coerceIn(0, 255) shl 8) or
            (boosted.blue * 255f).toInt().coerceIn(0, 255)
        )
    return if (ReplayMotionMath.contrastRatio(boostedArgb, ReplayDesign.OBSIDIAN) >= 4.5) boosted else fallback
}

private enum class ReplayChartTab { SONGS, ARTISTS, ALBUMS }

private data class ReplayMilestoneUi(
    val id: String,
    val badge: String,
    val title: String,
    val subtitle: String,
    val progress: Float,
    val color: Color,
)

/**
 * Aurelis Replay Hub — Apple Music Replay + Spotify Wrapped fused overview
 * with Month / Year / All-Time selector, artwork-derived aura palette aligned
 * with the live stories, tabbed favorites, milestones, and audio profile bento.
 */
@Composable
fun ReplayScreen(
    state: ReplayState,
    /** The signed-in account name embossed on the Replay cards. */
    @Suppress("UNUSED_PARAMETER") holder: String,
    onPeriodChange: (ReplayPeriod) -> Unit,
    onOpenStory: (ReplayStoryPage) -> Unit,
    onPlaySong: (Song) -> Unit,
    onOpenArtist: (String?, String) -> Unit,
    onOpenAlbum: (String?, String, String?, String?) -> Unit,
    onShare: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    landingPage: ReplayStoryPage = ReplayStoryPage.INTRO,
) {
    val context = LocalContext.current
    val summary = state.summary
    val leadArtwork = summary?.songs?.firstOrNull()?.song?.thumbnailUrl
        ?: summary?.artists?.firstOrNull()?.artworkUrl
        ?: summary?.albums?.firstOrNull()?.artworkUrl
    val secondArtwork = summary?.songs?.getOrNull(1)?.song?.thumbnailUrl
        ?: summary?.albums?.firstOrNull()?.artworkUrl
    var activeArtworkUrl by remember(state.period, leadArtwork) { mutableStateOf(leadArtwork) }
    val palette = rememberArtworkColors(activeArtworkUrl ?: leadArtwork)

    var selectedTab by rememberSaveable { mutableStateOf(ReplayChartTab.SONGS) }
    var landed by rememberSaveable(landingPage, state.period) { mutableStateOf(false) }
    val seenPeriods = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(landingPage, state.period, summary == null) {
        if (landed) return@LaunchedEffect
        when (landingPage) {
            ReplayStoryPage.ARTISTS -> selectedTab = ReplayChartTab.ARTISTS
            ReplayStoryPage.ALBUMS -> selectedTab = ReplayChartTab.ALBUMS
            ReplayStoryPage.SONGS -> selectedTab = ReplayChartTab.SONGS
            else -> Unit
        }
        if (summary != null) landed = true
    }

    val fallbackPeriodAccent = when (state.period) {
        ReplayPeriod.THIS_MONTH -> Color(ReplayDesign.CYAN_GLASS)
        ReplayPeriod.ALL_TIME -> GoldGlass
        else -> CrimsonGlass
    }
    val rawArtworkAccent = remember(palette, state.period, leadArtwork) {
        if (leadArtwork == null || palette.colors.isEmpty()) {
            fallbackPeriodAccent
        } else if (state.period == ReplayPeriod.ALL_TIME) {
            androidx.compose.ui.graphics.lerp(palette.colors.first().tunedForReplayHub(GoldGlass), GoldGlass, 0.55f)
        } else {
            palette.colors.first().tunedForReplayHub(fallbackPeriodAccent)
        }
    }
    val rawSecondaryAccent = remember(palette, fallbackPeriodAccent, leadArtwork) {
        if (leadArtwork == null || palette.colors.size < 2) {
            fallbackPeriodAccent
        } else {
            palette.colors[1].tunedForReplayHub(fallbackPeriodAccent)
        }
    }
    val periodAccent by animateColorAsState(
        targetValue = rawArtworkAccent,
        animationSpec = tween(ReplayMotionMath.STANDARD_MS),
        label = "replayHubAccent",
    )
    val secondaryAccent by animateColorAsState(
        targetValue = rawSecondaryAccent,
        animationSpec = tween(ReplayMotionMath.STANDARD_MS),
        label = "replayHubSecondaryAccent",
    )

    val animatorsEnabled = remember { android.animation.ValueAnimator.areAnimatorsEnabled() }

    Box(
        modifier
            .fillMaxSize()
            .background(ObsidianBase),
    ) {
        // Living artwork-derived aura backdrop aligned with the Replay stories
        MeshGradientBackground(
            palette = palette,
            trackKey = activeArtworkUrl ?: leadArtwork,
            animated = animatorsEnabled,
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to ObsidianBase.copy(alpha = 0.28f),
                        0.44f to ObsidianBase.copy(alpha = 0.82f),
                        0.74f to ObsidianBase,
                        1.0f to ObsidianBase,
                    ),
                )
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                periodAccent.copy(alpha = 0.34f),
                                secondaryAccent.copy(alpha = 0.16f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.06f),
                            radius = size.width * 0.98f,
                        ),
                    )
                },
        )

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item("heading") {
                LiquidGlassHeader(
                    state = state,
                    periodAccent = periodAccent,
                    onPeriodChange = onPeriodChange,
                    onShare = onShare,
                )
            }

            when {
                state.loading && summary == null -> item("loading") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 72.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = periodAccent)
                    }
                }

                summary == null || summary.isEmpty -> item("empty") {
                    EmptyReplay(state.period)
                }

                else -> {
                    val periodHeader = summary.localizedLabel(context)
                    val annual = summary.periodHighlights(periodLabel = periodHeader)
                    val durationEquivalent = formatDurationEquivalentFromMinutes(context, summary.minutes)
                    val periodSeenKey = "${state.period.name}:$periodHeader"

                    // 1. Dynamic Hero Card — 3 distinct period designs harmonized with lead artwork aura
                    item("period-hero") {
                        PeriodHeroCard(
                            period = state.period,
                            headerLabel = periodHeader,
                            summary = summary,
                            annual = annual,
                            durationEquivalent = durationEquivalent,
                            memberSince = state.memberSince,
                            leadArtworkUrl = leadArtwork,
                            secondArtworkUrl = secondArtwork,
                            periodAccent = periodAccent,
                            secondaryAccent = secondaryAccent,
                            motionEnabled = animatorsEnabled,
                            alreadySeen = seenPeriods[periodSeenKey] == true,
                            onRevealFinished = { seenPeriods[periodSeenKey] = true },
                            onOpenStory = { onOpenStory(ReplayStoryPage.INTRO) },
                            onShare = onShare,
                        )
                    }

                    // 2. Milestones horizontal Liquid Glass strip
                    item("milestones") {
                        MilestonesSection(
                            summary = summary,
                            periodAccent = periodAccent,
                            onMilestoneClick = onShare,
                        )
                    }

                    // 3. Tabbed Favorites (Songs / Artists / Albums) + Hall of Fame Podium for All-Time
                    item("favorites-section") {
                        FavoritesLiquidSection(
                            period = state.period,
                            summary = summary,
                            selectedTab = selectedTab,
                            periodAccent = periodAccent,
                            onSelectTab = { selectedTab = it },
                            onTapSong = { index ->
                                summary.songs.getOrNull(index)?.let { entry ->
                                    activeArtworkUrl = entry.song.thumbnailUrl ?: activeArtworkUrl
                                    onPlaySong(entry.song)
                                }
                            },
                            onTapArtist = { index ->
                                val artist = summary.artists.getOrNull(index) ?: return@FavoritesLiquidSection
                                activeArtworkUrl = artist.artworkUrl ?: activeArtworkUrl
                                onOpenArtist(artist.browseId, artist.title)
                            },
                            onTapAlbum = { index ->
                                val album = summary.albums.getOrNull(index) ?: return@FavoritesLiquidSection
                                activeArtworkUrl = album.artworkUrl ?: activeArtworkUrl
                                onOpenAlbum(album.browseId, album.title, album.subtitle, album.artworkUrl)
                            },
                        )
                    }

                    // 4. Bento Audio Profile (Personality, Streak/Plays, Equivalent Duration + Summary CTA)
                    item("bento-profile") {
                        SoundProfileBento(
                            summary = summary,
                            annual = annual,
                            durationEquivalent = durationEquivalent,
                            periodAccent = periodAccent,
                            onOpenSummary = { onOpenStory(ReplayStoryPage.SUMMARY) },
                        )
                    }

                    item("bottom-spacer") { Spacer(Modifier.height(12.dp)) }
                }
            }
        }
    }
}

// ── Liquid Glass Surface Helpers ────────────────────────────────────────────

@Composable
private fun Modifier.liquidGlassSurface(
    shape: RoundedCornerShape,
    strong: Boolean = false,
    tintStart: Color = ReplayHubTokens.SURFACE.copy(alpha = if (strong) 0.80f else 0.68f),
    tintEnd: Color = ReplayHubTokens.BACKGROUND.copy(alpha = if (strong) 0.68f else 0.52f),
    @Suppress("UNUSED_PARAMETER") borderTop: Color = Color.Transparent,
    @Suppress("UNUSED_PARAMETER") borderBottom: Color = Color.Transparent,
): Modifier = this
    .clip(shape)
    .background(Brush.linearGradient(listOf(tintStart, tintEnd)))
    .liquidGlassRim(shape)

// ── Header & 3-Version Segmented Pill ───────────────────────────────────────

@Composable
private fun LiquidGlassHeader(
    state: ReplayState,
    periodAccent: Color,
    onPeriodChange: (ReplayPeriod) -> Unit,
    onShare: () -> Unit,
) {
    val haptics = rememberHaptics()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp),
    ) {
        Spacer(Modifier.height(42.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.app_name).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.W800,
                        letterSpacing = 1.6.sp,
                        color = Color.White.copy(alpha = 0.62f),
                    )
                    Text(
                        text = stringResource(R.string.replay_hub_local_badge).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                        fontWeight = FontWeight.W700,
                        color = periodAccent,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.10f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.replay_brand_title),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.W900,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier = Modifier
                    .size(42.dp)
                    .liquidGlassSurface(CircleShape, strong = true)
                    .clickable {
                        haptics.play(Haptic.Select)
                        onShare()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.IosShare,
                    contentDescription = stringResource(R.string.share_my_replay),
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        PeriodPicker(state.period, onPeriodChange)

        if (state.period == ReplayPeriod.THIS_MONTH && state.availableMonths.size > 1) {
            Spacer(Modifier.height(10.dp))
            MonthSelectorRow(
                months = state.availableMonths,
                selected = state.selectedMonth,
                onSelect = state.onSelectMonth,
                accent = periodAccent,
            )
        } else if (state.period == ReplayPeriod.THIS_YEAR && state.availableYears.size > 1) {
            Spacer(Modifier.height(10.dp))
            YearSelectorRow(
                years = state.availableYears,
                selected = state.selectedYear,
                onSelect = state.onSelectYear,
                accent = periodAccent,
            )
        }
    }
}

private val CORE_REPLAY_PERIODS = listOf(
    ReplayPeriod.THIS_MONTH,
    ReplayPeriod.THIS_YEAR,
    ReplayPeriod.ALL_TIME,
)

@Composable
private fun PeriodPicker(selected: ReplayPeriod, onSelect: (ReplayPeriod) -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val pickerShape = RoundedCornerShape(999.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .liquidGlassSurface(pickerShape, strong = false)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CORE_REPLAY_PERIODS.forEach { period ->
            val active = period == selected
            val background by animateColorAsState(
                targetValue = if (active) Color.White else Color.Transparent,
                animationSpec = tween(180),
                label = "periodChip",
            )
            Text(
                text = period.localizedTab(context),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.W800,
                color = if (active) ReplayHubTokens.BACKGROUND else ReplayHubTokens.TEXT_PRIMARY.copy(alpha = 0.72f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(999.dp))
                    .background(background)
                    .clickable {
                        if (!active) haptics.play(Haptic.SnapDetent)
                        onSelect(period)
                    }
                    .padding(horizontal = 6.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun MonthSelectorRow(
    months: List<java.time.YearMonth>,
    selected: java.time.YearMonth,
    onSelect: (java.time.YearMonth) -> Unit,
    accent: Color,
) {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { java.time.format.DateTimeFormatter.ofPattern("MMM yyyy", locale) }
    val haptics = rememberHaptics()
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(months, key = { it.toString() }) { month ->
            val active = month == selected
            val label = formatter.format(month).replaceFirstChar { it.titlecase(locale) }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (active) FontWeight.W800 else FontWeight.W600,
                color = if (active) Color.White else Color.White.copy(alpha = 0.80f),
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (active) accent else ReplayHubTokens.SURFACE.copy(alpha = 0.72f))
                    .clickable {
                        if (!active) haptics.play(Haptic.SnapDetent)
                        onSelect(month)
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun YearSelectorRow(
    years: List<Int>,
    selected: Int,
    onSelect: (Int) -> Unit,
    accent: Color,
) {
    val haptics = rememberHaptics()
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(years, key = { it }) { year ->
            val active = year == selected
            Text(
                text = year.toString(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (active) FontWeight.W800 else FontWeight.W600,
                color = if (active) Color.White else Color.White.copy(alpha = 0.78f),
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (active) accent else ReplayHubTokens.SURFACE.copy(alpha = 0.72f))
                    .clickable {
                        if (!active) haptics.play(Haptic.SnapDetent)
                        onSelect(year)
                    }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

// ── 3 Distinct Period Hero Designs (Capsule / Magazine / Hall of Fame) ──────

@Composable
private fun PeriodHeroCard(
    period: ReplayPeriod,
    headerLabel: String,
    summary: ReplaySummary,
    annual: AnnualReplayHighlights,
    durationEquivalent: String?,
    memberSince: String?,
    leadArtworkUrl: String?,
    secondArtworkUrl: String?,
    periodAccent: Color,
    secondaryAccent: Color,
    motionEnabled: Boolean,
    alreadySeen: Boolean = false,
    onRevealFinished: () -> Unit = {},
    onOpenStory: () -> Unit,
    onShare: () -> Unit,
) {
    val haptics = rememberHaptics()
    val shouldAnimate = shouldAnimateReplayReveal(motionEnabled, alreadySeen)
    val reveal = remember(period, headerLabel) {
        Animatable(if (shouldAnimate) 0f else 1f)
    }
    LaunchedEffect(period, headerLabel, motionEnabled) {
        if (!shouldAnimateReplayReveal(motionEnabled, alreadySeen)) {
            reveal.snapTo(1f)
        } else {
            reveal.snapTo(0f)
            reveal.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
            onRevealFinished()
        }
    }

    val ctaInteraction = remember { MutableInteractionSource() }
    val ctaPressed by ctaInteraction.collectIsPressedAsState()
    val ctaScale by animateFloatAsState(
        targetValue = if (ctaPressed && motionEnabled) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "heroCtaScale",
    )

    val shownMinutes = scaled(annual.minutes, reveal.value)
    val heroShape = RoundedCornerShape(28.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp)
            .graphicsLayer { alpha = if (motionEnabled) 0.25f + 0.75f * reveal.value else 1f }
            .clickable {
                haptics.play(Haptic.ChapterDrop)
                onOpenStory()
            },
    ) {
        when (period) {
            ReplayPeriod.THIS_MONTH -> {
                // MENSUAL: Editorial Liquid Glass Capsule harmonized with lead artwork aura
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassSurface(
                            shape = heroShape,
                            strong = true,
                            tintStart = periodAccent.copy(alpha = 0.28f),
                            tintEnd = ObsidianBase.copy(alpha = 0.82f),
                        )
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = headerLabel.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.W800,
                                letterSpacing = 1.2.sp,
                                color = periodAccent,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(periodAccent.copy(alpha = 0.18f))
                                    .padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = grouped(shownMinutes),
                                    style = MaterialTheme.typography.displayLarge.copy(
                                        fontSize = 56.sp,
                                        lineHeight = 58.sp,
                                        letterSpacing = (-1.6).sp,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                )
                                Text(
                                    text = stringResource(R.string.minutes),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.W700,
                                    color = Color.White.copy(alpha = 0.68f),
                                    modifier = Modifier.padding(bottom = 5.dp),
                                )
                            }
                            Text(
                                text = durationEquivalent
                                    ?: stringResource(R.string.replay_annual_unique_songs, annual.uniqueSongs),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.76f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        if (leadArtworkUrl != null) {
                            AsyncImage(
                                model = leadArtworkUrl.artworkAt(ROW_ART_PX),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(16.dp)),
                            )
                        }
                    }

                    // 4-block Liquid Glass listening pulse bars
                    MonthlyPulseBars(summary = summary, reveal = reveal.value, accent = periodAccent)

                    HeroActionButtons(
                        primaryText = stringResource(R.string.rewind_open_story),
                        primaryBg = periodAccent,
                        primaryBorder = Color.Transparent,
                        primaryTextColor = ObsidianBase,
                        ctaScale = ctaScale,
                        ctaInteraction = ctaInteraction,
                        onOpenStory = onOpenStory,
                        onShare = onShare,
                    )
                }
            }

            ReplayPeriod.ALL_TIME -> {
                // TODO EL TIEMPO: Obsidian & Warm Gold Hall of Fame Plaque
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassSurface(
                            shape = heroShape,
                            strong = true,
                            tintStart = AmberDeep.copy(alpha = 0.24f),
                            tintEnd = ReplayHubTokens.SURFACE.copy(alpha = 0.82f),
                            borderTop = GoldGlass.copy(alpha = 0.48f),
                            borderBottom = Color.White.copy(alpha = 0.08f),
                        )
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = headerLabel.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.W800,
                            letterSpacing = 1.2.sp,
                            color = GoldGlass,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(GoldGlass.copy(alpha = 0.20f))
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                        if (!memberSince.isNullOrBlank()) {
                            Text(
                                text = memberSince,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.W700,
                                color = GoldGlass.copy(alpha = 0.80f),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (leadArtworkUrl != null) {
                            AsyncImage(
                                model = leadArtworkUrl.artworkAt(ROW_ART_PX),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.replay_brand_title),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.W900,
                                color = Color.White,
                            )
                            if (!durationEquivalent.isNullOrBlank()) {
                                Text(
                                    text = durationEquivalent,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = GoldGlass.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // 3-Column Legacy Archive Counters
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LegacyCounterTile(
                            value = grouped(shownMinutes),
                            label = stringResource(R.string.minutes),
                            highlight = true,
                            modifier = Modifier.weight(1f),
                        )
                        LegacyCounterTile(
                            value = grouped(summary.distinctArtists.toLong()),
                            label = stringResource(R.string.artists),
                            highlight = false,
                            modifier = Modifier.weight(1f),
                        )
                        LegacyCounterTile(
                            value = grouped(summary.distinctSongs.toLong()),
                            label = stringResource(R.string.songs),
                            highlight = false,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    HeroActionButtons(
                        primaryText = stringResource(R.string.rewind_open_story),
                        primaryBg = AmberDeep.copy(alpha = 0.34f),
                        primaryBorder = GoldGlass.copy(alpha = 0.50f),
                        primaryTextColor = ReplayHubTokens.TEXT_PRIMARY,
                        ctaScale = ctaScale,
                        ctaInteraction = ctaInteraction,
                        onOpenStory = onOpenStory,
                        onShare = onShare,
                    )
                }
            }

            else -> {
                // ANUAL: Apple Music Replay Magazine Showcase with 2 floating artworks & aura tint
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassSurface(
                            shape = heroShape,
                            strong = true,
                            tintStart = periodAccent.copy(alpha = 0.30f),
                            tintEnd = secondaryAccent.copy(alpha = 0.14f).compositeOver(ObsidianBase.copy(alpha = 0.84f)),
                        )
                        .padding(18.dp),
                ) {
                    // Dual overlapping tilted artworks top-right
                    Row(
                        modifier = Modifier.align(Alignment.TopEnd),
                        horizontalArrangement = Arrangement.spacedBy((-18).dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (secondArtworkUrl != null) {
                            AsyncImage(
                                model = secondArtworkUrl.artworkAt(ROW_ART_PX),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(58.dp)
                                    .graphicsLayer { rotationZ = -6f }
                                    .clip(RoundedCornerShape(14.dp)),
                            )
                        }
                        if (leadArtworkUrl != null) {
                            AsyncImage(
                                model = leadArtworkUrl.artworkAt(ROW_ART_PX),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .graphicsLayer { rotationZ = 4f }
                                    .clip(RoundedCornerShape(16.dp)),
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = headerLabel.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.W800,
                            letterSpacing = 1.2.sp,
                            color = Color.White,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.35f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )

                        Spacer(Modifier.height(10.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = durationEquivalent
                                    ?: stringResource(R.string.replay_annual_unique_songs, annual.uniqueSongs),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.W600,
                                color = Color.White.copy(alpha = 0.82f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = grouped(shownMinutes),
                                    style = MaterialTheme.typography.displayLarge.copy(
                                        fontSize = 56.sp,
                                        lineHeight = 58.sp,
                                        letterSpacing = (-1.6).sp,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                )
                                Text(
                                    text = stringResource(R.string.minutes),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.W700,
                                    color = Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.padding(bottom = 5.dp),
                                )
                            }
                        }

                        HeroActionButtons(
                            primaryText = stringResource(R.string.rewind_open_story),
                            primaryBg = periodAccent,
                            primaryBorder = Color.Transparent,
                            primaryTextColor = ObsidianBase,
                            ctaScale = ctaScale,
                            ctaInteraction = ctaInteraction,
                            onOpenStory = onOpenStory,
                            onShare = onShare,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthlyPulseBars(summary: ReplaySummary, reveal: Float, accent: Color) {
    val context = LocalContext.current
    val buckets = remember(summary, context) {
        val raw = summary.hourOfDay.chunked(6).mapIndexed { idx, chunk ->
            val label = when (idx) {
                0 -> context.getString(R.string.replay_hub_hour_00)
                1 -> context.getString(R.string.replay_hub_hour_06)
                2 -> context.getString(R.string.replay_hub_hour_12)
                else -> context.getString(R.string.replay_hub_hour_18)
            }
            label to chunk.sum().toFloat()
        }
        val maxVal = raw.maxOfOrNull { it.second }?.coerceAtLeast(1f) ?: 1f
        raw.map { (lbl, v) -> lbl to (v / maxVal).coerceIn(0.22f, 1f) }
    }
    val peakFrac = buckets.maxOfOrNull { it.second } ?: 1f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.28f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        buckets.forEach { (lbl, frac) ->
            val isPeak = frac >= peakFrac - 0.01f
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight((frac * reveal).coerceIn(0.18f, 1f))
                            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                            .background(
                                if (isPeak) {
                                    Brush.verticalGradient(listOf(accent, accent.copy(alpha = 0.65f)))
                                } else {
                                    Brush.verticalGradient(
                                        listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.12f)),
                                    )
                                },
                            ),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = lbl,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                    fontWeight = FontWeight.W700,
                    color = if (isPeak) accent else Color.White.copy(alpha = 0.65f),
                )
            }
        }
    }
}

@Composable
private fun LegacyCounterTile(
    value: String,
    label: String,
    highlight: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (highlight) GoldGlass.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.34f))
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.W900,
            color = if (highlight) GoldGlass else ReplayHubTokens.TEXT_PRIMARY,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
            letterSpacing = 0.8.sp,
            color = Color.White.copy(alpha = 0.60f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HeroActionButtons(
    primaryText: String,
    primaryBg: Color,
    @Suppress("UNUSED_PARAMETER") primaryBorder: Color,
    primaryTextColor: Color,
    ctaScale: Float,
    ctaInteraction: MutableInteractionSource,
    onOpenStory: () -> Unit,
    onShare: () -> Unit,
) {
    val haptics = rememberHaptics()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .graphicsLayer {
                    scaleX = ctaScale
                    scaleY = ctaScale
                }
                .clip(CircleShape)
                .background(primaryBg)
                .clickable(
                    interactionSource = ctaInteraction,
                    indication = null,
                    onClick = {
                        haptics.play(Haptic.ChapterDrop)
                        onOpenStory()
                    },
                )
                .padding(horizontal = 16.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = primaryTextColor,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = primaryText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.W800,
                color = primaryTextColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
                .clickable {
                    haptics.play(Haptic.Select)
                    onShare()
                }
                .padding(horizontal = 14.dp, vertical = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.IosShare,
                contentDescription = stringResource(R.string.share_my_replay),
                tint = Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

// ── Horizontal Milestones Strip ─────────────────────────────────────────────

@Composable
private fun MilestonesSection(
    summary: ReplaySummary,
    periodAccent: Color,
    onMilestoneClick: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val streak = summary.annual?.longestStreak ?: 0
    val minutesTitle = stringResource(R.string.minutes_listened)
    val playsTitle = stringResource(R.string.replay_stat_plays)
    val streakTitle = stringResource(R.string.replay_active_streak)
    val streakSubtitle = stringResource(R.string.rewind_days, grouped(streak.toLong()))
    val artistsTitle = stringResource(R.string.artists)
    val milestones = remember(
        summary,
        periodAccent,
        minutesTitle,
        playsTitle,
        streakTitle,
        streakSubtitle,
        artistsTitle,
    ) {
        buildList {
            val minTarget = when {
                summary.minutes >= 10_000L -> 25_000L
                summary.minutes >= 1_000L -> 5_000L
                else -> 500L
            }
            add(
                ReplayMilestoneUi(
                    id = "minutes",
                    badge = formatMinutesMilestoneBadge(context, summary.minutes),
                    title = minutesTitle,
                    subtitle = formatListening(context, summary.totalMs),
                    progress = (summary.minutes.toFloat() / minTarget.toFloat()).coerceIn(0.18f, 1f),
                    color = periodAccent,
                ),
            )
            add(
                ReplayMilestoneUi(
                    id = "plays",
                    badge = grouped(summary.totalPlays.toLong()),
                    title = playsTitle,
                    subtitle = context.replayCount(summary.distinctSongs, R.plurals.replay_song_count),
                    progress = (summary.totalPlays / 100f).coerceIn(0.22f, 1f),
                    color = ReplayHubTokens.ACCENT,
                ),
            )
            if (streak > 1) {
                add(
                    ReplayMilestoneUi(
                        id = "streak",
                        badge = context.getString(R.string.replay_hub_streak_short, streak),
                        title = streakTitle,
                        subtitle = streakSubtitle,
                        progress = (streak / 30f).coerceIn(0.25f, 1f),
                        color = EmeraldGlass,
                    ),
                )
            }
            add(
                ReplayMilestoneUi(
                    id = "artists",
                    badge = grouped(summary.distinctArtists.toLong()),
                    title = artistsTitle,
                    subtitle = context.replayCount(summary.distinctArtists, R.plurals.replay_artist_count),
                    progress = (summary.distinctArtists / 50f).coerceIn(0.24f, 1f),
                    color = GoldGlass,
                ),
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.rewind_year_highlights),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.W800,
            color = Color.White,
            modifier = Modifier.padding(horizontal = PAGE_GUTTER + 4.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER + 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(milestones, key = { it.id }) { m ->
                Column(
                    modifier = Modifier
                        .width(152.dp)
                        .liquidGlassSurface(RoundedCornerShape(20.dp), strong = false)
                        .clickable {
                            haptics.play(Haptic.Select)
                            onMilestoneClick()
                        }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = m.badge,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                            fontWeight = FontWeight.W900,
                            color = ObsidianBase,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(m.color)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                        Text(
                            text = "${(m.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.W700,
                            color = Color.White.copy(alpha = 0.60f),
                        )
                    }
                    Text(
                        text = m.title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.W800,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = m.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(m.progress)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(m.color),
                        )
                    }
                }
            }
        }
    }
}

// ── Tabbed Favorites + Hall of Fame Podium ──────────────────────────────────

@Composable
private fun FavoritesLiquidSection(
    period: ReplayPeriod,
    summary: ReplaySummary,
    selectedTab: ReplayChartTab,
    periodAccent: Color,
    onSelectTab: (ReplayChartTab) -> Unit,
    onTapSong: (Int) -> Unit,
    onTapArtist: (Int) -> Unit,
    onTapAlbum: (Int) -> Unit,
) {
    val haptics = rememberHaptics()
    val rows = remember(summary, selectedTab) {
        when (selectedTab) {
            ReplayChartTab.SONGS -> summary.songRows(CHART_LENGTH)
            ReplayChartTab.ARTISTS -> summary.artistRows(CHART_LENGTH)
            ReplayChartTab.ALBUMS -> summary.albumRows(CHART_LENGTH)
        }
    }
    val circular = selectedTab == ReplayChartTab.ARTISTS
    val onRowTap: (Int) -> Unit = { idx ->
        when (selectedTab) {
            ReplayChartTab.SONGS -> onTapSong(idx)
            ReplayChartTab.ARTISTS -> onTapArtist(idx)
            ReplayChartTab.ALBUMS -> onTapAlbum(idx)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = when (selectedTab) {
                    ReplayChartTab.SONGS -> stringResource(R.string.top_songs)
                    ReplayChartTab.ARTISTS -> stringResource(R.string.top_artists)
                    ReplayChartTab.ALBUMS -> stringResource(R.string.top_albums)
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.W800,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(ReplayHubTokens.SURFACE.copy(alpha = 0.72f))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                listOf(
                    ReplayChartTab.SONGS to stringResource(R.string.songs),
                    ReplayChartTab.ARTISTS to stringResource(R.string.artists),
                    ReplayChartTab.ALBUMS to stringResource(R.string.albums),
                ).forEach { (tab, label) ->
                    val active = tab == selectedTab
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                        fontWeight = FontWeight.W800,
                        color = if (active) ObsidianBase else ReplayHubTokens.TEXT_PRIMARY.copy(alpha = 0.68f),
                        maxLines = 1,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) Color.White else Color.Transparent)
                            .clickable {
                                if (!active) haptics.play(Haptic.SnapDetent)
                                onSelectTab(tab)
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                    )
                }
            }
        }

        // Hall of Fame Podium Shelf (#2 / #1 / #3) for All-Time
        if (period == ReplayPeriod.ALL_TIME && rows.size >= 3) {
            val podiumOrder = listOf(rows[1], rows[0], rows[2])
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                podiumOrder.forEach { item ->
                    val isCrown = item.rank == 1
                    val shape = RoundedCornerShape(18.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .liquidGlassSurface(
                                shape = shape,
                                strong = isCrown,
                                tintStart = if (isCrown) GoldGlass.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.10f),
                                tintEnd = Color.White.copy(alpha = 0.04f),
                                borderTop = if (isCrown) GoldGlass.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.16f),
                            )
                            .clickable {
                                haptics.play(Haptic.Tap)
                                onRowTap(item.rank - 1)
                            }
                            .padding(horizontal = 8.dp, vertical = if (isCrown) 14.dp else 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "#${item.rank}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.W900,
                            color = if (isCrown) GoldGlass else Color.White.copy(alpha = 0.65f),
                        )
                        val artShape = if (circular) CircleShape else RoundedCornerShape(12.dp)
                        val artSize = if (isCrown) 56.dp else 44.dp
                        if (item.artworkUrl != null) {
                            AsyncImage(
                                model = item.artworkUrl.artworkAt(ROW_ART_PX),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(artSize)
                                    .clip(artShape),
                            )
                        } else {
                            InitialTile(item.title, artSize, artShape)
                        }
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.W800,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = formatListening(LocalContext.current, item.ms),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                            color = Color.White.copy(alpha = 0.62f),
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // #1 Crimson-Tinted Liquid Glass Hero Row + Borderless Hairline List (#2+)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            rows.forEachIndexed { idx, row ->
                LiquidChartRow(
                    row = row,
                    circular = circular,
                    accent = periodAccent,
                    onClick = { onRowTap(row.rank - 1) },
                )
                if (idx >= 1 && idx < rows.lastIndex) {
                    CompactHairlineDivider(startInset = 88.dp)
                }
            }
        }
    }
}

@Composable
private fun LiquidChartRow(
    row: ReplayRow,
    circular: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val artShape = if (circular) CircleShape else RoundedCornerShape(12.dp)
    val rowShape = RoundedCornerShape(18.dp)
    val isFirst = row.rank == 1

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isFirst) {
                    Modifier.liquidGlassSurface(
                        shape = rowShape,
                        strong = true,
                        tintStart = accent.copy(alpha = 0.22f),
                        tintEnd = ReplayHubTokens.SURFACE.copy(alpha = 0.56f),
                    )
                } else {
                    Modifier.clip(RoundedCornerShape(14.dp))
                },
            )
            .clickable {
                haptics.play(Haptic.Tap)
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "#${row.rank}",
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.W900,
            color = if (isFirst) accent else Color.White.copy(alpha = 0.58f),
            textAlign = TextAlign.Center,
            modifier = Modifier.width(26.dp),
        )
        Spacer(Modifier.width(6.dp))
        if (row.artworkUrl != null) {
            AsyncImage(
                model = row.artworkUrl.artworkAt(ROW_ART_PX),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(46.dp)
                    .clip(artShape),
            )
        } else {
            InitialTile(row.title, 46.dp, artShape)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.W800,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOfNotNull(row.subtitle, formatListening(context, row.ms)).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.64f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (row.plays > 0) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = grouped(row.plays.toLong()),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.W800,
                color = Color.White.copy(alpha = 0.88f),
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.10f))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            )
        }
    }
}

// ── Bento Audio Profile ─────────────────────────────────────────────────────

@Composable
private fun SoundProfileBento(
    summary: ReplaySummary,
    annual: AnnualReplayHighlights,
    durationEquivalent: String?,
    periodAccent: Color,
    onOpenSummary: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val tileShape = RoundedCornerShape(20.dp)
    val personalityText = annual.personality?.let { personality ->
        val res = when (personality) {
            AnnualListeningPersonality.NIGHT_OWL -> R.string.replay_personality_night
            AnnualListeningPersonality.EARLY_BIRD -> R.string.replay_personality_early
            AnnualListeningPersonality.GOLDEN_HOUR -> R.string.replay_personality_evening
            AnnualListeningPersonality.DAYTIME -> R.string.replay_personality_day
            AnnualListeningPersonality.ALL_DAY -> R.string.replay_personality_all
        }
        stringResource(res)
    } ?: stringResource(R.string.listening_shape)

    val streakDays = summary.annual?.longestStreak ?: 0

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.listening_shape),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.W800,
            color = Color.White,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .liquidGlassSurface(tileShape, strong = false)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.replay_annual_personality).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                    letterSpacing = 0.9.sp,
                    color = Color.White.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = personalityText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.W800,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                summary.peakHour?.let { hour ->
                    Text(
                        text = formatHour(context, hour),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.W700,
                        color = periodAccent,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .liquidGlassSurface(tileShape, strong = false)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = (if (streakDays > 1) stringResource(R.string.replay_active_streak) else stringResource(R.string.replay_stat_plays)).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                    letterSpacing = 0.9.sp,
                    color = Color.White.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (streakDays > 1) {
                        stringResource(R.string.rewind_days, grouped(streakDays.toLong()))
                    } else {
                        grouped(summary.totalPlays.toLong())
                    },
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.W900,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.replay_hub_local_badge),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.W700,
                    color = EmeraldGlass,
                )
            }
        }

        // Full-width bottom Bento card with direct Story Summary CTA
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassSurface(tileShape, strong = false)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.minutes_listened).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                    letterSpacing = 0.9.sp,
                    color = Color.White.copy(alpha = 0.55f),
                )
                Text(
                    text = durationEquivalent ?: formatListening(context, summary.totalMs),
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.W800,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.replay2_summary),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.W800,
                color = ObsidianBase,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(periodAccent)
                    .clickable {
                        haptics.play(Haptic.Select)
                        onOpenSummary()
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun EmptyReplay(period: ReplayPeriod) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 36.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = AurelisIcons.Clock,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.45f),
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.not_enough_listening),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.W800,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = when (period) {
                ReplayPeriod.THIS_WEEK -> stringResource(R.string.not_enough_this_week)
                ReplayPeriod.THIS_MONTH -> stringResource(R.string.not_enough_this_month)
                else -> stringResource(R.string.replay_empty_description)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.65f),
            textAlign = TextAlign.Center,
        )
    }
}

// ── Retained internal API for external callers (Home / Library) ─────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReplayCardRow(
    cards: List<ReplayHeroCard>,
    holder: String,
    memberSince: String?,
    onCardClick: (ReplayStoryPage) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = PAGE_GUTTER + 4.dp),
) {
    val rowState = rememberLazyListState()
    val haptics = rememberHaptics()
    LaunchedEffect(rowState) {
        snapshotFlow { rowState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .drop(1)
            .collect { haptics.play(Haptic.SnapDetent) }
    }
    LazyRow(
        modifier = modifier,
        state = rowState,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        flingBehavior = rememberSnapFlingBehavior(lazyListState = rowState),
    ) {
        items(cards, key = { it.label }) { card ->
            val cardOffset by remember(rowState, card.label) {
                derivedStateOf {
                    val layout = rowState.layoutInfo
                    val item = layout.visibleItemsInfo.firstOrNull { it.key == card.label }
                    if (item == null || layout.viewportSize.width <= 0) {
                        0f
                    } else {
                        val viewportCenter = layout.viewportStartOffset + layout.viewportSize.width / 2f
                        val itemCenter = item.offset + item.size / 2f
                        ((itemCenter - viewportCenter) / layout.viewportSize.width.toFloat()).coerceIn(-1f, 1f)
                    }
                }
            }
            ReplayCreditCard(
                label = card.label,
                value = card.value,
                detail = card.detail,
                artworkUrl = card.artworkUrl,
                holder = holder,
                memberSince = memberSince,
                onClick = { onCardClick(card.page) },
                modifier = Modifier
                    .width(300.dp)
                    .graphicsLayer {
                        val absOff = cardOffset.absoluteValue
                        val scale = 1f - absOff * 0.045f
                        scaleX = scale
                        scaleY = scale
                        rotationY = cardOffset * -4.2f
                        cameraDistance = 16f * density
                        alpha = 1f - absOff * 0.14f
                    },
            )
        }
    }
}

private const val CHART_LENGTH = 5
