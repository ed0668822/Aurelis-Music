// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.playback.smart.EnergySample
import com.music.aurelis.playback.smart.TrackAnalysis
import com.music.aurelis.playback.smart.TransitionPlan
import com.music.aurelis.playback.smart.TransitionStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IntelligenceAutoMixTest {
    private val matchedBlend = TransitionPlan(
        transitionStart = 10.0, transitionEnd = 18.0, fadeSeconds = 8.0,
        beatSeconds = .5, vocalOverlap = .10,
        transitionStyle = TransitionStyle.DJ_BLEND, phaseLock = true, bassSwap = true,
    )
    private val confident = TrackAnalysis(
        status = TrackAnalysis.STATUS_READY, bpm = 120.0, beatConfidence = .85,
        energyCurve = List(12) { EnergySample(it.toDouble(), .3) },
        vocalActivityMask = List(12) { .08 },
    )

    private fun track(index: Int, dynamics: Double?, plays: Int = 3, skips: Int = 0, rating: Int = 0) =
        LearnedTrack("Artist $index", plays = plays, skips = skips, rating = rating,
            acoustic = AcousticSignature(dynamics = dynamics))

    private fun profile(vararg tracks: LearnedTrack) = IntelligenceAutoMix.learn(
        IntelligenceSnapshot(tracks.mapIndexed { index, track -> index.toString() to track }.toMap(), revision = 7),
    )

    @Test fun learnsFromPositiveMeasuredTracksButNotSkippedOrDislikedTracks() {
        val ordinary = profile(track(1, .23), track(2, .18), track(3, .33, plays = 0, rating = 1))
        val withSkipped = profile(
            track(1, .23, skips = 10), track(2, .18), track(3, .33, plays = 0, rating = 1),
            track(4, .99, plays = 0, skips = 10), track(5, 0.0, plays = 5, rating = -1),
        )
        assertTrue(ordinary.gentleBlend > 0f)
        assertEquals(ordinary, withSkipped)
        assertEquals(0f, profile(track(1, .1, plays = 0, skips = 15), track(2, .1), track(3, .2)).gentleBlend, 0f)
        assertEquals(0f, profile(track(1, .9), track(2, .8), track(3, .9)).gentleBlend, 0f)
    }

    @Test fun safelyFallsBackForStaleMemoryUnsureBeatsUnknownVocalsAndOtherPlans() {
        val p = profile(track(1, .1), track(2, .12), track(3, .13))
        fun ease(plan: TransitionPlan = matchedBlend, outgoing: TrackAnalysis = confident,
                 incoming: TrackAnalysis = confident, revision: Long = 7) =
            IntelligenceAutoMix.renderEase(p, revision, plan, outgoing, incoming)
        assertTrue(ease() in .01f..IntelligenceAutoMix.MAX_EASE)
        assertEquals(0f, ease(revision = 8), 0f)
        assertEquals(0f, ease(outgoing = confident.copy(beatConfidence = .50)), 0f)
        assertEquals(0f, ease(incoming = confident.copy(vocalActivityMask = emptyList())), 0f)
        assertEquals(0f, ease(plan = matchedBlend.copy(transitionStyle = TransitionStyle.GAPLESS)), 0f)
        assertEquals(0f, ease(plan = matchedBlend.copy(transitionStyle = TransitionStyle.DJ_FILTER)), 0f)
        assertEquals(0f, ease(plan = matchedBlend.copy(phaseLock = false)), 0f)
        assertEquals(0f, ease(plan = matchedBlend.copy(vocalOverlap = .9)), 0f)
        assertEquals(0f, ease(plan = matchedBlend.copy(blocked = true)), 0f)
    }

    @Test fun trustsCleanerPairsMoreAndLeavesClashingVoicesToThePlanner() {
        val learned = IntelligenceAutoMixProfile(7, IntelligenceAutoMix.MAX_EASE)
        fun ease(confidence: Double, overlap: Double) = IntelligenceAutoMix.renderEase(
            learned, 7, matchedBlend.copy(vocalOverlap = overlap),
            confident, confident.copy(beatConfidence = confidence),
        )
        assertTrue(ease(.85, .03) > ease(.85, .16))
        assertTrue(ease(.85, .03) > ease(.75, .03))
        assertEquals(0f, ease(.85, .20), 0f)
    }

    @Test fun easesOnlyTowardExistingFaderAndPreservesEndpoints() {
        val amount = IntelligenceAutoMix.MAX_EASE
        assertEquals(0f, IntelligenceAutoMix.easeFader(0f, 0f, amount), 0f)
        assertEquals(1f, IntelligenceAutoMix.easeFader(1f, 1f, amount), 0f)
        assertEquals(.81f, IntelligenceAutoMix.easeFader(.9f, .4f, amount), .0001f)
        assertEquals(.9f, IntelligenceAutoMix.easeFader(.9f, .4f, 0f), 0f)
    }

    @Test
    fun repeatedContextualSkipsAdjustOnlyTheBoundedMixProfile() {
        val ordinarySkips = (1..3).map { track(it, null, plays = 0, skips = 1) }.toTypedArray()
        val afterMix = ordinarySkips.map { it.copy(postMixSkips = 1) }.toTypedArray()
        assertEquals(0f, profile(*ordinarySkips).gentleBlend, 0f)
        assertTrue(profile(*afterMix).gentleBlend in .01f..IntelligenceAutoMix.MAX_EASE)
    }

    @Test
    fun camelotHarmonyAndOverlapWindowEnergyGuideRenderEase() {
        val learned = IntelligenceAutoMixProfile(7, IntelligenceAutoMix.MAX_EASE)
        val outC = confident.copy(key = "C major", keyConfidence = 0.90)
        val inRelMinor = confident.copy(key = "A minor", keyConfidence = 0.90)
        val inFifth = confident.copy(key = "G major", keyConfidence = 0.90)
        val inSemitone = confident.copy(key = "C# major", keyConfidence = 0.90)

        val easeRel = IntelligenceAutoMix.renderEase(learned, 7, matchedBlend, outC, inRelMinor)
        val easeFifth = IntelligenceAutoMix.renderEase(learned, 7, matchedBlend, outC, inFifth)
        val easeClash = IntelligenceAutoMix.renderEase(learned, 7, matchedBlend, outC, inSemitone)
        assertTrue(easeRel > easeClash)
        assertTrue(easeFifth > easeClash)

        // Trailing silence outside [transitionStart..transitionEnd] must not distort overlap energy.
        val curveWithSilentTail = (0..18).map { t -> EnergySample(t.toDouble(), 0.40) } +
            listOf(EnergySample(22.0, 0.0), EnergySample(24.0, 0.0))
        val outWindowed = confident.copy(
            energyCurve = curveWithSilentTail,
            vocalActivityMask = List(curveWithSilentTail.size) { 0.05 },
        )
        val inMatchedLevel = confident.copy(
            energyCurve = List(12) { t -> EnergySample(t.toDouble(), 0.40) },
        )
        val inMismatchedLevel = confident.copy(
            energyCurve = List(12) { t -> EnergySample(t.toDouble(), 0.05) },
        )
        val matchedEnergyEase = IntelligenceAutoMix.renderEase(learned, 7, matchedBlend, outWindowed, inMatchedLevel)
        val mismatchedEnergyEase = IntelligenceAutoMix.renderEase(learned, 7, matchedBlend, outWindowed, inMismatchedLevel)
        assertTrue(matchedEnergyEase > mismatchedEnergyEase)
    }
}
