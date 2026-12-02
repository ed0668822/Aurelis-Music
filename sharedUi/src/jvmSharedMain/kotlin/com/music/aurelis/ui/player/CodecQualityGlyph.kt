// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.ui.player

import java.util.Locale

internal enum class CodecQualityGlyph { OPUS, MP3, COMPRESSED }

/** Only recognized decoded MIME types earn a compressed-codec glyph. */
internal fun codecQualityGlyph(mimeType: String?): CodecQualityGlyph? =
    when (mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)) {
        "audio/opus" -> CodecQualityGlyph.OPUS
        "audio/mpeg", "audio/mp3" -> CodecQualityGlyph.MP3
        "audio/aac", "audio/mp4a-latm", "audio/vorbis", "audio/ac3", "audio/eac3", "audio/eac3-joc" ->
            CodecQualityGlyph.COMPRESSED
        else -> null
    }
