// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.ui.player

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CodecQualityGlyphTest {
    @Test
    fun knownCompressedFormatsShareTheOriginalWaveform() {
        listOf(
            "audio/opus", " Audio/MPEG ", "audio/mp3", "audio/aac",
            "audio/mp4a-latm; codecs=mp4a.40.2", "audio/vorbis", "audio/ac3", "audio/eac3", "audio/eac3-joc",
        ).forEach { assertTrue(usesSharedCodecGlyph(it), it) }
    }

    @Test
    fun unknownAndLosslessFormatsDoNotEnterTheCompressedBranch() {
        listOf(null, "", "audio/unknown", "video/mp4", "audio/flac", "audio/raw", "audio/alac")
            .forEach { assertFalse(usesSharedCodecGlyph(it), it) }
    }
}
