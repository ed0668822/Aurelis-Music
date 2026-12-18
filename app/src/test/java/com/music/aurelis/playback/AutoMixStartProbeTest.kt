// SPDX-FileCopyrightText: © 2026 aurelis

package com.music.aurelis.playback

import com.music.aurelis.playback.AutoMixStartProbe.Status
import com.music.aurelis.intelligence.unified.Aui2AutoMixRecommendation
import com.music.aurelis.intelligence.unified.AutoMixStyleHint
import com.music.aurelis.playback.smart.FilterTransitionVariant
import com.music.aurelis.playback.smart.TransitionPlan
import com.music.aurelis.playback.smart.TransitionStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoMixStartProbeTest {
    @Test fun readyWithoutPositionProgressKeepsWaiting() {
        val probe = AutoMixStartProbe(positionMs = 5_000, startedAtMs = 100)
        assertEquals(Status.WAITING, probe.status(5_000, playing = true, nowMs = 500))
        assertEquals(Status.WAITING, probe.status(5_040, playing = false, nowMs = 500))
        assertEquals(Status.ADVANCING, probe.status(5_020, playing = true, nowMs = 500))
    }

    @Test fun pastDeadlineTheStandbyCannotTakeOver() {
        val probe = AutoMixStartProbe(positionMs = 5_000, startedAtMs = 100)
        assertEquals(Status.EXPIRED, probe.status(5_000, playing = false, nowMs = 1_100))
        assertEquals(Status.EXPIRED, probe.status(5_040, playing = true, nowMs = 1_100))
    }

    @Test fun alignmentRequiresThreeConsistentPositionReads() {
        val probe = AutoMixStartProbe(positionMs = 5_000, startedAtMs = 100)
        assertNull(probe.aligned(12.0, 65.0))
        assertNull(probe.aligned(-9.0, 65.0))
        assertEquals(true, probe.aligned(20.0, 65.0))
    }

    @Test fun positionJitterOrLateStartRejectsAlignment() {
        val jitter = AutoMixStartProbe(positionMs = 5_000, startedAtMs = 100)
        jitter.aligned(-45.0, 65.0)
        jitter.aligned(50.0, 65.0)
        assertEquals(false, jitter.aligned(0.0, 65.0))

        val late = AutoMixStartProbe(positionMs = 5_000, startedAtMs = 100)
        late.aligned(-108.0, 65.0)
        late.aligned(-104.0, 65.0)
        assertEquals(false, late.aligned(-106.0, 65.0))
    }

    @Test fun customTimeoutAllowsSlowerStandbyWarmup() {
        val probe = AutoMixStartProbe(positionMs = 5_000, startedAtMs = 100, timeoutMs = 2_500L)
        assertEquals(Status.WAITING, probe.status(5_000, playing = true, nowMs = 1_500))
        assertEquals(Status.ADVANCING, probe.status(5_030, playing = true, nowMs = 1_800))
        assertEquals(Status.EXPIRED, probe.status(5_030, playing = true, nowMs = 2_600))
    }

    @Test fun aui2AdviceUpgradesPlainCrossfadeToFilterWithoutMovingTiming() {
        val base = TransitionPlan(
            transitionStart = 235.0,
            transitionEnd = 241.0,
            incomingCueTime = 4.0,
            fadeSeconds = 6.0,
            beatSeconds = 0.75,
            transitionStyle = TransitionStyle.EQUAL_POWER,
            filterSweep = 0.0,
            incomingPlaybackRate = 1.0,
            blocked = false,
        )
        val advice = Aui2AutoMixRecommendation(
            recommendedStyleHint = AutoMixStyleHint.SMOOTH_EQ_FILTER,
            suggestedTransitionStyle = TransitionStyle.DJ_FILTER,
            safeGentleBlend = 0f,
            vocalClashAvoided = true,
            harmonicCompatibility = 0.95,
            tempoCompatibility = 0.90,
            timbreCompatibility = 0.80,
            energyDelta = 0.12,
            confidence = 0.88,
            prefersInstrumentalWindow = true,
        )
        val (refined, applied) = applyAui2TransitionAdvice(base, advice)
        assertTrue(applied)
        assertEquals(TransitionStyle.DJ_FILTER, refined.transitionStyle)
        assertEquals(FilterTransitionVariant.SWEEP, refined.filterVariant)
        assertTrue(refined.filterSweep >= 0.75)
        assertEquals(base.transitionStart, refined.transitionStart, 0.0)
        assertEquals(base.transitionEnd, refined.transitionEnd, 0.0)
        assertEquals(base.incomingCueTime, refined.incomingCueTime, 0.0)
        assertEquals(base.incomingPlaybackRate, refined.incomingPlaybackRate, 0.0)
    }

    @Test fun aui2AdviceProtectsAgainstVocalClashAndRespectsSafetyGuards() {
        val blend = TransitionPlan(
            transitionStart = 180.0,
            transitionEnd = 192.0,
            fadeSeconds = 12.0,
            beatSeconds = 0.5,
            transitionStyle = TransitionStyle.DJ_BLEND,
            phaseLock = true,
            vocalOverlap = 0.45,
            blocked = false,
        )
        val clashAdvice = Aui2AutoMixRecommendation(
            recommendedStyleHint = AutoMixStyleHint.SMOOTH_EQ_FILTER,
            suggestedTransitionStyle = TransitionStyle.DJ_FILTER,
            safeGentleBlend = 0f,
            vocalClashAvoided = true,
            harmonicCompatibility = 0.85,
            tempoCompatibility = 0.95,
            timbreCompatibility = 0.75,
            energyDelta = 0.10,
            confidence = 0.82,
            prefersInstrumentalWindow = true,
        )
        val (protected, applied) = applyAui2TransitionAdvice(blend, clashAdvice)
        assertTrue(applied)
        assertEquals(TransitionStyle.DJ_FILTER, protected.transitionStyle)
        assertFalse(protected.phaseLock)
        assertTrue(protected.filterSweep >= 0.85)

        val blockedPlan = blend.copy(blocked = true)
        val (unchangedBlocked, appliedBlocked) = applyAui2TransitionAdvice(blockedPlan, clashAdvice)
        assertFalse(appliedBlocked)
        assertEquals(blockedPlan, unchangedBlocked)

        val lowConfidence = clashAdvice.copy(confidence = 0.40)
        val (unchangedLowConf, appliedLowConf) = applyAui2TransitionAdvice(blend, lowConfidence)
        assertFalse(appliedLowConf)
        assertEquals(blend, unchangedLowConf)
    }

    @Test fun preRollBacksUpCueSoMutedWarmupLandsOnBeat() {
        val preRoll = computeAutoMixPreRoll(
            cueTimeMs = 10_000L,
            desiredLeadOutMs = 400L,
            mediaRatio = 1.0,
            preserveGridAlignment = true,
        )
        assertEquals(9_600L, preRoll.seekPositionMs)
        assertEquals(400L, preRoll.leadOutMs)

        val stretched = computeAutoMixPreRoll(
            cueTimeMs = 10_000L,
            desiredLeadOutMs = 400L,
            mediaRatio = 1.05,
            preserveGridAlignment = true,
        )
        assertEquals(9_580L, stretched.seekPositionMs)
        assertEquals(400L, stretched.leadOutMs)
    }

    @Test fun preRollCapsZeroCueLeadToStayWithinAlignmentTolerance() {
        val zeroCue = computeAutoMixPreRoll(
            cueTimeMs = 0L,
            desiredLeadOutMs = 400L,
            mediaRatio = 1.0,
            preserveGridAlignment = true,
            zeroCueLeadOutMs = 60L,
        )
        assertEquals(0L, zeroCue.seekPositionMs)
        assertEquals(60L, zeroCue.leadOutMs)

        val filterMix = computeAutoMixPreRoll(
            cueTimeMs = 0L,
            desiredLeadOutMs = 600L,
            mediaRatio = 1.0,
            preserveGridAlignment = false,
        )
        assertEquals(0L, filterMix.seekPositionMs)
        assertEquals(600L, filterMix.leadOutMs)
    }
}
