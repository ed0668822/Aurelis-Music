// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.music.aurelis.data.lyrics.LyricsSource
import com.music.aurelis.data.model.Account
import com.music.aurelis.data.settings.BitPerfectMode
import com.music.aurelis.ui.LyricsProviderState
import kotlinx.coroutines.flow.StateFlow

/**
 * Compatibility overload for [SettingsScreen] that accepts an explicit [onOpenHistory]
 * callback passed from `MainActivity` (added in commit `276ba7b0`) and delegates to the
 * primary [SettingsScreen] implementation in `SettingsSheet.kt`.
 *
 * Kept without a default value on [onOpenHistory] so calls that omit [onOpenHistory]
 * continue to resolve unambiguously to the primary overload.
 */
@Composable
fun SettingsScreen(
    windowWidth: Dp,
    signedIn: Boolean,
    account: Account?,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onAccountScrobbling: () -> Unit,
    onEqualizer: () -> Unit,
    onOpenReplay: () -> Unit,
    @Suppress("UNUSED_PARAMETER")
    onOpenHistory: () -> Unit,
    onLyricsSources: () -> Unit,
    onTranslationLanguage: () -> Unit,
    onSources: () -> Unit,
    onListenTogether: () -> Unit,
    onWearOs: () -> Unit,
    onSpotifyCanvasAuth: () -> Unit,
    onAppLanguage: () -> Unit,
    onEditSignatureApi: () -> Unit,
    onConfirmBitPerfect: (BitPerfectMode) -> Unit,
    onConfirmFixedVolume: () -> Unit,
    modifier: Modifier = Modifier,
    section: SettingsCategory? = null,
    onOpenSection: (SettingsCategory) -> Unit = {},
    onOpenChoice: (SettingsChoiceKind) -> Unit = {},
    onClose: () -> Unit = {},
    visible: Boolean = true,
    lyricsProviderStates: StateFlow<Map<LyricsSource, LyricsProviderState>>? = null,
    lyricsSource: StateFlow<LyricsSource?>? = null,
) {
    SettingsScreen(
        windowWidth = windowWidth,
        signedIn = signedIn,
        account = account,
        onSignIn = onSignIn,
        onSignOut = onSignOut,
        onAccountScrobbling = onAccountScrobbling,
        onEqualizer = onEqualizer,
        onOpenReplay = onOpenReplay,
        onLyricsSources = onLyricsSources,
        onTranslationLanguage = onTranslationLanguage,
        onSources = onSources,
        onListenTogether = onListenTogether,
        onWearOs = onWearOs,
        onSpotifyCanvasAuth = onSpotifyCanvasAuth,
        onAppLanguage = onAppLanguage,
        onEditSignatureApi = onEditSignatureApi,
        onConfirmBitPerfect = onConfirmBitPerfect,
        onConfirmFixedVolume = onConfirmFixedVolume,
        modifier = modifier,
        section = section,
        onOpenSection = onOpenSection,
        onOpenChoice = onOpenChoice,
        onClose = onClose,
        visible = visible,
        lyricsProviderStates = lyricsProviderStates,
        lyricsSource = lyricsSource,
    )
}
