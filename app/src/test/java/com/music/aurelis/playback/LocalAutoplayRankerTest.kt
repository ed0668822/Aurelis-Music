// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback

import com.music.aurelis.data.model.QueueTier
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.AutoplayDiscovery
import com.music.aurelis.intelligence.AdaptiveTasteModel
import com.music.aurelis.intelligence.IntelligencePerformanceMode
import com.music.aurelis.intelligence.TasteEvidence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAutoplayRankerTest {
    private fun track(id: String, artist: String): Song = Song(
        videoId = "content://media/audio/$id",
        title = "Song $id",
        artist = artist,
        thumbnailUrl = null,
        localUri = "content://media/audio/$id",
    )

    @Test fun excludesAlreadyQueuedAndSeedAndDuplicates() {
        val seed = track("1", "A")
        val queued = track("2", "B")
        val other = track("3", "C")
        val result = LocalAutoplayRanker.suggest(
            seed, listOf(seed, queued, other, other), listOf(queued),
            emptySet(), emptyMap(), 10,
        )
        assertEquals(listOf(other.localUri), result.map { it.localUri })
        assertEquals(QueueTier.AUTOPLAY, result.first().queueTier)
    }

    @Test fun prefersLikedAndPlayedWithoutNeedingBpm() {
        val seed = track("1", "A")
        val favorite = track("2", "B")
        val ordinary = track("3", "C")
        val result = LocalAutoplayRanker.suggest(
            seed, listOf(ordinary, favorite), emptyList(), setOf(favorite.localUri!!),
            mapOf(favorite.videoId to 8), 1,
        )
        assertEquals(favorite.localUri, result.first().localUri)
    }

    @Test fun cachedBpmCanPreferNearTempoCandidate() {
        val seed = track("seed", "A")
        val close = track("close", "B")
        val far = track("far", "C")
        val bpm = mapOf(seed.videoId to 126.0, close.videoId to 125.0, far.videoId to 85.0)
        val result = LocalAutoplayRanker.suggest(
            seed, listOf(far, close), emptyList(), emptySet(), emptyMap(), 1,
            bpmFor = { bpm[it.videoId] },
        )
        assertEquals(close.localUri, result.first().localUri)
    }

    @Test fun sharedCatalogueIdCanRepresentDifferentLocalRecordings() {
        val seed = track("seed", "A")
        val close = track("close", "B").copy(videoId = "same-catalogue-id")
        val far = track("far", "C").copy(videoId = close.videoId)
        val bpm = mapOf(seed.localUri to 126.0, close.localUri to 125.0, far.localUri to 85.0)
        val result = LocalAutoplayRanker.suggest(
            seed, listOf(far, close), emptyList(), emptySet(), emptyMap(), 1,
            bpmFor = { bpm[it.localUri] },
        )
        assertEquals(close.localUri, result.first().localUri)
    }

    @Test fun prefersVarietyRatherThanRepeatingOneArtist() {
        val seed = track("seed", "A")
        val pool = listOf(track("a", "A"), track("b", "A"), track("c", "C"))
        val result = LocalAutoplayRanker.suggest(
            seed, pool, emptyList(), emptySet(), emptyMap(), 3,
        )
        assertTrue(result.take(2).map { it.artist }.distinct().size == 2)
    }

    @Test fun discoveryModeChangesTheBalanceBetweenFamiliarityAndDiversity() {
        val seed = track("seed", "A")
        val familiar = track("familiar", "A")
        val newArtist = track("unfamiliar", "B")
        val queue = listOf(track("queued", "A"))
        fun chosen(mode: AutoplayDiscovery) = LocalAutoplayRanker.suggest(
            seed, listOf(familiar, newArtist), queue, emptySet(), emptyMap(), 1, discovery = mode,
        ).single().localUri

        assertEquals(familiar.localUri, chosen(AutoplayDiscovery.FAMILIAR))
        assertEquals(newArtist.localUri, chosen(AutoplayDiscovery.EXPLORE))
    }

    @Test fun learnedTastePromotesUnheardTrackFromPreferredArtist() {
        val seed = track("seed", "A")
        val preferred = track("new", "B")
        val ordinary = track("other", "C")
        val taste = AdaptiveTasteModel.fit(listOf(TasteEvidence("B", null, 8)))
        val result = LocalAutoplayRanker.suggest(
            seed, listOf(ordinary, preferred), emptyList(), emptySet(), emptyMap(), 1,
            taste = taste,
        )
        assertEquals(preferred.localUri, result.first().localUri)
    }

    @Test fun noSeedLocalUriMeansNoOfflineRecommendations() {
        val remote = track("1", "A").copy(localUri = null)
        assertTrue(LocalAutoplayRanker.suggest(
            remote, listOf(track("2", "B")), emptyList(),
            emptySet(), emptyMap(), 2,
        ).isEmpty())
    }

    @Test fun intelligenceReranksOnlyGeneratedAutoplayAndKeepsQueueExclusions() {
        val seed = track("seed", "A")
        val manual = track("manual", "B")
        val alreadyQueued = listOf(manual)
        val preferred = track("preferred", "C")
        val alternative = track("alternative", "A")
        val result = LocalAutoplayRanker.suggest(
            seed, listOf(manual, alternative, preferred), alreadyQueued,
            emptySet(), emptyMap(), 2,
            intelligenceScores = mapOf(manual.localUri!! to 100.0, preferred.localUri!! to 40.0),
        )
        assertEquals(listOf(preferred.localUri, alternative.localUri), result.map { it.localUri })
        assertEquals(listOf(manual), alreadyQueued)
        assertTrue(result.all { it.queueTier == QueueTier.AUTOPLAY })
    }

    @Test fun excludesDislikedSongEvenWhenAlternativesRunOut() {
        val seed = track("seed", "A")
        val disliked = track("disliked", "A")
        val alternative = track("alternative", "B")
        val dislike = requireNotNull(disliked.localUri)
        val result = LocalAutoplayRanker.suggest(
            seed, listOf(disliked, alternative), emptyList(),
            setOf(dislike), mapOf(disliked.videoId to 100), 2,
            intelligenceScores = mapOf(dislike to 70.0),
            dislikedUris = setOf(dislike),
        )
        assertEquals(listOf(alternative.localUri), result.map { it.localUri })
        assertTrue(LocalAutoplayRanker.suggest(
            seed, listOf(disliked), emptyList(), emptySet(), emptyMap(), 2,
            dislikedUris = setOf(dislike),
        ).isEmpty())
    }

    @Test fun staleSettingsOrMemoryRevisionFallBackBeforeQueueAppend() {
        val original = LocalAutoplayPolicy(7, IntelligencePerformanceMode.BALANCED, autoMix = true)
        val ordinary = listOf(track("ordinary", "A"))
        val personalized = listOf(track("smart", "B"))
        val result = LocalAutoplaySuggestions(ordinary, personalized, original)
        assertEquals(personalized, result.select(original))
        assertEquals(ordinary, result.select(null))
        assertEquals(ordinary, result.select(original.copy(revision = 8)))
        assertEquals(ordinary, result.select(original.copy(autoMix = false)))
        assertEquals(ordinary, result.select(original.copy(discovery = AutoplayDiscovery.EXPLORE)))
        assertEquals(ordinary, result.select(original.copy(performance = IntelligencePerformanceMode.REDUCED)))
    }

}
