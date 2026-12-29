package com.music.aurelis.ui.player

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import com.music.aurelis.data.lyrics.LyricLine

/** Romanization on the left, translation on the right. */
@Composable
internal fun LyricsToggles(
    translation: LyricsTranslationUi,
    lyrics: List<LyricLine>?,
    left: Boolean,
    enabled: Boolean = true,
) {
    val hasLyrics = enabled && !lyrics.isNullOrEmpty()
    if (left) {
        Row(verticalAlignment = Alignment.Top) {
            RomanizationToggleButton(
                state = translation.romanizationState,
                showingRomanization = translation.showingRomanization,
                enabled = hasLyrics,
                onClick = translation.toggleRomanization,
            )
        }
    } else {
        TranslationToggleButton(
            state = translation.translationState,
            showingTranslation = translation.showingTranslation,
            enabled = hasLyrics,
            onClick = translation.toggleTranslation,
        )
    }
}
