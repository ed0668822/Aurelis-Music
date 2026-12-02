// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.ui.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CodecQualityGlyphTest {
    @Test
    fun recognizedCodecsHaveUnambiguousGlyphs() {
        assertEquals(CodecQualityGlyph.OPUS, codecQualityGlyph("audio/opus"))
        assertEquals(CodecQualityGlyph.MP3, codecQualityGlyph(" Audio/MPEG "))
        assertEquals(CodecQualityGlyph.MP3, codecQualityGlyph("audio/mp3"))
        assertEquals(CodecQualityGlyph.COMPRESSED, codecQualityGlyph("audio/mp4a-latm; codecs=mp4a.40.2"))
        assertEquals(CodecQualityGlyph.COMPRESSED, codecQualityGlyph("audio/vorbis"))
    }

    @Test
    fun unknownMediaAndLosslessFormatsAreNotMislabelled() {
        listOf(null, "audio/flac", "audio/raw", "audio/alac", "audio/unknown", "video/mpeg", "application/opus").forEach {
            assertNull(codecQualityGlyph(it))
        }
    }
}
