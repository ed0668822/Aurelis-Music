// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21.acoustic

import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IsolatedAcousticPrototypeTest {

    private val sampleRate = 16_000

    private fun synth(
        durationSec: Double,
        leadingSilenceSec: Double = 0.0,
        includeVocal: Boolean = true,
        vocalStartSec: Double = 0.0,
        baseFreq: Double = 110.0,
    ): PcmBuffer {
        val total = (sampleRate * durationSec).toInt()
        val silenceSamples = (sampleRate * leadingSilenceSec).toInt()
        val vocalStartSample = silenceSamples + (sampleRate * vocalStartSec).toInt()
        val data = FloatArray(total)
        for (i in silenceSamples until total) {
            val t = (i - silenceSamples) / sampleRate.toDouble()
            // Subtle amplitude envelope so temporal alignment has clear structure.
            val env = 0.55 + 0.45 * sin(2.0 * PI * 1.3 * t)
            var s = 0.40 * sin(2.0 * PI * baseFreq * t) +
                0.20 * sin(2.0 * PI * (baseFreq * 2.0) * t)
            if (includeVocal && i >= vocalStartSample) {
                s += 0.55 * sin(2.0 * PI * 980.0 * t) +
                    0.35 * sin(2.0 * PI * 1_950.0 * t)
            }
            data[i] = (s * env * 0.5).toFloat()
        }
        return PcmBuffer(sampleRate, data)
    }

    @Test
    fun acceptsPositiveVocalPairWithSmallLagAndEmitsEquivalence() {
        val prototype = IsolatedAcousticPrototype()
        val orig = synth(durationSec = 4.0, leadingSilenceSec = 0.0, includeVocal = true)
        val cand = synth(durationSec = 4.25, leadingSilenceSec = 0.25, includeVocal = true)

        val report = prototype.verify(
            trackId = "t-vocal",
            providerId = "sim",
            sourceEditionId = "orig-ed",
            candidateEditionId = "cand-ed",
            metadataPassed = true,
            original = orig,
            candidate = cand,
            nowMs = 1_000L,
        )
        assertTrue(report.verified)
        assertNull(report.rejectionReason)
        assertTrue(report.alignment.alignmentConfidence >= 0.65)
        assertTrue(report.identity.spectralSimilarity >= 0.85)
        assertTrue(report.vocal.vocalMatch)
        assertEquals(0L, report.audioBytesPersisted)
        assertEquals(0L, report.fingerprintsTransmitted)
        assertNotNull(report.equivalence)
        assertEquals("orig-ed", report.equivalence.sourceEditionId)
        assertEquals("cand-ed", report.equivalence.candidateEditionId)
        assertEquals(IsolatedAcousticPrototype.VERIFIER_VERSION, report.equivalence.verifierVersion)
    }

    @Test
    fun skipsLeadingSilenceAndDetectsLateVocals() {
        val prototype = IsolatedAcousticPrototype()
        val orig = synth(durationSec = 5.0, leadingSilenceSec = 0.6, includeVocal = true, vocalStartSec = 2.0)
        val candVocal = synth(durationSec = 5.0, leadingSilenceSec = 0.6, includeVocal = true, vocalStartSec = 2.0)
        val candNoVocal = synth(durationSec = 5.0, leadingSilenceSec = 0.6, includeVocal = false)

        val ok = prototype.verify("t-late", "sim", "e1", "e2", true, orig, candVocal, 1_000L)
        assertTrue(ok.verified)
        assertTrue(ok.identity.silentWindowsSkipped >= 1)
        assertTrue(ok.vocal.originalHasVoice)

        val vetoed = prototype.verify("t-late", "sim", "e1", "e3", true, orig, candNoVocal, 1_000L)
        assertFalse(vetoed.verified)
        assertEquals(AcousticRejectionReason.VOCAL_MISMATCH_CANDIDATE_MISSING_VOICE, vetoed.rejectionReason)
    }

    @Test
    fun preservesLegitimateInstrumentalPairsAndVetoesDifferentMix() {
        val prototype = IsolatedAcousticPrototype()
        val instOrig = synth(durationSec = 4.0, includeVocal = false, baseFreq = 110.0)
        val instCand = synth(durationSec = 4.0, includeVocal = false, baseFreq = 110.0)
        val differentMix = synth(durationSec = 4.0, includeVocal = false, baseFreq = 65.0)

        val ok = prototype.verify("t-inst", "sim", "e1", "e2", true, instOrig, instCand, 1_000L)
        assertTrue(ok.verified)
        assertTrue(ok.vocal.legitimateInstrumentalPair)

        val diff = prototype.verify("t-diff", "sim", "e1", "e3", true, instOrig, differentMix, 1_000L)
        assertFalse(diff.verified)
        assertEquals(AcousticRejectionReason.IDENTITY_MISMATCH, diff.rejectionReason)
    }

    @Test
    fun benchmarkComputesFalsePositivesFalseNegativesAndZeroPersistence() {
        val prototype = IsolatedAcousticPrototype()
        val vocal = synth(4.0, includeVocal = true)
        val inst = synth(4.0, includeVocal = false)
        val other = synth(4.0, includeVocal = false, baseFreq = 260.0)

        val summary = AcousticPrototypeBenchmarker.evaluate(
            prototype = prototype,
            pairs = listOf(
                AcousticPairLabel("1", "sim", "a", "b", true, vocal, vocal, expectedSameRecording = true),
                AcousticPairLabel("2", "sim", "a", "c", true, inst, inst, expectedSameRecording = true),
                AcousticPairLabel("3", "sim", "a", "d", true, vocal, inst, expectedSameRecording = false),
                AcousticPairLabel("4", "sim", "a", "e", true, inst, other, expectedSameRecording = false),
            ),
            nowMs = 1_000L,
        )
        assertEquals(4, summary.totalPairs)
        assertEquals(2, summary.truePositives)
        assertEquals(2, summary.trueNegatives)
        assertEquals(0, summary.falsePositives)
        assertEquals(0, summary.falseNegatives)
        assertEquals(0L, summary.audioBytesPersisted)
        assertEquals(0L, summary.fingerprintsTransmitted)
    }
}
