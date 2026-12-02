// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.ui.player

import java.util.Locale

/** Only recognized compressed audio formats reuse the existing Lossless waveform. */
internal fun usesSharedCodecGlyph(mimeType: String?): Boolean =
    when (mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)) {
        "audio/opus", "audio/mpeg", "audio/mp3", "audio/aac", "audio/mp4a-latm", "audio/vorbis",
        "audio/ac3", "audio/eac3", "audio/eac3-joc" -> true
        else -> false
    }
