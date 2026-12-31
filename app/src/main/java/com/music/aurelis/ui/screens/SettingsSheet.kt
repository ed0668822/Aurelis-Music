@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import com.music.aurelis.ui.icons.SfIcons
import com.music.aurelis.wear.WatchInstaller
import android.content.ActivityNotFoundException
import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import android.content.Intent
import android.media.AudioFormat
import android.media.audiofx.AudioEffect
import android.net.Uri
import android.text.format.Formatter
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.ScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOff
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Brightness4
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.MotionPhotosOff
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.WebAssetOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.Wifi
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import com.music.aurelis.data.lyrics.translationLanguageName
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import com.music.aurelis.ui.LyricsProviderState
import com.music.aurelis.ui.lockscreen.LockScreenAccess
import com.music.aurelis.ui.components.IosSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import kotlin.math.abs
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import com.music.aurelis.ui.components.PillSegmentedControl
import com.music.aurelis.ui.components.isGlassSupported
import com.music.aurelis.ui.components.languageDisplayNameRes
import com.music.aurelis.ui.components.MessageState
import com.music.aurelis.ui.components.thumbnailBorder
import com.music.aurelis.ui.performance.resolvePerformanceRefreshRate
import com.music.aurelis.ui.performance.supportedPerformanceRefreshRates
import com.music.aurelis.data.model.Account
import com.music.aurelis.data.LocalMediaRepository
import com.music.aurelis.data.NerdStats
import com.music.aurelis.data.scrobbling.LastFM
import com.music.aurelis.data.listentogether.ListenTogether
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.lyrics.LyricsSource
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.playback.ReplayGainMode
import com.music.aurelis.data.settings.AurelisFeatures
import com.music.aurelis.data.settings.LocalProfile
import com.music.aurelis.data.settings.OutputPcmMode
import com.music.aurelis.data.settings.BitPerfectMode
import com.music.aurelis.playback.AudioOutputStatus
import com.music.aurelis.playback.audio.bitperfect.BitPerfectOutput
import com.music.aurelis.data.settings.AutomixPerformanceMode
import com.music.aurelis.R
import com.music.aurelis.data.sources.DeviceCodecs
import com.music.aurelis.data.sources.SourceRegistry
import com.music.aurelis.data.settings.AudioQuality
import com.music.aurelis.data.settings.DownloadQuality
import com.music.aurelis.data.settings.ThemeMode
import com.music.aurelis.data.settings.AppFont
import com.music.aurelis.data.settings.PlayerTheme
import com.music.aurelis.data.stats.Backup
import com.music.aurelis.data.stats.BackupEncryption
import com.music.aurelis.data.stats.drive.GoogleDriveAuthManager
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.music.aurelis.playback.AudioCache
import com.music.aurelis.playback.smart.AnalysisStore
import com.music.aurelis.ui.player.fullBleedArtworkAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import java.util.Locale

/**
 * Grouped settings, in the shape phones have taught people to expect: inset
 * cards of rows, a leading glyph per row, the current value on the right, and a
 * plain-language footer under any group whose effect isn't obvious from its
 * title. Anything with more than two choices opens a sheet rather than pushing
 * a row of chips into the layout.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    openWelcomeBackup: Boolean = false,
    onWelcomeBackupOpened: () -> Unit = {},
    /** The window's width, for the gates that depend on it. */
    windowWidth: Dp,
    signedIn: Boolean,
    account: Account?,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onAccountScrobbling: () -> Unit,
    onEqualizer: () -> Unit,
    onOpenReplay: () -> Unit,
    onLyricsSources: () -> Unit,
    onTranslationLanguage: () -> Unit,
    onSources: () -> Unit,
    onListenTogether: () -> Unit,
    onWearOs: () -> Unit,
    onSpotifyCanvasAuth: () -> Unit,
    onAppLanguage: () -> Unit,
    onEditSignatureApi: () -> Unit,
    /**
     * Asks before [mode] is turned on: it hands volume to the DAC at full
     * scale. Shown in the app's frosted alert, which needs the app's blur.
     */
    onConfirmBitPerfect: (BitPerfectMode) -> Unit,
    /** Asks before a DAC with no settable volume may play at full scale. */
    onConfirmFixedVolume: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * The category this page is, or null for the main page — which lists the
     * categories rather than their rows, until something is typed into its
     * search field.
     */
    section: SettingsCategory? = null,
    /** Opens one category as a page of its own. */
    onOpenSection: (SettingsCategory) -> Unit = {},
    searchTarget: String? = null,
    onSearchTarget: (SettingsCategory, String) -> Unit = { category, _ -> onOpenSection(category) },
    /** Opens a choice with more options than its row can show, as a page. */
    onOpenChoice: (SettingsChoiceKind) -> Unit = {},
    onClose: () -> Unit = {},
    onCustomizeHome: () -> Unit = {},
    visible: Boolean = true,
    lyricsProviderStates: StateFlow<Map<LyricsSource, LyricsProviderState>>? = null,
    lyricsSource: StateFlow<LyricsSource?>? = null,
) {
    val context = LocalContext.current
    val uiResources = LocalResources.current

    val wifiQuality by AppSettings.audioQualityWifi.collectAsStateWithLifecycle()
    val cellularQuality by AppSettings.audioQualityCellular.collectAsStateWithLifecycle()
    val metered by AppSettings.meteredConnection.collectAsStateWithLifecycle()
    val crossfade by AppSettings.crossfadeSeconds.collectAsStateWithLifecycle()
    val smartFade by AppSettings.smartFadeEnabled.collectAsStateWithLifecycle()
    val automixPerformance by AppSettings.automixPerformanceMode.collectAsStateWithLifecycle()
    val autoMixArtworkEnabled by AppSettings.autoMixArtworkEnabled.collectAsStateWithLifecycle()
    val autoMixMiniArtworkEnabled by AppSettings.autoMixMiniArtworkEnabled.collectAsStateWithLifecycle()
    val skipSilence by AppSettings.skipSilence.collectAsStateWithLifecycle()
    val dolbyAtmos by AppSettings.dolbyAtmos.collectAsStateWithLifecycle()
    val directSourceStream by AppSettings.directSourceStream.collectAsStateWithLifecycle()
    // A property of the hardware, so it is read once rather than remembered
    // against a key that can never change — see [DeviceCodecs.playsDolbyAtmos],
    // which caches the codec-list walk for the life of the process.
    val dolbyAtmosSupported = DeviceCodecs.playsDolbyAtmos
    val spatialAudio by AppSettings.spatialAudio.collectAsStateWithLifecycle()
    val nerdStats by AppSettings.showNerdStats.collectAsStateWithLifecycle()
    val showBestPart by AppSettings.showBestPart.collectAsStateWithLifecycle()
    val listenTogetherButton by AppSettings.showListenTogetherButton.collectAsStateWithLifecycle()
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val disableBlendEffects by AppSettings.disableBlendEffects.collectAsStateWithLifecycle()
    val liquidGlass by AppSettings.liquidGlass.collectAsStateWithLifecycle()
    val glassPerformance by AppSettings.glassPerformance.collectAsStateWithLifecycle()
    val progressiveBlur by AppSettings.progressiveBlur.collectAsStateWithLifecycle()
    val liquidGlassSupported = isGlassSupported()
    val fullNavigation by AppSettings.navigationFullLiquidGlass.collectAsStateWithLifecycle()
    val clarity by AppSettings.navigationGlassClarity.collectAsStateWithLifecycle()
    val outlines by AppSettings.navigationGlassOutlines.collectAsStateWithLifecycle()
    val lyricsBlur by AppSettings.lyricsBlur.collectAsStateWithLifecycle()
    val animatedCanvas by AppSettings.animatedCanvas.collectAsStateWithLifecycle()
    val canvasOverCellular by AppSettings.canvasOverCellular.collectAsStateWithLifecycle()
    val signatureApiEnabled by AppSettings.signatureApiEnabled.collectAsStateWithLifecycle()
    val signatureApiUrl by AppSettings.signatureApiUrl.collectAsStateWithLifecycle()
    val fullBleedArtwork by AppSettings.fullBleedArtwork.collectAsStateWithLifecycle()
    val portraitCoverArt by AppSettings.portraitCoverArt.collectAsStateWithLifecycle()
    val fullBleedDetailArtwork by AppSettings.fullBleedDetailArtwork.collectAsStateWithLifecycle()
    val showTotalDuration by AppSettings.showTotalDuration.collectAsStateWithLifecycle()
    val hideLyricsPreview by AppSettings.hideLyricsPreview.collectAsStateWithLifecycle()
    val playerTheme by AppSettings.playerTheme.collectAsStateWithLifecycle()
    val playerControlStyle by AppSettings.playerControlStyle.collectAsStateWithLifecycle()
    val hapticFeedback by AppSettings.hapticFeedbackEnabled.collectAsStateWithLifecycle()
    val syncedLyrics by AppSettings.syncedLyrics.collectAsStateWithLifecycle()
    val lyricsSources by AppSettings.lyricsSources.collectAsStateWithLifecycle()
    val translationLanguage by AppSettings.translationLanguage.collectAsStateWithLifecycle()
    val theme by AppSettings.themeMode.collectAsStateWithLifecycle()
    val amoledPalette by AppSettings.amoledPalette.collectAsStateWithLifecycle()
    val hideStatusBar by AppSettings.hideStatusBar.collectAsStateWithLifecycle()
    val lockScreenPlayer by AppSettings.lockScreenPlayer.collectAsStateWithLifecycle()
    val lockScreenWhenPaused by AppSettings.lockScreenWhenPaused.collectAsStateWithLifecycle()
    val lockScreenLargeClock by AppSettings.lockScreenLargeClock.collectAsStateWithLifecycle()
    val lockScreenAnimatedArtwork by AppSettings.lockScreenAnimatedArtwork.collectAsStateWithLifecycle()
    val lockScreenTallArtwork by AppSettings.lockScreenTallArtwork.collectAsStateWithLifecycle()
    val lockScreenQuickActions by AppSettings.lockScreenQuickActions.collectAsStateWithLifecycle()
    val lockScreenKeepAwake by AppSettings.lockScreenKeepAwake.collectAsStateWithLifecycle()
    val appFont by AppSettings.appFont.collectAsStateWithLifecycle()
    val sessionId by AppSettings.audioSessionId.collectAsStateWithLifecycle()
    val outputPcmMode by AppSettings.outputPcmMode.collectAsStateWithLifecycle()
    val preferUsbDac by AppSettings.preferUsbDac.collectAsStateWithLifecycle()
    val bitPerfectMode by AppSettings.bitPerfectMode.collectAsStateWithLifecycle()
    val bitPerfectStatus by BitPerfectOutput.status.collectAsStateWithLifecycle()
    val bitPerfectReady by BitPerfectOutput.ready.collectAsStateWithLifecycle()
    val dacVolume by BitPerfectOutput.hardwareVolume.collectAsStateWithLifecycle()
    val usbAllowFixedVolume by AppSettings.usbAllowFixedVolume.collectAsStateWithLifecycle()
    val convertForLimitedDac by AppSettings.convertForLimitedDac.collectAsStateWithLifecycle()
    val loudnessNormalization by AppSettings.loudnessNormalization.collectAsStateWithLifecycle()
    val loudnessOffOnSpeaker by AppSettings.loudnessOffOnSpeaker.collectAsStateWithLifecycle()
    val replayGainMode by AppSettings.replayGainMode.collectAsStateWithLifecycle()
    val outputStatus by AudioOutputStatus.current.collectAsStateWithLifecycle()
    val playingFormat by NerdStats.current.collectAsStateWithLifecycle()
    val playingDolbyAtmos = playingFormat?.isDolbyAtmos == true
    val cacheLimitBytes by AppSettings.audioCacheLimitBytes.collectAsStateWithLifecycle()
    val downloadQuality by AppSettings.downloadQuality.collectAsStateWithLifecycle()
    val wifiOnlyDownloads by AppSettings.wifiOnlyDownloads.collectAsStateWithLifecycle()
    val exportDownloads by AppSettings.exportDownloads.collectAsStateWithLifecycle()
    val syncDownloadedPlaylists by AppSettings.syncDownloadedPlaylists.collectAsStateWithLifecycle()
    val downloadLikedSongs by AppSettings.downloadLikedSongs.collectAsStateWithLifecycle()
    val stopOnTaskRemoved by AppSettings.stopOnTaskRemoved.collectAsStateWithLifecycle()
    val hideVolumeBar by AppSettings.hideVolumeBar.collectAsStateWithLifecycle()
    val hidePlayerHandle by AppSettings.hidePlayerHandle.collectAsStateWithLifecycle()
    val keepScreenOn by AppSettings.keepScreenOn.collectAsStateWithLifecycle()
    val hideStatusBarInPlayer by AppSettings.hideStatusBarInPlayer.collectAsStateWithLifecycle()
    val hideSongStatus by AppSettings.hideSongStatus.collectAsStateWithLifecycle()
    val showQueueHistory by AppSettings.showQueueHistory.collectAsStateWithLifecycle()
    val swipeToPlayNext by AppSettings.swipeToPlayNext.collectAsStateWithLifecycle()
    val dontRepeatSuggestions by AppSettings.dontRepeatSuggestions.collectAsStateWithLifecycle()
    val preferMusicOnly by AppSettings.preferMusicOnly.collectAsStateWithLifecycle()
    val squareVideoThumbnails by AppSettings.squareVideoThumbnails.collectAsStateWithLifecycle()
    val hideRecents by AppSettings.hideRecents.collectAsStateWithLifecycle()
    val hideHomeVideos by AppSettings.hideHomeVideos.collectAsStateWithLifecycle()
    val intelligenceEnabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val autoplayEnabled by AppSettings.autoplay.collectAsStateWithLifecycle()
    val learned by IntelligenceMemory.snapshot.collectAsStateWithLifecycle()
    val aiDiagnostics by IntelligenceMemory.diagnostics.collectAsStateWithLifecycle()
    var confirmClearIntelligence by remember { mutableStateOf(false) }
    var clearingIntelligence by remember { mutableStateOf(false) }
    var intelligencePage by rememberSaveable { mutableStateOf<IntelligenceSettingsPage?>(null) }
    var intelligenceParent by rememberSaveable { mutableStateOf<IntelligenceSettingsPage?>(null) }
    fun openIntelligencePage(page: IntelligenceSettingsPage?, parent: IntelligenceSettingsPage? = null) {
        intelligenceParent = parent
        intelligencePage = page
    }

    val displayedDestination = intelligencePage
    val intelligenceDetailScroll = key(section) {
        val destinations = listOf(null) + IntelligenceSettingsPage.entries
        destinations.associateWith { destination ->
            key(destination) { rememberScrollState() }
        }.getValue(displayedDestination)
    }
    val closeIntelligencePage: () -> Unit = { openIntelligencePage(intelligenceParent) }
    BackHandler(enabled = intelligencePage != null && !confirmClearIntelligence) {
        closeIntelligencePage()
    }
    val hideTopPicks by AppSettings.hideTopPicks.collectAsStateWithLifecycle()
    val hideHomeMoods by AppSettings.hideHomeMoods.collectAsStateWithLifecycle()
    val smartVersionAlignment by AppSettings.smartVersionAlignment.collectAsStateWithLifecycle()
    val filterNonMusicAudio by AppSettings.filterNonMusicAudio.collectAsStateWithLifecycle()
    val localMusicFolderUri by AppSettings.localMusicFolderUri.collectAsStateWithLifecycle()
    val highPerformanceMode by AppSettings.highPerformanceMode.collectAsStateWithLifecycle()
    val performanceRefreshRate by AppSettings.performanceRefreshRate.collectAsStateWithLifecycle()
    val currentDisplay = LocalView.current.display
    val supportedRefreshRates = remember(currentDisplay) {
        currentDisplay.supportedPerformanceRefreshRates()
    }
    val selectedPerformanceRefreshRate = remember(currentDisplay, performanceRefreshRate) {
        currentDisplay.resolvePerformanceRefreshRate(performanceRefreshRate)
    }

    LaunchedEffect(selectedPerformanceRefreshRate, performanceRefreshRate) {
        if (selectedPerformanceRefreshRate != performanceRefreshRate) {
            AppSettings.setPerformanceRefreshRate(selectedPerformanceRefreshRate)
        }
    }

    // Scrobbling states
    val lastfmEnabled by AppSettings.lastfmEnabled.collectAsStateWithLifecycle()
    val lastfmUsername by AppSettings.lastfmUsername.collectAsStateWithLifecycle()
    val lastfmSessionKey by AppSettings.lastfmSessionKey.collectAsStateWithLifecycle()
    val lastfmScrobbleEnabled by AppSettings.lastfmScrobbleEnabled.collectAsStateWithLifecycle()
    val lastfmNowPlayingEnabled by AppSettings.lastfmNowPlaying.collectAsStateWithLifecycle()
    val scrobbleMinDuration by AppSettings.scrobbleMinDuration.collectAsStateWithLifecycle()
    val scrobbleDelayPercent by AppSettings.scrobbleDelayPercent.collectAsStateWithLifecycle()
    val scrobbleDelaySeconds by AppSettings.scrobbleDelaySeconds.collectAsStateWithLifecycle()
    val listenBrainzEnabled by AppSettings.listenBrainzEnabled.collectAsStateWithLifecycle()
    val listenBrainzToken by AppSettings.listenBrainzToken.collectAsStateWithLifecycle()

    val replayGenres by AppSettings.replayGenres.collectAsStateWithLifecycle()
    val shareUsageData by AppSettings.shareUsageData.collectAsStateWithLifecycle()

    // Read here so the row can say "In a party · ABC123" rather than making
    // somebody open the screen to find out whether they are still in one.
    val party by ListenTogether.state.collectAsStateWithLifecycle()
    val localPhoto by LocalProfile.photoUri.collectAsStateWithLifecycle()
    val localName by LocalProfile.displayName.collectAsStateWithLifecycle()

    // Filters the rows below — see [SettingsSearch]. Blank shows everything,
    // exactly as if the field weren't there.
    // Saveable so a search survives a trip into one of the pages it found.
    var searchQuery by rememberSaveable { mutableStateOf("") }
    // What the last export or import did, shown on the row that did it rather
    // than as a toast: a backup is the one action here whose outcome nobody can
    // check by looking at the app afterwards. Held per direction, or an import's
    // result reports itself under the word "Export".
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var importStatus by remember { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<Backup.BackupFile?>(null) }
    var confirmClearAnalyses by remember { mutableStateOf(false) }
    var clearingAnalyses by remember { mutableStateOf(false) }
    var analysisRefresh by remember { mutableStateOf(0) }
    var confirmClearSongCache by remember { mutableStateOf(false) }
    var showPerformanceWarning by remember { mutableStateOf(false) }
    var showPerformanceConfirmation by remember { mutableStateOf(false) }
    val backupScope = rememberCoroutineScope()
    var backupBusy by remember { mutableStateOf(false) }
    var requestBackupPassword by remember { mutableStateOf(false) }
    var showGoogleDriveRecovery by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openWelcomeBackup) {
        if (openWelcomeBackup) {
            showGoogleDriveRecovery = true
            onWelcomeBackupOpened()
        }
    }
    val driveState by GoogleDriveAuthManager.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        GoogleDriveAuthManager.initialize(context.applicationContext)
    }
    var pendingExportPassword by remember { mutableStateOf<CharArray?>(null) }
    var encryptedImport by remember { mutableStateOf<Uri?>(null) }
    val exportPassword = pendingExportPassword
    DisposableEffect(exportPassword) {
        onDispose { exportPassword?.fill('\u0000') }
    }

    fun readBackup(source: Uri, password: CharArray? = null) {
        backupBusy = true
        importStatus = null
        exportStatus = null
        backupScope.launch {
            try {
                Backup.preview(context, source, password).fold(
                    onSuccess = { pendingImport = it },
                    onFailure = { error ->
                        when (error) {
                            is BackupEncryption.PasswordRequired -> encryptedImport = source
                            is BackupEncryption.AuthenticationFailed -> {
                                importStatus = uiResources.getString(R.string.backup_unlock_failed)
                                encryptedImport = source
                            }
                            else -> importStatus = uiResources.getString(
                                R.string.import_failed, error.message ?: uiResources.getString(R.string.unknown_error),
                            )
                        }
                    },
                )
            } finally {
                password?.fill('\u0000')
                backupBusy = false
            }
        }
    }

    val batterySettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        showPerformanceConfirmation = true
    }
    val localMusicFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { folder ->
        if (folder == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                folder,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        AppSettings.setLocalMusicFolderUri(folder.toString())
    }

    /**
     * Both halves go through the system document picker rather than a path of
     * this app's own choosing. That is what puts the file somewhere the user can
     * actually find it — Drive, Files, a folder they already back up — and it
     * means neither direction needs a storage permission, since the grant
     * arrives with the document they picked.
     */
    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { target ->
        val password = pendingExportPassword?.takeIf { target != null }?.copyOf()
        pendingExportPassword?.fill('\u0000')
        pendingExportPassword = null
        if (target == null) {
            backupBusy = false
            return@rememberLauncherForActivityResult
        }
        if (password == null) {
            backupBusy = false
            exportStatus = uiResources.getString(R.string.backup_create_again)
            return@rememberLauncherForActivityResult
        }
        backupScope.launch {
            try {
                exportStatus = Backup.exportTo(context, target, password).fold(
                    onSuccess = { months ->
                        uiResources.getString(R.string.export_succeeded, context.countOfMonths(months))
                    },
                    onFailure = {
                        uiResources.getString(R.string.export_failed, it.message ?: uiResources.getString(R.string.unknown_error))
                    },
                )
            } finally {
                password.fill('\u0000')
                backupBusy = false
            }
        }
    }
    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { source ->
        backupBusy = false
        if (source != null) readBackup(source)
    }
    fun launchImportPicker() {
        backupBusy = true
        try {
            importPicker.launch(arrayOf("*/*"))
        } catch (_: android.content.ActivityNotFoundException) {
            backupBusy = false
            exportStatus = null
            importStatus = uiResources.getString(R.string.backup_picker_missing)
        }
    }
    var showListenBrainzTokenDialog by remember { mutableStateOf(false) }
    var showLastfmLoginDialog by remember { mutableStateOf(false) }
    val scrobbleScope = rememberCoroutineScope()

    val version = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "1.0"
    }

    // Made fresh on every pass rather than remembered: it tallies the rows
    // that answered to the query, and that tally has to start from zero each
    // time the query changes.
    //
    // A category page shows all of its rows, so it searches for nothing. The
    // main page searches every category at once: typed into, it lays out the
    // rows that answer from all of them, as the single page Settings once was.
    val search = SettingsSearch(if (section == null) searchQuery else "", inPage = section != null, target = searchTarget)
    val searching = section == null && searchQuery.isNotBlank()
    val lockCategoryTitle = stringResource(SettingsCategory.LOCK_SCREEN.title)
    val sourcesTitle = stringResource(R.string.source)
    val fontsCategoryTitle = stringResource(SettingsCategory.FONTS.title)
    // An exact destination-name search should navigate to the destination, not
    // simultaneously show its live controls (the lock master switch may launch
    // Android permission settings). Individual, more specific searches still
    // return their matching preference rows.
    val exactDestinationSearch = searching && (
        searchQuery.trim().equals(sourcesTitle, ignoreCase = true) ||
            searchQuery.trim().equals(lockCategoryTitle, ignoreCase = true) ||
            searchQuery.trim().equals(fontsCategoryTitle, ignoreCase = true)
        )
    fun shows(category: SettingsCategory): Boolean {
        search.category = category
        return (category != SettingsCategory.DOWNLOADS || AurelisFeatures.DOWNLOADS_SETTINGS) &&
            (section == category || (searching && !exactDestinationSearch))
    }
    val watchAvailable = remember { WatchInstaller.available(context) }

    // What is left after a keystroke is a different list, and the offset the
    // last one was scrolled to means nothing in it.
    val scrollState = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
    var isFirstSearchComposition by remember { mutableStateOf(true) }
    LaunchedEffect(searchQuery) {
        if (isFirstSearchComposition) {
            // Skip the initial composition — on Activity recreation, and on
            // coming back from a page opened here: rememberSaveable already
            // restored the scroll position and the query it belongs to.
            isFirstSearchComposition = false
        } else {
            isFirstSearchComposition = false
            scrollState.scrollTo(0)
        }
    }

    val autoMixControls: @Composable (SettingsSearch) -> Unit = { autoMixSearch ->
        SearchableSettingsGroup(autoMixSearch) {
            val automixTitle = stringResource(R.string.smart_mix_title)
            row(automixTitle, "automix", "crossfade", "smart fade", "mix") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.Waves,
                        title = automixTitle,
                        badge = stringResource(R.string.intelligence_beta),
                        subtitle = if (smartFade) {
                            stringResource(R.string.automix_enabled_subtitle)
                        } else {
                            stringResource(R.string.automix_disabled_subtitle)
                        },
                        trailing = {
                            IosSwitch(
                                checked = smartFade,
                                onCheckedChange = AppSettings::setSmartFadeEnabled,
                            )
                        },
                        onClick = { AppSettings.setSmartFadeEnabled(!smartFade) },
                    )
                }
            }
            // BitChord's original AutoMix artwork preferences. The mini
            // transition is independent from the expanded player's cover.
            // Legacy experimental effect values remain readable in settings
            // storage but no longer appear as controls for the restored engine.
            if (smartFade) {
                val artworkTitle = stringResource(R.string.automix_artwork_transition)
                row(artworkTitle, "automix", "cover", "animation", "artwork") {
                    SettingsSubRow(
                        title = artworkTitle,
                        subtitle = stringResource(R.string.automix_artwork_transition_subtitle),
                        checked = autoMixArtworkEnabled,
                        onCheckedChange = AppSettings::setAutoMixArtworkEnabled,
                    )
                }
                val miniArtworkTitle = stringResource(R.string.automix_mini_artwork_transition)
                row(miniArtworkTitle, "automix", "mini player", "cover") {
                    SettingsSubRow(
                        title = miniArtworkTitle,
                        subtitle = stringResource(R.string.automix_mini_artwork_transition_subtitle),
                        checked = autoMixMiniArtworkEnabled,
                        onCheckedChange = AppSettings::setAutoMixMiniArtworkEnabled,
                    )
                }
            }
            val automixPerformanceTitle = stringResource(R.string.automix_performance)
            row(automixPerformanceTitle, "cpu", "battery") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.Tune,
                        title = automixPerformanceTitle,
                        subtitle = stringResource(R.string.automix_performance_subtitle),
                        value = automixPerformance.localizedLabel(),
                        onClick = { onOpenChoice(SettingsChoiceKind.AUTOMIX_PERFORMANCE) },
                    )
                }
            }
        }
    }

    val lightSettingsMotion = glassPerformance || reduceDynamicBlur
    val showIntelligenceNav = section == SettingsCategory.INTELLIGENCE
    val studioLayout = displayedDestination != null && displayedDestination != IntelligenceSettingsPage.PLAYBACK_AUTOMIX
    val pageMotionReduced = reduceAnimation || (studioLayout &&
        (!visible || lightSettingsMotion || !android.animation.ValueAnimator.areAnimatorsEnabled()))
    val entrance = remember(section, displayedDestination, pageMotionReduced, lightSettingsMotion) {
        Animatable(if (pageMotionReduced) 1f else 0f)
    }
    LaunchedEffect(entrance) {
        if (!pageMotionReduced) entrance.animateTo(1f, tween(if (studioLayout) 220 else if (lightSettingsMotion) 150 else 240))
    }
    val pageTitle = displayedDestination?.title ?: section?.title ?: R.string.settings
    SettingsPageLayout(
        studioLayout = studioLayout,
        studioNavigation = showIntelligenceNav,
        title = stringResource(pageTitle),
        destinationKey = displayedDestination?.name ?: if (showIntelligenceNav) "studio-home" else null,
        root = section == null && displayedDestination == null,
        scrollState = if (showIntelligenceNav || displayedDestination != null) intelligenceDetailScroll else scrollState,
        onNavigateBack = if (displayedDestination == null) onClose else closeIntelligencePage,
        contentModifier = if (studioLayout && !pageMotionReduced) Modifier.graphicsLayer {
            alpha = 0.85f + entrance.value * 0.15f
            translationY = (1f - entrance.value) * 6.dp.toPx()
        } else Modifier,
        footer = {},
        modifier = modifier.graphicsLayer {
            val startAlpha = if (lightSettingsMotion) 0.84f else 0.70f
            alpha = if (studioLayout) 1f else startAlpha + entrance.value * (1f - startAlpha)
            translationY = if (lightSettingsMotion || studioLayout) 0f else (1f - entrance.value) * 8.dp.toPx()
        },
    ) {
        when (displayedDestination) {
            IntelligenceSettingsPage.ACTIVITY -> IntelligenceActivityPanel(
                onUpcoming = { openIntelligencePage(IntelligenceSettingsPage.UPCOMING, displayedDestination) },
                onMixes = { openIntelligencePage(IntelligenceSettingsPage.MIXES, displayedDestination) },
                lyricsProviderStates = lyricsProviderStates,
                lyricsSource = lyricsSource,
                reduceMotion = pageMotionReduced,
                enabled = intelligenceEnabled,
                storageError = aiDiagnostics.storageError,
            )
            IntelligenceSettingsPage.TASTES -> IntelligenceTastesPanel(
                learned, pageMotionReduced, onOpenReplay,
                accountName = if (signedIn) account?.name.orEmpty() else null,
                accountPhoto = if (signedIn) account?.thumbnailUrl else null,
            )
            IntelligenceSettingsPage.PREFERENCES -> {
                IntelligenceControlPanel(
                    enabled = intelligenceEnabled,
                    autoplayEnabled = autoplayEnabled,
                    mixingEnabled = smartFade,
                    clearing = clearingIntelligence,
                    canClear = learned.tracks.isNotEmpty() || aiDiagnostics.storageError ||
                    aiDiagnostics.homeRuns > 0 || aiDiagnostics.autoplayRuns > 0,
                    reduceMotion = pageMotionReduced,
                    onClear = { confirmClearIntelligence = true },
                )
            }
            IntelligenceSettingsPage.TECHNICAL -> {
                StudioAuditPanel(pageMotionReduced, initiallyExpanded = true)
                StudioResourcePanel(visible = studioLayout && visible, reduceMotion = pageMotionReduced)
                StreamIntelligenceStatusCard(pageMotionReduced)
                StudioStreamActivity(pageMotionReduced)
            }
            IntelligenceSettingsPage.UPCOMING -> IntelligenceUpcomingPanel(pageMotionReduced)
            IntelligenceSettingsPage.MIXES -> IntelligenceMixesPanel(pageMotionReduced)
            IntelligenceSettingsPage.PLAYBACK_AUTOMIX -> autoMixControls(SettingsSearch("", inPage = true))
            null -> Unit
        }
        if (displayedDestination != null) return@SettingsPageLayout
        if (showIntelligenceNav) {
            AnthropicControlPanel(
                enabled = intelligenceEnabled,
                autoplayEnabled = autoplayEnabled,
                mixingEnabled = smartFade,
                automixPerformanceLabel = automixPerformance.localizedLabel(),
                clearing = clearingIntelligence,
                canClear = learned.tracks.isNotEmpty() || aiDiagnostics.storageError ||
                    aiDiagnostics.homeRuns > 0 || aiDiagnostics.autoplayRuns > 0,
                visible = visible,
                reduceMotion = pageMotionReduced,
                onOpenAutomixPerformance = { onOpenChoice(SettingsChoiceKind.AUTOMIX_PERFORMANCE) },
                onClear = { confirmClearIntelligence = true },
            )
            return@SettingsPageLayout
        }
        search.category = null
        search.hits.clear()
        search.anyMatch = false
        if (section == null) {
            val settingsFocus = LocalFocusManager.current
            SettingsSearchBox(searchQuery) { searchQuery = it }

            val accountTitle = stringResource(R.string.account_integrations)
            val profileTitle = if (signedIn) account?.name.orEmpty() else localName
            val profileSubtitle = if (signedIn) {
                account?.email?.takeIf { it.isNotBlank() } ?: stringResource(R.string.signed_in)
            } else {
                stringResource(R.string.local_profile_title)
            }
            val avatarUrl = if (signedIn) account?.thumbnailUrl else localPhoto
            val partyTitle = stringResource(R.string.listen_together)
            val partyStatus = party.code?.let { stringResource(R.string.listen_together_in_party, it) }
            val partySize = party.members.size.takeIf { party.inParty && it > 1 }
            val partyTint = settingsIconColor(0xFFBA68C8, 0xFF6A1B9A)
            if (!searching) {
                SettingsGroup(topSpacing = 12.dp) {
                    SettingsProfileCard(
                        title = profileTitle.ifBlank {
                            if (signedIn) accountTitle else stringResource(R.string.local_profile_title)
                        },
                        subtitle = settingsDistinctions() ?: profileSubtitle.takeIf { signedIn || profileTitle.isNotBlank() },
                        avatarUrl = avatarUrl,
                        onClick = onAccountScrobbling,
                    )
                }
                SettingsCategoryList(onOpen = onOpenSection)
                SettingsGroup(topSpacing = 24.dp) {
                    SettingsDestination(
                        icon = R.drawable.settings_music_sources,
                        tint = settingsIconColor(0xFF4DB6AC, 0xFF00796B),
                        title = sourcesTitle,
                        onClick = onSources,
                    )
                    if (AurelisFeatures.LISTEN_TOGETHER_SETTINGS) {
                        RowDivider(leadingIcon = true)
                        SettingsDestination(
                            icon = R.drawable.settings_listen_together,
                            tint = partyTint,
                            title = partyTitle,
                            status = partyStatus,
                            badge = partySize?.toString(),
                            onClick = onListenTogether,
                        )
                    }
                }
            } else {
                SearchableSettingsGroup(search, topSpacing = 12.dp) {
                    val sourcesSubtitle = stringResource(R.string.sources_subtitle)
                    row(sourcesTitle, sourcesSubtitle, "sources", "addon", "provider", "proveedor", "jiosaavn", "fuentes") {
                        SettingsDestination(
                            icon = R.drawable.settings_music_sources,
                            tint = settingsIconColor(0xFF4DB6AC, 0xFF00796B),
                            title = sourcesTitle,
                            navigationTag = "settings_search_sources",
                            status = sourcesSubtitle,
                            onClick = {
                                settingsFocus.clearFocus()
                                onSources()
                            },
                        )
                    }
                    val lockTitle = lockCategoryTitle
                    row(lockTitle, "lock screen", "lockscreen", "keyguard", "pantalla de bloqueo") {
                        SettingsDestination(
                            icon = SettingsCategory.LOCK_SCREEN.glyph,
                            tint = settingsIconColor(SettingsCategory.LOCK_SCREEN.darkIcon, SettingsCategory.LOCK_SCREEN.lightIcon),
                            title = lockTitle,
                            navigationTag = "settings_search_lock_screen",
                            onClick = {
                                settingsFocus.clearFocus()
                                onOpenSection(SettingsCategory.LOCK_SCREEN)
                            },
                        )
                    }
                    val fontsTitle = fontsCategoryTitle
                    row(fontsTitle, "font", "typeface", "typography") {
                        SettingsDestination(
                            icon = SettingsCategory.FONTS.glyph,
                            tint = settingsIconColor(SettingsCategory.FONTS.darkIcon, SettingsCategory.FONTS.lightIcon),
                            title = fontsTitle,
                            navigationTag = "settings_search_fonts",
                            onClick = {
                                settingsFocus.clearFocus()
                                onOpenSection(SettingsCategory.FONTS)
                            },
                        )
                    }
                    row(accountTitle, profileTitle, profileSubtitle, "profile", "scrobbling", "last.fm", "listenbrainz") {
                        SettingsDestination(
                            icon = R.drawable.settings_profile,
                            tint = MaterialTheme.colorScheme.primary,
                            title = accountTitle,
                            status = profileTitle.ifBlank { profileSubtitle },
                            onClick = onAccountScrobbling,
                        )
                    }
                    if (AurelisFeatures.LISTEN_TOGETHER_SETTINGS) {
                        row(partyTitle, "jam", "party", "sync", "friends") {
                            SettingsDestination(
                                icon = R.drawable.settings_listen_together,
                                tint = partyTint,
                                title = partyTitle,
                                status = partyStatus,
                                badge = partySize?.toString(),
                                onClick = onListenTogether,
                            )
                        }
                    }
                }
            }

            if (!searching && watchAvailable) {
                SettingsGroup {
                    WearOsSettingsRow(onClick = onWearOs)
                }
            }
        }

        // The row that used to sit at the top of this group was called
        // "Lossless / HQ Audio" and toggled `SourceRegistry.setModuleEnabled` —
        // it switched the *module source* on and off, not lossless. Sources
        // above lists that as the module's own row now. Lossless itself is no
        // longer a setting at all — see
        // [SourceResolver.requestForNow][com.music.aurelis.data.sources.SourceResolver.requestForNow].
        if (shows(SettingsCategory.AUDIO_QUALITY)) SearchableSettingsGroup(search, header = stringResource(R.string.audio_quality)) {
            if (AurelisFeatures.ADVANCED_STREAMING_SETTINGS) {
                // Provider management lives at the root. Direct streaming remains an audio preference.
                val directSourceTitle = stringResource(R.string.direct_source_stream)
                // Drawn like the animated-cover cellular line: no icon, no divider.
                row(directSourceTitle, "addon", "direct", "prefetch", "read-ahead", divided = false) {
                    // Off for the length of a party: holding every fetch until a
                    // track is about to play would leave this phone behind the
                    // others at each sync — see [DirectSourceGate.isActive].
                    SettingsSubRow(
                        title = directSourceTitle,
                        checked = directSourceStream && !party.inParty,
                        onCheckedChange = AppSettings::setDirectSourceStream,
                        subtitle = stringResource(R.string.direct_source_stream_in_party).takeIf { party.inParty },
                        enabled = !party.inParty,
                    )
                }
                val onWifiTitle = stringResource(R.string.on_wifi)
                row(onWifiTitle, "wi-fi", "streaming quality") {
                    SettingsRow(
                        icon = SfIcons.Wifi,
                        title = onWifiTitle,
                        badge = stringResource(R.string.in_use).takeIf { metered == false },
                        value = wifiQuality.localizedLabel(),
                        onClick = { onOpenChoice(SettingsChoiceKind.AUDIO_QUALITY_WIFI) },
                    )
                }
                val onMobileDataTitle = stringResource(R.string.on_mobile_data)
                row(onMobileDataTitle, "cellular", "streaming quality") {
                    SettingsRow(
                        icon = SfIcons.SignalCellularAlt,
                        title = onMobileDataTitle,
                        badge = stringResource(R.string.in_use).takeIf { metered == true },
                        value = cellularQuality.localizedLabel(),
                        onClick = { onOpenChoice(SettingsChoiceKind.AUDIO_QUALITY_CELLULAR) },
                    )
                }
            }
            // Sits with the quality ceilings rather than with Playback: it
            // decides which version of a track gets fetched, the same question
            // the two rows above answer, and not how one is played back.
            //
            // Greyed rather than hidden where the device can't decode E-AC-3.
            // A missing row reads as a feature the app doesn't have; a disabled
            // one with a reason under it is the difference between "Aurelis
            // has no Atmos" and "this phone has no Dolby decoder", and only the
            // second is true. The stored preference is left untouched either
            // way — see [AppSettings.dolbyAtmos].
            val dolbyAtmosTitle = stringResource(R.string.dolby_atmos)
            row(dolbyAtmosTitle, "surround", "e-ac-3") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        iconPainter = painterResource(R.drawable.ic_dolby_atmos),
                        title = dolbyAtmosTitle,
                        subtitle = stringResource(
                            if (dolbyAtmosSupported) {
                                R.string.dolby_atmos_subtitle
                            } else {
                                R.string.dolby_atmos_unavailable
                            },
                        ),
                        enabled = dolbyAtmosSupported,
                        trailing = {
                            IosSwitch(
                                checked = dolbyAtmos && dolbyAtmosSupported,
                                onCheckedChange = AppSettings::setDolbyAtmos,
                                enabled = dolbyAtmosSupported,
                            )
                        },
                        onClick = { AppSettings.setDolbyAtmos(!dolbyAtmos) },
                    )
                }
            }
            // Spatial processing is an audio-quality option, alongside Dolby.
            // It remains controlled by the same preference and bypass rules.
            val autoPlayOnBluetoothTitle = stringResource(R.string.auto_play_on_bluetooth_connection)
            row(autoPlayOnBluetoothTitle, "bluetooth", "auto", "play", "headphones", "car") {
                val autoPlayOnBt by AppSettings.autoPlayOnBluetoothConnection.collectAsStateWithLifecycle()
                SettingsRow(
                    icon = SfIcons.Bluetooth,
                    title = autoPlayOnBluetoothTitle,
                    subtitle = stringResource(R.string.auto_play_on_bluetooth_connection_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = autoPlayOnBt,
                            onCheckedChange = AppSettings::setAutoPlayOnBluetoothConnection,
                        )
                    },
                    onClick = { AppSettings.setAutoPlayOnBluetoothConnection(!autoPlayOnBt) },
                )
            }
            val losslessBt by com.music.aurelis.playback.audio.LosslessOutput.state.collectAsStateWithLifecycle()
            val betterBtCodec = losslessBt.betterBluetoothCodec
            val currentBtCodec = losslessBt.bluetoothCodec
            if (betterBtCodec != null && currentBtCodec != null) {
                val upgradeTitle = stringResource(R.string.bt_codec_upgrade_title, betterBtCodec)
                row(upgradeTitle, "bluetooth", "ldac", "lhdc", "codec", "aac") {
                    val devOpts = remember {
                        com.music.aurelis.playback.audio.bluetooth.CodecSettings.developerOptionsEnabled(context)
                    }
                    SettingsRow(
                        icon = SfIcons.Bluetooth,
                        title = upgradeTitle,
                        subtitle = stringResource(
                            if (devOpts) R.string.bt_codec_upgrade_detail else R.string.bt_codec_upgrade_detail_enable,
                            betterBtCodec,
                            currentBtCodec,
                        ),
                        onClick = { com.music.aurelis.playback.audio.bluetooth.CodecSettings.open(context) },
                    )
                }
            }
            val spatialAudioTitle = stringResource(R.string.spatial_audio)
            row(spatialAudioTitle, "surround", "3d") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.SurroundSound,
                        title = spatialAudioTitle,
                        // Widening a JOC stream would fight the object-based mix
                        // Dolby has already spatialized, so the service holds this
                        // off for the duration of an Atmos track — see
                        // `PlaybackService.applySpatialAudioEnabled`. Said on the
                        // row because the switch stays where the listener left it,
                        // and a switch reading "on" over an effect that is not
                        // running is the same silent lie the equaliser screen used
                        // to tell.
                        subtitle = if (playingDolbyAtmos) {
                            stringResource(R.string.spatial_audio_atmos_subtitle)
                        } else {
                            stringResource(R.string.spatial_audio_subtitle)
                        },
                        trailing = {
                            IosSwitch(
                                checked = spatialAudio,
                                onCheckedChange = AppSettings::setSpatialAudio,
                            )
                        },
                        onClick = { AppSettings.setSpatialAudio(!spatialAudio) },
                    )
                }
            }
        }

        // Its own group rather than rows bolted onto the two above, because a
        // download is not a third kind of connection. The ceilings answer "what
        // does this minute cost"; these answer "what am I keeping, and when may
        // it be fetched" — and those two questions only make sense read
        // together, which is what puts them side by side here.
        if (shows(SettingsCategory.DOWNLOADS)) SearchableSettingsGroup(search, header = stringResource(R.string.downloads)) {
            val downloadQualityTitle = stringResource(R.string.download_quality)
            row(downloadQualityTitle, "offline", "lossless") {
                SettingsRow(
                    icon = SfIcons.Download,
                    title = downloadQualityTitle,
                    subtitle = stringResource(R.string.download_quality_subtitle, downloadQuality.perTrack),
                    value = downloadQuality.localizedLabel(),
                    onClick = { onOpenChoice(SettingsChoiceKind.DOWNLOAD_QUALITY) },
                )
            }
            // Reads as part of Download quality above it, not as a setting
            // of its own — same treatment as Play animated cover over
            // cellular gets under Animated cover art.
            val downloadWifiOnlyTitle = stringResource(R.string.download_wifi_only)
            row(downloadWifiOnlyTitle, "wi-fi", "cellular", divided = false) {
                SettingsSubRow(
                    title = downloadWifiOnlyTitle,
                    checked = wifiOnlyDownloads,
                    onCheckedChange = AppSettings::setWifiOnlyDownloads,
                    badge = stringResource(R.string.blocking).takeIf { wifiOnlyDownloads && metered == true },
                )
            }
            val exportDownloadsTitle = stringResource(R.string.export_compatible_downloads)
            row(exportDownloadsTitle, "music folder") {
                SettingsSubRow(
                    title = exportDownloadsTitle,
                    checked = exportDownloads,
                    onCheckedChange = AppSettings::setExportDownloads,
                    subtitle = "Music/Aurelis".takeIf { exportDownloads },
                )
            }
            val syncPlaylistsTitle = stringResource(R.string.sync_downloaded_playlists)
            row(syncPlaylistsTitle, "playlist", "new songs", "background", "automatic") {
                SettingsSubRow(
                    title = syncPlaylistsTitle,
                    checked = syncDownloadedPlaylists,
                    onCheckedChange = AppSettings::setSyncDownloadedPlaylists,
                    subtitle = stringResource(R.string.sync_downloaded_playlists_subtitle),
                )
            }
            val downloadLikedTitle = stringResource(R.string.download_liked_songs)
            row(downloadLikedTitle, "liked", "favorites", "automatic") {
                SettingsSubRow(
                    title = downloadLikedTitle,
                    checked = downloadLikedSongs,
                    onCheckedChange = AppSettings::setDownloadLikedSongs,
                    subtitle = stringResource(R.string.download_liked_songs_subtitle),
                )
            }
        }

        if (shows(SettingsCategory.PLAYBACK)) SearchableSettingsGroup(
            search,
            header = stringResource(R.string.playback),
        ) {
            val outputPrecisionTitle = stringResource(R.string.output_precision)
            row(outputPrecisionTitle, "pcm", "bit depth", "sample rate", "dac") {
                SettingsRow(
                    icon = SfIcons.GraphicEq,
                    title = outputPrecisionTitle,
                    subtitle = buildString {
                        append(outputStatus.sink)
                        append(" · ")
                        append(outputStatus.deviceName)
                        (outputStatus.actualSampleRateHz ?: outputStatus.sampleRatesHz.firstOrNull())
                            ?.let { append(" · ${it / 1000.0} kHz") }
                        append(" · ")
                        append(AudioOutputStatus.encodingLabel(outputStatus))
                    },
                )
                SegmentedControl(
                    options = OutputPcmMode.entries.map(OutputPcmMode::label),
                    selectedIndex = OutputPcmMode.entries.indexOf(outputPcmMode),
                    onSelect = { AppSettings.setOutputPcmMode(OutputPcmMode.entries[it]) },
                    modifier = Modifier.padding(start = if (LocalSettingsSheetStyle.current) ROW_INSET else TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                )
            }
            val preferUsbDacTitle = stringResource(R.string.prefer_usb_dac)
            row(preferUsbDacTitle, "headphone", "output") {
                SettingsSubRow(
                    title = preferUsbDacTitle,
                    checked = preferUsbDac,
                    onCheckedChange = AppSettings::setPreferUsbDac,
                    badge = stringResource(R.string.connected).takeIf { outputStatus.isUsb },
                )
            }
            val bitPerfectTitle = stringResource(R.string.bit_perfect_output)
            row(bitPerfectTitle, "usb", "dac", "exclusive", "hi-res", "bitperfect") {
                // The mode and the device it names can both be long, so they
                // go under the title rather than beside it, where they left
                // the title and status no room.
                SettingsRow(
                    icon = SfIcons.Usb,
                    title = bitPerfectTitle,
                    subtitleContent = {
                        Column {
                            Text(
                                text = bitPerfectSubtitle(bitPerfectMode, bitPerfectStatus),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = bitPerfectMode.localizedLabel(),
                                modifier = Modifier.padding(top = 2.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                    onClick = { onOpenChoice(SettingsChoiceKind.BIT_PERFECT) },
                )
            }
            // The DAC's own attenuator: the only volume direct USB has, since
            // nothing upstream may scale a sample. It and the row after it
            // belong to Bit-perfect output, so neither is divided from it.
            dacVolume?.let { volume ->
                val dacVolumeTitle = stringResource(R.string.dac_volume)
                row(dacVolumeTitle, "volume", "usb", "dac", divided = false) {
                    SliderRow(
                        icon = SfIcons.VolumeUp,
                        title = dacVolumeTitle,
                        subtitle = stringResource(R.string.dac_volume_subtitle),
                        value = "%.1f dB".format(volume.currentDb),
                        sliderValue = volume.currentDb.toFloat(),
                        onSliderValue = { BitPerfectOutput.setHardwareVolume(it.toDouble()) },
                        valueRange = volume.minDb.toFloat()..volume.maxDb.toFloat(),
                        steps = 0,
                    )
                }
            }
            if (bitPerfectMode == BitPerfectMode.USB_DIRECT) {
                val fixedVolumeTitle = stringResource(R.string.usb_allow_fixed_volume)
                row(fixedVolumeTitle, "volume", "usb", "dac", divided = false) {
                    SettingsSubRow(
                        title = fixedVolumeTitle,
                        subtitle = stringResource(R.string.usb_allow_fixed_volume_subtitle),
                        checked = usbAllowFixedVolume,
                        onCheckedChange = { on ->
                            if (on) onConfirmFixedVolume() else AppSettings.setUsbAllowFixedVolume(false)
                        },
                    )
                }
            }
            if (bitPerfectMode != BitPerfectMode.OFF && bitPerfectMode.isSupported) {
                val convertTitle = stringResource(R.string.convert_for_limited_dac)
                row(convertTitle, "convert", "resample", "usb", "dac", "bitperfect", divided = false) {
                    SettingsSubRow(
                        title = convertTitle,
                        subtitle = stringResource(R.string.convert_for_limited_dac_subtitle),
                        checked = convertForLimitedDac,
                        onCheckedChange = AppSettings::setConvertForLimitedDac,
                    )
                }
            }
        }
        if (shows(SettingsCategory.PLAYBACK)) SearchableSettingsGroup(
            search,
            searchHeader = stringResource(R.string.playback),
            topSpacing = 18.dp,
            footer = stringResource(R.string.bit_perfect_bypassed_footer).takeIf { bitPerfectReady },
        ) {
            val loudnessTitle = stringResource(R.string.loudness_normalization)
            row(loudnessTitle, "loudness", "volume", "normalize", "replaygain", "lufs") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.VolumeUp,
                        title = loudnessTitle,
                        subtitle = stringResource(R.string.loudness_normalization_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = loudnessNormalization,
                                onCheckedChange = AppSettings::setLoudnessNormalization,
                            )
                        },
                        onClick = { AppSettings.setLoudnessNormalization(!loudnessNormalization) },
                    )
                }
            }
            val replayGainAlbumTitle = stringResource(R.string.replaygain_album_mode)
            row(replayGainAlbumTitle, "replaygain", "album", "volume", "lufs") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsSubRow(
                        title = replayGainAlbumTitle,
                        subtitle = stringResource(R.string.replaygain_album_mode_subtitle),
                        checked = replayGainMode == ReplayGainMode.ALBUM,
                        onCheckedChange = { enabled ->
                            AppSettings.setReplayGainMode(
                                if (enabled) ReplayGainMode.ALBUM else ReplayGainMode.TRACK
                            )
                        },
                    )
                }
            }
            val loudnessSpeakerTitle = stringResource(R.string.loudness_off_on_speaker)
            row(loudnessSpeakerTitle, "loudness", "speaker", "normalize") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsSubRow(
                        title = loudnessSpeakerTitle,
                        checked = loudnessOffOnSpeaker,
                        onCheckedChange = AppSettings::setLoudnessOffOnSpeaker,
                    )
                }
            }
            // Automix decides its own length from each pair of tracks —
            // tempo, key, structure — so it replaces the manual slider rather
            // than needing it set to anything first.
            if (!smartFade) {
                val crossfadeTitle = stringResource(R.string.crossfade)
                row(crossfadeTitle, "fade", "gapless") {
                    BypassedByBitPerfect(bitPerfectReady) {
                        SliderRow(
                            icon = SfIcons.Waves,
                            title = crossfadeTitle,
                            subtitle = stringResource(R.string.crossfade_subtitle),
                            value = if (crossfade == 0) stringResource(R.string.off) else "${crossfade}s",
                            sliderValue = crossfade.toFloat(),
                            onSliderValue = { AppSettings.setCrossfadeSeconds(it.roundToInt()) },
                            valueRange = 0f..12f,
                            steps = 11,
                        )
                    }
                }
            }
            val skipSilenceTitle = stringResource(R.string.skip_silence)
            row(skipSilenceTitle, "silence") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.VolumeOff,
                        title = skipSilenceTitle,
                        // Silence skipping is Media3's own processor, and
                        // `DefaultAudioSink.configure` appends that processor list
                        // only on its 16-bit branch — the float branch gets the
                        // format converter and nothing else. So on a float track
                        // this switch really does nothing, and the row says so
                        // rather than letting someone toggle it and wonder. The
                        // equaliser is unaffected: it runs upstream of that sink.
                        subtitle = if (outputStatus.actualEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                            stringResource(R.string.skip_silence_float_subtitle)
                        } else {
                            stringResource(R.string.skip_silence_subtitle)
                        },
                        trailing = {
                            IosSwitch(
                                checked = skipSilence,
                                onCheckedChange = AppSettings::setSkipSilence,
                            )
                        },
                        onClick = { AppSettings.setSkipSilence(!skipSilence) },
                    )
                }
            }
        }
        if (shows(SettingsCategory.PLAYBACK)) SearchableSettingsGroup(
            search,
            searchHeader = stringResource(R.string.playback),
            topSpacing = 18.dp,
        ) {
            val hapticFeedbackTitle = stringResource(R.string.haptic_feedback)
            row(hapticFeedbackTitle, "haptic", "vibration", "feedback", "touch") {
                SettingsRow(
                    icon = SfIcons.SmartButton,
                    title = hapticFeedbackTitle,
                    subtitle = stringResource(R.string.haptic_feedback_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = hapticFeedback,
                            onCheckedChange = AppSettings::setHapticFeedbackEnabled,
                        )
                    },
                    onClick = { AppSettings.setHapticFeedbackEnabled(!hapticFeedback) },
                )
            }
            // The system panel is not listed here as well. A device with a
            // Dolby or Dirac panel has something Aurelis cannot reproduce and
            // keeps its row — but one level in, at the foot of the equaliser
            // screen, rather than as a second equaliser entry alongside ours.
            val equalizerTitle = stringResource(R.string.equalizer)
            row(equalizerTitle, "eq", "bass", "treble") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.Tune,
                        title = equalizerTitle,
                        subtitle = stringResource(R.string.equalizer_subtitle),
                        onClick = onEqualizer,
                    )
                }
            }
        }

        if (shows(SettingsCategory.INTELLIGENCE)) {
            val title = stringResource(R.string.intelligence_title)
            SearchableSettingsGroup(search) {
                row(title, "ia", "ai") {
                    SettingsRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = title,
                        onClick = { onOpenSection(SettingsCategory.INTELLIGENCE) },
                    )
                }
                // Keep the ASI pilot tools discoverable from their explicit developer search.
                if (searchQuery.trim().equals("ASI", ignoreCase = true)) {
                    row("ASI") {
                        SettingsRow(
                            icon = Icons.Rounded.Tune,
                            title = stringResource(R.string.studio_model_technical),
                            onClick = { openIntelligencePage(IntelligenceSettingsPage.TECHNICAL) },
                        )
                    }
                }
                val tastes = stringResource(R.string.studio_panel_tastes)
                val reviewTastes = stringResource(R.string.studio_panel_review_tastes)
                row(tastes, reviewTastes, stringResource(R.string.studio_panel_open_replay), "mis gustos", "my tastes") {
                    SettingsRow(icon = Icons.Rounded.FavoriteBorder, title = tastes,
                        onClick = { openIntelligencePage(IntelligenceSettingsPage.TASTES) })
                }
                val upcoming = stringResource(R.string.studio_panel_upcoming)
                row(upcoming, stringResource(R.string.studio_panel_view_upcoming), "siguiente canción", "next song", "cola", "queue", "autoplay") {
                    SettingsRow(icon = Icons.Rounded.PlaylistPlay, title = upcoming,
                        onClick = { openIntelligencePage(IntelligenceSettingsPage.UPCOMING) })
                }
                val mixes = stringResource(R.string.studio_panel_mixes)
                row(mixes, stringResource(R.string.studio_panel_view_mixes), "automix") {
                    SettingsRow(icon = Icons.Rounded.GraphicEq, title = mixes,
                        onClick = { openIntelligencePage(IntelligenceSettingsPage.MIXES) })
                }
                val preferences = stringResource(R.string.studio_panel_preferences)
                row(preferences, stringResource(R.string.studio_panel_continue), stringResource(R.string.studio_panel_mix),
                    stringResource(R.string.studio_panel_clear), stringResource(R.string.studio_panel_online)) {
                    SettingsRow(icon = Icons.Rounded.Tune, title = preferences,
                        onClick = { openIntelligencePage(IntelligenceSettingsPage.PREFERENCES) })
                }
            }
        }

        // AutoMix is now grouped alongside AutoPlay on the main Aurelis Intelligence screen.

        if (shows(SettingsCategory.CONTENT_PREFERENCES)) SearchableSettingsGroup(search, header = stringResource(R.string.content_preferences)) {
            val preferMusicOnlyTitle = stringResource(R.string.prefer_music_only)
            row(preferMusicOnlyTitle, "video", "audio", "music video", "convert", "song") {
                SettingsRow(
                    icon = SfIcons.Video,
                    title = preferMusicOnlyTitle,
                    subtitle = stringResource(R.string.prefer_music_only_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = preferMusicOnly,
                            onCheckedChange = AppSettings::setPreferMusicOnly,
                        )
                    },
                    onClick = { AppSettings.setPreferMusicOnly(!preferMusicOnly) },
                )
            }
            val hideRecentsTitle = stringResource(R.string.hide_recents)
            row(hideRecentsTitle, "recents", "recent", "history", "feed", "home") {
                SettingsRow(
                    icon = SfIcons.VisibilityOff,
                    title = hideRecentsTitle,
                    trailing = {
                        IosSwitch(
                            checked = hideRecents,
                            onCheckedChange = AppSettings::setHideRecents,
                        )
                    },
                    onClick = { AppSettings.setHideRecents(!hideRecents) },
                )
            }
            val customizeHomeTitle = stringResource(R.string.customize_home)
            row(customizeHomeTitle, "layout", "order", "sections", "home", "reorder") {
                SettingsRow(
                    icon = SfIcons.Tune,
                    title = customizeHomeTitle,
                    subtitle = stringResource(R.string.customize_home_subtitle),
                    onClick = onCustomizeHome,
                )
            }
            val speedDialTitle = stringResource(R.string.speed_dial)
            row(speedDialTitle, "speed dial", "listen again", "grid", "home") {
                val homeSpeedDial by AppSettings.homeSpeedDial.collectAsStateWithLifecycle()
                SettingsRow(
                    icon = SfIcons.AutoAwesome,
                    title = speedDialTitle,
                    subtitle = stringResource(R.string.speed_dial_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = homeSpeedDial,
                            onCheckedChange = AppSettings::setHomeSpeedDial,
                        )
                    },
                    onClick = { AppSettings.setHomeSpeedDial(!homeSpeedDial) },
                )
            }
            val hideHomeChipsTitle = stringResource(R.string.hide_home_chips)
            row(hideHomeChipsTitle, "chips", "categories", "tabs", "relax", "feed", "home") {
                val hideHomeChips by AppSettings.hideHomeChips.collectAsStateWithLifecycle()
                SettingsRow(
                    icon = SfIcons.VisibilityOff,
                    title = hideHomeChipsTitle,
                    trailing = {
                        IosSwitch(
                            checked = hideHomeChips,
                            onCheckedChange = AppSettings::setHideHomeChips,
                        )
                    },
                    onClick = { AppSettings.setHideHomeChips(!hideHomeChips) },
                )
            }
            val hideHomeVideosTitle = stringResource(R.string.hide_home_videos)
            row(hideHomeVideosTitle, "video", "music video", "feed", "home") {
                SettingsRow(
                    icon = SfIcons.VisibilityOff,
                    title = hideHomeVideosTitle,
                    subtitle = stringResource(R.string.hide_home_videos_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = hideHomeVideos,
                            onCheckedChange = AppSettings::setHideHomeVideos,
                        )
                    },
                    onClick = { AppSettings.setHideHomeVideos(!hideHomeVideos) },
                )
            }
            val hideTopPicksTitle = stringResource(R.string.hide_top_picks)
            row(hideTopPicksTitle, "top picks", "recommendations", "feed", "home") {
                SettingsRow(
                    icon = SfIcons.AutoAwesome,
                    title = hideTopPicksTitle,
                    trailing = {
                        IosSwitch(
                            checked = hideTopPicks,
                            onCheckedChange = AppSettings::setHideTopPicks,
                        )
                    },
                    onClick = { AppSettings.setHideTopPicks(!hideTopPicks) },
                )
            }
            val hideHomeMoodsTitle = stringResource(R.string.hide_home_moods)
            row(hideHomeMoodsTitle, "mood", "moods", "find your mood", "feed", "home") {
                SettingsRow(
                    icon = SfIcons.Star,
                    title = hideHomeMoodsTitle,
                    trailing = {
                        IosSwitch(
                            checked = hideHomeMoods,
                            onCheckedChange = AppSettings::setHideHomeMoods,
                        )
                    },
                    onClick = { AppSettings.setHideHomeMoods(!hideHomeMoods) },
                )
            }
            val squareVideoThumbnailsTitle = stringResource(R.string.square_video_thumbnails)
            row(squareVideoThumbnailsTitle, "video", "thumbnail", "cover", "artwork", "player") {
                SettingsRow(
                    icon = SfIcons.Apps,
                    title = squareVideoThumbnailsTitle,
                    subtitle = stringResource(R.string.square_video_thumbnails_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = squareVideoThumbnails,
                            onCheckedChange = AppSettings::setSquareVideoThumbnails,
                        )
                    },
                    onClick = { AppSettings.setSquareVideoThumbnails(!squareVideoThumbnails) },
                )
            }
        }

        if (shows(SettingsCategory.FONTS)) SearchableSettingsGroup(
            search, header = stringResource(R.string.settings_fonts),
        ) {
            for (font in AppFont.entries) {
                val label = font.localizedLabel()
                val description = font.description()
                row(label, description, "typeface", "typography", "font") {
                    val sample = com.music.aurelis.ui.theme.appTypography(font)
                    SettingsRow(
                        icon = SfIcons.Font,
                        title = label,
                        selected = font == appFont,
                        onClick = { AppSettings.setAppFont(font) },
                        subtitleContent = {
                            Column {
                                Text("Aurelis Music", style = MaterialTheme.typography.titleLarge.copy(fontFamily = sample.bodyLarge.fontFamily))
                                Text(description, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        },
                        trailing = {
                            if (font == appFont) Icon(SfIcons.Check, null, tint = MaterialTheme.colorScheme.primary)
                        },
                    )
                }
            }
        }
        if (shows(SettingsCategory.FONTS)) SearchableSettingsGroup(
            search,
            searchHeader = stringResource(R.string.settings_fonts),
            topSpacing = 18.dp,
        ) {
            val sizeLabel = stringResource(R.string.settings_font_size)
            row(sizeLabel, "scale", "accessibility") {
                val percent by AppSettings.fontPercent.collectAsStateWithLifecycle()
                SliderRow(
                    icon = SfIcons.Font,
                    title = sizeLabel,
                    value = "$percent%",
                    sliderValue = percent.toFloat(),
                    onSliderValue = { AppSettings.setFontPercent(it.roundToInt()) },
                    valueRange = 85f..135f,
                    steps = 9,
                )
            }
            val resetLabel = stringResource(R.string.reset_to_default)
            row(resetLabel) {
                SettingsRow(icon = SfIcons.History, title = resetLabel, onClick = AppSettings::resetTypography)
            }
        }
        if (shows(SettingsCategory.LOCK_SCREEN)) SearchableSettingsGroup(
            search,
            header = stringResource(R.string.lock_screen),
            footer = stringResource(R.string.lock_screen_footer),
        ) {
            val lockScreenPlayerTitle = stringResource(R.string.lock_screen_player)
            row(lockScreenPlayerTitle, "lock screen", "lockscreen", "keyguard", "player") {
                val context = LocalContext.current
                // Read again on every return to the app: the switch it needs is
                // turned on in the system's settings, not here.
                var lockAccess by remember { mutableStateOf(LockScreenAccess.granted(context)) }
                // Turning it on without the access sends the user to the system's page for
                // it, and the switch only goes on once they come back with it granted: back
                // without it (or by accident) leaves it off. Saveable, since that page can
                // outlive this activity's configuration.
                var enableOnReturn by rememberSaveable { mutableStateOf(false) }
                androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                    lockAccess = LockScreenAccess.granted(context)
                    if (enableOnReturn) {
                        enableOnReturn = false
                        if (lockAccess) AppSettings.setLockScreenPlayer(true)
                    }
                }
                val setLockScreenPlayer: (Boolean) -> Unit = { on ->
                    when {
                        !on -> AppSettings.setLockScreenPlayer(false)
                        lockAccess -> AppSettings.setLockScreenPlayer(true)
                        else -> {
                            // One switch at a time (MIUI has two after the overlay): each
                            // tap opens the next one still off.
                            enableOnReturn = true
                            LockScreenAccess.openNextMissing(context)
                        }
                    }
                }
                SettingsRow(
                    icon = SfIcons.Lock,
                    title = lockScreenPlayerTitle,
                    subtitle = stringResource(R.string.lock_screen_player_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = lockScreenPlayer,
                            onCheckedChange = setLockScreenPlayer,
                        )
                    },
                    onClick = { setLockScreenPlayer(!lockScreenPlayer) },
                )
                if (lockScreenPlayer && !lockAccess) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { LockScreenAccess.openNextMissing(context) }
                            .padding(start = ROW_INSET, end = ROW_INSET, top = 4.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.lock_screen_player_permission),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.lock_screen_player_permission_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Chevron()
                    }
                }
            }
            val lockScreenWhenPausedTitle = stringResource(R.string.lock_screen_when_paused)
            row(lockScreenWhenPausedTitle, "paused", "lock screen") {
                SettingsRow(
                    icon = SfIcons.PlayCircle,
                    title = lockScreenWhenPausedTitle,
                    enabled = lockScreenPlayer,
                    subtitle = stringResource(R.string.lock_screen_when_paused_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = lockScreenWhenPaused,
                            onCheckedChange = AppSettings::setLockScreenWhenPaused,
                            enabled = lockScreenPlayer,
                        )
                    },
                    onClick = { if (lockScreenPlayer) AppSettings.setLockScreenWhenPaused(!lockScreenWhenPaused) },
                )
            }
            val lockScreenClockTitle = stringResource(R.string.lock_screen_clock)
            row(lockScreenClockTitle, "clock", "time", "lock screen") {
                SettingsRow(
                    icon = SfIcons.Clock,
                    title = lockScreenClockTitle,
                    subtitle = stringResource(R.string.lock_screen_clock_subtitle),
                )
                SegmentedControl(
                    options = listOf(
                        stringResource(R.string.lock_screen_clock_large),
                        stringResource(R.string.lock_screen_clock_compact),
                    ),
                    selectedIndex = if (lockScreenLargeClock) 0 else 1,
                    onSelect = { AppSettings.setLockScreenLargeClock(it == 0) },
                    enabled = lockScreenPlayer,
                    modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                )
            }
            val lockScreenAnimatedArtworkTitle = stringResource(R.string.lock_screen_animated_artwork)
            row(lockScreenAnimatedArtworkTitle, "canvas", "animated", "video", "lock screen") {
                SettingsRow(
                    icon = SfIcons.Animation,
                    title = lockScreenAnimatedArtworkTitle,
                    enabled = lockScreenPlayer,
                    subtitle = stringResource(R.string.lock_screen_animated_artwork_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = lockScreenAnimatedArtwork,
                            onCheckedChange = AppSettings::setLockScreenAnimatedArtwork,
                            enabled = lockScreenPlayer,
                        )
                    },
                    onClick = { if (lockScreenPlayer) AppSettings.setLockScreenAnimatedArtwork(!lockScreenAnimatedArtwork) },
                )
            }
            val lockScreenTallArtworkTitle = stringResource(R.string.lock_screen_tall_artwork)
            row(lockScreenTallArtworkTitle, "artwork", "portrait", "cover", "lock screen") {
                SettingsRow(
                    icon = SfIcons.Fullscreen,
                    title = lockScreenTallArtworkTitle,
                    enabled = lockScreenPlayer,
                    subtitle = stringResource(R.string.lock_screen_tall_artwork_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = lockScreenTallArtwork,
                            onCheckedChange = AppSettings::setLockScreenTallArtwork,
                            enabled = lockScreenPlayer,
                        )
                    },
                    onClick = { if (lockScreenPlayer) AppSettings.setLockScreenTallArtwork(!lockScreenTallArtwork) },
                )
            }
            val lockScreenQuickActionsTitle = stringResource(R.string.lock_screen_quick_actions)
            row(lockScreenQuickActionsTitle, "flashlight", "torch", "camera", "lock screen") {
                SettingsRow(
                    icon = SfIcons.SmartButton,
                    title = lockScreenQuickActionsTitle,
                    enabled = lockScreenPlayer,
                    subtitle = stringResource(R.string.lock_screen_quick_actions_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = lockScreenQuickActions,
                            onCheckedChange = AppSettings::setLockScreenQuickActions,
                            enabled = lockScreenPlayer,
                        )
                    },
                    onClick = { if (lockScreenPlayer) AppSettings.setLockScreenQuickActions(!lockScreenQuickActions) },
                )
            }
            val lockScreenKeepAwakeTitle = stringResource(R.string.lock_screen_keep_awake)
            row(lockScreenKeepAwakeTitle, "awake", "screen on", "timeout", "lock screen") {
                SettingsRow(
                    icon = SfIcons.Brightness,
                    title = lockScreenKeepAwakeTitle,
                    enabled = lockScreenPlayer,
                    subtitle = stringResource(R.string.lock_screen_keep_awake_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = lockScreenKeepAwake,
                            onCheckedChange = AppSettings::setLockScreenKeepAwake,
                            enabled = lockScreenPlayer,
                        )
                    },
                    onClick = { if (lockScreenPlayer) AppSettings.setLockScreenKeepAwake(!lockScreenKeepAwake) },
                )
            }
        }
        if (shows(SettingsCategory.APPEARANCE)) SearchableSettingsGroup(search, header = stringResource(R.string.appearance)) {
            val themeTitle = stringResource(R.string.theme)
            row(themeTitle, "dark mode", "light mode") {
                SettingsRow(icon = Icons.Rounded.Brightness4, title = themeTitle)
                SegmentedControl(
                    options = ThemeMode.entries.map { it.localizedLabel() },
                    selectedIndex = ThemeMode.entries.indexOf(theme),
                    onSelect = { AppSettings.setThemeMode(ThemeMode.entries[it]) },
                    modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                )
            }
            row("AMOLED", "palette", "black", "oled") {
                SettingsRow(
                    icon = Icons.Rounded.Brightness4,
                    title = "AMOLED",
                    trailing = { IosSwitch(checked = amoledPalette, onCheckedChange = AppSettings::setAmoledPalette) },
                    onClick = { AppSettings.setAmoledPalette(!amoledPalette) },
                )
            }
            val hideStatusBarTitle = stringResource(R.string.hide_status_bar)
            row(hideStatusBarTitle, "status bar", "battery", "clock", "fullscreen", "barra de estado") {
                SettingsRow(
                    icon = Icons.Rounded.Brightness4,
                    title = hideStatusBarTitle,
                    subtitle = stringResource(R.string.hide_status_bar_subtitle),
                    trailing = { IosSwitch(checked = hideStatusBar, onCheckedChange = AppSettings::setHideStatusBar) },
                    onClick = { AppSettings.setHideStatusBar(!hideStatusBar) },
                )
            }
        }
        if (shows(SettingsCategory.APPEARANCE)) SearchableSettingsGroup(
            search,
            searchHeader = stringResource(R.string.appearance),
            topSpacing = 18.dp,
        ) {
            val reduceAnimationTitle = stringResource(R.string.reduce_animation)
            row(reduceAnimationTitle, "motion") {
                SettingsRow(
                    icon = SfIcons.MotionPhotosOff,
                    title = reduceAnimationTitle,
                    subtitle = stringResource(R.string.reduce_animation_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = reduceAnimation,
                            onCheckedChange = AppSettings::setReduceAnimation,
                        )
                    },
                    onClick = { AppSettings.setReduceAnimation(!reduceAnimation) },
                )
            }
            val reduceDynamicBlurTitle = stringResource(R.string.reduce_dynamic_blur)
            row(reduceDynamicBlurTitle, "blur", "performance") {
                SettingsRow(
                    icon = SfIcons.BlurOff,
                    title = reduceDynamicBlurTitle,
                    subtitle = stringResource(R.string.reduce_dynamic_blur_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = reduceDynamicBlur,
                            onCheckedChange = AppSettings::setReduceDynamicBlur,
                        )
                    },
                    onClick = { AppSettings.setReduceDynamicBlur(!reduceDynamicBlur) },
                )
            }
            val disableBlendEffectsTitle = stringResource(R.string.disable_blend_effects)
            row(disableBlendEffectsTitle, "blend", "blending", "colour", "color", "tint", "player", "menu") {
                SettingsRow(
                    icon = SfIcons.Gradient,
                    title = disableBlendEffectsTitle,
                    subtitle = stringResource(R.string.disable_blend_effects_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = disableBlendEffects,
                            onCheckedChange = AppSettings::setDisableBlendEffects,
                        )
                    },
                    onClick = { AppSettings.setDisableBlendEffects(!disableBlendEffects) },
                )
            }
            val liquidGlassTitle = stringResource(R.string.liquid_glass)
            row(liquidGlassTitle, "glass", "blur") {
                SettingsRow(
                    icon = SfIcons.AutoAwesome,
                    title = liquidGlassTitle,
                    subtitle = stringResource(
                        if (liquidGlassSupported) {
                            R.string.liquid_glass_subtitle
                        } else {
                            R.string.liquid_glass_unavailable
                        },
                    ),
                    enabled = liquidGlassSupported,
                    trailing = {
                        IosSwitch(
                            checked = liquidGlass,
                            onCheckedChange = AppSettings::setLiquidGlass,
                            enabled = liquidGlassSupported,
                        )
                    },
                    onClick = { AppSettings.setLiquidGlass(!liquidGlass) },
                )
            }
            // One line each, like Direct Source Stream under Sources, and only
            // while Liquid Glass is on: they qualify the glass rather than standing
            // on their own. Progressive Blur has its own switch because it costs
            // frames of its own. Reduce dynamic blur turns it off.
            if (liquidGlass && liquidGlassSupported) {
                val fullTitle = stringResource(R.string.navigation_full_glass)
                val supportsLens = Build.VERSION.SDK_INT >= 33
                row(fullTitle, "glass", "navigation", "full", divided = false) {
                    SettingsSubRow(
                        title = fullTitle,
                        subtitle = stringResource(
                            if (supportsLens) R.string.navigation_full_summary else R.string.navigation_full_unavailable,
                        ),
                        checked = supportsLens && fullNavigation,
                        enabled = supportsLens,
                        onCheckedChange = AppSettings::setNavigationFullLiquidGlass,
                    )
                }
                if (supportsLens && fullNavigation) {
                    val clarityTitle = stringResource(R.string.navigation_glass_clarity)
                    row(clarityTitle, "glass", "clarity", divided = false) {
                        SliderRow(
                            icon = SfIcons.AutoAwesome,
                            title = clarityTitle,
                            value = "$clarity%",
                            sliderValue = clarity.toFloat(),
                            onSliderValue = { AppSettings.setNavigationGlassClarity(it.roundToInt()) },
                            valueRange = 0f..100f,
                            steps = 99,
                        )
                    }
                    val outlineTitle = stringResource(R.string.navigation_glass_outlines)
                    row(outlineTitle, "glass", "outline", divided = false) {
                        SettingsSubRow(
                            title = outlineTitle,
                            checked = outlines,
                            onCheckedChange = AppSettings::setNavigationGlassOutlines,
                        )
                    }
                }
                val glassPerformanceTitle = stringResource(R.string.glass_performance)
                row(glassPerformanceTitle, "glass", "performance", "refraction", "frosted", "lag", divided = false) {
                    SettingsSubRow(
                        title = glassPerformanceTitle,
                        checked = glassPerformance,
                        onCheckedChange = AppSettings::setGlassPerformance,
                    )
                }
                val progressiveBlurTitle = stringResource(R.string.progressive_blur)
                row(progressiveBlurTitle, "blur", "status bar", "top", divided = false) {
                    SettingsSubRow(
                        title = progressiveBlurTitle,
                        checked = progressiveBlur,
                        onCheckedChange = AppSettings::setProgressiveBlur,
                    )
                }
            }
        }
        if (shows(SettingsCategory.APPEARANCE)) SearchableSettingsGroup(
            search,
            searchHeader = stringResource(R.string.appearance),
            topSpacing = 18.dp,
        ) {
            // Left out where the player won't honour it: a window too wide for
            // the player to fill and too narrow to stand a page beside it keeps
            // the sleeve either way. A docked pane is a phone's width, so it does
            // honour it — see [fullBleedArtworkAvailable].
            if (fullBleedArtworkAvailable(windowWidth)) {
                val fullScreenCoverArtTitle = stringResource(R.string.full_screen_cover_art)
                row(fullScreenCoverArtTitle, "artwork", "player") {
                    SettingsRow(
                        icon = SfIcons.Fullscreen,
                        title = fullScreenCoverArtTitle,
                        subtitle = stringResource(R.string.full_screen_cover_art_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = fullBleedArtwork,
                                onCheckedChange = AppSettings::setFullBleedArtwork,
                            )
                        },
                        onClick = { AppSettings.setFullBleedArtwork(!fullBleedArtwork) },
                    )
                }
                if (fullBleedArtwork) {
                    val portraitCoverArtTitle = stringResource(R.string.portrait_cover_art)
                    row(portraitCoverArtTitle, "4:3", "3:4", "portrait", "artwork", "cover", divided = false) {
                        SettingsSubRow(
                            title = portraitCoverArtTitle,
                            checked = portraitCoverArt,
                            onCheckedChange = AppSettings::setPortraitCoverArt,
                        )
                    }
                }
            }
            // Listed at every width: the page itself keeps the framed sleeve
            // wherever a square the window's width wouldn't fit — see
            // [ReleaseHeader].
            val fullScreenDetailCoverTitle = stringResource(R.string.full_screen_detail_cover)
            row(fullScreenDetailCoverTitle, "artwork", "album", "playlist", "cover") {
                SettingsRow(
                    icon = SfIcons.Fullscreen,
                    title = fullScreenDetailCoverTitle,
                    subtitle = stringResource(R.string.full_screen_detail_cover_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = fullBleedDetailArtwork,
                            onCheckedChange = AppSettings::setFullBleedDetailArtwork,
                        )
                    },
                    onClick = { AppSettings.setFullBleedDetailArtwork(!fullBleedDetailArtwork) },
                )
            }
            val showTotalDurationTitle = stringResource(R.string.show_total_duration)
            row(showTotalDurationTitle, "player", "clock", "duration", "remaining time") {
                SettingsRow(
                    icon = SfIcons.Clock,
                    title = showTotalDurationTitle,
                    subtitle = stringResource(R.string.show_total_duration_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = showTotalDuration,
                            onCheckedChange = AppSettings::setShowTotalDuration,
                        )
                    },
                    onClick = { AppSettings.setShowTotalDuration(!showTotalDuration) },
                )
            }
            val playerThemeTitle = stringResource(R.string.player_theme)
            row(playerThemeTitle, "background", "player", "mesh", "gradient", "legacy", "simple", "blur") {
                SettingsRow(
                    icon = SfIcons.Gradient,
                    title = playerThemeTitle,
                    subtitle = playerTheme.description(),
                )
                SegmentedControl(
                    options = PlayerTheme.entries.map { it.localizedLabel() },
                    selectedIndex = PlayerTheme.entries.indexOf(playerTheme),
                    onSelect = { AppSettings.setPlayerTheme(PlayerTheme.entries[it]) },
                    modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                )
            }
            val playerControlStyleTitle = stringResource(R.string.player_control_style)
            row(playerControlStyleTitle, "glassy", "simple", "player", "controls", "liquid glass", "buttons") {
                SettingsRow(
                    icon = SfIcons.AutoAwesome,
                    title = playerControlStyleTitle,
                    subtitle = stringResource(
                        when (playerControlStyle) {
                            com.music.aurelis.data.settings.PlayerControlStyle.GLASSY ->
                                R.string.player_control_style_glassy_subtitle
                            com.music.aurelis.data.settings.PlayerControlStyle.SIMPLE ->
                                R.string.player_control_style_simple_subtitle
                        },
                    ),
                )
                SegmentedControl(
                    options = com.music.aurelis.data.settings.PlayerControlStyle.entries.map { style ->
                        stringResource(
                            when (style) {
                                com.music.aurelis.data.settings.PlayerControlStyle.GLASSY ->
                                    R.string.player_control_style_glassy
                                com.music.aurelis.data.settings.PlayerControlStyle.SIMPLE ->
                                    R.string.player_control_style_simple
                            },
                        )
                    },
                    selectedIndex = com.music.aurelis.data.settings.PlayerControlStyle.entries.indexOf(playerControlStyle),
                    onSelect = {
                        AppSettings.setPlayerControlStyle(
                            com.music.aurelis.data.settings.PlayerControlStyle.entries[it],
                        )
                    },
                    modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                )
            }
        }
        if (shows(SettingsCategory.APPEARANCE)) SearchableSettingsGroup(
            search,
            searchHeader = stringResource(R.string.appearance),
            topSpacing = 18.dp,
        ) {
            val animatedCoverArtTitle = stringResource(R.string.animated_cover_art)
            // Carries the keywords of the rows that only appear once it is on,
            // so searching "spotify" with animated covers switched off turns up
            // the switch that brings the Spotify row back rather than nothing.
            row(animatedCoverArtTitle, "canvas", "video", "spotify") {
                SettingsRow(
                    icon = SfIcons.Animation,
                    title = animatedCoverArtTitle,
                    subtitle = stringResource(R.string.animated_cover_art_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = animatedCanvas,
                            onCheckedChange = AppSettings::setAnimatedCanvas,
                        )
                    },
                    onClick = { AppSettings.setAnimatedCanvas(!animatedCanvas) },
                )
            }
            // Reads as part of the Animated cover art option above it, not
            // as a separate setting. Nothing to narrow while the clip itself
            // is off. Defaults to off: a clip loops for as long as its track
            // plays, so on cellular this is not a one-time video cost but
            // that cost repeated on every loop — see AppSettings.canvasOverCellular.
            if (animatedCanvas) {
                val coverCellularTitle = stringResource(R.string.animated_cover_cellular)
                row(coverCellularTitle, "canvas", "cellular", divided = false) {
                    SettingsSubRow(
                        title = coverCellularTitle,
                        checked = canvasOverCellular,
                        onCheckedChange = AppSettings::setCanvasOverCellular,
                    )
                }
                val spotifyCanvasTitle = stringResource(R.string.integrate_spotify_canvas)
                row(spotifyCanvasTitle, "spotify", "canvas", divided = false) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onSpotifyCanvasAuth)
                            .padding(start = ROW_INSET, end = ROW_INSET, top = 4.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = spotifyCanvasTitle,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Chevron()
                    }
                }
            }
            val artistSignaturesTitle = stringResource(R.string.artist_signatures)
            row(artistSignaturesTitle, "signature", "artist", "logo") {
                SettingsRow(
                    icon = SfIcons.Draw,
                    title = artistSignaturesTitle,
                    subtitle = stringResource(R.string.artist_signatures_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = signatureApiEnabled,
                            onCheckedChange = AppSettings::setSignatureApiEnabled,
                        )
                    },
                    onClick = { AppSettings.setSignatureApiEnabled(!signatureApiEnabled) },
                )
            }
            if (signatureApiEnabled) {
                val signatureUrlTitle = stringResource(R.string.artist_signatures_url)
                row(signatureUrlTitle, "signature", "api", "url", divided = false) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onEditSignatureApi)
                            .padding(start = ROW_INSET, end = ROW_INSET, top = 4.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = signatureApiUrl.ifBlank {
                                stringResource(R.string.artist_signatures_unconfigured)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Chevron()
                    }
                }
            }
        }

        if (shows(SettingsCategory.LYRICS)) SearchableSettingsGroup(search, header = stringResource(R.string.settings_lyrics)) {
            val syncedLyricsTitle = stringResource(R.string.synced_lyrics)
            // Same reasoning as Animated cover art above: the lyrics source and
            // translation rows are only here while this is on.
            row(syncedLyricsTitle, "lyrics", "translation", "lrclib") {
                SettingsRow(
                    icon = SfIcons.Notes,
                    title = syncedLyricsTitle,
                    subtitle = stringResource(R.string.synced_lyrics_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = syncedLyrics,
                            onCheckedChange = AppSettings::setSyncedLyrics,
                        )
                    },
                    onClick = { AppSettings.setSyncedLyrics(!syncedLyrics) },
                )
            }
            val hideLyricsPreviewTitle = stringResource(R.string.hide_lyrics_preview)
            row(hideLyricsPreviewTitle, "lyrics", "player", "preview", "hide") {
                SettingsRow(
                    icon = SfIcons.VisibilityOff,
                    title = hideLyricsPreviewTitle,
                    subtitle = stringResource(R.string.hide_lyrics_preview_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = hideLyricsPreview,
                            onCheckedChange = AppSettings::setHideLyricsPreview,
                        )
                    },
                    onClick = { AppSettings.setHideLyricsPreview(!hideLyricsPreview) },
                )
            }
            // Nothing to choose between while the feature is off, and the
            // sources are third-party services being reached on the user's
            // connection — which is the part worth being able to narrow.
            if (syncedLyrics) {
                val lyricsBlurTitle = stringResource(R.string.blur_unfocused_lyrics)
                row(lyricsBlurTitle, "lyrics", "blur") {
                    SettingsRow(
                        icon = SfIcons.BlurOn,
                        title = lyricsBlurTitle,
                        subtitle = stringResource(R.string.blur_unfocused_lyrics_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = lyricsBlur,
                                onCheckedChange = AppSettings::setLyricsBlur,
                            )
                        },
                        onClick = { AppSettings.setLyricsBlur(!lyricsBlur) },
                    )
                }
                val lyricsSourcesTitle = stringResource(R.string.lyrics_sources)
                row(lyricsSourcesTitle, "lyrics", "lrclib") {
                    SettingsRow(
                        icon = SfIcons.Language,
                        title = lyricsSourcesTitle,
                        subtitle = lyricsSources
                            .sortedBy { it.ordinal }
                            .joinToString(", ") { it.label }
                            .ifEmpty { stringResource(R.string.no_lyrics_sources_enabled) },
                        trailing = { Chevron() },
                        onClick = onLyricsSources,
                    )
                }
                val translationLanguageTitle = stringResource(R.string.translation_language)
                row(translationLanguageTitle, "lyrics", "translate") {
                    SettingsRow(
                        icon = SfIcons.Translate,
                        title = translationLanguageTitle,
                        subtitle = if (translationLanguage.isBlank()) {
                            stringResource(R.string.translation_language_subtitle)
                        } else {
                            translationLanguageName(
                                translationLanguage,
                                AppCompatDelegate.getApplicationLocales().get(0) ?: Locale.getDefault(),
                            )
                        },
                        trailing = { Chevron() },
                        onClick = onTranslationLanguage,
                    )
                }
            }
        }

        if (shows(SettingsCategory.PERFORMANCE)) SearchableSettingsGroup(search, header = stringResource(R.string.performance)) {
            val highPerformanceModeTitle = stringResource(R.string.high_performance_mode)
            row(highPerformanceModeTitle, "frame rate", "refresh rate", "hz", "battery", "smooth") {
                SettingsRow(
                    icon = SfIcons.Performance,
                    title = highPerformanceModeTitle,
                    subtitle = if (highPerformanceMode) {
                        stringResource(R.string.high_performance_active, selectedPerformanceRefreshRate)
                    } else {
                        stringResource(R.string.high_performance_subtitle)
                    },
                    trailing = {
                        IosSwitch(
                            checked = highPerformanceMode,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    showPerformanceWarning = true
                                } else {
                                    AppSettings.setHighPerformanceMode(false)
                                }
                            },
                        )
                    },
                    onClick = {
                        if (highPerformanceMode) {
                            AppSettings.setHighPerformanceMode(false)
                        } else {
                            showPerformanceWarning = true
                        }
                    },
                )
            }
            if (highPerformanceMode) {
                val refreshRateTitle = stringResource(R.string.refresh_rate)
                row(refreshRateTitle, "hz", "frame rate") {
                    SettingsRow(
                        icon = SfIcons.FrameRate,
                        title = refreshRateTitle,
                    )
                    SegmentedControl(
                        options = supportedRefreshRates.map { "$it Hz" },
                        selectedIndex = supportedRefreshRates.indexOf(selectedPerformanceRefreshRate),
                        onSelect = { index ->
                            AppSettings.setPerformanceRefreshRate(supportedRefreshRates[index])
                        },
                        modifier = Modifier.padding(
                            start = if (LocalSettingsSheetStyle.current) ROW_INSET else TEXT_INSET,
                            end = ROW_INSET,
                            bottom = 14.dp,
                        ),
                    )
                }
            }
        }

        if (shows(SettingsCategory.LOCAL_MUSIC)) SearchableSettingsGroup(search, header = stringResource(R.string.local_music)) {
            val localMusicFolderTitle = stringResource(R.string.local_music_folder)
            row(localMusicFolderTitle, "folder", "offline", "files") {
                SettingsRow(
                    icon = SfIcons.Folder,
                    title = localMusicFolderTitle,
                    subtitle = LocalMediaRepository.selectedFolderLabel(localMusicFolderUri)
                        ?: stringResource(R.string.all_audio_folders),
                    onClick = { localMusicFolderPicker.launch(null) },
                )
            }
            if (localMusicFolderUri.isNotBlank()) {
                val useAllAudioFoldersTitle = stringResource(R.string.use_all_audio_folders)
                row(useAllAudioFoldersTitle, "folder") {
                    SettingsRow(
                        icon = SfIcons.LibraryMusic,
                        title = useAllAudioFoldersTitle,
                        subtitle = stringResource(R.string.use_all_audio_folders_subtitle),
                        onClick = { AppSettings.setLocalMusicFolderUri("") },
                    )
                }
            }
            val filterNonMusicAudioTitle = stringResource(R.string.filter_non_music_audio)
            row(filterNonMusicAudioTitle, "podcast", "recording") {
                SettingsRow(
                    icon = SfIcons.FilterAlt,
                    title = filterNonMusicAudioTitle,
                    subtitle = stringResource(R.string.filter_non_music_audio_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = filterNonMusicAudio,
                            onCheckedChange = AppSettings::setFilterNonMusicAudio,
                        )
                    },
                    onClick = { AppSettings.setFilterNonMusicAudio(!filterNonMusicAudio) },
                )
            }
        }

        val cacheUnlimited = cacheLimitBytes == AppSettings.UNLIMITED_CACHE_LIMIT_BYTES
        // The slider's last stop, one step past the largest fixed size, is
        // "Unlimited" — see [AppSettings.setAudioCacheLimitBytes].
        val cacheLimitMb = if (cacheUnlimited) CACHE_UNLIMITED_STOP_MB else (cacheLimitBytes / (1024 * 1024)).toInt()
        val unlimitedLabel = stringResource(R.string.song_cache_unlimited)
        val cacheLimitLabel = if (cacheUnlimited) unlimitedLabel else formatCacheSize(cacheLimitMb)
        if (shows(SettingsCategory.STORAGE)) SearchableSettingsGroup(search, header = stringResource(R.string.storage)) {
            val automixStorageTitle = stringResource(R.string.automix_storage_title)
            row(automixStorageTitle, "automix", "analysis", "storage", "space") {
                val usage by produceState<AnalysisStore.StorageUsage?>(null, context, analysisRefresh) {
                    value = withContext(Dispatchers.IO) { AnalysisStore { context.filesDir }.storageUsage() }
                }
                val saved = usage
                SettingsRow(
                    icon = SfIcons.Sliders,
                    title = automixStorageTitle,
                    subtitle = if (saved == null) {
                        stringResource(R.string.automix_storage_loading)
                    } else {
                        pluralStringResource(R.plurals.automix_storage_analyses, saved.analysisCount, saved.analysisCount)
                    },
                    trailing = {
                        if (saved != null) {
                            Text(
                                text = Formatter.formatShortFileSize(context, saved.bytes),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                )
            }
            val clearAnalysesTitle = stringResource(R.string.clear_automix_analyses)
            row(clearAnalysesTitle, "automix", "analysis", "storage") {
                SettingsRow(
                    icon = SfIcons.Trash,
                    title = clearAnalysesTitle,
                    subtitle = stringResource(R.string.clear_automix_description),
                    onClick = { if (!clearingAnalyses) confirmClearAnalyses = true },
                )
            }
            val songCacheLimitTitle = stringResource(R.string.song_cache_limit)
            row(songCacheLimitTitle, "cache", "space", "unlimited") {
                SliderRow(
                    icon = SfIcons.Dns,
                    title = songCacheLimitTitle,
                    subtitle = when {
                        cacheUnlimited -> stringResource(R.string.song_cache_unlimited_subtitle)
                        cacheLimitMb > CACHE_WARNING_MB ->
                            stringResource(R.string.song_cache_large_subtitle, cacheLimitLabel)
                        else -> stringResource(R.string.song_cache_limit_subtitle)
                    },
                    value = cacheLimitLabel,
                    sliderValue = cacheLimitMb.toFloat(),
                    onSliderValue = {
                        AppSettings.setAudioCacheLimitBytes(it.roundToInt().toLong() * 1024 * 1024)
                    },
                    valueRange = (AppSettings.DEFAULT_CACHE_LIMIT_BYTES / (1024 * 1024)).toFloat()..
                        CACHE_UNLIMITED_STOP_MB.toFloat(),
                    steps = 19,
                )
            }
            val clearSongCacheTitle = stringResource(R.string.clear_song_cache)
            row(clearSongCacheTitle, "cache", "free space") {
                SettingsRow(
                    icon = SfIcons.MusicNote,
                    title = clearSongCacheTitle,
                    subtitle = stringResource(R.string.clear_song_cache_subtitle),
                    onClick = { confirmClearSongCache = true },
                )
            }
            val clearImageCacheTitle = stringResource(R.string.clear_image_cache)
            row(clearImageCacheTitle, "cache", "artwork", "free space") {
                SettingsRow(
                    icon = SfIcons.Album,
                    title = clearImageCacheTitle,
                    subtitle = stringResource(R.string.clear_image_cache_subtitle),
                    onClick = {
                        val loader = SingletonImageLoader.get(context)
                        loader.memoryCache?.clear()
                        loader.diskCache?.clear()
                        Toast.makeText(context, uiResources.getString(R.string.image_cache_cleared), Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }

        // Only in a build that carries the watch app — see app/build.gradle.kts.
        // On the main page it is listed with the categories; here it answers
        // a search.
        if (searching && watchAvailable) {
            search.category = null
            SearchableSettingsGroup(search) {
                row(stringResource(R.string.wear_os_section), "watch", "wear os", "galaxy watch", "pixel watch", "install") {
                    WearOsSettingsRow(onClick = onWearOs)
                }
            }
        }

        if (shows(SettingsCategory.YOUR_DATA)) SearchableSettingsGroup(search, header = stringResource(R.string.your_data)) {
            val replayTitle = stringResource(R.string.replay)
            row(replayTitle, "stats", "history", "wrapped") {
                SettingsRow(
                    icon = SfIcons.BarChart,
                    title = replayTitle,
                    subtitle = stringResource(R.string.replay_subtitle),
                    onClick = onOpenReplay,
                )
            }
            val workOutGenresTitle = stringResource(R.string.work_out_genres)
            row(workOutGenresTitle, "genre", "replay") {
                SettingsRow(
                    icon = SfIcons.LocalOffer,
                    title = workOutGenresTitle,
                    subtitle = if (replayGenres) {
                        stringResource(R.string.replay_genres_enabled_subtitle)
                    } else {
                        stringResource(R.string.replay_genres_disabled_subtitle)
                    },
                    trailing = {
                        IosSwitch(
                            checked = replayGenres,
                            onCheckedChange = AppSettings::setReplayGenres,
                        )
                    },
                    onClick = { AppSettings.setReplayGenres(!replayGenres) },
                )
            }
            val usageDataTitle = stringResource(R.string.share_usage_data)
            row(usageDataTitle, "privacy", "presence", "sessions", "intelligence", "diagnostics", "account", "analytics") {
                SettingsRow(
                    icon = SfIcons.BarChart,
                    title = usageDataTitle,
                    subtitle = stringResource(R.string.share_usage_data_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = shareUsageData,
                            onCheckedChange = AppSettings::setShareUsageData,
                        )
                    },
                    onClick = { AppSettings.setShareUsageData(!shareUsageData) },
                )
            }
            // One entry point for every backup path. The outcome of the last local
            // export/import is shown here (it is the one action whose result nobody can
            // check by looking at the app afterwards); otherwise the Drive state.
            val backupTitle = stringResource(R.string.backup_recovery_title)
            val lastSync = driveState.lastSyncAt?.takeIf { it.isNotBlank() }
            val backupSubtitle = when {
                importStatus != null -> importStatus
                exportStatus != null -> exportStatus
                driveState.connected && lastSync != null ->
                    stringResource(R.string.gdrive_backup_last_sync, lastSync)
                driveState.connected -> stringResource(R.string.gdrive_connected_account)
                else -> stringResource(R.string.backup_recovery_subtitle)
            }
            row(
                backupTitle,
                stringResource(R.string.gdrive_recovery_title),
                stringResource(R.string.gdrive_backup_title),
                stringResource(R.string.export_data),
                stringResource(R.string.import_data),
                "google drive",
                "drive",
                "cloud",
                "backup",
                "export",
                "import",
                "local",
                "file",
                "recovery",
                "sync",
                "restore",
                "e2ee",
            ) {
                SettingsRow(
                    icon = if (driveState.connected) SfIcons.CloudDone else SfIcons.Cloud,
                    title = backupTitle,
                    subtitle = backupSubtitle,
                    trailing = {
                        Icon(
                            SfIcons.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = { showGoogleDriveRecovery = true },
                )
            }
        }

        // No footer: it only restated the stop-on-close row's own subtitle,
        // which sits four rows above it and says the same thing in fewer words.
        if (shows(SettingsCategory.MISCELLANEOUS)) SearchableSettingsGroup(search, header = stringResource(R.string.miscellaneous)) {
            val playNextOnSwipeTitle = stringResource(R.string.play_next_on_swipe)
            row(playNextOnSwipeTitle, "swipe", "queue") {
                SettingsRow(
                    icon = SfIcons.PlaylistPlay,
                    title = playNextOnSwipeTitle,
                    subtitle = if (swipeToPlayNext) {
                        stringResource(R.string.swipe_plays_next)
                    } else {
                        stringResource(R.string.swipe_adds_to_queue)
                    },
                    trailing = {
                        IosSwitch(
                            checked = swipeToPlayNext,
                            onCheckedChange = AppSettings::setSwipeToPlayNext,
                        )
                    },
                    onClick = { AppSettings.setSwipeToPlayNext(!swipeToPlayNext) },
                )
            }
            val dontRepeatSongsTitle = stringResource(R.string.dont_repeat_songs)
            row(dontRepeatSongsTitle, "radio", "suggestions") {
                SettingsRow(
                    icon = SfIcons.History,
                    title = dontRepeatSongsTitle,
                    subtitle = stringResource(R.string.dont_repeat_songs_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = dontRepeatSuggestions,
                            onCheckedChange = AppSettings::setDontRepeatSuggestions,
                        )
                    },
                    onClick = { AppSettings.setDontRepeatSuggestions(!dontRepeatSuggestions) },
                )
            }
            val stopMusicOnCloseTitle = stringResource(R.string.stop_music_on_close)
            row(stopMusicOnCloseTitle, "notification", "background") {
                SettingsRow(
                    icon = SfIcons.MusicOff,
                    title = stopMusicOnCloseTitle,
                    subtitle = stringResource(R.string.stop_music_on_close_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = stopOnTaskRemoved,
                            onCheckedChange = AppSettings::setStopOnTaskRemoved,
                        )
                    },
                    onClick = { AppSettings.setStopOnTaskRemoved(!stopOnTaskRemoved) },
                )
            }
            val hideVolumeBarTitle = stringResource(R.string.hide_volume_bar)
            row(hideVolumeBarTitle, "volume", "player") {
                SettingsRow(
                    icon = SfIcons.VolumeOff,
                    title = hideVolumeBarTitle,
                    subtitle = stringResource(R.string.hide_volume_bar_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = hideVolumeBar,
                            onCheckedChange = AppSettings::setHideVolumeBar,
                        )
                    },
                    onClick = { AppSettings.setHideVolumeBar(!hideVolumeBar) },
                )
            }
            val hidePlayerHandleTitle = stringResource(R.string.hide_player_handle)
            row(hidePlayerHandleTitle, "handle", "dash", "pill", "grabber", "player") {
                SettingsRow(
                    icon = SfIcons.DragHandle,
                    title = hidePlayerHandleTitle,
                    subtitle = stringResource(R.string.hide_player_handle_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = hidePlayerHandle,
                            onCheckedChange = AppSettings::setHidePlayerHandle,
                        )
                    },
                    onClick = { AppSettings.setHidePlayerHandle(!hidePlayerHandle) },
                )
            }
            val listenTogetherButtonTitle = stringResource(R.string.show_listen_together_button)
            row(listenTogetherButtonTitle, "party", "jam", "output", "headphones", "player") {
                SettingsRow(
                    icon = SfIcons.Groups,
                    title = listenTogetherButtonTitle,
                    subtitle = stringResource(R.string.show_listen_together_button_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = listenTogetherButton,
                            onCheckedChange = AppSettings::setShowListenTogetherButton,
                        )
                    },
                    onClick = { AppSettings.setShowListenTogetherButton(!listenTogetherButton) },
                )
            }
            val keepScreenOnTitle = stringResource(R.string.keep_screen_on)
            row(keepScreenOnTitle, "screen", "awake", "display", "timeout", "player") {
                SettingsRow(
                    icon = SfIcons.Brightness,
                    title = keepScreenOnTitle,
                    subtitle = stringResource(R.string.keep_screen_on_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = keepScreenOn,
                            onCheckedChange = AppSettings::setKeepScreenOn,
                        )
                    },
                    onClick = { AppSettings.setKeepScreenOn(!keepScreenOn) },
                )
            }
            val hideStatusBarTitle = stringResource(R.string.hide_status_bar_in_player)
            row(hideStatusBarTitle, "status bar", "immersive", "fullscreen", "player") {
                SettingsRow(
                    icon = SfIcons.WebAssetOff,
                    title = hideStatusBarTitle,
                    subtitle = stringResource(R.string.hide_status_bar_in_player_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = hideStatusBarInPlayer,
                            onCheckedChange = AppSettings::setHideStatusBarInPlayer,
                        )
                    },
                    onClick = { AppSettings.setHideStatusBarInPlayer(!hideStatusBarInPlayer) },
                )
            }
            val showQueueHistoryTitle = stringResource(R.string.show_queue_history)
            row(showQueueHistoryTitle, "player", "queue", "history", "previously played") {
                SettingsRow(
                    icon = SfIcons.History,
                    title = showQueueHistoryTitle,
                    subtitle = stringResource(R.string.show_queue_history_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = showQueueHistory,
                            onCheckedChange = AppSettings::setShowQueueHistory,
                        )
                    },
                    onClick = { AppSettings.setShowQueueHistory(!showQueueHistory) },
                )
            }
            val hideSongStatusTitle = stringResource(R.string.hide_song_status)
            row(hideSongStatusTitle, "player", "playing from", "played by") {
                SettingsRow(
                    icon = SfIcons.VisibilityOff,
                    title = hideSongStatusTitle,
                    subtitle = stringResource(R.string.hide_song_status_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = hideSongStatus,
                            onCheckedChange = AppSettings::setHideSongStatus,
                        )
                    },
                    onClick = { AppSettings.setHideSongStatus(!hideSongStatus) },
                )
            }
            val smartAlignmentTitle = stringResource(R.string.smart_version_alignment)
            row(smartAlignmentTitle, "alignment", "sync", "waveform", "video", "audio", "skit", "intro") {
                SettingsRow(
                    icon = SfIcons.GraphicEq,
                    title = smartAlignmentTitle,
                    subtitle = stringResource(R.string.smart_version_alignment_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = smartVersionAlignment,
                            onCheckedChange = AppSettings::setSmartVersionAlignment,
                        )
                    },
                    onClick = { AppSettings.setSmartVersionAlignment(!smartVersionAlignment) },
                )
            }
            val bestPartTitle = stringResource(R.string.best_part_button)
            row(bestPartTitle, "best part", "chorus", "replay", "highlight") {
                SettingsRow(
                    icon = SfIcons.Notes,
                    title = bestPartTitle,
                    subtitle = stringResource(R.string.best_part_button_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = showBestPart,
                            onCheckedChange = AppSettings::setShowBestPart,
                        )
                    },
                    onClick = { AppSettings.setShowBestPart(!showBestPart) },
                )
            }
            val showNerdStatsTitle = stringResource(R.string.show_nerd_stats)
            row(showNerdStatsTitle, "debug", "bitrate", "codec") {
                SettingsRow(
                    icon = SfIcons.BarChart,
                    title = showNerdStatsTitle,
                    subtitle = stringResource(R.string.show_nerd_stats_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = nerdStats,
                            onCheckedChange = AppSettings::setShowNerdStats,
                        )
                    },
                    onClick = { AppSettings.setShowNerdStats(!nerdStats) },
                )
            }
        }

        if (shows(SettingsCategory.LANGUAGE)) SearchableSettingsGroup(search, header = stringResource(R.string.language)) {
            val appLanguageTitle = stringResource(R.string.app_language)
            row(appLanguageTitle, "locale", "translate") {
                val selectedLanguage = AppCompatDelegate.getApplicationLocales().get(0)?.toLanguageTag()
                    ?: Locale.getDefault().toLanguageTag()
                SettingsRow(
                    icon = SfIcons.Language,
                    title = appLanguageTitle,
                    subtitle = stringResource(languageDisplayNameRes(selectedLanguage)),
                    onClick = onAppLanguage,
                )
            }
        }

        // Read after every group above has had its turn at the query, which is
        // what makes this an accurate "nothing here" rather than a guess.
        if (searching && !exactDestinationSearch) {
            val focus = LocalFocusManager.current
            for (category in SettingsCategory.entries) {
                if (category == SettingsCategory.DOWNLOADS && !AurelisFeatures.DOWNLOADS_SETTINGS) continue
                if (category == SettingsCategory.LOCK_SCREEN || category == SettingsCategory.FONTS ||
                    category == SettingsCategory.INTELLIGENCE) continue
                val name = stringResource(category.title)
                val rank = settingsScore(search.needle, listOf(name))
                if (rank < Int.MAX_VALUE) search.hits.add(SettingsSearch.Hit(category, name, rank))
            }
            val results = search.hits.sortedBy { it.score }.distinctBy { it.category to it.label }
            if (results.isNotEmpty()) {
                search.anyMatch = true
                SettingsGroup(topSpacing = 12.dp) {
                    results.forEachIndexed { index, hit ->
                        if (index > 0) RowDivider(leadingIcon = true)
                        val category = hit.category
                        val name = stringResource(category.title)
                        SettingsDestination(
                            icon = category.glyph,
                            tint = settingsIconColor(category.darkIcon, category.lightIcon),
                            title = hit.label,
                            status = name.takeUnless { it == hit.label },
                            onClick = {
                                focus.clearFocus()
                                if (name == hit.label) onOpenSection(category)
                                else onSearchTarget(category, hit.label)
                            },
                        )
                    }
                }
            }
        }
        if (searching && !search.anyMatch) {
            MessageState(stringResource(R.string.settings_search_empty, searchQuery))
        }

        // Single Aurelis identity: community links are retained only in future
        // feature configuration, never shown before official endpoints exist.
        if (section == null && searchQuery.isBlank()) {
            Text(
                text = buildAnnotatedString {
                    append("Aurelis Music $version  ·  ")
                    val linkStyles = TextLinkStyles(
                        style = SpanStyle(
                            color = MaterialTheme.colorScheme.primary,
                            textDecoration = TextDecoration.Underline,
                        ),
                    )
                    withLink(LinkAnnotation.Url("https://github.com/ed0668822/Aurelis-Music", linkStyles)) {
                        append("GitHub")
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp, bottom = 8.dp),
            )
        }
    }

    if (confirmClearIntelligence && !clearingIntelligence) {
        AlertDialog(
            onDismissRequest = { confirmClearIntelligence = false },
            title = { Text(stringResource(R.string.studio_panel_clear)) },
            text = { Text(stringResource(R.string.studio_panel_clear_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearIntelligence = false
                    clearingIntelligence = true
                    backupScope.launch {
                        try {
                            val ok = withContext(Dispatchers.IO) { IntelligenceMemory.clear() }
                            Toast.makeText(context,
                                if (ok) R.string.studio_panel_cleared else R.string.studio_panel_clear_failed,
                                Toast.LENGTH_LONG).show()
                        } finally { clearingIntelligence = false }
                    }
                }) { Text(stringResource(R.string.clear), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearIntelligence = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // Everything in the Cached songs folder goes with it, so say so first.
    if (confirmClearAnalyses) {
        AlertDialog(
            onDismissRequest = { confirmClearAnalyses = false },
            title = { Text(stringResource(R.string.clear_automix_analyses)) },
            text = { Text(stringResource(R.string.clear_automix_description)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearAnalyses = false
                    clearingAnalyses = true
                    backupScope.launch {
                        try {
                            withContext(Dispatchers.IO) { AnalysisStore { context.filesDir }.clearSavedAnalyses() }
                            Toast.makeText(context, R.string.automix_cleared, Toast.LENGTH_SHORT).show()
                        } catch (_: java.io.IOException) {
                            Toast.makeText(context, R.string.automix_clear_error, Toast.LENGTH_LONG).show()
                        } finally {
                            analysisRefresh++
                            clearingAnalyses = false
                        }
                    }
                }) { Text(stringResource(R.string.clear)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAnalyses = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    if (confirmClearSongCache) {
        AlertDialog(
            onDismissRequest = { confirmClearSongCache = false },
            title = { Text(stringResource(R.string.clear_song_cache_title)) },
            text = { Text(stringResource(R.string.clear_song_cache_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearSongCache = false
                    AudioCache.clear {
                        Toast.makeText(context, uiResources.getString(R.string.song_cache_cleared), Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Text(stringResource(R.string.clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearSongCache = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showGoogleDriveRecovery) {
        GoogleDriveRecoverySheet(
            onDismiss = { showGoogleDriveRecovery = false },
            localBackupBusy = backupBusy,
            onRequestLocalExport = {
                showGoogleDriveRecovery = false
                requestBackupPassword = true
            },
            onRequestLocalImport = {
                showGoogleDriveRecovery = false
                launchImportPicker()
            },
            onPendingRestore = { backupFile ->
                showGoogleDriveRecovery = false
                pendingImport = backupFile
            },
        )
    }

    if (requestBackupPassword) {
        BackupPasswordDialog(
            exporting = true,
            onDismiss = { requestBackupPassword = false },
            onConfirm = { passphrase ->
                requestBackupPassword = false
                backupBusy = true
                exportStatus = null
                importStatus = null
                pendingExportPassword = passphrase
                try {
                    exportPicker.launch(Backup.suggestedName())
                } catch (_: android.content.ActivityNotFoundException) {
                    passphrase.fill('\u0000')
                    pendingExportPassword = null
                    backupBusy = false
                    exportStatus = uiResources.getString(R.string.backup_picker_missing)
                }
            },
        )
    }
    encryptedImport?.let { source ->
        BackupPasswordDialog(
            exporting = false,
            unlockError = importStatus,
            onDismiss = { encryptedImport = null },
            onConfirm = { passphrase ->
                encryptedImport = null
                readBackup(source, passphrase)
            },
        )
    }

    pendingImport?.let { file ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text(stringResource(R.string.import_backup_title)) },
            text = {
                Text(stringResource(R.string.import_backup_counts, file.listening.size, file.settings.size) + "\n\n" + stringResource(R.string.import_backup_warning))
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
                    backupScope.launch {
                        importStatus = Backup.restore(context, file).fold(
                            onSuccess = {
                                uiResources.getString(R.string.import_succeeded, context.countOfMonths(it.months), it.from)
                            },
                            onFailure = {
                                uiResources.getString(R.string.import_failed, it.message ?: uiResources.getString(R.string.unknown_error))
                            },
                        )
                    }
                }) {
                    Text(stringResource(R.string.import_data))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    val maxPerformanceHz = supportedRefreshRates.maxOrNull() ?: selectedPerformanceRefreshRate

    if (showPerformanceWarning) {
        HighPerformancePromptDialog(
            title = stringResource(R.string.enable_high_performance_title),
            message = stringResource(R.string.high_performance_battery_warning),
            targetHz = maxPerformanceHz,
            confirmLabel = stringResource(R.string.enable),
            dismissLabel = stringResource(R.string.cancel),
            batterySettingsLabel = stringResource(R.string.open_battery_settings),
            onOpenBatterySettings = {
                showPerformanceWarning = false
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
                val settingsIntent = intent.takeIf {
                    it.resolveActivity(context.packageManager) != null
                } ?: Intent(Settings.ACTION_SETTINGS)
                batterySettingsLauncher.launch(settingsIntent)
            },
            onConfirm = {
                showPerformanceWarning = false
                AppSettings.setHighPerformanceMode(true)
            },
            onDismiss = { showPerformanceWarning = false },
        )
    }

    if (showPerformanceConfirmation) {
        HighPerformancePromptDialog(
            title = stringResource(R.string.enable_high_performance_title),
            message = stringResource(R.string.enable_high_performance_confirmation),
            targetHz = maxPerformanceHz,
            confirmLabel = stringResource(R.string.enable),
            dismissLabel = stringResource(R.string.not_yet),
            batterySettingsLabel = null,
            onOpenBatterySettings = null,
            onConfirm = {
                showPerformanceConfirmation = false
                AppSettings.setHighPerformanceMode(true)
            },
            onDismiss = { showPerformanceConfirmation = false },
        )
    }

    if (showListenBrainzTokenDialog) {
        var tokenInput by remember { mutableStateOf(listenBrainzToken) }
        AlertDialog(
            onDismissRequest = { showListenBrainzTokenDialog = false },
            title = { Text(stringResource(R.string.listenbrainz_token)) },
            text = {
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    label = { Text(stringResource(R.string.api_token)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    AppSettings.setListenBrainzToken(tokenInput.trim())
                    showListenBrainzTokenDialog = false
                }) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showListenBrainzTokenDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showLastfmLoginDialog) {
        var usernameInput by remember { mutableStateOf("") }
        var passwordInput by remember { mutableStateOf("") }
        var lastfmError by remember { mutableStateOf<String?>(null) }
        var lastfmLoading by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!lastfmLoading) showLastfmLoginDialog = false },
            title = { Text(stringResource(R.string.lastfm_login)) },
            text = {
                Column {
                    if (lastfmError != null) {
                        Text(
                            text = lastfmError!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    OutlinedTextField(
                        value = usernameInput,
                        onValueChange = { usernameInput = it },
                        label = { Text(stringResource(R.string.username)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it },
                        label = { Text(stringResource(R.string.password)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        lastfmLoading = true
                        lastfmError = null
                        scrobbleScope.launch {
                            try {
                                // Use the credentials supplied for this build.
                                LastFM.initialize(
                                    apiKey = AppSettings.lastfmApiKey.value,
                                    secret = AppSettings.lastfmSecret.value,
                                )
                                LastFM.getMobileSession(usernameInput.trim(), passwordInput)
                                    .onSuccess { auth ->
                                        AppSettings.setLastfmSessionKey(auth.session.key)
                                        AppSettings.setLastfmUsername(auth.session.name)
                                        AppSettings.setLastfmEnabled(true)
                                        showLastfmLoginDialog = false
                                    }
                                    .onFailure { e ->
                                        lastfmError = e.message ?: uiResources.getString(R.string.login_failed)
                                    }
                            } catch (e: Exception) {
                                lastfmError = e.message ?: uiResources.getString(R.string.login_failed)
                            } finally {
                                lastfmLoading = false
                            }
                        }
                    },
                    enabled = !lastfmLoading && usernameInput.isNotBlank() && passwordInput.isNotBlank(),
                ) {
                    Text(stringResource(if (lastfmLoading) R.string.signing_in else R.string.sign_in))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLastfmLoginDialog = false }, enabled = !lastfmLoading) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

}

@Composable
private fun BackupPasswordDialog(
    exporting: Boolean,
    unlockError: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit,
) {
    // Do not save the password in the activity state or the app's preferences.
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    val inputOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (exporting) R.string.backup_protect_title else R.string.backup_unlock_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(unlockError ?: stringResource(if (exporting) R.string.backup_password_warning else R.string.backup_unlock_hint))
                OutlinedTextField(
                    value = password,
                    onValueChange = { if (it.length <= 128) password = it },
                    label = { Text(stringResource(R.string.backup_passphrase)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = inputOptions,
                )
                if (exporting) OutlinedTextField(
                    value = confirmation,
                    onValueChange = { if (it.length <= 128) confirmation = it },
                    label = { Text(stringResource(R.string.backup_confirm_passphrase)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = inputOptions,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = if (exporting) password.length >= 12 && password.isNotBlank() && password == confirmation else password.isNotEmpty(),
                onClick = {
                    val passphrase = password.toCharArray()
                    password = ""
                    confirmation = ""
                    onConfirm(passphrase)
                },
            ) {
                Text(stringResource(if (exporting) R.string.backup_choose_location else R.string.backup_unlock))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** "3 months of listening" — the unit a backup is actually measured in. */
private fun Context.countOfMonths(months: Int): String = if (months == 0) {
    getString(R.string.no_listening_history)
} else {
    resources.getQuantityString(R.plurals.listening_month_count, months, months)
}

@Composable
private fun AudioQuality.localizedLabel(): String = stringResource(
    when (this) {
        AudioQuality.LOW -> R.string.low
        AudioQuality.MEDIUM -> R.string.medium
        AudioQuality.HIGH -> R.string.high
        AudioQuality.LOSSLESS -> R.string.lossless
    },
)

@Composable
private fun DownloadQuality.localizedLabel(): String = stringResource(
    when (this) {
        DownloadQuality.STANDARD -> R.string.standard
        DownloadQuality.HIGH -> R.string.high
        DownloadQuality.LOSSLESS -> R.string.lossless
        DownloadQuality.DOLBY_ATMOS -> R.string.dolby_atmos
    },
)

@Composable
private fun ThemeMode.localizedLabel(): String = stringResource(
    when (this) {
        ThemeMode.SYSTEM -> R.string.system
        ThemeMode.LIGHT -> R.string.light
        ThemeMode.DARK -> R.string.dark
    },
)

@Composable
private fun PlayerTheme.localizedLabel(): String = stringResource(
    when (this) {
        PlayerTheme.DEFAULT -> R.string.player_theme_default
        PlayerTheme.LEGACY -> R.string.player_theme_legacy
        PlayerTheme.SIMPLE -> R.string.player_theme_simple
    },
)

@Composable
private fun PlayerTheme.description(): String = stringResource(
    when (this) {
        PlayerTheme.DEFAULT -> R.string.player_theme_default_subtitle
        PlayerTheme.LEGACY -> R.string.player_theme_legacy_subtitle
        PlayerTheme.SIMPLE -> R.string.player_theme_simple_subtitle
    },
)

@Composable
private fun AppFont.localizedLabel(): String = stringResource(
    when (this) {
        AppFont.DEFAULT -> R.string.font_default
        AppFont.LEGACY -> R.string.font_legacy
    },
)

/** The typeface each [AppFont] sets, named under its label. */
@Composable
private fun AppFont.description(): String = stringResource(
    when (this) {
        AppFont.DEFAULT -> R.string.font_default_subtitle
        AppFont.LEGACY -> R.string.font_legacy_subtitle
    },
)

@Composable
private fun AutomixPerformanceMode.localizedLabel(): String = stringResource(
    when (this) {
        AutomixPerformanceMode.EFFICIENT -> R.string.automix_mode_efficient
        AutomixPerformanceMode.BALANCED -> R.string.automix_mode_balanced
        AutomixPerformanceMode.PERFORMANCE -> R.string.automix_mode_performance
    },
)

/**
 * Builds the system audio effect control panel intent for this app's audio session.
 * Only attaches [AudioEffect.EXTRA_AUDIO_SESSION] when a positive session ID is available.
 */
internal fun buildSystemEqualizerIntent(context: Context, sessionId: Int): Intent =
    Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
        if (sessionId > 0) putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
        putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
        putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
    }

/**
 * Hands the device's own effect panel this app's audio session via an ActivityResultLauncher
 * so callingPackage is preserved for OEM panels. Falls back to system sound settings when no
 * effect panel is installed or launch is refused, and blocks launch while Bit-Perfect output
 * is active (system effects are bypassed on that route).
 */
internal fun openEqualizer(
    context: Context,
    sessionId: Int,
    launcher: ActivityResultLauncher<Intent>,
) {
    if (BitPerfectOutput.status.value.active) {
        Toast.makeText(
            context,
            context.getString(R.string.bit_perfect_sheet_warning),
            Toast.LENGTH_SHORT,
        ).show()
        return
    }
    val panelIntent = buildSystemEqualizerIntent(context, sessionId)
    if (panelIntent.resolveActivity(context.packageManager) != null) {
        val launched = try {
            launcher.launch(panelIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
        if (launched) return
    }
    val fallback = Intent(Settings.ACTION_SOUND_SETTINGS)
    try {
        launcher.launch(fallback)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, context.getString(R.string.no_equalizer), Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(context, context.getString(R.string.no_equalizer), Toast.LENGTH_SHORT).show()
    }
}

/** Above this, the cache limit slider's subtitle warns rather than reassures. */
private const val CACHE_WARNING_MB = 2048

/**
 * Where the cache limit slider's "Unlimited" stop sits: one 512MB step past
 * [AppSettings.MAX_CACHE_LIMIT_BYTES], so the fixed sizes keep their positions.
 */
private const val CACHE_UNLIMITED_STOP_MB = 10 * 1024 + 512

/** "512 MB", "2 GB", "2.5 GB" — whichever reads more naturally at that size. */
private fun formatCacheSize(mb: Int): String {
    if (mb < 1024) return "$mb MB"
    val gb = mb / 1024f
    return if (gb == gb.toInt().toFloat()) "${gb.toInt()} GB" else "%.1f GB".format(Locale.ROOT, gb)
}

/** Who you're signed in as, straight from YouTube Music's account menu. */
@Composable
internal fun AccountCard(
    signedIn: Boolean,
    account: Account?,
    onSignIn: () -> Unit,
    onClick: (() -> Unit)? = null,
    /** Sits inside a [SettingsGroup] that already supplies the card, so draws none of its own. */
    grouped: Boolean = false,
) {
    val localAvatar by LocalProfile.photoUri.collectAsStateWithLifecycle()
    val localName by LocalProfile.displayName.collectAsStateWithLifecycle()
    val avatar = if (signedIn) account?.thumbnailUrl else localAvatar
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (grouped) {
                    Modifier
                } else {
                    Modifier
                        .padding(horizontal = GROUP_INSET)
                        .clip(GroupShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                },
            )
            .then(
                when {
                    signedIn && onClick != null -> Modifier.clickable(onClick = onClick)
                    !signedIn -> Modifier.clickable(onClick = onSignIn)
                    else -> Modifier
                },
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (avatar != null) {
            AsyncImage(
                model = avatar,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(52.dp).clip(CircleShape).thumbnailBorder(CircleShape),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outline),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    SfIcons.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = (if (signedIn) account?.name?.takeIf { it.isNotBlank() }
                    else localName.takeIf { it.isNotBlank() })
                    ?: stringResource(if (signedIn) R.string.signed_in else R.string.not_signed_in),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = account?.email?.takeIf { signedIn && it.isNotBlank() }
                    ?: stringResource(
                        if (signedIn) R.string.youtube_music_account else R.string.local_profile_optional_sign_in,
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!signedIn) {
            Spacer(Modifier.width(8.dp))
            Chevron()
        }
    }
}

/**
 * A setting the bit-perfect output bypasses, faded and closed to touch while
 * that output is ready. With the mode on but its DAC unplugged the setting
 * works, and looks it.
 *
 * Only the touches that would change something are taken, so the page still
 * scrolls when a swipe starts on one of these rows: the press and the
 * release (no ripple, no click, no switch flip) and a sideways drag (no
 * slider). A vertical drag is left alone, and the list's scrolling still
 * starts from a press that was taken, so it scrolls as from any other row.
 */
@Composable
private fun BypassedByBitPerfect(bypassed: Boolean, content: @Composable () -> Unit) {
    val alpha by animateFloatAsState(if (bypassed) 0.38f else 1f, label = "bypassed")
    // A Column, not a Box: a row can be several stacked pieces (a title row
    // and its control), and a Box would draw them over one another.
    Column(
        Modifier
            .alpha(alpha)
            .then(
                if (bypassed) {
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).consume()
                            var sideways: Boolean? = null
                            var travel = Offset.Zero
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                event.changes.forEach { change ->
                                    when {
                                        change.changedToUpIgnoreConsumed() -> change.consume()
                                        change.positionChanged() -> {
                                            travel += change.positionChange()
                                            if (sideways == null && travel.getDistance() > viewConfiguration.touchSlop / 2) {
                                                sideways = abs(travel.x) > abs(travel.y)
                                            }
                                            if (sideways == true) change.consume()
                                        }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        content()
    }
}

@Composable
private fun BitPerfectMode.localizedLabel(): String = stringResource(
    when (this) {
        BitPerfectMode.OFF -> R.string.off
        BitPerfectMode.USB_ANDROID -> R.string.bit_perfect_mode_usb_android
        BitPerfectMode.DAP_EXCLUSIVE -> R.string.bit_perfect_mode_dap_exclusive
        BitPerfectMode.USB_DIRECT -> R.string.bit_perfect_mode_usb_direct
    },
)

/** Whether this phone can use [this] at all, independent of what is plugged in. */
private val BitPerfectMode.isSupported: Boolean
    get() = when (this) {
        BitPerfectMode.OFF -> true
        BitPerfectMode.USB_ANDROID -> Build.VERSION.SDK_INT >= 34
        BitPerfectMode.DAP_EXCLUSIVE -> Build.VERSION.SDK_INT >= 27
        BitPerfectMode.USB_DIRECT -> true
    }

@Composable
private fun BitPerfectMode.description(): String = stringResource(
    when {
        this == BitPerfectMode.USB_ANDROID && !isSupported -> R.string.bit_perfect_requires_android_14
        this == BitPerfectMode.DAP_EXCLUSIVE && !isSupported -> R.string.bit_perfect_requires_android_8_1
        this == BitPerfectMode.OFF -> R.string.bit_perfect_mode_off_subtitle
        this == BitPerfectMode.USB_ANDROID -> R.string.bit_perfect_mode_usb_android_subtitle
        this == BitPerfectMode.USB_DIRECT -> R.string.bit_perfect_mode_usb_direct_subtitle
        else -> R.string.bit_perfect_mode_dap_exclusive_subtitle
    },
)

/**
 * What the exclusive output is doing now, rather than what was asked of it:
 * a mode can be on while the playing track still goes through the mixer.
 */
@Composable
private fun bitPerfectSubtitle(mode: BitPerfectMode, status: BitPerfectOutput.Status): String = when {
    mode == BitPerfectMode.OFF || !mode.isSupported -> mode.description()
    status.active && status.dacLimited -> stringResource(
        R.string.bit_perfect_status_dac_limited,
        status.deviceName.orEmpty(),
        "%.1f".format(status.sampleRateHz / 1000.0),
        status.outputBits,
    )
    status.active && !status.exact -> stringResource(
        R.string.bit_perfect_status_inexact,
        status.deviceName.orEmpty(),
    )
    status.active -> stringResource(
        R.string.bit_perfect_status_active,
        status.deviceName.orEmpty(),
        "%.1f".format(status.sampleRateHz / 1000.0),
        status.outputBits,
    )
    status.fallbackReason != null -> stringResource(R.string.bit_perfect_status_unavailable, status.fallbackReason)
    else -> stringResource(R.string.bit_perfect_status_waiting)
}

// ---- Building blocks --------------------------------------------------------

internal val GroupShape = RoundedCornerShape(22.dp)
internal val GROUP_INSET = 16.dp
internal val ROW_INSET = 16.dp
internal val ICON_SIZE = 22.dp
internal val ICON_GAP = 14.dp

/** Where a row's text starts — dividers are inset to match, as on iOS. */
internal val TEXT_INSET = ROW_INSET + ICON_SIZE + ICON_GAP

/**
 * What is typed into the field under the Settings title, and whether anything
 * on the screen has answered to it.
 *
 * A blank query matches everything, so the screen with the field untouched is
 * the screen as it was before there was a field. Rows ask [matches] as they
 * are composed; the empty state at the foot of the list reads [anyMatch] after
 * every group has had its turn, which is why this is made fresh on each pass
 * rather than remembered.
 */
private class SettingsSearch(
    query: String,
    /** Drawing one category's page rather than the main one: its top bar names it. */
    val inPage: Boolean = false,
    val target: String? = null,
) {
    private val queryBlank = query.isBlank()
    val needle = settingsKey(query)
    var category: SettingsCategory? = null
    var anyMatch = false
    data class Hit(val category: SettingsCategory, val label: String, val score: Int)
    val hits = mutableListOf<Hit>()
    fun matches(header: String?, vararg keywords: String?): Boolean {
        if (inPage || queryBlank) return true
        val values = keywords.filterNotNull() + listOfNotNull(header)
        val score = settingsScore(needle, values)
        if (score == Int.MAX_VALUE) return false
        anyMatch = true
        val destination = category
        if (destination != null && destination != SettingsCategory.INTELLIGENCE) {
            val label = values.firstOrNull() ?: return false
            hits.add(Hit(destination, label, score))
            return false
        }
        return true
    }
}

/** Collects the rows of one group that survived the search. */
private class SettingsGroupScope(
    private val search: SettingsSearch,
    private val header: String?,
) {
    class Entry(val label: String?, val divided: Boolean, val content: @Composable () -> Unit)

    val entries = mutableListOf<Entry>()

    /**
     * One searchable setting. [keywords] is everything somebody might type
     * looking for it: its title at least, plus whatever its subtitle or the
     * controls under it say that the title doesn't — "Spotify", say, for the
     * canvas link that lives under Animated cover art.
     *
     * [divided] is false for the rows drawn as part of the row above them
     * rather than as settings in their own right, so they keep hugging their
     * parent when both survive the filter.
     */
    fun row(
        vararg keywords: String?,
        divided: Boolean = true,
        content: @Composable () -> Unit,
    ) {
        // The header counts for every row beneath it: searching "playback"
        // should turn up the playback group entire, not nothing at all.
        if (search.matches(header, *keywords)) entries += Entry(keywords.firstOrNull(), divided, content)
    }
}

/**
 * A [SettingsGroup] whose rows are filtered by the search field, and which
 * takes itself off the screen when none of them are left. Dividers fall
 * between the rows that survived rather than around the gaps left by the ones
 * that didn't, so a filtered card is indistinguishable from a hand-written one.
 *
 * Inline so [content] is not a restartable lambda of its own. It only collects
 * rows into [SettingsGroupScope.entries], and drawing them happens here: as its
 * own recompose scope, a setting it reads — Automix hiding the crossfade
 * slider, say — re-ran it alone, filling a list nothing redrew, and the row
 * only came or went whenever something else recomposed the screen.
 */
@Composable
private inline fun SearchableSettingsGroup(
    search: SettingsSearch,
    header: String? = null,
    footer: String? = null,
    topSpacing: Dp = 26.dp,
    showHeaderInPage: Boolean = false,
    searchHeader: String? = header,
    content: @Composable SettingsGroupScope.() -> Unit,
) {
    val scope = SettingsGroupScope(search, searchHeader)
    scope.content()
    if (scope.entries.isEmpty()) return
    // A category's page is titled by its large heading; the header over its
    // first card would only say the same word again. The card takes the
    // header's place, straight under the heading, as on Account's page.
    val inPageHeader = header != null && search.inPage && !showHeaderInPage
    SettingsGroup(
        header = header.takeUnless { inPageHeader },
        footer = footer,
        topSpacing = if (inPageHeader) 12.dp else topSpacing,
    ) {
        scope.entries.forEachIndexed { index, entry ->
            when {
                index > 0 && entry.divided -> RowDivider()
                // An undivided row is drawn tight to the top because something
                // it belongs to is usually above it. Filtered down to itself it
                // has nothing to sit under, so it is given that room back.
                index == 0 && !entry.divided -> Spacer(Modifier.height(10.dp))
            }
            if (search.inPage && search.target != null && search.target == entry.label) {
                SettingsSpotlight(search.target, entry.content)
            } else entry.content()
        }
    }
}

/**
 * The large heading a Settings page leads with, under the bar's own small one —
 * the main page's "Settings", and every page opened from it.
 */
@Composable
internal fun SettingsPageTitle(text: String) {
    if (LocalSettingsSheetStyle.current) {
        SettingsLargeTitle(text)
    } else {
        Text(
            text = text,
            style = MaterialTheme.typography.displayLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 14.dp),
        )
    }
}

/**
 * One inset card of rows, with an uppercase header above and an optional
 * plain-language [footer] below. Rows are separated by [RowDivider].
 */
@Composable
internal fun SettingsGroup(
    header: String? = null,
    footer: String? = null,
    /** Room above the card, where there is no [header] to provide it. */
    topSpacing: Dp = 26.dp,
    content: @Composable () -> Unit,
) {
    val sheetStyle = LocalSettingsSheetStyle.current
    if (header != null) {
        Text(
            text = header,
            style = if (sheetStyle) MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
                else MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(
                start = GROUP_INSET + if (sheetStyle) ROW_INSET else 4.dp,
                end = GROUP_INSET,
                top = if (sheetStyle) 24.dp else 26.dp,
                bottom = 8.dp,
            ),
        )
    } else {
        Spacer(Modifier.height(topSpacing))
    }
    val cardShape = if (sheetStyle) SettingsCardShape else GroupShape
    val surface = Modifier.clip(cardShape)
        .background(if (sheetStyle) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceVariant)
        .then(if (sheetStyle) Modifier else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), cardShape))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GROUP_INSET)
            .then(surface),
    ) {
        content()
    }
    if (footer != null) {
        Text(
            text = footer,
            style = if (sheetStyle) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(
                start = GROUP_INSET + if (sheetStyle) ROW_INSET else 4.dp,
                end = GROUP_INSET + if (sheetStyle) ROW_INSET else 4.dp,
                top = 8.dp,
            ),
        )
    }
}

@Composable
internal fun RowDivider(leadingIcon: Boolean = false) {
    val sheetStyle = LocalSettingsSheetStyle.current
    HorizontalDivider(
        modifier = Modifier.padding(start = if (sheetStyle && !leadingIcon) ROW_INSET else TEXT_INSET, end = if (sheetStyle) ROW_INSET else 0.dp),
        thickness = 0.5.dp,
        color = if (sheetStyle) MaterialTheme.colorScheme.onSurface.copy(alpha = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) 0.14f else 0.17f) else MaterialTheme.colorScheme.outline,
    )
}

/**
 * The standard row: glyph, title, optional subtitle, and on the right either
 * [trailing] (a switch, say) or the current [value] followed by a chevron.
 *
 * [iconPainter] is for the handful of rows whose glyph is a drawable rather
 * than a Material icon — the Dolby double-D, which is a mark and not something
 * to approximate with the nearest speaker outline. Exactly one of it and [icon]
 * is expected; the painter wins where both are given.
 *
 * [iconContent] takes the glyph's place outright — the account row's avatar —
 * and wins over both.
 */
@Composable
internal fun SettingsRow(
    icon: ImageVector? = null,
    title: String,
    subtitle: String? = null,
    subtitleContent: (@Composable () -> Unit)? = null,
    value: String? = null,
    badge: String? = null,
    enabled: Boolean = true,
    iconPainter: Painter? = null,
    iconContent: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    iconTint: Color = MaterialTheme.colorScheme.onBackground,
    subtitleMaxLines: Int = 5,
    checked: Boolean? = null,
    selected: Boolean? = null,
    showIconInMornye: Boolean = false,
) {
    val sheetStyle = LocalSettingsSheetStyle.current
    val showIcon = !sheetStyle || showIconInMornye || iconTint != MaterialTheme.colorScheme.onBackground
    val drawLead = iconContent != null || iconPainter != null || (showIcon && icon != null)
    val largeFont = LocalDensity.current.fontScale >= 1.25f
    val stackedValue = trailing == null && value != null &&
        (largeFont || LocalConfiguration.current.screenWidthDp < 350 || (sheetStyle && subtitle != null))
    val interaction = when {
        onClick == null -> Modifier
        selected != null -> Modifier.selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
        checked != null -> Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch) { onClick() }
        enabled -> Modifier.clickable(onClick = onClick)
        else -> Modifier
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(interaction)
            .alpha(if (enabled) 1f else 0.45f)
            .heightIn(min = if (sheetStyle) 48.dp else 52.dp)
            .padding(horizontal = ROW_INSET, vertical = if (sheetStyle && checked != null) 8.dp else if (sheetStyle) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconContent != null) {
            iconContent()
        } else if (iconPainter != null) {
            Icon(
                painter = iconPainter,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(ICON_SIZE),
            )
        } else if (showIcon && icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(ICON_SIZE),
            )
        }
        if (drawLead || !sheetStyle) {
            Spacer(Modifier.width(ICON_GAP))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = if (badge != null) Modifier.weight(1f, fill = false) else Modifier,
                    maxLines = if (sheetStyle || largeFont) Int.MAX_VALUE else 1,
                    overflow = if (sheetStyle || largeFont) TextOverflow.Clip else TextOverflow.Ellipsis,
                )
                if (badge != null) {
                    Spacer(Modifier.width(8.dp))
                    Badge(badge)
                }
            }
            if (subtitleContent != null) {
                subtitleContent()
            } else if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = if (sheetStyle) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = subtitleMaxLines,
                )
            }
            if (stackedValue && value != null) {
                Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        if (trailing != null) {
            trailing()
        } else if (value != null || onClick != null) {
            if (value != null && !stackedValue) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = if (sheetStyle) Modifier.widthIn(max = 132.dp) else Modifier,
                    maxLines = 3,
                )
                Spacer(Modifier.width(4.dp))
            }
            if (!sheetStyle || (onClick != null && selected == null && checked == null)) Chevron()
        }
    }
}

/**
 * A toggle that reads as part of the option above it rather than a setting
 * of its own: no icon, no divider, and pulled up close against its parent
 * instead of getting the same breathing room a full [SettingsRow] gets.
 */
@Composable
internal fun SettingsSubRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    badge: String? = null,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    val sheetStyle = LocalSettingsSheetStyle.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (sheetStyle) Modifier.toggleable(
                    value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange,
                ).heightIn(min = 48.dp)
                else Modifier.clickable(enabled = enabled) { onCheckedChange(!checked) },
            )
            .alpha(if (enabled) 1f else 0.45f)
            .padding(start = ROW_INSET, end = ROW_INSET, top = 0.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = if (LocalSettingsSheetStyle.current) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Clip,
                )
                if (badge != null) {
                    Spacer(Modifier.width(8.dp))
                    Badge(badge)
                }
            }
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = if (LocalSettingsSheetStyle.current) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 5,
                )
            }
        }
        IosSwitch(
            checked = checked,
            onCheckedChange = if (sheetStyle) null else onCheckedChange,
            enabled = enabled,
        )
    }
}

/** Marks the connection whose ceiling is actually in force right now. */
@Composable
internal fun Badge(text: String) {
    Text(
        text = text.uppercase(Locale.ROOT),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
internal fun Chevron() {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    if (LocalSettingsSheetStyle.current) {
        SettingsGlyph(R.drawable.settings_next, tint, Modifier.size(18.dp))
    } else {
        Icon(SfIcons.ChevronRight, contentDescription = null, tint = tint.copy(alpha = 0.7f), modifier = Modifier.size(20.dp))
    }
}

/** A continuous setting: label and current value on one line, track beneath. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SliderRow(
    icon: ImageVector,
    title: String,
    value: String,
    sliderValue: Float,
    onSliderValue: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    subtitle: String? = null,
) {
    val sheetStyle = LocalSettingsSheetStyle.current
    val colors = SliderDefaults.colors(
        thumbColor = MaterialTheme.colorScheme.primary,
        activeTrackColor = MaterialTheme.colorScheme.primary,
        inactiveTrackColor = MaterialTheme.colorScheme.outline,
    )
    Column(Modifier.padding(start = ROW_INSET, end = ROW_INSET, top = 12.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!sheetStyle) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(ICON_SIZE),
                )
                Spacer(Modifier.width(ICON_GAP))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = if (sheetStyle) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = sliderValue,
            onValueChange = onSliderValue,
            valueRange = valueRange,
            steps = steps,
            colors = colors,
            thumb = {
                Box(Modifier.size(width = 36.dp, height = 24.dp)
                    .background(if (sheetStyle) Color.White else MaterialTheme.colorScheme.primary, CircleShape))
            },
            track = { state ->
                SliderDefaults.Track(
                    sliderState = state,
                    colors = colors,
                    drawStopIndicator = null,
                    modifier = Modifier.height(6.dp),
                )
            },
            modifier = Modifier.padding(start = if (sheetStyle) 0.dp else ICON_SIZE + ICON_GAP),
        )
    }
}

/** Sign out: centered, accent-coloured, no glyph — the shape of a real one. */
@Composable
internal fun DestructiveRow(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 15.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * Sliding pill selector, for the handful of settings with two or three states —
 * and the Search tab's source switcher. See [PillSegmentedControl].
 */
@Composable
internal fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    disabled: Set<Int> = emptySet(),
) {
    val surface = if (LocalSettingsSheetStyle.current) modifier.settingsGlass(CircleShape) else modifier
    PillSegmentedControl(options, selectedIndex, onSelect, surface, enabled, disabled)
}

// ---- Pages ------------------------------------------------------------------

/**
 * The groups of Settings that are pages of their own, in the order the main
 * page lists them. Account and Listen Together remain on the main page.
 */
enum class SettingsCategory(
    @param:StringRes val title: Int,
    @param:DrawableRes val glyph: Int,
    val darkIcon: Long,
    val lightIcon: Long,
) {
    DOWNLOADS(R.string.downloads, R.drawable.settings_downloads, 0xFF81C784, 0xFF2E7D32),
    PLAYBACK(R.string.playback, R.drawable.settings_playback, 0xFF7986CB, 0xFF283593),
    INTELLIGENCE(R.string.intelligence_title, R.drawable.settings_intelligence, 0xFFB39DDB, 0xFF5E35B1),
    CONTENT_PREFERENCES(R.string.content_preferences, R.drawable.settings_content, 0xFF4DB6AC, 0xFF00695C),
    FONTS(R.string.settings_fonts, R.drawable.settings_fonts, 0xFF64B5F6, 0xFF1565C0),
    LOCK_SCREEN(R.string.lock_screen, R.drawable.settings_lock, 0xFF7986CB, 0xFF283593),
    APPEARANCE(R.string.appearance, R.drawable.settings_appearance, 0xFFBA68C8, 0xFF6A1B9A),
    LYRICS(R.string.settings_lyrics, R.drawable.settings_lyrics, 0xFF4DD0E1, 0xFF00838F),
    PERFORMANCE(R.string.performance, R.drawable.settings_performance, 0xFFFF8A65, 0xFFD84315),
    LOCAL_MUSIC(R.string.local_music, R.drawable.settings_library, 0xFF64B5F6, 0xFF1565C0),
    STORAGE(R.string.storage, R.drawable.settings_storage, 0xFF90A4AE, 0xFF37474F),
    YOUR_DATA(R.string.your_data, R.drawable.settings_data, 0xFFA1887F, 0xFF4E342E),
    MISCELLANEOUS(R.string.miscellaneous, R.drawable.settings_misc, 0xFF90A4AE, 0xFF37474F),
    LANGUAGE(R.string.language, R.drawable.settings_language, 0xFF64B5F6, 0xFF1565C0),
    AUDIO_QUALITY(R.string.audio_quality, R.drawable.settings_audio_quality, 0xFF4DB6AC, 0xFF00796B),
}

/** The settings whose options are a page of their own — see [SettingsChoicePage]. */
enum class SettingsChoiceKind(@param:StringRes val title: Int) {
    AUDIO_QUALITY_WIFI(R.string.on_wifi),
    AUDIO_QUALITY_CELLULAR(R.string.on_mobile_data),
    DOWNLOAD_QUALITY(R.string.download_quality),
    AUTOMIX_PERFORMANCE(R.string.automix_performance),
    BIT_PERFECT(R.string.bit_perfect_output),
}

private val settingsCategoryGroups = listOf(
    listOf(SettingsCategory.APPEARANCE, SettingsCategory.PLAYBACK, SettingsCategory.LYRICS, SettingsCategory.LOCK_SCREEN),
    listOf(SettingsCategory.LOCAL_MUSIC, SettingsCategory.STORAGE, SettingsCategory.DOWNLOADS),
    listOf(SettingsCategory.AUDIO_QUALITY, SettingsCategory.INTELLIGENCE, SettingsCategory.PERFORMANCE),
    listOf(SettingsCategory.FONTS, SettingsCategory.LANGUAGE, SettingsCategory.CONTENT_PREFERENCES),
    listOf(SettingsCategory.YOUR_DATA, SettingsCategory.MISCELLANEOUS),
)

@Composable
private fun SettingsCategoryList(onOpen: (SettingsCategory) -> Unit) {
    for (group in settingsCategoryGroups) {
        SettingsGroup(topSpacing = 24.dp) {
            group.filter { it != SettingsCategory.DOWNLOADS || AurelisFeatures.DOWNLOADS_SETTINGS }
                .forEachIndexed { index, category ->
                    if (index > 0) RowDivider(leadingIcon = true)
                    SettingsDestination(
                        icon = category.glyph,
                        tint = settingsIconColor(category.darkIcon, category.lightIcon),
                        title = stringResource(category.title),
                        onClick = { onOpen(category) },
                    )
                }
        }
    }
}

@Composable
private fun settingsIconColor(dark: Long, light: Long): Color =
    Color(if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) dark else light)

/**
 * One of [SettingsChoiceKind]'s settings as a page: its options in a card,
 * the one in force ticked, and what the choice is about in the footer. A pick
 * is saved at once and [onChosen] then leaves the page, as the drawer this
 * replaces closed on one.
 */
@Composable
fun SettingsChoicePage(
    choice: SettingsChoiceKind,
    onChosen: () -> Unit,
    onBack: () -> Unit,
    /** Asks before a bit-perfect mode is turned on — see [SettingsScreen]. */
    onConfirmBitPerfect: (BitPerfectMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsPageLayout(
        title = stringResource(choice.title),
        root = false,
        scrollState = rememberScrollState(),
        onNavigateBack = onBack,
        modifier = modifier,
    ) {
        when (choice) {
            SettingsChoiceKind.AUDIO_QUALITY_WIFI, SettingsChoiceKind.AUDIO_QUALITY_CELLULAR -> {
                val wifi = choice == SettingsChoiceKind.AUDIO_QUALITY_WIFI
                val wifiQuality by AppSettings.audioQualityWifi.collectAsStateWithLifecycle()
                val cellularQuality by AppSettings.audioQualityCellular.collectAsStateWithLifecycle()
                ChoiceGroup(
                    // Best first — the option most people want shouldn't be last.
                    options = AudioQuality.entries.reversed(),
                    selected = if (wifi) wifiQuality else cellularQuality,
                    label = { it.localizedLabel() },
                    detail = { stringResource(R.string.quality_hourly, it.detail, it.hourly) },
                    footer = stringResource(
                        R.string.audio_quality_connection,
                        stringResource(if (wifi) R.string.wifi else R.string.mobile_data).lowercase(Locale.getDefault()),
                    ),
                ) { quality ->
                    // Writes the one ceiling being edited and nothing else —
                    // which sources a rung consults is read per stream off the
                    // connection in force; see [AudioQuality.permits].
                    if (wifi) AppSettings.setAudioQualityWifi(quality) else AppSettings.setAudioQualityCellular(quality)
                    onChosen()
                }
            }

            // Priced per track rather than per hour, unlike the streaming
            // ceilings: a stream is paid for again on every replay, a download
            // once. Same list, different question.
            SettingsChoiceKind.DOWNLOAD_QUALITY -> {
                val selected by AppSettings.downloadQuality.collectAsStateWithLifecycle()
                ChoiceGroup(
                    options = DownloadQuality.visibleEntries.reversed(),
                    selected = selected,
                    label = { it.localizedLabel() },
                    detail = { stringResource(R.string.quality_per_track, it.detail, it.perTrack) },
                    footer = stringResource(R.string.download_quality_dialog_subtitle),
                ) { quality ->
                    AppSettings.setDownloadQuality(quality)
                    onChosen()
                }
            }

            SettingsChoiceKind.AUTOMIX_PERFORMANCE -> {
                val selected by AppSettings.automixPerformanceMode.collectAsStateWithLifecycle()
                ChoiceGroup(
                    options = AutomixPerformanceMode.entries,
                    selected = selected,
                    label = { it.localizedLabel() },
                    detail = {
                        stringResource(
                            when (it) {
                                AutomixPerformanceMode.EFFICIENT -> R.string.automix_mode_efficient_subtitle
                                AutomixPerformanceMode.BALANCED -> R.string.automix_mode_balanced_subtitle
                                AutomixPerformanceMode.PERFORMANCE -> R.string.automix_mode_performance_subtitle
                            },
                        )
                    },
                    footer = stringResource(R.string.automix_performance_warning),
                ) { mode ->
                    AppSettings.setAutomixPerformanceMode(mode)
                    onChosen()
                }
            }

            SettingsChoiceKind.BIT_PERFECT -> {
                val selected by AppSettings.bitPerfectMode.collectAsStateWithLifecycle()
                ChoiceGroup(
                    options = BitPerfectMode.entries,
                    selected = selected,
                    label = { it.localizedLabel() },
                    detail = { it.description() },
                    footer = stringResource(R.string.bit_perfect_sheet_warning),
                    enabled = { it.isSupported },
                ) { mode ->
                    onChosen()
                    // Leaving the mode needs no warning; entering it hands
                    // volume to the DAC, at full scale.
                    if (mode == BitPerfectMode.OFF) AppSettings.setBitPerfectMode(mode) else onConfirmBitPerfect(mode)
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

/**
 * A card of options, one of them ticked: the body of every choice page. A
 * label and a dimmer line under it per option; [enabled] greys out the ones
 * this device can't take.
 */
@Composable
internal fun <T> ChoiceGroup(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    footer: String?,
    detail: (@Composable (T) -> String)? = null,
    enabled: (T) -> Boolean = { true },
    onSelect: (T) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    // Every page it is the body of leads with its large heading — see
    // [SettingsPageTitle], whose own bottom padding is all the room it needs.
    SettingsGroup(footer = footer, topSpacing = if (LocalSettingsSheetStyle.current) 12.dp else 0.dp) {
        options.forEachIndexed { index, option ->
            if (index > 0) {
                if (LocalSettingsSheetStyle.current) RowDivider()
                else HorizontalDivider(
                    modifier = Modifier.padding(start = ROW_INSET),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
            val available = enabled(option)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(selected = option == selected, enabled = available, role = Role.RadioButton) {
                        if (com.music.aurelis.ui.haptics.HapticsSettings.enabled) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onSelect(option)
                    }
                    .alpha(if (available) 1f else 0.45f)
                    .heightIn(min = 52.dp)
                    .padding(horizontal = ROW_INSET, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = label(option),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    detail?.let {
                        Text(
                            text = it(option),
                            style = if (LocalSettingsSheetStyle.current) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (option == selected) {
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        SfIcons.Check,
                        contentDescription = stringResource(R.string.selected),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
