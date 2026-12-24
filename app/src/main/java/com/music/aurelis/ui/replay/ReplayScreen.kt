// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.ui.components.PAGE_GUTTER
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.haptics.rememberHaptics
import com.music.aurelis.ui.player.rememberArtworkColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.absoluteValue

private val CORE_REPLAY_PERIODS = listOf(
    ReplayPeriod.THIS_MONTH,
    ReplayPeriod.THIS_YEAR,
    ReplayPeriod.ALL_TIME,
)

/**
 * Aurelis Replay Hub — unified overview across Monthly / Yearly / All-Time with local receipt,
 * adaptive milestones, musical pulse, vertical Top 5..20 chart with playlist save, listening lenses,
 * genres, and 24-hour listening rhythm.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReplayScreen(
    state: ReplayState,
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
    val tokens = rememberReplayColorTokens()
    val summary = state.summary
    val leadArtwork = summary?.songs?.firstOrNull()?.song?.thumbnailUrl
        ?: summary?.artists?.firstOrNull()?.artworkUrl
        ?: summary?.albums?.firstOrNull()?.artworkUrl
    var activeArtworkUrl by remember(state.period, leadArtwork) { mutableStateOf(leadArtwork) }
    val palette = rememberArtworkColors(activeArtworkUrl ?: leadArtwork)

    var selectedTab by rememberSaveable { mutableStateOf(ReplayChartTab.SONGS) }
    var landed by rememberSaveable(landingPage, state.period) { mutableStateOf(false) }
    var showReceiptSheet by rememberSaveable { mutableStateOf(false) }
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

    val animatorsEnabled = remember { android.animation.ValueAnimator.areAnimatorsEnabled() }

    Box(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val hasHostTopPadding = contentPadding.calculateTopPadding() > 0.dp
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item("heading") {
                ReplayHubHeader(
                    state = state,
                    tokens = tokens,
                    hasHostTopPadding = hasHostTopPadding,
                    onOpenReceipt = { if (summary != null) showReceiptSheet = true },
                )
            }

            stickyHeader("period-selector") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.94f))
                        .padding(horizontal = PAGE_GUTTER, vertical = 6.dp),
                ) {
                    PeriodPicker(
                        selected = state.period,
                        tokens = tokens,
                        onSelect = onPeriodChange,
                    )
                }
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
                        state.loading && activeSummary == null -> ReplayHubSkeleton(tokens = tokens)

                        activeSummary == null || !activeSummary.hasEnoughSongsForReplay() -> EmptyReplay(
                            period = activeKey.period.normalizeForReplay(),
                            selectedYear = activeKey.year ?: state.selectedYear,
                            currentSongs = activeSummary?.distinctSongs ?: 0,
                            tokens = tokens,
                            onBackToHome = onBackToHome,
                        )

                        else -> {
                            val periodHeader = activeSummary.localizedLabel(context)
                            val durationEquivalent = formatDurationEquivalentFromMinutes(context, activeSummary.minutes)
                            val periodSeenKey = "${activeKey.period.name}:$periodHeader"

                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(20.dp),
                            ) {
                                ReplayRise(0, animatorsEnabled) {
                                    ReplayUnifiedHeroCard(
                                        summary = activeSummary,
                                        durationEquivalent = durationEquivalent,
                                        tokens = tokens,
                                        motionEnabled = animatorsEnabled,
                                        alreadySeen = seenPeriods[periodSeenKey] == true,
                                        onRevealFinished = { seenPeriods[periodSeenKey] = true },
                                        onOpenStory = { onOpenStory(ReplayStoryPage.INTRO) },
                                        onOpenReceipt = { showReceiptSheet = true },
                                        onShare = onShare,
                                    )
                                }

                                ReplayRise(1, animatorsEnabled) {
                                    ReplayTopChartSection(
                                        period = activeKey.period,
                                        summary = activeSummary,
                                        selectedTab = selectedTab,
                                        tokens = tokens,
                                        onSelectTab = { selectedTab = it },
                                        onTapSong = { index ->
                                            activeSummary.songs.getOrNull(index)?.let { entry ->
                                                activeArtworkUrl = entry.song.thumbnailUrl ?: activeArtworkUrl
                                                onPlaySong(entry.song)
                                            }
                                        },
                                        onTapArtist = { index ->
                                            val artist = activeSummary.artists.getOrNull(index) ?: return@ReplayTopChartSection
                                            activeArtworkUrl = artist.artworkUrl ?: activeArtworkUrl
                                            onOpenArtist(artist.browseId, artist.title)
                                        },
                                        onTapAlbum = { index ->
                                            val album = activeSummary.albums.getOrNull(index) ?: return@ReplayTopChartSection
                                            activeArtworkUrl = album.artworkUrl ?: activeArtworkUrl
                                            onOpenAlbum(album.browseId, album.title, album.subtitle, album.artworkUrl)
                                        },
                                    )
                                }

                                ReplayRise(2, animatorsEnabled) {
                                    ReplayMilestonesRow(
                                        period = activeKey.period.normalizeForReplay(),
                                        summary = activeSummary,
                                        tokens = tokens,
                                    )
                                }

                                ReplayRise(3, animatorsEnabled) {
                                    ReplayMusicalPulseCard(
                                        summary = activeSummary,
                                        durationEquivalent = durationEquivalent,
                                        tokens = tokens,
                                        onOpenSummary = { onOpenStory(ReplayStoryPage.SUMMARY) },
                                    )
                                }

                                ReplayRise(4, animatorsEnabled) {
                                    ReplayLensesRow(
                                        summary = activeSummary,
                                        tokens = tokens,
                                    )
                                }

                                ReplayRise(5, animatorsEnabled) {
                                    HubGenresSection(summary = activeSummary)
                                }

                                ReplayRise(6, animatorsEnabled) {
                                    HubClockSection(summary = activeSummary)
                                }

                                Spacer(Modifier.height(12.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showReceiptSheet && summary != null) {
        ReplayReceiptSheet(
            summary = summary,
            tokens = tokens,
            onDismiss = { showReceiptSheet = false },
        )
    }
}

// ── Header & Sticky Period Selector ─────────────────────────────────────────

@Composable
private fun ReplayHubHeader(
    state: ReplayState,
    tokens: ReplayColorTokens,
    hasHostTopPadding: Boolean,
    onOpenReceipt: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val effectivePeriod = state.period.normalizeForReplay()
    val headerTitle = if (effectivePeriod == ReplayPeriod.THIS_YEAR) {
        val yr = state.summary?.targetYear ?: state.selectedYear
        stringResource(R.string.replay_hub_title_year, yr % 100)
    } else {
        stringResource(R.string.replay_hub_title_plain)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (!hasHostTopPadding) Modifier.statusBarsPadding() else Modifier)
            .padding(horizontal = PAGE_GUTTER)
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = headerTitle,
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (effectivePeriod == ReplayPeriod.THIS_MONTH && state.availableMonths.size > 1) {
                val locale = LocalConfiguration.current.locales[0]
                val formatter = remember(locale) { DateTimeFormatter.ofPattern("MMM yyyy", locale) }
                val currentLabel = remember(state.selectedMonth, formatter) {
                    formatter.format(state.selectedMonth).replaceFirstChar { it.titlecase(locale) }
                }
                CompactPeriodDropdown(
                    selectedLabel = currentLabel,
                    options = state.availableMonths.reversed().map { ym ->
                        ym to formatter.format(ym).replaceFirstChar { it.titlecase(locale) }
                    },
                    tokens = tokens,
                    onSelect = state.onSelectMonth,
                )
            } else if (effectivePeriod == ReplayPeriod.THIS_YEAR && state.availableYears.size > 1) {
                CompactPeriodDropdown(
                    selectedLabel = state.selectedYear.toString(),
                    options = state.availableYears.reversed().map { yr -> yr to yr.toString() },
                    tokens = tokens,
                    onSelect = state.onSelectYear,
                )
            }
        }

        Row(
            modifier = Modifier
                .heightIn(min = 32.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
                .clickable(enabled = state.summary != null) {
                    haptics.play(Haptic.Select)
                    onOpenReceipt()
                }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "${stringResource(R.string.replay_v2_local_badge).uppercase()} ⓘ",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                    fontWeight = FontWeight.W700,
                    letterSpacing = 0.6.sp,
                ),
                color = tokens.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun <T> CompactPeriodDropdown(
    selectedLabel: String,
    options: List<Pair<T, String>>,
    tokens: ReplayColorTokens,
    onSelect: (T) -> Unit,
) {
    val haptics = rememberHaptics()
    var menuExpanded by remember { mutableStateOf(false) }

    Box {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(tokens.surfaceContainer)
                .border(1.dp, tokens.outlineVariant, CircleShape)
                .clickable {
                    haptics.play(Haptic.Select)
                    menuExpanded = true
                }
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = selectedLabel,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.W700,
                    fontFeatureSettings = "tnum",
                ),
                color = tokens.onSurface,
                maxLines = 1,
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = tokens.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            containerColor = tokens.surfaceContainer,
        ) {
            options.forEach { (value, label) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (label == selectedLabel) FontWeight.W700 else FontWeight.W500,
                                fontFeatureSettings = "tnum",
                            ),
                            color = if (label == selectedLabel) tokens.accent else tokens.onSurface,
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        haptics.play(Haptic.Select)
                        onSelect(value)
                    },
                )
            }
        }
    }
}

@Composable
private fun PeriodPicker(
    selected: ReplayPeriod,
    tokens: ReplayColorTokens,
    onSelect: (ReplayPeriod) -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val fontScale = LocalDensity.current.fontScale
    val activePeriod = selected.normalizeForReplay()

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val compactAllTime = isCompactAllTimeTab(maxWidth.value, fontScale)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CORE_REPLAY_PERIODS.forEach { period ->
                val active = period == activePeriod
                val label = period.localizedTab(
                    context = context,
                    compact = period == ReplayPeriod.ALL_TIME && compactAllTime,
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .clip(CircleShape)
                        .background(if (active) tokens.ctaContainer else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
                        .clickable {
                            if (!active) {
                                haptics.play(Haptic.Select)
                                onSelect(period)
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.W700 else FontWeight.W500,
                        ),
                        color = if (active) tokens.onCta else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// ── Friendly Empty State (< 10 distinct songs) ──────────────────────────────

@Composable
private fun EmptyReplay(
    period: ReplayPeriod,
    selectedYear: Int,
    currentSongs: Int,
    tokens: ReplayColorTokens,
    onBackToHome: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val clampedSongs = currentSongs.coerceIn(0, REPLAY_MIN_SONGS)
    val remaining = replayRemainingSongs(clampedSongs)
    val progress = clampedSongs / REPLAY_MIN_SONGS.toFloat()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER, vertical = 20.dp)
            .replaySolidCard(RoundedCornerShape(ReplayHubTokens.RADIUS_HERO), tokens)
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Canvas(modifier = Modifier.size(72.dp)) {
            val strokePx = 2.dp.toPx()
            val maxRadius = (size.minDimension - strokePx) / 2f
            drawCircle(
                color = tokens.accent.copy(alpha = 0.22f),
                radius = maxRadius,
                style = Stroke(width = strokePx),
            )
            drawCircle(
                color = tokens.accent.copy(alpha = 0.48f),
                radius = maxRadius * 0.68f,
                style = Stroke(width = strokePx),
            )
            drawCircle(
                color = tokens.accent.copy(alpha = 0.85f),
                radius = maxRadius * 0.36f,
                style = Stroke(width = strokePx),
            )
        }

        Text(
            text = period.emptyTitle(context, selectedYear),
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.W700),
            color = tokens.onSurface,
            textAlign = TextAlign.Center,
        )

        Text(
            text = stringResource(R.string.replay_v2_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .replaySolidCard(
                    shape = RoundedCornerShape(ReplayHubTokens.RADIUS_LG),
                    tokens = tokens,
                    elevated = true,
                )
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
                color = tokens.onSurface,
                textAlign = TextAlign.Center,
            )
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
                color = tokens.accent,
                trackColor = tokens.surfaceContainer,
            )
            if (remaining > 0) {
                Text(
                    text = pluralStringResource(
                        R.plurals.replay_v2_songs_remaining,
                        remaining,
                        remaining,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .background(tokens.ctaContainer)
                .clickable {
                    haptics.play(Haptic.Select)
                    onBackToHome()
                }
                .padding(horizontal = 24.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.replay_v2_back_to_home),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.W700),
                color = tokens.onCta,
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
    contentPadding: PaddingValues = PaddingValues(horizontal = PAGE_GUTTER),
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

/** Sections rise into place one after another the first time they appear. */
@Composable
private fun ReplayRise(index: Int, enabled: Boolean, content: @Composable () -> Unit) {
    val progress = remember { Animatable(if (enabled) 0f else 1f) }
    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 460, delayMillis = index * 70, easing = FastOutSlowInEasing),
        )
    }
    Box(
        Modifier.graphicsLayer {
            alpha = progress.value
            translationY = (1f - progress.value) * 28.dp.toPx()
        },
    ) {
        content()
    }
}
