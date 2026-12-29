// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.sources

import com.music.aurelis.data.model.Song
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Structured outcome of the P1 strict metadata identity audit.
 *
 * Designed to stay strictly additive and behind a default-off feature flag
 * until validated on the reference sample.
 */
sealed interface IdentityVerdict {
    data class Accepted(
        val confidence: Int,
        val matchedIsrc: Boolean,
        val matchedCatalogId: Boolean,
    ) : IdentityVerdict

    data class Rejected(
        val code: IdentityRejectionCode,
        val reason: String,
    ) : IdentityVerdict

    data class AmbiguousTie(
        val tiedCandidateIds: List<String>,
        val topConfidence: Int,
    ) : IdentityVerdict
}

enum class IdentityRejectionCode {
    CATALOG_ID_MISMATCH,
    CATALOG_ID_UNCONFIRMED,
    INSUFFICIENT_METADATA,
    BLANK_TITLE,
    TITLE_MISMATCH,
    ARTIST_MISMATCH,
    VERSION_MISMATCH,
    NO_VOCAL_UNEXPECTED,
    INSTRUMENTAL_REQUIRED,
    LIVE_MISMATCH,
    REMASTER_MISMATCH,
    EXPLICIT_MISMATCH,
    ISRC_MISMATCH,
    DURATION_MISMATCH,
    AMBIGUOUS_ALBUM,
}

data class StrictCandidateInput(
    val candidate: Song,
    val candidateIsrc: String? = null,
    val requestedCatalogId: String? = null,
    val returnedCatalogId: String? = null,
)

data class StrictSelectionResult(
    val selected: Song?,
    val verdict: IdentityVerdict,
)

/**
 * Compares requested vs returned catalog IDs inside the same catalog without
 * relaxing exact identity equality.
 */
object CatalogIdCheck {
    fun normalize(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        // Preserve full identity within a catalog; strip only an optional leading source key prefix.
        val afterSeparator = if (trimmed.startsWith("src:") && "::" in trimmed) {
            trimmed.substringAfter("::").trim()
        } else {
            trimmed
        }
        return afterSeparator.takeIf { it.isNotEmpty() }
    }

    /**
     * Returns true if both IDs match exactly (after trimming/prefix normalization),
     * false if both are present and disagree, or null if either side omitted it.
     */
    fun matches(requestedId: String?, returnedId: String?): Boolean? {
        val wanted = normalize(requestedId) ?: return null
        val got = normalize(returnedId) ?: return null
        return wanted == got
    }

    /**
     * Fail-closed catalog ID confirmation: returns true only when both requested
     * and provider-returned IDs are present, non-blank, and match exactly.
     */
    fun isConfirmedMatch(requestedId: String?, returnedId: String?): Boolean =
        matches(requestedId, returnedId) == true
}

/**
 * Strict, deterministic metadata identity auditor introduced in V2.1 P1.
 *
 * Addresses gaps found in the audit of [TrackMatcher], [TrackVerifier], and
 * `SourceResolver`:
 * 1. Verifies requested vs returned catalog ID inside the same catalogue.
 * 2. Vetoes insufficient metadata (missing artist, missing duration, or under-specified target).
 * 3. Vetoes contradictory ISRC identifiers when both sides provide one.
 * 4. Vetoes explicit/clean/censored contradictions from both boolean flags and text markers.
 * 5. Checks live, remaster, karaoke, stems, acapella, CJK, and vocal/instrumental markers bidirectionally.
 * 6. Never allows unrelated artists to override via duration alone.
 * 7. Vetoes unresolved top-score ties as [IdentityVerdict.AmbiguousTie].
 */
object MetadataIdentityAuditor {
    const val DEFAULT_MAX_DRIFT_SEC = 5

    private const val SCORE_BASE = 100
    private const val SCORE_ARTIST_EXACT = 30
    private const val SCORE_ARTIST_SHARED = 15
    private const val SCORE_DURATION_EXACT = 40
    private const val SCORE_DURATION_CLOSE = 20
    private const val SCORE_ALBUM_EXACT = 25
    private const val SCORE_EXPLICIT_EXACT = 15
    private const val SCORE_ISRC_EXACT = 60
    private const val SCORE_CATALOG_ID_EXACT = 50
    private const val SCORE_REMASTER_EXACT = 10

    private val ACCENTS = Regex("[\\u0300-\\u036f]+")
    private val NOT_ALNUM = Regex("[^\\p{L}\\p{N}]+")
    private val ISRC_CLEAN = Regex("[^A-Za-z0-9]")

    private val NO_VOCAL_MARKERS = listOf(
        "karaoke", "instrumental", "instrumentals", "instrumentale",
        "backing track", "backing", "minus one", "off vocal", "no vocals", "without vocals",
        "vocals only", "acapella", "acappella", "stem", "stems",
        "sin voz", "solo musica", "pista musical", "pista karaoke", "solo instrumental", "version karaoke", "inst",
        "originally performed by", "made famous by", "in the style of", "tribute to",
        "カラオケ", "インスト", "カバー", "歌ってみた", "翻唱", "커버",
    )

    private val LIVE_MARKERS = listOf(
        "live", "en vivo", "concert", "concierto", "unplugged", "ao vivo", "directo",
        "ライブ", "现场", "라이브",
    )

    private val REMASTER_MARKERS = listOf(
        "remaster", "remastered", "remasterizado", "remasterizacion",
    )

    private val CLEAN_MARKERS = listOf(
        "clean", "censored", "censurada", "censurado", "edited", "radio edit",
    )

    private val EXPLICIT_MARKERS = listOf(
        "explicit", "explicita", "explicito", "uncensored", "sin censura",
    )

    fun evaluate(
        target: TrackMatcher.Target,
        candidate: Song,
        candidateIsrc: String? = null,
        requestedCatalogId: String? = null,
        returnedCatalogId: String? = null,
        maxDriftSec: Int = DEFAULT_MAX_DRIFT_SEC,
        requireCatalogIdConfirmation: Boolean = false,
    ): IdentityVerdict {
        val catalogIdMatch = CatalogIdCheck.matches(requestedCatalogId, returnedCatalogId)
        if (catalogIdMatch == false) {
            return IdentityVerdict.Rejected(
                code = IdentityRejectionCode.CATALOG_ID_MISMATCH,
                reason = "returned catalog id does not match requested id",
            )
        }
        if (requireCatalogIdConfirmation &&
            !CatalogIdCheck.isConfirmedMatch(requestedCatalogId, returnedCatalogId)
        ) {
            return IdentityVerdict.Rejected(
                code = IdentityRejectionCode.CATALOG_ID_UNCONFIRMED,
                reason = "catalog id was not confirmed by provider response",
            )
        }
        if (CatalogIdCheck.normalize(candidate.videoId) == null) {
            return IdentityVerdict.Rejected(
                code = IdentityRejectionCode.INSUFFICIENT_METADATA,
                reason = "candidate is missing catalog id",
            )
        }

        val wantedParts = TrackMatcher.parseTitle(target.title, target.artist)
        val gotParts = TrackMatcher.parseTitle(candidate.title, candidate.artist)
        if (wantedParts.core.isBlank() || gotParts.core.isBlank()) {
            return IdentityVerdict.Rejected(
                code = IdentityRejectionCode.BLANK_TITLE,
                reason = "blank normalized title",
            )
        }

        val titleMatches = wantedParts.core == gotParts.core ||
            TrackMatcher.romajiOf(wantedParts.core) == TrackMatcher.romajiOf(gotParts.core) ||
            TrackMatcher.isTranslationMatch(wantedParts, gotParts)
        if (!titleMatches) {
            return IdentityVerdict.Rejected(
                code = IdentityRejectionCode.TITLE_MISMATCH,
                reason = "normalized core title differs",
            )
        }

        val wantedArtistNames = TrackMatcher.artistNames(target.artist)
        val gotArtistNames = TrackMatcher.artistNames(candidate.artist)
        val confirmedIsrc = normalizeIsrc(target.isrc)?.let { it == normalizeIsrc(candidateIsrc ?: candidate.isrc) } == true
        if (wantedArtistNames.isEmpty() && !confirmedIsrc) {
            return IdentityVerdict.Rejected(
                code = IdentityRejectionCode.INSUFFICIENT_METADATA,
                reason = "target lacks artist and a confirmed ISRC",
            )
        }
        if (gotArtistNames.isEmpty() && !confirmedIsrc) {
            return IdentityVerdict.Rejected(
                code = IdentityRejectionCode.INSUFFICIENT_METADATA,
                reason = "candidate is missing artist metadata",
            )
        }
        val artistBonus = if (wantedArtistNames.isNotEmpty() && gotArtistNames.isNotEmpty()) {
            if (!TrackMatcher.sharesArtist(target.artist, candidate.artist)) {
                return IdentityVerdict.Rejected(
                    code = IdentityRejectionCode.ARTIST_MISMATCH,
                    reason = "candidate artist does not match target artist",
                )
            }
            if (wantedArtistNames == gotArtistNames) SCORE_ARTIST_EXACT else SCORE_ARTIST_SHARED
        } else {
            0
        }

        val wantedText = searchable(target.title, target.album, target.artist)
        val gotText = searchable(candidate.title, candidate.albumName, candidate.artist)

        val wantedNoVocal = hasAnyPhrase(wantedText, NO_VOCAL_MARKERS)
        val gotNoVocal = hasAnyPhrase(gotText, NO_VOCAL_MARKERS)
        if (gotNoVocal && !wantedNoVocal) {
            return IdentityVerdict.Rejected(
                code = IdentityRejectionCode.NO_VOCAL_UNEXPECTED,
                reason = "candidate is karaoke/instrumental/tribute when vocal track was requested",
            )
        }
        if (wantedNoVocal && !gotNoVocal) {
            return IdentityVerdict.Rejected(
                code = IdentityRejectionCode.INSTRUMENTAL_REQUIRED,
                reason = "candidate is missing instrumental/karaoke marker requested by target",
            )
        }

        val wantedLive = hasAnyPhrase(wantedText, LIVE_MARKERS)
        val gotLive = hasAnyPhrase(gotText, LIVE_MARKERS)
        if (wantedLive != gotLive) {
            return IdentityVerdict.Rejected(
                code = IdentityRejectionCode.LIVE_MISMATCH,
                reason = "live/studio edition mismatch",
            )
        }

        val wantedRemaster = hasAnyPhrase(wantedText, REMASTER_MARKERS)
        val gotRemaster = hasAnyPhrase(gotText, REMASTER_MARKERS)
        if (wantedRemaster != gotRemaster) {
            return IdentityVerdict.Rejected(
                code = IdentityRejectionCode.REMASTER_MISMATCH,
                reason = "remaster edition mismatch",
            )
        }

        if (explicitContradiction(target.isExplicit, wantedText) ||
            explicitContradiction(candidate.isExplicit, gotText)
        ) {
            return IdentityVerdict.Rejected(
                code = IdentityRejectionCode.EXPLICIT_MISMATCH,
                reason = "contradictory explicit/clean metadata",
            )
        }
        val wantedExplicit = resolveExplicitState(target.isExplicit, wantedText)
        val gotExplicit = resolveExplicitState(candidate.isExplicit, gotText)
        if (wantedExplicit != null && gotExplicit != null && wantedExplicit != gotExplicit) {
            return IdentityVerdict.Rejected(
                code = IdentityRejectionCode.EXPLICIT_MISMATCH,
                reason = "explicit vs clean/censored edition mismatch",
            )
        }

        val wantedVersions = wantedParts.versions
        val effectiveGotVersions = gotParts.versions + TrackMatcher.albumVersionMarkers(candidate.albumName)
        if (wantedVersions != effectiveGotVersions) {
            return IdentityVerdict.Rejected(
                code = IdentityRejectionCode.VERSION_MISMATCH,
                reason = "version markers mismatch ($wantedVersions vs $effectiveGotVersions)",
            )
        }

        val normalizedWantedIsrc = normalizeIsrc(target.isrc)
        val normalizedGotIsrc = normalizeIsrc(candidateIsrc ?: candidate.isrc)
        val isrcMatch = if (normalizedWantedIsrc != null && normalizedGotIsrc != null) {
            if (normalizedWantedIsrc != normalizedGotIsrc) {
                return IdentityVerdict.Rejected(
                    code = IdentityRejectionCode.ISRC_MISMATCH,
                    reason = "ISRC mismatch ($normalizedWantedIsrc vs $normalizedGotIsrc)",
                )
            }
            true
        } else {
            false
        }

        val durationBonus = if (target.durationSec != null) {
            val gotSec = TrackMatcher.secondsOf(candidate.durationText)
                ?: return IdentityVerdict.Rejected(
                    code = IdentityRejectionCode.INSUFFICIENT_METADATA,
                    reason = "candidate is missing duration metadata",
                )
            val drift = abs(target.durationSec - gotSec)
            if (drift > maxDriftSec) {
                return IdentityVerdict.Rejected(
                    code = IdentityRejectionCode.DURATION_MISMATCH,
                    reason = "duration drift ${drift}s exceeds ${maxDriftSec}s limit",
                )
            }
            if (drift <= 1) SCORE_DURATION_EXACT else SCORE_DURATION_CLOSE
        } else {
            0
        }

        val albumBonus = if (!target.album.isNullOrBlank() && !candidate.albumName.isNullOrBlank()) {
            val wantAlbum = searchable(target.album).trim()
            val gotAlbum = searchable(candidate.albumName).trim()
            if (wantAlbum.isNotEmpty() && wantAlbum == gotAlbum) SCORE_ALBUM_EXACT else 0
        } else {
            0
        }

        val explicitBonus = if (wantedExplicit != null && gotExplicit != null) SCORE_EXPLICIT_EXACT else 0
        val isrcBonus = if (isrcMatch) SCORE_ISRC_EXACT else 0
        val catalogIdBonus = if (catalogIdMatch == true) SCORE_CATALOG_ID_EXACT else 0
        val remasterBonus = if (wantedRemaster && gotRemaster) SCORE_REMASTER_EXACT else 0

        return IdentityVerdict.Accepted(
            confidence = SCORE_BASE + artistBonus + durationBonus + albumBonus +
                explicitBonus + isrcBonus + catalogIdBonus + remasterBonus,
            matchedIsrc = isrcMatch,
            matchedCatalogId = catalogIdMatch == true,
        )
    }

    /**
     * Selects the unique highest-confidence accepted candidate, or vetoes
     * unresolved top-score ties as [IdentityVerdict.AmbiguousTie].
     */
    fun selectStrict(
        candidates: List<StrictCandidateInput>,
        target: TrackMatcher.Target,
        maxDriftSec: Int = DEFAULT_MAX_DRIFT_SEC,
        requireCatalogIdConfirmation: Boolean = false,
    ): StrictSelectionResult {
        if (candidates.isEmpty()) {
            return StrictSelectionResult(
                selected = null,
                verdict = IdentityVerdict.Rejected(IdentityRejectionCode.INSUFFICIENT_METADATA, "no candidates"),
            )
        }

        val accepted = mutableListOf<Pair<StrictCandidateInput, IdentityVerdict.Accepted>>()
        var lastRejection: IdentityVerdict.Rejected? = null
        for (input in candidates) {
            when (
                val verdict = evaluate(
                    target = target,
                    candidate = input.candidate,
                    candidateIsrc = input.candidateIsrc ?: input.candidate.isrc,
                    requestedCatalogId = input.requestedCatalogId,
                    returnedCatalogId = input.returnedCatalogId,
                    maxDriftSec = maxDriftSec,
                    requireCatalogIdConfirmation = requireCatalogIdConfirmation,
                )
            ) {
                is IdentityVerdict.Accepted -> accepted += input to verdict
                is IdentityVerdict.Rejected -> lastRejection = verdict
                is IdentityVerdict.AmbiguousTie -> return StrictSelectionResult(null, verdict)
            }
        }

        if (accepted.isEmpty()) {
            return StrictSelectionResult(
                selected = null,
                verdict = lastRejection ?: IdentityVerdict.Rejected(
                    IdentityRejectionCode.TITLE_MISMATCH,
                    "no candidate passed strict audit",
                ),
            )
        }

        val topScore = accepted.maxOf { it.second.confidence }
        val topWinners = accepted.filter { it.second.confidence == topScore }
        if (topWinners.size > 1) {
            val distinctAlbums = topWinners.mapNotNull { it.first.candidate.albumName?.trim()?.lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .distinct()
            val verdict = if (distinctAlbums.size > 1) {
                IdentityVerdict.Rejected(
                    code = IdentityRejectionCode.AMBIGUOUS_ALBUM,
                    reason = "multiple top-scoring candidates belong to different albums",
                )
            } else {
                IdentityVerdict.AmbiguousTie(
                    tiedCandidateIds = topWinners.map { it.first.candidate.videoId }.sorted(),
                    topConfidence = topScore,
                )
            }
            return StrictSelectionResult(selected = null, verdict = verdict)
        }

        val (winner, verdict) = topWinners.single()
        return StrictSelectionResult(selected = winner.candidate, verdict = verdict)
    }

    private fun explicitContradiction(flag: Boolean?, searchableText: String): Boolean {
        val clean = hasAnyPhrase(searchableText, CLEAN_MARKERS)
        val explicit = hasAnyPhrase(searchableText, EXPLICIT_MARKERS)
        return (clean && explicit) || (flag == true && clean) || (flag == false && explicit)
    }

    private fun resolveExplicitState(flag: Boolean?, searchableText: String): Boolean? {
        if (flag != null) return flag
        val hasClean = hasAnyPhrase(searchableText, CLEAN_MARKERS)
        val hasExplicit = hasAnyPhrase(searchableText, EXPLICIT_MARKERS)
        return when {
            hasClean && !hasExplicit -> false
            hasExplicit && !hasClean -> true
            else -> null
        }
    }

    private fun normalizeIsrc(raw: String?): String? {
        val cleaned = raw?.replace(ISRC_CLEAN, "")?.uppercase(Locale.ROOT) ?: return null
        return cleaned.takeIf { it.length == 12 }
    }

    private fun hasAnyPhrase(paddedSearchable: String, phrases: List<String>): Boolean =
        phrases.any { phrase -> " $phrase " in paddedSearchable }

    private fun searchable(vararg parts: String?): String {
        val text = Normalizer.normalize(parts.filterNotNull().joinToString(" | "), Normalizer.Form.NFD)
            .replace(ACCENTS, "")
            .lowercase(Locale.ROOT)
        return " " + text.replace(NOT_ALNUM, " ").trim() + " "
    }
}
