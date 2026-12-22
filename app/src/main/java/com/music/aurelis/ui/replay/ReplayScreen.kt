// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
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
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.haptics.rememberHaptics
import com.music.aurelis.ui.player.MeshGradientBackground
import com.music.aurelis.ui.player.rememberArtworkColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import java.time.LocalDate
import kotlin.math.absoluteValue

private val GoldGlass = Color(ReplayDesign.GOLD_GLASS)

private enum class ReplayChartTab { SONGS, ARTISTS, ALBUMS }

private data class HubFactCard(
    val id: String,
    val label: String,
    val value: String,
    val detail: String?,
)

private data class HubHeroCover(
    val url: String,
    val title: String,
)

/**
 * Ensures an artwork-extracted Compose color achieves crisp legibility against pure black
 * so the Replay Hub shares the same vibrant accent language as the stories.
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

/**
 * Aurelis Replay Hub — Apple Music Replay inspired overview with Month / Year / All-Time
 * selector, flat dark surfaces, expandable charts, genres, 24-hour rhythm, and monthly activity.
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
    onBackToHome: () -> Unit = {},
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
    val tabKey = summaryKeyFor(state.period, state.selectedMonth, state.selectedYear)
    val summaryCache = remember { mutableStateMapOf<ReplaySummaryKey, ReplaySummary>() }
    if (summary != null) {
        summaryCache[tabKey] = summary
    }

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
        else -> ReplayHubTokens.ACCENT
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
            .background(ReplayHubTokens.BACKGROUND),
    ) {
        // Soft artwork aura retained at low opacity under a single top-down accent wash
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 0.20f },
        ) {
            MeshGradientBackground(
                palette = palette,
                trackKey = activeArtworkUrl ?: leadArtwork,
                animated = animatorsEnabled,
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to periodAccent.copy(alpha = 0.24f),
                        0.42f to ReplayHubTokens.BACKGROUND,
                        1.0f to ReplayHubTokens.BACKGROUND,
                    ),
                ),
        )

        val hasHostTopPadding = contentPadding.calculateTopPadding() > 0.dp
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
                    hasHostTopPadding = hasHostTopPadding,
                    onPeriodChange = onPeriodChange,
                    onShare = onShare,
                )
            }

            item("hub-body") {
                AnimatedContent(
                    targetState = tabKey,
                    transitionSpec = {
                        if (!animatorsEnabled) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            val fromIdx = CORE_REPLAY_PERIODS.indexOf(initialState.period)
                            val toIdx = CORE_REPLAY_PERIODS.indexOf(targetState.period)
                            val fromYear = initialState.year
                            val toYear = targetState.year
                            val fromMonth = initialState.month
                            val toMonth = targetState.month
                            val forward = when {
                                fromIdx != toIdx -> toIdx > fromIdx
                                fromYear != null && toYear != null -> toYear >= fromYear
                                fromMonth != null && toMonth != null -> toMonth >= fromMonth
                                else -> true
                            }
                            val dir = if (forward) 1 else -1
                            (fadeIn(tween(ReplayMotionMath.STANDARD_MS)) +
                                slideInHorizontally(tween(ReplayMotionMath.STANDARD_MS)) { it / 6 * dir }) togetherWith
                                (fadeOut(tween(ReplayMotionMath.STANDARD_MS)) +
                                    slideOutHorizontally(tween(ReplayMotionMath.STANDARD_MS)) { -it / 6 * dir })
                        }
                    },
                    label = "replayHubTabTransition",
                ) { activeKey ->
                    val activeSummary = if (activeKey == tabKey) summary else summaryCache[activeKey]
                    when {
                        state.loading && activeSummary == null -> Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 72.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = ReplayHubTokens.ACCENT)
                        }

                        activeSummary == null || !activeSummary.hasEnoughSongsForReplay() -> EmptyReplay(
                            period = activeKey.period.normalizeForReplay(),
                            selectedYear = activeKey.year ?: state.selectedYear,
                            currentSongs = activeSummary?.distinctSongs ?: 0,
                            onBackToHome = onBackToHome,
                        )

                        else -> {
                            val periodHeader = activeSummary.localizedLabel(context)
                            val annual = activeSummary.periodHighlights(periodLabel = periodHeader)
                            val durationEquivalent = formatDurationEquivalentFromMinutes(context, activeSummary.minutes)
                            val periodSeenKey = "${activeKey.period.name}:$periodHeader"

                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(20.dp),
                            ) {
                                PeriodHeroCard(
                                    period = activeKey.period,
                                    headerLabel = periodHeader,
                                    summary = activeSummary,
                                    annual = annual,
                                    durationEquivalent = durationEquivalent,
                                    memberSince = state.memberSince,
                                    leadArtworkUrl = activeSummary.songs.firstOrNull()?.song?.thumbnailUrl
                                        ?: activeSummary.artists.firstOrNull()?.artworkUrl
                                        ?: activeSummary.albums.firstOrNull()?.artworkUrl,
                                    secondArtworkUrl = secondArtwork,
                                    periodAccent = periodAccent,
                                    secondaryAccent = secondaryAccent,
                                    motionEnabled = animatorsEnabled,
                                    alreadySeen = seenPeriods[periodSeenKey] == true,
                                    onRevealFinished = { seenPeriods[periodSeenKey] = true },
                                    onOpenStory = { onOpenStory(ReplayStoryPage.INTRO) },
                                    onShare = onShare,
                                )

                                MilestonesSection(
                                    period = activeKey.period.normalizeForReplay(),
                                    summary = activeSummary,
                                    periodAccent = periodAccent,
                                    onMilestoneClick = onShare,
                                )

                                FavoritesLiquidSection(
                                    period = activeKey.period,
                                    summary = activeSummary,
                                    selectedTab = selectedTab,
                                    periodAccent = periodAccent,
                                    onSelectTab = { selectedTab = it },
                                    onTapSong = { index ->
                                        activeSummary.songs.getOrNull(index)?.let { entry ->
                                            activeArtworkUrl = entry.song.thumbnailUrl ?: activeArtworkUrl
                                            onPlaySong(entry.song)
                                        }
                                    },
                                    onTapArtist = { index ->
                                        val artist = activeSummary.artists.getOrNull(index) ?: return@FavoritesLiquidSection
                                        activeArtworkUrl = artist.artworkUrl ?: activeArtworkUrl
                                        onOpenArtist(artist.browseId, artist.title)
                                    },
                                    onTapAlbum = { index ->
                                        val album = activeSummary.albums.getOrNull(index) ?: return@FavoritesLiquidSection
                                        activeArtworkUrl = album.artworkUrl ?: activeArtworkUrl
                                        onOpenAlbum(album.browseId, album.title, album.subtitle, album.artworkUrl)
                                    },
                                )

                                SoundProfileBento(
                                    summary = activeSummary,
                                    annual = annual,
                                    durationEquivalent = durationEquivalent,
                                    periodAccent = periodAccent,
                                    onOpenSummary = { onOpenStory(ReplayStoryPage.SUMMARY) },
                                )

                                HubGenresSection(summary = activeSummary)

                                HubClockSection(summary = activeSummary)

                                HubMonthsSection(
                                    period = activeKey.period,
                                    summary = activeSummary,
                                )

                                Spacer(Modifier.height(12.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── Flat Surface Helper (signature preserved) ───────────────────────────────

@Composable
private fun Modifier.liquidGlassSurface(
    shape: RoundedCornerShape,
    @Suppress("UNUSED_PARAMETER") strong: Boolean = false,
    @Suppress("UNUSED_PARAMETER") tintStart: Color = ReplayHubTokens.SURFACE,
    @Suppress("UNUSED_PARAMETER") tintEnd: Color = ReplayHubTokens.SURFACE,
    @Suppress("UNUSED_PARAMETER") borderTop: Color = Color.Transparent,
    @Suppress("UNUSED_PARAMETER") borderBottom: Color = Color.Transparent,
): Modifier = this
    .clip(shape)
    .background(ReplayHubTokens.SURFACE)

// ── Header & Period Selector ────────────────────────────────────────────────

@Composable
private fun LiquidGlassHeader(
    state: ReplayState,
    periodAccent: Color,
    hasHostTopPadding: Boolean,
    onPeriodChange: (ReplayPeriod) -> Unit,
    onShare: () -> Unit,
) {
    val haptics = rememberHaptics()
    val headerTitle = if (state.period == ReplayPeriod.THIS_YEAR) {
        val yr = state.summary?.targetYear ?: LocalDate.now().year
        stringResource(R.string.replay_hub_title_year, yr % 100)
    } else {
        stringResource(R.string.replay_hub_title_plain)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (!hasHostTopPadding) Modifier.statusBarsPadding() else Modifier)
            .padding(horizontal = PAGE_GUTTER + 4.dp)
            .padding(top = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.replay_v2_local_badge).uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                        fontWeight = FontWeight.W700,
                        letterSpacing = 0.6.sp,
                    ),
                    color = periodAccent,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(ReplayHubTokens.SURFACE_2)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontSize = 34.sp,
                        lineHeight = 40.sp,
                        letterSpacing = (-0.4).sp,
                        fontWeight = FontWeight.W700,
                    ),
                    color = ReplayHubTokens.TEXT_PRIMARY,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(ReplayHubTokens.SURFACE_2)
                    .clickable {
                        haptics.play(Haptic.Select)
                        onShare()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.IosShare,
                    contentDescription = stringResource(R.string.share_my_replay),
                    tint = ReplayHubTokens.TEXT_PRIMARY,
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
    val configuration = LocalConfiguration.current
    val compactTabs = configuration.screenWidthDp < 360 || configuration.fontScale >= 1.35f
    val haptics = rememberHaptics()
    val pickerShape = RoundedCornerShape(ReplayHubTokens.RADIUS_MD)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(pickerShape)
            .background(ReplayHubTokens.SURFACE)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        CORE_REPLAY_PERIODS.forEach { period ->
            val active = period == selected
            val background by animateColorAsState(
                targetValue = if (active) ReplayHubTokens.SURFACE_2 else Color.Transparent,
                animationSpec = tween(180),
                label = "periodChip",
            )
            Text(
                text = period.localizedTab(context, compact = compactTabs),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.W700 else FontWeight.W500,
                ),
                color = if (active) ReplayHubTokens.TEXT_PRIMARY else ReplayHubTokens.TEXT_SECONDARY,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_SM))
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
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                fontWeight = if (active) FontWeight.W700 else FontWeight.W500,
                color = if (active) ReplayHubTokens.TEXT_PRIMARY else ReplayHubTokens.TEXT_SECONDARY,
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (active) accent else ReplayHubTokens.SURFACE)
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
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                fontWeight = if (active) FontWeight.W700 else FontWeight.W500,
                color = if (active) ReplayHubTokens.TEXT_PRIMARY else ReplayHubTokens.TEXT_SECONDARY,
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (active) accent else ReplayHubTokens.SURFACE)
                    .clickable {
                        if (!active) haptics.play(Haptic.SnapDetent)
                        onSelect(year)
                    }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

// ── 3 Distinct Period Hero Designs (Capsule / Plaque / Magazine Mosaic) ─────

@Composable
private fun PeriodHeroCard(
    period: ReplayPeriod,
    headerLabel: String,
    summary: ReplaySummary,
    annual: AnnualReplayHighlights,
    durationEquivalent: String?,
    memberSince: String?,
    leadArtworkUrl: String?,
    @Suppress("UNUSED_PARAMETER") secondArtworkUrl: String?,
    periodAccent: Color,
    @Suppress("UNUSED_PARAMETER") secondaryAccent: Color,
    motionEnabled: Boolean,
    alreadySeen: Boolean = false,
    onRevealFinished: () -> Unit = {},
    onOpenStory: () -> Unit,
    onShare: () -> Unit,
) {
    val context = LocalContext.current
    val storyCta = remember(summary, context) { summary.heroStoryCta(context) }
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

    val heroCovers = remember(summary, leadArtworkUrl) {
        buildList {
            summary.songs.forEach { entry ->
                entry.song.thumbnailUrl?.let { add(HubHeroCover(it, entry.song.title)) }
            }
            summary.albums.forEach { entry ->
                entry.artworkUrl?.let { add(HubHeroCover(it, entry.title)) }
            }
            summary.artists.forEach { entry ->
                entry.artworkUrl?.let { add(HubHeroCover(it, entry.title)) }
            }
        }.distinctBy { it.url }.take(4)
    }

    val shownMinutes = scaled(annual.minutes, reveal.value)
    val heroShape = RoundedCornerShape(ReplayHubTokens.RADIUS_XL)
    val scrimBrush = Brush.verticalGradient(
        0.0f to ReplayHubTokens.BACKGROUND.copy(alpha = 0.28f),
        0.45f to ReplayHubTokens.BACKGROUND.copy(alpha = 0.72f),
        1.0f to ReplayHubTokens.BACKGROUND.copy(alpha = 0.94f),
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp)
            .graphicsLayer { alpha = if (motionEnabled) 0.25f + 0.75f * reveal.value else 1f },
    ) {
        when (period) {
            ReplayPeriod.THIS_MONTH -> {
                // MENSUAL: Full-bleed cover capsule with dark scrim
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(heroShape)
                        .background(periodAccent),
                ) {
                    val cover = heroCovers.firstOrNull()
                    if (cover != null) {
                        AsyncImage(
                            model = cover.url.artworkAt(ROW_ART_PX),
                            contentDescription = cover.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(scrimBrush),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = headerLabel.uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                                fontWeight = FontWeight.W700,
                                letterSpacing = 1.0.sp,
                            ),
                            color = ReplayHubTokens.TEXT_PRIMARY,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(ReplayHubTokens.BACKGROUND.copy(alpha = 0.45f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                        Spacer(Modifier.height(36.dp))
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = grouped(shownMinutes),
                                style = MaterialTheme.typography.displayLarge.copy(
                                    fontSize = 56.sp,
                                    lineHeight = 58.sp,
                                    letterSpacing = (-1.6).sp,
                                    fontFeatureSettings = "tnum",
                                ),
                                fontWeight = FontWeight.ExtraBold,
                                color = ReplayHubTokens.TEXT_PRIMARY,
                            )
                            Text(
                                text = stringResource(R.string.minutes),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.W600,
                                color = ReplayHubTokens.TEXT_PRIMARY.copy(alpha = 0.78f),
                                modifier = Modifier.padding(bottom = 6.dp),
                            )
                        }
                        Text(
                            text = durationEquivalent
                                ?: stringResource(R.string.replay_annual_unique_songs, annual.uniqueSongs),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ReplayHubTokens.TEXT_PRIMARY.copy(alpha = 0.80f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        HeroActionButtons(
                            primaryText = storyCta,
                            primaryBg = ReplayHubTokens.ACCENT,
                            primaryBorder = Color.Transparent,
                            primaryTextColor = ReplayHubTokens.TEXT_PRIMARY,
                            ctaScale = ctaScale,
                            ctaInteraction = ctaInteraction,
                            onOpenStory = onOpenStory,
                            onShare = onShare,
                        )
                    }
                }
            }

            ReplayPeriod.ALL_TIME -> {
                // TODO EL TIEMPO: Full-bleed cover Hall of Fame plaque with dark scrim
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(heroShape)
                        .background(periodAccent),
                ) {
                    val cover = heroCovers.firstOrNull()
                    if (cover != null) {
                        AsyncImage(
                            model = cover.url.artworkAt(ROW_ART_PX),
                            contentDescription = cover.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(scrimBrush),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = headerLabel.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                                    fontWeight = FontWeight.W700,
                                    letterSpacing = 1.0.sp,
                                ),
                                color = GoldGlass,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(ReplayHubTokens.BACKGROUND.copy(alpha = 0.50f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                            if (!memberSince.isNullOrBlank()) {
                                Text(
                                    text = memberSince,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                                        fontWeight = FontWeight.W600,
                                    ),
                                    color = ReplayHubTokens.TEXT_PRIMARY.copy(alpha = 0.80f),
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        if (!durationEquivalent.isNullOrBlank()) {
                            Text(
                                text = durationEquivalent,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.W600,
                                color = ReplayHubTokens.TEXT_PRIMARY.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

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
                            primaryText = storyCta,
                            primaryBg = ReplayHubTokens.ACCENT,
                            primaryBorder = Color.Transparent,
                            primaryTextColor = ReplayHubTokens.TEXT_PRIMARY,
                            ctaScale = ctaScale,
                            ctaInteraction = ctaInteraction,
                            onOpenStory = onOpenStory,
                            onShare = onShare,
                        )
                    }
                }
            }

            else -> {
                // ANUAL: Full-bleed 2×2 artwork mosaic with dark scrim
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(heroShape)
                        .background(periodAccent),
                ) {
                    if (heroCovers.isNotEmpty()) {
                        Column(modifier = Modifier.matchParentSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                            ) {
                                val c0 = heroCovers[0]
                                val c1 = heroCovers[1 % heroCovers.size]
                                AsyncImage(
                                    model = c0.url.artworkAt(ROW_ART_PX),
                                    contentDescription = c0.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize(),
                                )
                                AsyncImage(
                                    model = c1.url.artworkAt(ROW_ART_PX),
                                    contentDescription = c1.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize(),
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                            ) {
                                val c2 = heroCovers[2 % heroCovers.size]
                                val c3 = heroCovers[3 % heroCovers.size]
                                AsyncImage(
                                    model = c2.url.artworkAt(ROW_ART_PX),
                                    contentDescription = c2.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize(),
                                )
                                AsyncImage(
                                    model = c3.url.artworkAt(ROW_ART_PX),
                                    contentDescription = c3.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize(),
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(scrimBrush),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = headerLabel.uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                                fontWeight = FontWeight.W700,
                                letterSpacing = 1.0.sp,
                            ),
                            color = ReplayHubTokens.TEXT_PRIMARY,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(ReplayHubTokens.BACKGROUND.copy(alpha = 0.45f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )

                        Spacer(Modifier.height(52.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = durationEquivalent
                                    ?: stringResource(R.string.replay_annual_unique_songs, annual.uniqueSongs),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.W600,
                                color = ReplayHubTokens.TEXT_PRIMARY.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = grouped(shownMinutes),
                                    style = MaterialTheme.typography.displayLarge.copy(
                                        fontSize = 56.sp,
                                        lineHeight = 58.sp,
                                        letterSpacing = (-1.6).sp,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = ReplayHubTokens.TEXT_PRIMARY,
                                )
                                Text(
                                    text = stringResource(R.string.minutes),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.W600,
                                    color = ReplayHubTokens.TEXT_PRIMARY.copy(alpha = 0.78f),
                                    modifier = Modifier.padding(bottom = 6.dp),
                                )
                            }
                        }

                        HeroActionButtons(
                            primaryText = storyCta,
                            primaryBg = ReplayHubTokens.ACCENT,
                            primaryBorder = Color.Transparent,
                            primaryTextColor = ReplayHubTokens.TEXT_PRIMARY,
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
private fun LegacyCounterTile(
    value: String,
    label: String,
    highlight: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_MD))
            .background(ReplayHubTokens.BACKGROUND.copy(alpha = 0.45f))
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.W800,
            color = if (highlight) GoldGlass else ReplayHubTokens.TEXT_PRIMARY,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                letterSpacing = 0.5.sp,
            ),
            color = ReplayHubTokens.TEXT_SECONDARY,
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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = primaryTextColor,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = primaryText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.W700,
                color = primaryTextColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(ReplayHubTokens.SURFACE_2)
                .clickable {
                    haptics.play(Haptic.Select)
                    onShare()
                }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.IosShare,
                contentDescription = stringResource(R.string.share_my_replay),
                tint = ReplayHubTokens.TEXT_PRIMARY,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

// ── Consolidated Fact Cards Strip (flat, non-clickable) ─────────────────────

@Composable
private fun MilestonesSection(
    period: ReplayPeriod,
    summary: ReplaySummary,
    @Suppress("UNUSED_PARAMETER") periodAccent: Color,
    @Suppress("UNUSED_PARAMETER") onMilestoneClick: () -> Unit,
) {
    val context = LocalContext.current
    val annual = summary.annual
    val streak = annual?.longestStreak ?: 0
    val repeatCount = annual?.mostRepeatedCount ?: 0
    val loyalDays = annual?.loyalArtistDays ?: 0
    val streakLabel = stringResource(R.string.rewind_streak)
    val streakValue = if (streak > 0) {
        stringResource(R.string.rewind_days, grouped(streak.toLong()))
    } else {
        null
    }
    val busiestLabel = stringResource(R.string.replay_hub_busiest_day)
    val firstSongLabel = stringResource(R.string.rewind_first_song)
    val repeatLabel = stringResource(R.string.rewind_repeat)
    val repeatDetail = if (repeatCount > 0) {
        stringResource(R.string.replay_hub_repeat_plays, repeatCount)
    } else {
        null
    }
    val loyalLabel = stringResource(R.string.rewind_loyal_artist)
    val loyalDetail = if (loyalDays > 0) {
        stringResource(R.string.replay_hub_loyal_days, loyalDays)
    } else {
        null
    }
    val discoveredLabel = stringResource(R.string.rewind_discoveries)

    val cards = remember(
        summary,
        context,
        streakLabel,
        streakValue,
        busiestLabel,
        firstSongLabel,
        repeatLabel,
        repeatDetail,
        loyalLabel,
        loyalDetail,
        discoveredLabel,
    ) {
        buildList {
            if (streakValue != null) {
                add(
                    HubFactCard(
                        id = "streak",
                        label = streakLabel,
                        value = streakValue,
                        detail = null,
                    ),
                )
            }
            val busiestDay = summary.busiestDay?.takeIf { it.isNotBlank() }
            if (busiestDay != null && summary.busiestDayMs > 0L) {
                add(
                    HubFactCard(
                        id = "busiest",
                        label = busiestLabel,
                        value = formatDay(context, busiestDay),
                        detail = formatListening(context, summary.busiestDayMs),
                    ),
                )
            }
            val firstSong = annual?.firstSong?.takeIf { it.isNotBlank() }
            if (firstSong != null) {
                add(
                    HubFactCard(
                        id = "first-song",
                        label = firstSongLabel,
                        value = firstSong,
                        detail = null,
                    ),
                )
            }
            val mostRepeated = annual?.mostRepeatedSong?.takeIf { it.isNotBlank() }
            if (mostRepeated != null && repeatDetail != null) {
                add(
                    HubFactCard(
                        id = "repeat",
                        label = repeatLabel,
                        value = mostRepeated,
                        detail = repeatDetail,
                    ),
                )
            }
            val loyalArtist = annual?.loyalArtist?.takeIf { it.isNotBlank() }
            if (loyalArtist != null && loyalDetail != null) {
                add(
                    HubFactCard(
                        id = "loyal",
                        label = loyalLabel,
                        value = loyalArtist,
                        detail = loyalDetail,
                    ),
                )
            }
            val discovered = annual?.discoveredArtists ?: 0
            if (discovered > 0) {
                add(
                    HubFactCard(
                        id = "discovered",
                        label = discoveredLabel,
                        value = grouped(discovered.toLong()),
                        detail = null,
                    ),
                )
            }
        }
    }
    if (cards.isEmpty()) return

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = period.highlightsHeading(context),
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.W700,
            ),
            color = ReplayHubTokens.TEXT_PRIMARY,
            modifier = Modifier.padding(horizontal = PAGE_GUTTER + 4.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER + 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(cards, key = { it.id }) { card ->
                Column(
                    modifier = Modifier
                        .width(168.dp)
                        .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_LG))
                        .background(ReplayHubTokens.SURFACE)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = card.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                            fontWeight = FontWeight.W600,
                        ),
                        color = ReplayHubTokens.TEXT_SECONDARY,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = card.value,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 17.sp,
                            fontWeight = FontWeight.W700,
                            fontFeatureSettings = "tnum",
                        ),
                        color = ReplayHubTokens.TEXT_PRIMARY,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    card.detail?.let { detail ->
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 12.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = ReplayHubTokens.TEXT_SECONDARY,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

// ── Expandable Apple Music Style Charts ─────────────────────────────────────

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
    val context = LocalContext.current
    val haptics = rememberHaptics()
    var expanded by rememberSaveable(period, selectedTab) { mutableStateOf(false) }
    val totalAvailable = when (selectedTab) {
        ReplayChartTab.SONGS -> summary.songs.size
        ReplayChartTab.ARTISTS -> summary.artists.size
        ReplayChartTab.ALBUMS -> summary.albums.size
    }
    val limit = if (expanded) HUB_CHART_EXPANDED else HUB_CHART_COLLAPSED
    val rows = remember(summary, selectedTab, limit) {
        when (selectedTab) {
            ReplayChartTab.SONGS -> summary.songRows(limit)
            ReplayChartTab.ARTISTS -> summary.artistRows(limit)
            ReplayChartTab.ALBUMS -> summary.albumRows(limit)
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
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.W700,
                ),
                color = ReplayHubTokens.TEXT_PRIMARY,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(ReplayHubTokens.SURFACE)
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
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                            fontWeight = FontWeight.W700,
                        ),
                        color = if (active) ReplayHubTokens.TEXT_PRIMARY else ReplayHubTokens.TEXT_SECONDARY,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) ReplayHubTokens.SURFACE_2 else Color.Transparent)
                            .clickable {
                                if (!active) haptics.play(Haptic.SnapDetent)
                                onSelectTab(tab)
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                    )
                }
            }
        }

        // Hall of Fame podium shelf (#2 / #1 / #3) for All-Time
        if (period == ReplayPeriod.ALL_TIME && rows.size >= 3) {
            val podiumOrder = listOf(rows[1], rows[0], rows[2])
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                podiumOrder.forEach { item ->
                    val isCrown = item.rank == 1
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_LG))
                            .background(if (isCrown) ReplayHubTokens.SURFACE_2 else ReplayHubTokens.SURFACE)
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
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                                fontWeight = FontWeight.W700,
                            ),
                            color = if (isCrown) GoldGlass else ReplayHubTokens.TEXT_SECONDARY,
                        )
                        val artShape = if (circular) CircleShape else RoundedCornerShape(ReplayHubTokens.RADIUS_SM)
                        val artSize = if (isCrown) 56.dp else 44.dp
                        if (item.artworkUrl != null) {
                            AsyncImage(
                                model = item.artworkUrl.artworkAt(ROW_ART_PX),
                                contentDescription = item.title,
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
                            fontWeight = FontWeight.W600,
                            color = ReplayHubTokens.TEXT_PRIMARY,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = hubFormatRowDuration(context, item.ms),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                            ),
                            color = ReplayHubTokens.TEXT_SECONDARY,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_LG))
                .background(ReplayHubTokens.SURFACE),
        ) {
            rows.forEachIndexed { idx, row ->
                LiquidChartRow(
                    row = row,
                    circular = circular,
                    accent = ReplayHubTokens.ACCENT.takeIf { row.rank == 1 } ?: periodAccent,
                    onClick = { onRowTap(row.rank - 1) },
                )
                if (idx < rows.lastIndex) {
                    CompactHairlineDivider(startInset = 108.dp)
                }
            }
        }

        if (totalAvailable > HUB_CHART_COLLAPSED) {
            Text(
                text = if (expanded) {
                    stringResource(R.string.replay_hub_show_less)
                } else {
                    stringResource(R.string.show_all)
                },
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.W600,
                ),
                color = ReplayHubTokens.ACCENT,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_MD))
                    .background(ReplayHubTokens.SURFACE)
                    .clickable {
                        haptics.play(Haptic.SnapDetent)
                        expanded = !expanded
                    }
                    .padding(vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun LiquidChartRow(
    row: ReplayRow,
    circular: Boolean,
    @Suppress("UNUSED_PARAMETER") accent: Color,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val artShape = if (circular) CircleShape else RoundedCornerShape(ReplayHubTokens.RADIUS_SM)
    val isFirst = row.rank == 1
    val durationText = hubFormatRowDuration(context, row.ms)
    val subtitleText = if (!row.subtitle.isNullOrBlank()) {
        "${row.subtitle} · $durationText"
    } else {
        durationText
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                haptics.play(Haptic.Tap)
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "${row.rank}",
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 17.sp,
                fontWeight = FontWeight.W600,
                fontFeatureSettings = "tnum",
            ),
            color = if (isFirst) ReplayHubTokens.ACCENT else ReplayHubTokens.TEXT_SECONDARY,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(28.dp),
        )
        Spacer(Modifier.width(10.dp))
        if (row.artworkUrl != null) {
            AsyncImage(
                model = row.artworkUrl.artworkAt(ROW_ART_PX),
                contentDescription = row.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(artShape),
            )
        } else {
            InitialTile(row.title, 56.dp, artShape)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.W600,
                ),
                color = ReplayHubTokens.TEXT_PRIMARY,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp,
                ),
                color = ReplayHubTokens.TEXT_SECONDARY,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (row.plays > 0) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = grouped(row.plays.toLong()),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.W600,
                    fontFeatureSettings = "tnum",
                ),
                color = ReplayHubTokens.TEXT_SECONDARY,
                maxLines = 1,
            )
        }
    }
}

// ── Flat AI Personality Section ─────────────────────────────────────────────

@Composable
private fun SoundProfileBento(
    summary: ReplaySummary,
    annual: AnnualReplayHighlights,
    durationEquivalent: String?,
    @Suppress("UNUSED_PARAMETER") periodAccent: Color,
    onOpenSummary: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.replay_annual_personality),
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.W700,
            ),
            color = ReplayHubTokens.TEXT_PRIMARY,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_LG))
                .background(ReplayHubTokens.SURFACE)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = personalityText,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.W700,
                    ),
                    color = ReplayHubTokens.TEXT_PRIMARY,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    summary.peakHour?.let { formatHour(context, it) },
                    durationEquivalent ?: formatListening(context, summary.totalMs),
                ).joinToString(" · ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = ReplayHubTokens.TEXT_SECONDARY,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.replay_hub_local_badge),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                        fontWeight = FontWeight.W600,
                    ),
                    color = ReplayHubTokens.TEXT_SECONDARY,
                )
                Text(
                    text = stringResource(R.string.replay2_summary),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.W700,
                    ),
                    color = ReplayHubTokens.TEXT_PRIMARY,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(ReplayHubTokens.ACCENT)
                        .clickable {
                            haptics.play(Haptic.Select)
                            onOpenSummary()
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun EmptyReplay(
    period: ReplayPeriod,
    selectedYear: Int,
    currentSongs: Int,
    onBackToHome: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val clampedSongs = currentSongs.coerceIn(0, REPLAY_MIN_SONGS)
    val remaining = replayRemainingSongs(clampedSongs)
    val progress = clampedSongs / REPLAY_MIN_SONGS.toFloat()
    val accent = ReplayHubTokens.ACCENT

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp, vertical = 20.dp)
            .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_XL))
            .background(ReplayHubTokens.SURFACE)
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Canvas(modifier = Modifier.size(72.dp)) {
            val strokePx = 2.dp.toPx()
            val maxRadius = (size.minDimension - strokePx) / 2f
            drawCircle(
                color = accent.copy(alpha = 0.22f),
                radius = maxRadius,
                style = Stroke(width = strokePx),
            )
            drawCircle(
                color = accent.copy(alpha = 0.48f),
                radius = maxRadius * 0.68f,
                style = Stroke(width = strokePx),
            )
            drawCircle(
                color = accent.copy(alpha = 0.85f),
                radius = maxRadius * 0.36f,
                style = Stroke(width = strokePx),
            )
        }

        Text(
            text = period.emptyTitle(context, selectedYear),
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.W700),
            color = ReplayHubTokens.TEXT_PRIMARY,
            textAlign = TextAlign.Center,
        )

        Text(
            text = stringResource(R.string.replay_v2_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = ReplayHubTokens.TEXT_SECONDARY,
            textAlign = TextAlign.Center,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_LG))
                .background(ReplayHubTokens.SURFACE_2)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = pluralStringResource(
                    R.plurals.replay_v2_songs_progress,
                    REPLAY_MIN_SONGS,
                    clampedSongs,
                    REPLAY_MIN_SONGS,
                ),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.W700,
                    fontFeatureSettings = "tnum",
                ),
                color = ReplayHubTokens.TEXT_PRIMARY,
                textAlign = TextAlign.Center,
            )
            LinearProgressIndicator(
                progress = { progress },
                color = accent,
                trackColor = ReplayHubTokens.SEPARATOR,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape),
            )
            if (remaining > 0) {
                Text(
                    text = pluralStringResource(
                        R.plurals.replay_v2_songs_remaining,
                        remaining,
                        remaining,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = ReplayHubTokens.TEXT_SECONDARY,
                    textAlign = TextAlign.Center,
                )
            }
        }

        Spacer(Modifier.height(2.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .background(accent)
                .clickable {
                    haptics.play(Haptic.Select)
                    onBackToHome()
                }
                .padding(horizontal = 20.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.replay_v2_back_to_home),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.W700),
                color = ReplayHubTokens.TEXT_PRIMARY,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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

private const val HUB_CHART_COLLAPSED = 5
private const val HUB_CHART_EXPANDED = 10
