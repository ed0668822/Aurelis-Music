// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.ui.player

import com.music.aurelis.data.NerdStats
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class CodecQualityGlyphTest {
    @Test
    fun compressedFormatsDoNotShowQualityIcon() {
        listOf(
            "audio/opus", " Audio/MPEG ", "audio/mp3", "audio/aac",
            "audio/mp4a-latm; codecs=mp4a.40.2", "audio/vorbis", "audio/ac3", "audio/eac3", "audio/eac3-joc",
        ).forEach { assertFalse(usesSharedCodecGlyph(it), it) }
    }

    @Test
    fun unknownAndLosslessFormatsDoNotEnterTheCompressedBranch() {
        listOf(null, "", "audio/unknown", "video/mp4", "audio/flac", "audio/raw", "audio/alac")
            .forEach { assertFalse(usesSharedCodecGlyph(it), it) }
    }

    @Test
    fun compressedStreamsMapToCleanQualityTiers() {
        val mp3High = NerdStats.Snapshot(mimeType = "audio/mpeg", bitrateKbps = 320, sampleRateHz = 44_100, channels = 2)
        val aacHigh = NerdStats.Snapshot(mimeType = "audio/mp4a-latm", bitrateKbps = 256, sampleRateHz = 44_100, channels = 2)
        val opusStandard = NerdStats.Snapshot(mimeType = "audio/opus", bitrateKbps = 160, sampleRateHz = 48_000, channels = 2)
        val aacUnknownBitrate = NerdStats.Snapshot(mimeType = "audio/aac", bitrateKbps = null, sampleRateHz = 44_100, channels = 2)
        val opusLow = NerdStats.Snapshot(mimeType = "audio/opus", bitrateKbps = 64, sampleRateHz = 48_000, channels = 2)

        assertEquals(CompressedQualityTier.HIGH, compressedQualityTier(mp3High))
        assertEquals(CompressedQualityTier.HIGH, compressedQualityTier(aacHigh))
        assertEquals(CompressedQualityTier.STANDARD, compressedQualityTier(opusStandard))
        assertEquals(CompressedQualityTier.STANDARD, compressedQualityTier(aacUnknownBitrate))
        assertEquals(CompressedQualityTier.LOW, compressedQualityTier(opusLow))
    }

    @Test
    fun losslessHiResAndDolbyAtmosAreNeverMappedToCompressedTiers() {
        val flac = NerdStats.Snapshot(mimeType = "audio/flac", bitrateKbps = 1411, sampleRateHz = 44_100, channels = 2, bitDepth = 16)
        val hiRes = NerdStats.Snapshot(mimeType = "audio/flac", bitrateKbps = 4608, sampleRateHz = 96_000, channels = 2, bitDepth = 24)
        val atmos = NerdStats.Snapshot(mimeType = "audio/eac3-joc", bitrateKbps = 768, sampleRateHz = 48_000, channels = 6)
        val unknown = NerdStats.Snapshot(mimeType = null, bitrateKbps = 320, sampleRateHz = 44_100, channels = 2)

        assertNull(compressedQualityTier(flac))
        assertNull(compressedQualityTier(hiRes))
        assertNull(compressedQualityTier(atmos))
        assertNull(compressedQualityTier(unknown))
    }
}
