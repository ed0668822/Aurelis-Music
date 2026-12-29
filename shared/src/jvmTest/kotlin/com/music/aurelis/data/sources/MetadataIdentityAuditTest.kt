// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.sources

import com.music.aurelis.data.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetadataIdentityAuditTest {

    private fun song(
        id: String = "cand-1",
        title: String = "Noche Serena",
        artist: String = "Artista Uno",
        album: String? = "Alba",
        durationText: String? = "3:20",
        isExplicit: Boolean? = null,
    ) = Song(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = null,
        durationText = durationText,
        albumName = album,
        isExplicit = isExplicit,
    )

    private val vocalTarget = TrackMatcher.Target(
        title = "Noche Serena",
        artist = "Artista Uno",
        durationSec = 200,
        album = "Alba",
        isExplicit = true,
        isrc = "USABC2400001",
    )

    @Test
    fun acceptsPositiveVocalMatchWithMatchingCatalogIdAndIsrc() {
        val verdict = MetadataIdentityAuditor.evaluate(
            target = vocalTarget,
            candidate = song(isExplicit = true),
            candidateIsrc = "US-ABC-24-00001",
            requestedCatalogId = "src:addon::track-42",
            returnedCatalogId = "track-42",
        )
        val accepted = assertIs<IdentityVerdict.Accepted>(verdict)
        assertTrue(accepted.matchedIsrc)
        assertTrue(accepted.matchedCatalogId)
    }

    @Test
    fun instrumentalRequestedAcceptsInstrumentalAndRejectsVocal() {
        val instrumentalTarget = vocalTarget.copy(title = "Noche Serena (Instrumental)")
        val ok = MetadataIdentityAuditor.evaluate(
            instrumentalTarget,
            song(title = "Noche Serena (Instrumental)"),
        )
        assertIs<IdentityVerdict.Accepted>(ok)

        val rejectedVocal = MetadataIdentityAuditor.evaluate(
            instrumentalTarget,
            song(title = "Noche Serena"),
        )
        assertEquals(
            IdentityRejectionCode.INSTRUMENTAL_REQUIRED,
            assertIs<IdentityVerdict.Rejected>(rejectedVocal).code,
        )
    }

    @Test
    fun mislabelledKaraokeInAlbumOrArtistIsRejectedForVocalTarget() {
        val inAlbum = MetadataIdentityAuditor.evaluate(
            vocalTarget,
            song(album = "Grandes Exitos Karaoke"),
        )
        assertEquals(
            IdentityRejectionCode.NO_VOCAL_UNEXPECTED,
            assertIs<IdentityVerdict.Rejected>(inAlbum).code,
        )

        val inArtist = MetadataIdentityAuditor.evaluate(
            vocalTarget,
            song(artist = "Artista Uno - Pista Musical"),
        )
        assertEquals(
            IdentityRejectionCode.NO_VOCAL_UNEXPECTED,
            assertIs<IdentityVerdict.Rejected>(inArtist).code,
        )
    }

    @Test
    fun liveRemasterAndCleanEditionsAreVetoedWhenContradictory() {
        val live = MetadataIdentityAuditor.evaluate(
            vocalTarget,
            song(title = "Noche Serena (Live)"),
        )
        assertEquals(
            IdentityRejectionCode.LIVE_MISMATCH,
            assertIs<IdentityVerdict.Rejected>(live).code,
        )

        val remaster = MetadataIdentityAuditor.evaluate(
            vocalTarget,
            song(title = "Noche Serena (2024 Remaster)"),
        )
        assertEquals(
            IdentityRejectionCode.REMASTER_MISMATCH,
            assertIs<IdentityVerdict.Rejected>(remaster).code,
        )

        val cleanFlag = MetadataIdentityAuditor.evaluate(
            vocalTarget,
            song(isExplicit = false),
        )
        assertEquals(
            IdentityRejectionCode.EXPLICIT_MISMATCH,
            assertIs<IdentityVerdict.Rejected>(cleanFlag).code,
        )

        val cleanText = MetadataIdentityAuditor.evaluate(
            vocalTarget,
            song(title = "Noche Serena (Clean)"),
        )
        assertEquals(
            IdentityRejectionCode.EXPLICIT_MISMATCH,
            assertIs<IdentityVerdict.Rejected>(cleanText).code,
        )
    }

    @Test
    fun catalogIdMismatchAndIsrcMismatchAreRejected() {
        val badId = MetadataIdentityAuditor.evaluate(
            target = vocalTarget,
            candidate = song(isExplicit = true),
            requestedCatalogId = "track-42",
            returnedCatalogId = "track-99",
        )
        assertEquals(
            IdentityRejectionCode.CATALOG_ID_MISMATCH,
            assertIs<IdentityVerdict.Rejected>(badId).code,
        )

        val badIsrc = MetadataIdentityAuditor.evaluate(
            target = vocalTarget,
            candidate = song(isExplicit = true),
            candidateIsrc = "USXYZ2409999",
        )
        assertEquals(
            IdentityRejectionCode.ISRC_MISMATCH,
            assertIs<IdentityVerdict.Rejected>(badIsrc).code,
        )
    }

    @Test
    fun unresolvedTopScoreTieIsVetoed() {
        val result = MetadataIdentityAuditor.selectStrict(
            candidates = listOf(
                StrictCandidateInput(song(id = "a", album = "Alba", isExplicit = true)),
                StrictCandidateInput(song(id = "b", album = "Alba", isExplicit = true)),
            ),
            target = vocalTarget,
        )
        assertNull(result.selected)
        val tie = assertIs<IdentityVerdict.AmbiguousTie>(result.verdict)
        assertEquals(listOf("a", "b"), tie.tiedCandidateIds)

        val differentAlbums = MetadataIdentityAuditor.selectStrict(
            candidates = listOf(
                StrictCandidateInput(song(id = "a", album = "Edicion Uno", isExplicit = true)),
                StrictCandidateInput(song(id = "b", album = "Edicion Dos", isExplicit = true)),
            ),
            target = vocalTarget.copy(album = null),
        )
        assertNull(differentAlbums.selected)
        assertEquals(
            IdentityRejectionCode.AMBIGUOUS_ALBUM,
            assertIs<IdentityVerdict.Rejected>(differentAlbums.verdict).code,
        )
    }

    @Test
    fun sampleMatrixAchievesZeroWrongSubstitutions() {
        data class Case(val name: String, val target: TrackMatcher.Target, val candidate: StrictCandidateInput, val shouldAccept: Boolean)

        val cases = listOf(
            Case("vocal exact", vocalTarget, StrictCandidateInput(song(isExplicit = true), "USABC2400001", "id-1", "id-1"), true),
            Case("vocal artist collab", vocalTarget, StrictCandidateInput(song(artist = "Artista Uno, Invitado", isExplicit = true), "USABC2400001"), true),
            Case("instrumental requested", vocalTarget.copy(title = "Noche Serena (Instrumental)"), StrictCandidateInput(song(title = "Noche Serena (Instrumental)", isExplicit = true)), true),
            Case("remaster requested", vocalTarget.copy(title = "Noche Serena (2024 Remaster)"), StrictCandidateInput(song(title = "Noche Serena (2024 Remaster)", isExplicit = true)), true),
            Case("different artist same duration", vocalTarget, StrictCandidateInput(song(artist = "Otro Cantante", isExplicit = true)), false),
            Case("karaoke disguised in album", vocalTarget, StrictCandidateInput(song(album = "Karaoke Hits", isExplicit = true)), false),
            Case("live take for studio", vocalTarget, StrictCandidateInput(song(title = "Noche Serena (En Vivo)", isExplicit = true)), false),
            Case("remaster for original", vocalTarget, StrictCandidateInput(song(title = "Noche Serena (Remastered)", isExplicit = true)), false),
            Case("censored for explicit", vocalTarget, StrictCandidateInput(song(title = "Noche Serena (Radio Edit)", isExplicit = false)), false),
            Case("isrc conflict", vocalTarget, StrictCandidateInput(song(isExplicit = true), "GBAAA2400002"), false),
            Case("catalog id conflict", vocalTarget, StrictCandidateInput(song(isExplicit = true), null, "id-1", "id-2"), false),
        )

        var wrongSubstitutions = 0
        var legitimateRejections = 0
        for (case in cases) {
            val accepted = MetadataIdentityAuditor.evaluate(
                target = case.target,
                candidate = case.candidate.candidate,
                candidateIsrc = case.candidate.candidateIsrc,
                requestedCatalogId = case.candidate.requestedCatalogId,
                returnedCatalogId = case.candidate.returnedCatalogId,
            ) is IdentityVerdict.Accepted
            if (accepted && !case.shouldAccept) wrongSubstitutions++
            if (!accepted && case.shouldAccept) legitimateRejections++
        }

        assertEquals(0, wrongSubstitutions, "Expected zero wrong substitutions")
        assertEquals(0, legitimateRejections, "Expected zero legitimate rejections in reference matrix")
    }

    @Test
    fun insufficientMetadataIsRejectedToPreserveOriginal() {
        val missingArtist = MetadataIdentityAuditor.evaluate(
            target = vocalTarget,
            candidate = song(artist = "", isExplicit = true),
        )
        assertEquals(
            IdentityRejectionCode.INSUFFICIENT_METADATA,
            assertIs<IdentityVerdict.Rejected>(missingArtist).code,
        )

        val missingDuration = MetadataIdentityAuditor.evaluate(
            target = vocalTarget,
            candidate = song(durationText = null, isExplicit = true),
        )
        assertEquals(
            IdentityRejectionCode.INSUFFICIENT_METADATA,
            assertIs<IdentityVerdict.Rejected>(missingDuration).code,
        )

        val underSpecifiedTarget = MetadataIdentityAuditor.evaluate(
            target = TrackMatcher.Target(title = "Noche Serena", artist = "", durationSec = null, isrc = null),
            candidate = song(durationText = null),
        )
        assertEquals(
            IdentityRejectionCode.INSUFFICIENT_METADATA,
            assertIs<IdentityVerdict.Rejected>(underSpecifiedTarget).code,
        )

        val missingCatalogConfirm = MetadataIdentityAuditor.evaluate(
            target = vocalTarget,
            candidate = song(isExplicit = true),
            requestedCatalogId = "track-42",
            returnedCatalogId = null,
            requireCatalogIdConfirmation = true,
        )
        assertEquals(
            IdentityRejectionCode.CATALOG_ID_UNCONFIRMED,
            assertIs<IdentityVerdict.Rejected>(missingCatalogConfirm).code,
        )

        val blankCatalogConfirm = MetadataIdentityAuditor.evaluate(
            target = vocalTarget,
            candidate = song(isExplicit = true),
            requestedCatalogId = "track-42",
            returnedCatalogId = "   ",
            requireCatalogIdConfirmation = true,
        )
        assertEquals(
            IdentityRejectionCode.CATALOG_ID_UNCONFIRMED,
            assertIs<IdentityVerdict.Rejected>(blankCatalogConfirm).code,
        )

        val missingRequestedId = MetadataIdentityAuditor.evaluate(
            target = vocalTarget,
            candidate = song(isExplicit = true),
            requestedCatalogId = null,
            returnedCatalogId = "track-42",
            requireCatalogIdConfirmation = true,
        )
        assertEquals(
            IdentityRejectionCode.CATALOG_ID_UNCONFIRMED,
            assertIs<IdentityVerdict.Rejected>(missingRequestedId).code,
        )

        val blankCandidateVideoId = MetadataIdentityAuditor.evaluate(
            target = vocalTarget,
            candidate = song(id = "   ", isExplicit = true),
        )
        assertEquals(
            IdentityRejectionCode.INSUFFICIENT_METADATA,
            assertIs<IdentityVerdict.Rejected>(blankCandidateVideoId).code,
        )
    }

    @Test
    fun catalogIdCheckConfirmedMatchFailsClosedForNullBlankOrMismatch() {
        assertTrue(CatalogIdCheck.isConfirmedMatch("src:addon::track-42", "track-42"))
        assertTrue(CatalogIdCheck.isConfirmedMatch("track-42", " track-42 "))
        assertEquals(false, CatalogIdCheck.isConfirmedMatch("track-42", null))
        assertEquals(false, CatalogIdCheck.isConfirmedMatch("track-42", "   "))
        assertEquals(false, CatalogIdCheck.isConfirmedMatch(null, "track-42"))
        assertEquals(false, CatalogIdCheck.isConfirmedMatch("   ", "track-42"))
        assertEquals(false, CatalogIdCheck.isConfirmedMatch("track-42", "track-99"))
    }

    @Test
    fun expandedCjkAndStemMarkersAreVetoedForVocalTarget() {
        val cjkKaraoke = MetadataIdentityAuditor.evaluate(
            vocalTarget,
            song(title = "Noche Serena (カラオケ)", isExplicit = true),
        )
        assertEquals(
            IdentityRejectionCode.NO_VOCAL_UNEXPECTED,
            assertIs<IdentityVerdict.Rejected>(cjkKaraoke).code,
        )

        val acapella = MetadataIdentityAuditor.evaluate(
            vocalTarget,
            song(title = "Noche Serena (Acapella)", isExplicit = true),
        )
        assertEquals(
            IdentityRejectionCode.NO_VOCAL_UNEXPECTED,
            assertIs<IdentityVerdict.Rejected>(acapella).code,
        )

        val stems = MetadataIdentityAuditor.evaluate(
            vocalTarget,
            song(album = "Noche Serena Stems", isExplicit = true),
        )
        assertEquals(
            IdentityRejectionCode.NO_VOCAL_UNEXPECTED,
            assertIs<IdentityVerdict.Rejected>(stems).code,
        )
    }
}
