// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.auth.clearSpotifyWebSession
import com.music.aurelis.data.LocalEmbeddedArtwork
import com.music.aurelis.data.discord.DiscordOAuth
import com.music.aurelis.data.model.Account
import com.music.aurelis.data.model.ROW_ART_PX
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.artworkAt
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.AurelisFeatures
import com.music.aurelis.data.settings.LocalProfile
import com.music.aurelis.playback.rememberMediaController
import com.music.aurelis.playback.rememberPlayerState
import com.music.aurelis.sharedui.resources.Res
import com.music.aurelis.sharedui.resources.spotify_logo
import com.music.aurelis.ui.components.CompactOfflineBanner
import com.music.aurelis.ui.components.IosSwitch
import com.music.aurelis.ui.components.LocalLiquidGlassEnabled
import com.music.aurelis.ui.components.isGlassSupported
import com.music.aurelis.ui.components.lightweightLiquidGlass
import com.music.aurelis.ui.components.rememberIsDeviceOnline
import com.music.aurelis.ui.components.rememberRemoteArtworkUrl
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.haptics.rememberHaptics
import com.music.aurelis.ui.icons.SfIcons
import com.music.aurelis.ui.theme.AccentRed
import com.music.aurelis.ui.theme.AurelisSuccessGreen
import com.music.aurelis.ui.theme.AurelisWarningAmber
import com.music.aurelis.ui.theme.rememberArtworkPalette
import org.jetbrains.compose.resources.painterResource
import java.util.Locale
import kotlin.math.roundToInt

private val DiscordBlurple = Color(0xFF5865F2)
private val SpotifyBrandGreen = Color(0xFF1DB954)
private val ListenBrainzAccent = Color(0xFFEB743B)
private val LastFmBrandRed = Color(0xFFD51007)

private val HERO_CARD_SHAPE = RoundedCornerShape(22.dp)
private val DECK_CARD_SHAPE = RoundedCornerShape(18.dp)
private val PILL_SHAPE = RoundedCornerShape(percent = 50)
private const val LOCAL_NAME_MAX_LENGTH = 40

@Composable
fun AccountAndScrobblingScreen(
    signedIn: Boolean,
    account: Account?,
    channelName: String?,
    onSignIn: () -> Unit,
    onSwitchChannel: () -> Unit,
    onSignOut: () -> Unit,
    onOpenListenBrainzLogin: () -> Unit,
    onOpenLastfmLogin: () -> Unit,
    onOpenDiscord: () -> Unit,
    onOpenSpotify: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val isOnline = rememberIsDeviceOnline()
    val haptics = rememberHaptics()
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val lastfmEnabled by AppSettings.lastfmEnabled.collectAsStateWithLifecycle()
    val lastfmUsername by AppSettings.lastfmUsername.collectAsStateWithLifecycle()
    val lastfmSessionKey by AppSettings.lastfmSessionKey.collectAsStateWithLifecycle()
    val youtubePremiumAudio by AppSettings.youtubePremiumAudio.collectAsStateWithLifecycle()
    val lastfmScrobbleEnabled by AppSettings.lastfmScrobbleEnabled.collectAsStateWithLifecycle()
    val lastfmNowPlayingEnabled by AppSettings.lastfmNowPlaying.collectAsStateWithLifecycle()
    val lastfmPrimaryArtistOnly by AppSettings.lastfmPrimaryArtistOnly.collectAsStateWithLifecycle()
    val scrobbleMinDuration by AppSettings.scrobbleMinDuration.collectAsStateWithLifecycle()
    val scrobbleDelayPercent by AppSettings.scrobbleDelayPercent.collectAsStateWithLifecycle()
    val scrobbleDelaySeconds by AppSettings.scrobbleDelaySeconds.collectAsStateWithLifecycle()
    val listenBrainzEnabled by AppSettings.listenBrainzEnabled.collectAsStateWithLifecycle()
    val listenBrainzToken by AppSettings.listenBrainzToken.collectAsStateWithLifecycle()
    val listenBrainzPrimaryArtistOnly by AppSettings.listenBrainzPrimaryArtistOnly.collectAsStateWithLifecycle()
    val discordToken by AppSettings.discordToken.collectAsStateWithLifecycle()
    val discordUsername by AppSettings.discordUsername.collectAsStateWithLifecycle()
    val discordRpcEnabled by AppSettings.discordRpcEnabled.collectAsStateWithLifecycle()
    val discordOAuth by DiscordOAuth.state.collectAsStateWithLifecycle()
    val spotifyConnected by AppSettings.spotifySpdcToken.collectAsStateWithLifecycle()
    val localName by LocalProfile.displayName.collectAsStateWithLifecycle()
    val localPhoto by LocalProfile.photoUri.collectAsStateWithLifecycle()
    val cachedAccountName by LocalProfile.cachedAccountName.collectAsStateWithLifecycle()
    val cachedAccountEmail by LocalProfile.cachedAccountEmail.collectAsStateWithLifecycle()
    val cachedAccountPhoto by LocalProfile.cachedAccountPhotoUri.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val uiResources = LocalResources.current

    // Live player bridge so Account & Integrations feels native to the player
    // and reflects active audio routing / artwork ambience.
    val controller = rememberMediaController()
    val playerState = rememberPlayerState(controller)
    val liveSong = playerState.song
    val remoteArtUrl = liveSong?.let { rememberRemoteArtworkUrl(it) }
    val resolvedLiveArt by produceState<String?>(
        initialValue = remoteArtUrl ?: liveSong?.thumbnailUrl,
        key1 = liveSong?.localUri,
        key2 = remoteArtUrl,
        key3 = liveSong?.thumbnailUrl,
    ) {
        value = if (liveSong != null && liveSong.localUri != null) {
            LocalEmbeddedArtwork.resolve(context, liveSong) ?: remoteArtUrl ?: liveSong.thumbnailUrl
        } else {
            remoteArtUrl ?: liveSong?.thumbnailUrl
        }
    }
    val artworkPalette = rememberArtworkPalette(
        imageUrl = resolvedLiveArt,
        keyColors = null,
    )
    val targetAmbient = if (liveSong != null) artworkPalette.accent else AccentRed
    val ambientAccent by animateColorAsState(
        targetValue = targetAmbient,
        animationSpec = tween(if (reduceAnimation) 0 else 420),
        label = "accountHubAmbient",
    )

    // Persist active online profile name, email, and local avatar copy so offline
    // sessions keep displaying the profile instead of looking signed out.
    LaunchedEffect(signedIn, account?.name, account?.email, account?.thumbnailUrl) {
        if (signedIn && account != null) {
            LocalProfile.cacheSignedInAccount(
                context = context,
                name = account.name,
                email = account.email,
                remotePhotoUrl = account.thumbnailUrl,
            )
        }
    }

    val hasCachedSignedInProfile = !isOnline && cachedAccountName.isNotBlank()
    val showAccountHero = signedIn || hasCachedSignedInProfile

    val discordHasIdentity = discordToken.isNotEmpty() || discordOAuth.account != null
    val discordActive = discordHasIdentity && discordRpcEnabled
    val discordDisplayHandle = discordOAuth.account?.username?.takeIf { it.isNotBlank() }
        ?: discordUsername.takeIf { it.isNotBlank() }
    val spotifyActive = AurelisFeatures.SPOTIFY_ACCOUNT_INTEGRATION && spotifyConnected.isNotBlank()
    val listenBrainzActive = AppSettings.scrobblingAvailable && listenBrainzEnabled && listenBrainzToken.isNotBlank()
    val lastfmActive = AppSettings.scrobblingAvailable && lastfmEnabled && lastfmSessionKey.isNotBlank()

    val activeBroadcastTargets = remember(signedIn, discordActive, spotifyActive, listenBrainzActive, lastfmActive) {
        buildList {
            if (signedIn) add("YouTube")
            if (discordActive) add("Discord")
            if (lastfmActive) add("Last.fm")
            if (listenBrainzActive) add("ListenBrainz")
            if (spotifyActive) add("Spotify")
        }
    }
    val activeServiceCount = activeBroadcastTargets.size

    var editingLocalName by remember(signedIn) { mutableStateOf(false) }
    var draftName by remember(signedIn) { mutableStateOf("") }
    var showAdvancedScrobbleTiming by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (!signedIn && uri != null && !LocalProfile.setPhoto(context, uri)) {
            Toast.makeText(context, uiResources.getString(R.string.local_profile_photo_error), Toast.LENGTH_LONG).show()
        }
    }

    val offlineLabel = stringResource(R.string.account_hub_offline_status)
    val offlineSavedLabel = stringResource(R.string.account_hub_offline_saved_profile)
    val pausedLabel = stringResource(R.string.account_hub_paused_status)
    val offLabel = stringResource(R.string.account_hub_off_status)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .settingsStandaloneScroll(
                contentPadding,
                surface = Modifier.background(
                    Brush.verticalGradient(
                        0.0f to ambientAccent.copy(alpha = 0.20f),
                        0.34f to ambientAccent.copy(alpha = 0.05f),
                        0.68f to Color.Transparent,
                    ),
                ),
            ),
    ) {
        SettingsPageTitle(stringResource(R.string.account_integrations))

        if (!isOnline) {
            CompactOfflineBanner(message = stringResource(R.string.compact_offline_banner))
            Spacer(Modifier.height(14.dp))
        }

        // 1. Player-Integrated Profile Hero Card
        if (showAccountHero) {
            val resolvedName = account?.name?.takeIf { it.isNotBlank() }
                ?: cachedAccountName.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.signed_in)
            val resolvedEmail = account?.email?.takeIf { it.isNotBlank() }
                ?: cachedAccountEmail.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.youtube_music_account)
            val resolvedPhoto = if (isOnline) {
                account?.thumbnailUrl ?: cachedAccountPhoto
            } else {
                cachedAccountPhoto ?: account?.thumbnailUrl
            }

            PlayerHubCard(
                shape = HERO_CARD_SHAPE,
                ambientTint = ambientAccent,
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = isOnline && signedIn, onClick = onSwitchChannel)
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProfileAvatarRing(
                        photoModel = resolvedPhoto,
                        contentDescription = resolvedName,
                        ringColor = if (isOnline) AurelisSuccessGreen else AurelisWarningAmber,
                        badgeIcon = null,
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = resolvedName,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = resolvedEmail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(3.dp))
                        IntegrationStatusPill(
                            label = if (isOnline) stringResource(R.string.connected) else offlineSavedLabel,
                            color = if (isOnline) AurelisSuccessGreen else AurelisWarningAmber,
                        )
                    }
                    if (isOnline && signedIn) {
                        Icon(
                            imageVector = SfIcons.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                FullWidthDivider()

                // Player-style quick action capsules: Switch channel + Premium Audio
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HeroActionPill(
                        icon = SfIcons.SwitchAccount,
                        label = channelName ?: stringResource(R.string.default_youtube_profile),
                        highlighted = false,
                        accent = ambientAccent,
                        enabled = isOnline && signedIn,
                        onClick = onSwitchChannel,
                    )
                    HeroActionPill(
                        icon = SfIcons.GraphicEq,
                        label = stringResource(R.string.account_hub_premium_audio_short),
                        highlighted = youtubePremiumAudio,
                        accent = ambientAccent,
                        enabled = true,
                        onClick = {
                            haptics.play(Haptic.Select)
                            AppSettings.setYoutubePremiumAudio(!youtubePremiumAudio)
                        },
                    )
                    if (signedIn) {
                        HeroActionPill(
                            icon = SfIcons.Logout,
                            label = stringResource(R.string.sign_out),
                            highlighted = false,
                            accent = MaterialTheme.colorScheme.error,
                            destructive = true,
                            enabled = true,
                            onClick = {
                                LocalProfile.clearCachedAccount()
                                onSignOut()
                            },
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.account_profiles_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp),
            )
        } else {
            PlayerHubCard(
                shape = HERO_CARD_SHAPE,
                ambientTint = ambientAccent,
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { photoPicker.launch("image/*") }
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProfileAvatarRing(
                        photoModel = localPhoto,
                        contentDescription = stringResource(R.string.local_profile_photo),
                        ringColor = if (isOnline) MaterialTheme.colorScheme.outline else AurelisWarningAmber,
                        badgeIcon = SfIcons.Pencil,
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = localName.ifBlank { stringResource(R.string.local_profile_title) },
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IntegrationStatusPill(
                            label = if (isOnline) stringResource(R.string.local_profile_title) else offlineLabel,
                            color = if (isOnline) MaterialTheme.colorScheme.onSurfaceVariant else AurelisWarningAmber,
                        )
                    }
                    Icon(
                        imageVector = SfIcons.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }

                FullWidthDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HeroActionPill(
                        icon = SfIcons.Pencil,
                        label = stringResource(R.string.local_profile_edit_name),
                        highlighted = false,
                        accent = ambientAccent,
                        enabled = true,
                        onClick = {
                            draftName = localName
                            editingLocalName = true
                        },
                    )
                    if (localPhoto != null) {
                        HeroActionPill(
                            icon = SfIcons.Trash,
                            label = stringResource(R.string.local_profile_remove_photo),
                            highlighted = false,
                            accent = MaterialTheme.colorScheme.error,
                            destructive = true,
                            enabled = true,
                            onClick = LocalProfile::clearPhoto,
                        )
                    }
                }

                FullWidthDivider()

                // Primary Google / YouTube Music sign-in capsule CTA
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = isOnline, onClick = onSignIn)
                        .alpha(if (isOnline) 1f else 0.45f)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(AccentRed.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = SfIcons.Person,
                            contentDescription = null,
                            tint = AccentRed,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.onboarding_sign_in_google),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = stringResource(R.string.local_profile_optional_sign_in),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = SfIcons.ChevronRight,
                        contentDescription = null,
                        tint = AccentRed,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // 2. Live Player Bridge ("Now Broadcasting" mini-deck)
        AnimatedVisibility(
            visible = liveSong != null,
            enter = fadeIn(tween(220)) + expandVertically(),
            exit = fadeOut(tween(180)) + shrinkVertically(),
        ) {
            liveSong?.let { song ->
                Column {
                    Spacer(Modifier.height(16.dp))
                    NowBroadcastingCard(
                        song = song,
                        artworkUrl = resolvedLiveArt,
                        isPlaying = playerState.isPlaying,
                        hasNext = playerState.hasNext,
                        ambientAccent = ambientAccent,
                        activeTargets = activeBroadcastTargets,
                        reduceAnimation = reduceAnimation,
                        onPlayPause = {
                            haptics.play(if (playerState.isPlaying) Haptic.Pause else Haptic.Resume)
                            if (playerState.isPlaying) controller?.pause() else controller?.play()
                        },
                        onNext = {
                            if (playerState.hasNext) {
                                haptics.play(Haptic.SkipNext)
                                controller?.seekToNextMediaItem()
                            }
                        },
                    )
                }
            }
        }

        // 3. Connected Services Section Header
        Spacer(Modifier.height(24.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.account_hub_integrations_header),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (activeServiceCount > 0) {
                IntegrationStatusPill(
                    label = stringResource(R.string.account_hub_active_count, activeServiceCount),
                    color = ambientAccent,
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        // 3a. Discord Rich Presence Deck Card
        PlayerHubCard(
            shape = DECK_CARD_SHAPE,
            ambientTint = null,
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            IntegrationDeckRow(
                icon = ImageVector.vectorResource(R.drawable.ic_discord),
                iconTint = DiscordBlurple,
                title = "Discord",
                subtitle = when {
                    !discordHasIdentity -> stringResource(R.string.tap_to_connect)
                    !discordRpcEnabled -> stringResource(R.string.connected_presence_off)
                    discordDisplayHandle != null -> stringResource(R.string.sharing_as, discordDisplayHandle)
                    else -> stringResource(R.string.sharing_listens)
                },
                trailing = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IntegrationStatusPill(
                            label = when {
                                !isOnline && discordActive -> offlineLabel
                                discordActive -> stringResource(R.string.connected)
                                discordHasIdentity -> pausedLabel
                                else -> offLabel
                            },
                            color = when {
                                !isOnline && discordActive -> AurelisWarningAmber
                                discordActive -> AurelisSuccessGreen
                                discordHasIdentity -> AccentRed
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        Icon(
                            imageVector = SfIcons.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                },
                onClick = onOpenDiscord,
            )
        }
        Text(
            text = stringResource(R.string.rich_presence_footer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp),
        )

        // 3b. Spotify Integration Deck Card (only when feature flag is enabled)
        if (AurelisFeatures.SPOTIFY_ACCOUNT_INTEGRATION) {
            Spacer(Modifier.height(14.dp))
            PlayerHubCard(
                shape = DECK_CARD_SHAPE,
                ambientTint = null,
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                IntegrationDeckRow(
                    iconPainter = painterResource(Res.drawable.spotify_logo),
                    iconTint = SpotifyBrandGreen,
                    title = stringResource(R.string.spotify),
                    subtitle = stringResource(
                        if (spotifyConnected.isNotBlank()) R.string.connected else R.string.tap_to_connect,
                    ),
                    trailing = {
                        IntegrationStatusPill(
                            label = when {
                                !isOnline && spotifyConnected.isNotBlank() -> offlineLabel
                                spotifyConnected.isNotBlank() -> stringResource(R.string.connected)
                                else -> offLabel
                            },
                            color = when {
                                !isOnline && spotifyConnected.isNotBlank() -> AurelisWarningAmber
                                spotifyConnected.isNotBlank() -> AurelisSuccessGreen
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    },
                    enabled = isOnline || spotifyConnected.isNotBlank(),
                    onClick = onOpenSpotify,
                )
                if (spotifyConnected.isNotBlank()) {
                    FullWidthDivider()
                    DestructiveRow(
                        label = stringResource(R.string.spotify_disconnect),
                        onClick = {
                            clearSpotifyWebSession()
                            AppSettings.setSpotifySpdcToken("")
                        },
                    )
                }
            }
            Text(
                text = stringResource(R.string.spotify_connect_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp),
            )
        }

        // 3c. Scrobbling Deck Cards (when scrobbling is enabled)
        if (AppSettings.scrobblingAvailable) {
            Spacer(Modifier.height(14.dp))
            PlayerHubCard(
                shape = DECK_CARD_SHAPE,
                ambientTint = null,
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .animateContentSize(
                        animationSpec = if (reduceAnimation) {
                            tween(0)
                        } else {
                            spring(stiffness = Spring.StiffnessMediumLow)
                        },
                    ),
            ) {
                // ListenBrainz
                IntegrationDeckRow(
                    icon = SfIcons.Cloud,
                    iconTint = ListenBrainzAccent,
                    title = "ListenBrainz",
                    subtitle = if (listenBrainzEnabled && listenBrainzToken.isNotBlank()) {
                        stringResource(R.string.connected)
                    } else {
                        stringResource(R.string.enter_token_to_enable)
                    },
                    trailing = {
                        IosSwitch(
                            checked = listenBrainzEnabled,
                            onCheckedChange = { checked ->
                                if (checked && listenBrainzToken.isBlank()) {
                                    onOpenListenBrainzLogin()
                                } else {
                                    AppSettings.setListenBrainzEnabled(checked)
                                }
                            },
                        )
                    },
                    onClick = onOpenListenBrainzLogin,
                )
                AnimatedVisibility(visible = listenBrainzEnabled && listenBrainzToken.isNotBlank()) {
                    Column {
                        RowDivider()
                        SettingsRow(
                            icon = SfIcons.GraphicEq,
                            title = stringResource(R.string.scrobble_primary_artist_only),
                            subtitle = stringResource(R.string.scrobble_primary_artist_only_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = listenBrainzPrimaryArtistOnly,
                                    onCheckedChange = AppSettings::setListenBrainzPrimaryArtistOnly,
                                )
                            },
                            onClick = {
                                AppSettings.setListenBrainzPrimaryArtistOnly(!listenBrainzPrimaryArtistOnly)
                            },
                        )
                    }
                }

                FullWidthDivider()

                // Last.fm
                IntegrationDeckRow(
                    icon = SfIcons.History,
                    iconTint = LastFmBrandRed,
                    title = "Last.fm",
                    subtitle = if (lastfmSessionKey.isNotBlank()) {
                        stringResource(R.string.signed_in_as, lastfmUsername)
                    } else {
                        stringResource(R.string.tap_to_sign_in)
                    },
                    trailing = {
                        IosSwitch(
                            checked = lastfmEnabled,
                            onCheckedChange = { checked ->
                                if (checked && lastfmSessionKey.isBlank()) {
                                    onOpenLastfmLogin()
                                } else {
                                    AppSettings.setLastfmEnabled(checked)
                                }
                            },
                        )
                    },
                    onClick = {
                        if (lastfmSessionKey.isNotBlank()) {
                            AppSettings.setLastfmSessionKey("")
                            AppSettings.setLastfmUsername("")
                            AppSettings.setLastfmEnabled(false)
                            AppSettings.setLastfmScrobbleEnabled(false)
                            AppSettings.setLastfmNowPlaying(false)
                        } else {
                            onOpenLastfmLogin()
                        }
                    },
                )

                AnimatedVisibility(visible = lastfmEnabled && lastfmSessionKey.isNotBlank()) {
                    Column {
                        RowDivider()
                        SettingsRow(
                            icon = SfIcons.GraphicEq,
                            title = stringResource(R.string.scrobble_tracks),
                            subtitle = stringResource(R.string.scrobble_tracks_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = lastfmScrobbleEnabled,
                                    onCheckedChange = AppSettings::setLastfmScrobbleEnabled,
                                )
                            },
                            onClick = { AppSettings.setLastfmScrobbleEnabled(!lastfmScrobbleEnabled) },
                        )
                        RowDivider()
                        SettingsRow(
                            icon = SfIcons.GraphicEq,
                            title = stringResource(R.string.scrobble_primary_artist_only),
                            subtitle = stringResource(R.string.scrobble_primary_artist_only_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = lastfmPrimaryArtistOnly,
                                    onCheckedChange = AppSettings::setLastfmPrimaryArtistOnly,
                                )
                            },
                            onClick = { AppSettings.setLastfmPrimaryArtistOnly(!lastfmPrimaryArtistOnly) },
                        )
                        RowDivider()
                        SettingsRow(
                            icon = SfIcons.GraphicEq,
                            title = stringResource(R.string.now_playing),
                            subtitle = stringResource(R.string.lastfm_now_playing_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = lastfmNowPlayingEnabled,
                                    onCheckedChange = AppSettings::setLastfmNowPlaying,
                                )
                            },
                            onClick = { AppSettings.setLastfmNowPlaying(!lastfmNowPlayingEnabled) },
                        )
                        RowDivider()
                        // Progressive disclosure for scrobble timing sliders
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showAdvancedScrobbleTiming = !showAdvancedScrobbleTiming }
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = SfIcons.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = stringResource(R.string.account_hub_advanced_timing),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = if (showAdvancedScrobbleTiming) {
                                    Icons.Rounded.KeyboardArrowUp
                                } else {
                                    Icons.Rounded.KeyboardArrowDown
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        AnimatedVisibility(visible = showAdvancedScrobbleTiming) {
                            Column {
                                RowDivider()
                                SliderRow(
                                    icon = SfIcons.Tune,
                                    title = stringResource(R.string.min_song_duration),
                                    subtitle = stringResource(R.string.min_song_duration_subtitle),
                                    value = "${scrobbleMinDuration}s",
                                    sliderValue = scrobbleMinDuration.toFloat(),
                                    onSliderValue = { AppSettings.setScrobbleMinDuration(it.roundToInt()) },
                                    valueRange = 15f..120f,
                                    steps = 20,
                                )
                                RowDivider()
                                SliderRow(
                                    icon = SfIcons.Tune,
                                    title = stringResource(R.string.scrobble_delay),
                                    subtitle = stringResource(R.string.scrobble_delay_subtitle),
                                    value = "${(scrobbleDelayPercent * 100).roundToInt()}%",
                                    sliderValue = scrobbleDelayPercent,
                                    onSliderValue = { AppSettings.setScrobbleDelayPercent(it) },
                                    valueRange = 0.1f..1.0f,
                                    steps = 8,
                                )
                                RowDivider()
                                SliderRow(
                                    icon = SfIcons.Tune,
                                    title = stringResource(R.string.max_delay),
                                    subtitle = stringResource(R.string.max_delay_subtitle),
                                    value = "${scrobbleDelaySeconds}s",
                                    sliderValue = scrobbleDelaySeconds.toFloat(),
                                    onSliderValue = { AppSettings.setScrobbleDelaySeconds(it.roundToInt()) },
                                    valueRange = 30f..300f,
                                    steps = 26,
                                )
                            }
                        }
                    }
                }
            }
            Text(
                text = stringResource(R.string.scrobbling_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp),
            )
        }

        // 4. Compact Paused / Upcoming Strip (replaces bulky disabled settings blocks)
        val pausedServices = remember(AurelisFeatures.SPOTIFY_ACCOUNT_INTEGRATION, AppSettings.scrobblingAvailable) {
            buildList {
                if (!AurelisFeatures.SPOTIFY_ACCOUNT_INTEGRATION) add("Spotify")
                if (!AppSettings.scrobblingAvailable) {
                    add("ListenBrainz")
                    add("Last.fm")
                }
            }
        }
        if (pausedServices.isNotEmpty()) {
            Spacer(Modifier.height(24.dp))
            Text(
                text = stringResource(R.string.account_hub_coming_soon_header),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pausedServices.forEach { name ->
                    PausedIntegrationChip(
                        name = name,
                        status = pausedLabel,
                    )
                }
            }
            Text(
                text = stringResource(R.string.back_in_future_version),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp),
            )
        }

        Spacer(Modifier.height(28.dp))
    }

    // Aurelis-styled Edit Name dialog (replaces stock Material AlertDialog)
    if (editingLocalName) {
        LocalNameEditDialog(
            value = draftName,
            onValueChange = { draftName = it.take(LOCAL_NAME_MAX_LENGTH) },
            onSave = {
                LocalProfile.setName(draftName)
                editingLocalName = false
            },
            onDismiss = { editingLocalName = false },
        )
    }
}

@Composable
private fun PlayerHubCard(
    shape: RoundedCornerShape,
    ambientTint: Color?,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (LocalSettingsSheetStyle.current) {
        Column(
            modifier.fillMaxWidth().clip(SettingsCardShape)
                .background(MaterialTheme.colorScheme.surfaceContainer),
            content = content,
        )
        return
    }
    val useGlass = LocalLiquidGlassEnabled.current && isGlassSupported()
    val fallbackFill = MaterialTheme.colorScheme.surfaceContainerHigh
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val borderColor = when {
        ambientTint != null -> ambientTint.copy(alpha = if (isDark) 0.28f else 0.22f)
        isDark -> Color.White.copy(alpha = 0.09f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (useGlass) {
                    Modifier.lightweightLiquidGlass(shape = shape, fallbackColor = fallbackFill)
                } else {
                    Modifier
                        .clip(shape)
                        .background(fallbackFill)
                        .border(0.5.dp, borderColor, shape)
                },
            )
            .then(
                if (ambientTint != null) {
                    Modifier.background(
                        Brush.verticalGradient(
                            0f to ambientTint.copy(alpha = if (isDark) 0.14f else 0.08f),
                            0.75f to Color.Transparent,
                        ),
                    )
                } else {
                    Modifier
                },
            ),
        content = content,
    )
}

@Composable
private fun ProfileAvatarRing(
    photoModel: String?,
    contentDescription: String,
    ringColor: Color,
    badgeIcon: ImageVector?,
) {
    Box(modifier = Modifier.size(66.dp)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(1.5.dp, ringColor.copy(alpha = 0.78f), CircleShape)
                .padding(3.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (!photoModel.isNullOrBlank()) {
                AsyncImage(
                    model = photoModel,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = SfIcons.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        if (badgeIcon != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = badgeIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

@Composable
private fun HeroActionPill(
    icon: ImageVector,
    label: String,
    highlighted: Boolean,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    destructive: Boolean = false,
) {
    val contentColor = when {
        destructive -> MaterialTheme.colorScheme.error
        highlighted -> accent
        else -> MaterialTheme.colorScheme.onSurface
    }
    val fillColor = when {
        destructive -> MaterialTheme.colorScheme.error.copy(alpha = 0.11f)
        highlighted -> accent.copy(alpha = 0.16f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    }
    val borderColor = when {
        destructive -> MaterialTheme.colorScheme.error.copy(alpha = 0.28f)
        highlighted -> accent.copy(alpha = 0.42f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Row(
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(PILL_SHAPE)
            .background(fillColor)
            .border(0.5.dp, borderColor, PILL_SHAPE)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NowBroadcastingCard(
    song: Song,
    artworkUrl: String?,
    isPlaying: Boolean,
    hasNext: Boolean,
    ambientAccent: Color,
    activeTargets: List<String>,
    reduceAnimation: Boolean,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
) {
    PlayerHubCard(
        shape = DECK_CARD_SHAPE,
        ambientTint = ambientAccent,
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        // Eyebrow row: live mini-equalizer + broadcasting destinations
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 11.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MiniEqualizerBars(
                color = ambientAccent,
                active = isPlaying && !reduceAnimation,
            )
            Text(
                text = stringResource(
                    if (isPlaying) R.string.account_hub_now_broadcasting else R.string.account_hub_playback_paused,
                ).uppercase(Locale.ROOT),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
                color = ambientAccent,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            val routingLabel = if (activeTargets.isEmpty()) {
                stringResource(R.string.account_hub_local_only_tag)
            } else {
                activeTargets.joinToString(" · ")
            }
            Text(
                text = routingLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Player track row with compact transport
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 8.dp, top = 2.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(0.5.dp, ambientAccent.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(20.dp),
                )
                if (!artworkUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = artworkUrl.artworkAt(ROW_ART_PX),
                        contentDescription = song.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (song.artist.isNotBlank()) {
                    Text(
                        text = song.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = onPlayPause,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(24.dp),
                )
            }
            IconButton(
                onClick = onNext,
                enabled = hasNext,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.widget_next),
                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = if (hasNext) 1f else 0.32f),
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun MiniEqualizerBars(
    color: Color,
    active: Boolean,
) {
    val barHeights = if (active) {
        val transition = rememberInfiniteTransition(label = "miniEq")
        val b1 by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse),
            label = "eq1",
        )
        val b2 by transition.animateFloat(
            initialValue = 0.95f,
            targetValue = 0.30f,
            animationSpec = infiniteRepeatable(tween(360, easing = LinearEasing), RepeatMode.Reverse),
            label = "eq2",
        )
        val b3 by transition.animateFloat(
            initialValue = 0.40f,
            targetValue = 0.90f,
            animationSpec = infiniteRepeatable(tween(490, easing = LinearEasing), RepeatMode.Reverse),
            label = "eq3",
        )
        listOf(b1, b2, b3)
    } else {
        listOf(0.45f, 0.85f, 0.55f)
    }

    Row(
        modifier = Modifier.height(12.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        barHeights.forEach { fraction ->
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height((12f * fraction).dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(color),
            )
        }
    }
}

@Composable
private fun IntegrationDeckRow(
    title: String,
    subtitle: String,
    iconTint: Color,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    iconPainter: Painter? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 66.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(iconTint.copy(alpha = 0.16f))
                .border(0.5.dp, iconTint.copy(alpha = 0.30f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(21.dp),
                )
            } else if (iconPainter != null) {
                Icon(
                    painter = iconPainter,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(21.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailing != null) {
            trailing()
        }
    }
}

@Composable
private fun PausedIntegrationChip(
    name: String,
    status: String,
) {
    Row(
        modifier = Modifier
            .clip(PILL_SHAPE)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, PILL_SHAPE)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)),
        )
        Text(
            text = name,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "· $status",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LocalNameEditDialog(
    value: String,
    onValueChange: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val canSave = value.isNotBlank()
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(HERO_CARD_SHAPE)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, HERO_CARD_SHAPE),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.local_profile_edit_name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = stringResource(R.string.onboarding_name_hint),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(AccentRed),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { if (canSave) onSave() },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${value.length}/$LOCAL_NAME_MAX_LENGTH",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.End),
                )
            }
            FullWidthDivider()
            Row(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box(
                    modifier = Modifier
                        .width(0.5.dp)
                        .height(48.dp)
                        .background(MaterialTheme.colorScheme.outline),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clickable(enabled = canSave, onClick = onSave)
                        .alpha(if (canSave) 1f else 0.4f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.save),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentRed,
                    )
                }
            }
        }
    }
}

@Composable
private fun IntegrationStatusPill(
    label: String,
    color: Color,
) {
    Row(
        modifier = Modifier
            .clip(PILL_SHAPE)
            .background(color.copy(alpha = 0.14f))
            .border(0.5.dp, color.copy(alpha = 0.35f), PILL_SHAPE)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = color,
            maxLines = 1,
        )
    }
}

/** A hairline across the whole card, for setting sections apart inside a deck. */
@Composable
private fun FullWidthDivider() {
    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
}
