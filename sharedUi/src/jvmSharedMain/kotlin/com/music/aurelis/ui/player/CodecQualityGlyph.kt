// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.ui.player

import com.music.aurelis.data.NerdStats

/** Display tier for non-lossless, non-Dolby Atmos streams under the player scrubber. */
internal enum class CompressedQualityTier {
    HIGH,
    STANDARD,
    LOW,
}

/**
 * Maps a decoded compressed stream to a clean streaming quality tier instead of
 * surfacing raw codec names (MP3, AAC, Opus, Vorbis, etc.).
 *
 * Lossless, Hi-Res Lossless, Dolby Atmos, and unknown streams return null so their
 * dedicated labels and icons remain untouched.
 */
internal fun compressedQualityTier(snapshot: NerdStats.Snapshot): CompressedQualityTier? {
    if (snapshot.isLossless || snapshot.isDolbyAtmos) return null
    if (NerdStats.codecLabel(snapshot.mimeType) == null) return null
    return when {
        snapshot.isHiQuality -> CompressedQualityTier.HIGH
        snapshot.isLowQuality -> CompressedQualityTier.LOW
        else -> CompressedQualityTier.STANDARD
    }
}

/**
 * Compressed/lossy audio formats (Opus, AAC, MP3, Vorbis, etc.) display plain
 * text labels without a waveform icon. Dedicated icons are reserved strictly
 * for Lossless, Hi-Res Lossless, and Dolby Atmos in [PlayerControls].
 */
internal fun usesSharedCodecGlyph(mimeType: String?): Boolean = false
