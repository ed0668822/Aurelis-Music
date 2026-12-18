package com.music.aurelis

import com.music.aurelis.data.archive.ArchiveFileEntry
import com.music.aurelis.data.archive.InternetArchiveService
import com.music.aurelis.data.jiosaavn.decodeSaavnEntities
import com.music.aurelis.data.jiosaavn.selectBestSaavnStream
import com.music.aurelis.data.sources.NewPipeMediaBridge
import com.music.aurelis.data.sources.SourceResolver
import com.music.aurelis.data.sources.StreamFormat
import com.music.aurelis.data.sources.StreamRequest
import com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence
import com.music.aurelis.streamintelligence.validation.FailureCode
import com.music.aurelis.streamintelligence.orchestration.OperationalState
import com.music.aurelis.streamintelligence.routing.PlaybackRouteIntelligence
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderResilienceAndAsiTest {

    @Test
    fun classifyFailure_mapsNetworkAndHttpErrorsToGranularFailureCodes() {
        assertEquals(
            FailureCode.E007,
            AurelisUnifiedIntelligence.classifyFailure(SocketTimeoutException("read timed out")),
        )
        assertEquals(
            FailureCode.E006,
            AurelisUnifiedIntelligence.classifyFailure(UnknownHostException("api.audius.co")),
        )
        assertEquals(
            FailureCode.E006,
            AurelisUnifiedIntelligence.classifyFailure(ConnectException("Connection refused")),
        )
        assertEquals(
            FailureCode.E005,
            AurelisUnifiedIntelligence.classifyFailure(IllegalStateException("HTTP 429 Too Many Requests")),
        )
        assertEquals(
            FailureCode.E003,
            AurelisUnifiedIntelligence.classifyFailure(IllegalStateException("HTTP 401 Unauthorized")),
        )
        assertEquals(
            FailureCode.E003,
            AurelisUnifiedIntelligence.classifyFailure(IllegalStateException("HTTP 403 Forbidden")),
        )
        assertEquals(
            FailureCode.E002,
            AurelisUnifiedIntelligence.classifyFailure(RuntimeException("Unexpected JSON format")),
        )
    }

    @Test
    fun recordSourceCatalogueMiss_keepsHealthyCircuitIntactWhileRealFailuresDegradeScore() {
        val cleanRoute = "source_test_clean_miss_${System.nanoTime()}"
        val failingRoute = "source_test_real_fail_${System.nanoTime()}"

        AurelisUnifiedIntelligence.recordSourceRouteOutcome(
            routeKey = cleanRoute,
            elapsedMs = 180L,
            succeeded = true,
            observedKbps = 320,
        )
        repeat(5) {
            AurelisUnifiedIntelligence.recordSourceCatalogueMiss(cleanRoute, elapsedMs = 210L)
        }
        assertEquals(
            OperationalState.HEALTHY,
            AurelisUnifiedIntelligence.sourceRouteHealth(cleanRoute).state,
        )

        AurelisUnifiedIntelligence.recordSourceRouteOutcome(
            routeKey = failingRoute,
            elapsedMs = 180L,
            succeeded = true,
            observedKbps = 320,
        )
        val initialScore = AurelisUnifiedIntelligence.effectiveSourceScore(failingRoute)
        repeat(4) {
            AurelisUnifiedIntelligence.recordSourceRouteOutcome(
                routeKey = failingRoute,
                elapsedMs = 4_500L,
                succeeded = false,
                observedKbps = 0,
                failureCode = FailureCode.E007,
            )
        }
        val degradedScore = AurelisUnifiedIntelligence.effectiveSourceScore(failingRoute)
        assertTrue(
            "Expected degraded score ($degradedScore) to be lower than initial score ($initialScore)",
            degradedScore < initialScore,
        )
    }

    @Test
    fun qualityFirstAsiScoring_ranksHiResOverCdFlacOver320Over128() {
        val suffix = System.nanoTime()
        val hiResRoute = "source_test_hires_$suffix"
        val cdFlacRoute = "source_test_cdflac_$suffix"
        val hq320Route = "source_test_320_$suffix"
        val low128Route = "source_test_128_$suffix"

        PlaybackRouteIntelligence.record(hiResRoute, elapsedMs = 420L, success = true, qualityKbps = 2_400)
        PlaybackRouteIntelligence.record(cdFlacRoute, elapsedMs = 350L, success = true, qualityKbps = 1_411)
        PlaybackRouteIntelligence.record(hq320Route, elapsedMs = 260L, success = true, qualityKbps = 320)
        PlaybackRouteIntelligence.record(low128Route, elapsedMs = 140L, success = true, qualityKbps = 128)

        val hiResScore = PlaybackRouteIntelligence.scoreForQuality(hiResRoute, preferLossless = true)
        val cdFlacScore = PlaybackRouteIntelligence.scoreForQuality(cdFlacRoute, preferLossless = true)
        val hq320Score = PlaybackRouteIntelligence.scoreForQuality(hq320Route, preferLossless = false)
        val low128Score = PlaybackRouteIntelligence.scoreForQuality(low128Route, preferLossless = false)

        assertTrue("Hi-Res ($hiResScore) should beat CD FLAC ($cdFlacScore)", hiResScore > cdFlacScore)
        assertTrue("CD FLAC ($cdFlacScore) should beat 320 kbps ($hq320Score)", cdFlacScore > hq320Score)
        assertTrue("320 kbps ($hq320Score) should beat fast 128 kbps ($low128Score)", hq320Score > low128Score)

        // Metered cap (128 kbps) should favor the faster 128 kbps route once quality cap is met.
        val capped320 = PlaybackRouteIntelligence.scoreForQuality(hq320Route, preferLossless = false, maxKbps = 128)
        val capped128 = PlaybackRouteIntelligence.scoreForQuality(low128Route, preferLossless = false, maxKbps = 128)
        assertTrue("Under 128 kbps cap, faster route ($capped128) should beat slower ($capped320)", capped128 > capped320)
    }

    @Test
    fun observedQualityKbps_distinguishesHiResCdLosslessAtmosAndCodecWeightedLossy() {
        assertEquals(
            2_400,
            AurelisUnifiedIntelligence.observedQualityKbps(
                isDolbyAtmos = true, isLossless = false, bitDepth = null, sampleRateHz = null, kbps = 768, codec = "ec-3",
            ),
        )
        assertEquals(
            2_400,
            AurelisUnifiedIntelligence.observedQualityKbps(
                isDolbyAtmos = false, isLossless = true, bitDepth = 24, sampleRateHz = 96_000, kbps = null, codec = "flac",
            ),
        )
        assertEquals(
            1_411,
            AurelisUnifiedIntelligence.observedQualityKbps(
                isDolbyAtmos = false, isLossless = true, bitDepth = 16, sampleRateHz = 44_100, kbps = null, codec = "flac",
            ),
        )
        val opus160 = AurelisUnifiedIntelligence.observedQualityKbps(
            isDolbyAtmos = false, isLossless = false, bitDepth = null, sampleRateHz = null, kbps = 160, codec = "opus",
        )
        val mp3160 = AurelisUnifiedIntelligence.observedQualityKbps(
            isDolbyAtmos = false, isLossless = false, bitDepth = null, sampleRateHz = null, kbps = 160, codec = "mp3",
        )
        assertTrue("Opus 160 ($opus160) should outrank MP3 160 ($mp3160)", opus160 > mp3160)
    }

    @Test
    fun sourceResolver_isBetter_breaksEqualBitrateTiesByCodecEfficiencyAndMeasurement() {
        val opus160 = StreamFormat(codec = "opus", kbps = 160)
        val aac160 = StreamFormat(codec = "aac", kbps = 160)
        val mp3160 = StreamFormat(codec = "mp3", kbps = 160)
        val mp3160Inferred = StreamFormat(codec = "mp3", kbps = 160, kbpsInferred = true)

        assertTrue(SourceResolver.isBetter(opus160, aac160))
        assertTrue(SourceResolver.isBetter(aac160, mp3160))
        assertFalse(SourceResolver.isBetter(mp3160, opus160))
        assertTrue(SourceResolver.isBetter(mp3160, mp3160Inferred))
        assertFalse(SourceResolver.isBetter(mp3160Inferred, mp3160))
    }

    @Test
    fun sourceResolver_qualityGraceWindow_waitsForHigherQualityButStartsOptimalStreamsImmediately() {
        val flac = StreamFormat(codec = "flac", bitDepth = 16, sampleRateHz = 44_100)
        val low128 = StreamFormat(codec = "mp3", kbps = 128)
        val hq320 = StreamFormat(codec = "aac", kbps = 320)

        assertEquals(
            15L,
            SourceResolver.qualityGraceWindowMs(
                request = StreamRequest.Lossless,
                currentFormat = flac,
                currentQualityKbps = 1_411,
                remainingSources = 2,
                hasBetterPotential = true,
            ),
        )
        assertEquals(
            450L,
            SourceResolver.qualityGraceWindowMs(
                request = StreamRequest.Lossless,
                currentFormat = low128,
                currentQualityKbps = 128,
                remainingSources = 2,
                hasBetterPotential = true,
            ),
        )
        assertEquals(
            250L,
            SourceResolver.qualityGraceWindowMs(
                request = StreamRequest.Lossless,
                currentFormat = hq320,
                currentQualityKbps = 320,
                remainingSources = 2,
                hasBetterPotential = true,
            ),
        )
        assertEquals(
            250L,
            SourceResolver.qualityGraceWindowMs(
                request = StreamRequest.Best,
                currentFormat = low128,
                currentQualityKbps = 128,
                remainingSources = 2,
                hasBetterPotential = true,
            ),
        )
        assertEquals(
            15L,
            SourceResolver.qualityGraceWindowMs(
                request = StreamRequest.Best,
                currentFormat = hq320,
                currentQualityKbps = 320,
                remainingSources = 2,
                hasBetterPotential = true,
            ),
        )
    }

    @Test
    fun internetArchive_sanitizeLuceneQuery_stripsOperatorsAndNormalizesWhitespace() {
        val cleaned = InternetArchiveService.sanitizeLuceneQuery(
            """Daft Punk (Live: [2007]) + "Alive" ~ ^2!""",
        )
        assertEquals("Daft Punk Live 2007 Alive 2", cleaned)
    }

    @Test
    fun internetArchive_selectBestAudioFile_skipsPreviewFilenamesAndShortClips() {
        val files = listOf(
            ArchiveFileEntry(name = "01_song_preview.flac", format = "Flac", length = "240"),
            ArchiveFileEntry(name = "02_sample_clip.mp3", format = "VBR MP3", length = "200"),
            ArchiveFileEntry(name = "03_intro.mp3", format = "VBR MP3", length = "15"),
            ArchiveFileEntry(name = "04_full_track.mp3", format = "VBR MP3", length = "235", bitrate = "320"),
        )

        val selected = InternetArchiveService.selectBestAudioFile(files, StreamRequest.Best)
        assertNotNull(selected)
        assertEquals("04_full_track.mp3", selected?.fileName)

        val onlyPreviews = listOf(
            ArchiveFileEntry(name = "track_snippet.flac", format = "Flac", length = "210"),
        )
        assertNull(InternetArchiveService.selectBestAudioFile(onlyPreviews, StreamRequest.Best))
    }

    @Test
    fun jioSaavn_decodeEntitiesAndRespectMaxKbpsCap() {
        assertEquals(
            "Rock & Roll (\"Live\") '99 <Remaster>",
            decodeSaavnEntities("Rock &amp; Roll (&quot;Live&quot;) &#039;99 &lt;Remaster&gt;"),
        )

        val rawUrl = "https://aac.saavncdn.com/123/abc_96.mp4"
        val best = selectBestSaavnStream(rawUrl, supports320 = true)
        assertEquals("https://aac.saavncdn.com/123/abc_320.mp4", best?.url)
        assertEquals(320, best?.kbps)

        val capped160 = selectBestSaavnStream(rawUrl, supports320 = true, maxKbps = 160)
        assertEquals("https://aac.saavncdn.com/123/abc_160.mp4", capped160?.url)
        assertEquals(160, capped160?.kbps)

        val capped96 = selectBestSaavnStream(rawUrl, supports320 = true, maxKbps = 96)
        assertEquals("https://aac.saavncdn.com/123/abc_96.mp4", capped96?.url)
        assertEquals(96, capped96?.kbps)
    }

    @Test
    fun newPipeMediaBridge_isPreviewUrl_catchesExpandedPreviewPatterns() {
        assertTrue(NewPipeMediaBridge.isPreviewUrl("https://cdn.example.com/snippets/track123.mp3"))
        assertTrue(NewPipeMediaBridge.isPreviewUrl("https://cdn.example.com/audio?id=1&preview=true"))
        assertTrue(NewPipeMediaBridge.isPreviewUrl("https://cdn.example.com/stream/preview/99.m4a"))
        assertTrue(NewPipeMediaBridge.isPreviewUrl("https://cdn.example.com/sample/clip.opus"))
        assertFalse(NewPipeMediaBridge.isPreviewUrl("https://cdn.example.com/tracks/full_master.opus"))
    }
}
