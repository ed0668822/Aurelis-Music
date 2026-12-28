// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21.acoustic

import com.music.aurelis.streamintelligence.v21.VerificationTtlDays
import com.music.aurelis.streamintelligence.v21.VerifiedEquivalenceEntry
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * In-memory authorized PCM frame for isolated P5 verification.
 * Never persisted to disk and never transmitted over the network (D13, D17).
 */
class PcmBuffer(
    val sampleRateHz: Int,
    val samples: FloatArray,
) {
    init {
        require(sampleRateHz > 0) { "sampleRateHz must be positive" }
    }

    val durationMs: Long get() = (samples.size.toLong() * 1_000L) / sampleRateHz.toLong()
}

data class AlignmentResult(
    val lagMs: Int,
    val alignmentConfidence: Double,
)

data class AcousticIdentityResult(
    val spectralSimilarity: Double,
    val windowsEvaluated: Int,
    val silentWindowsSkipped: Int,
)

data class VocalCorrespondenceResult(
    val originalVocalRatio: Double,
    val candidateVocalRatio: Double,
    val originalHasVoice: Boolean,
    val candidateHasVoice: Boolean,
    val vocalMatch: Boolean,
    val legitimateInstrumentalPair: Boolean,
)

enum class AcousticRejectionReason {
    METADATA_NOT_PASSED,
    INSUFFICIENT_NON_SILENT_AUDIO,
    ALIGNMENT_TOO_LOW,
    IDENTITY_MISMATCH,
    VOCAL_MISMATCH_CANDIDATE_MISSING_VOICE,
    VOCAL_MISMATCH_UNEXPECTED_VOICE,
}

data class AcousticVerificationReport(
    val verified: Boolean,
    val rejectionReason: AcousticRejectionReason?,
    val alignment: AlignmentResult,
    val identity: AcousticIdentityResult,
    val vocal: VocalCorrespondenceResult,
    val elapsedNanos: Long,
    val audioBytesPersisted: Long = 0L,
    val fingerprintsTransmitted: Long = 0L,
    val equivalence: VerifiedEquivalenceEntry? = null,
)

data class AcousticPairLabel(
    val trackId: String,
    val providerId: String,
    val sourceEditionId: String,
    val candidateEditionId: String,
    val metadataPassed: Boolean,
    val original: PcmBuffer,
    val candidate: PcmBuffer,
    val expectedSameRecording: Boolean,
)

data class AcousticBenchmarkSummary(
    val totalPairs: Int,
    val truePositives: Int,
    val trueNegatives: Int,
    val falsePositives: Int,
    val falseNegatives: Int,
    val meanLatencyMs: Double,
    val audioBytesPersisted: Long = 0L,
    val fingerprintsTransmitted: Long = 0L,
)

/**
 * Isolated pure Kotlin/JVM acoustic verification prototype (V2.1 P5, D13 & D17).
 *
 * Strictly keeps temporal alignment separate from acoustic identity and vocal
 * correspondence, skips silent frames, advances progressively to catch late
 * vocals, stores 0 bytes of extra audio, and transmits 0 fingerprints.
 */
class IsolatedAcousticPrototype(
    val verifierVersion: String = VERIFIER_VERSION,
    private val silenceRmsThreshold: Double = 0.015,
    private val minAlignmentConfidence: Double = 0.65,
    private val minSpectralSimilarity: Double = 0.85,
    private val vocalEnergyRatioThreshold: Double = 0.30,
    private val maxVocalRatioDelta: Double = 0.25,
    private val maxLagMs: Int = 2_000,
) {
    private val bandEdgesHz = doubleArrayOf(
        60.0, 85.0, 125.0, 180.0, 250.0,
        300.0, 420.0, 600.0, 850.0, 1_200.0, 1_700.0, 2_400.0, 3_400.0,
        4_500.0, 6_000.0,
    )

    fun verify(
        trackId: String,
        providerId: String,
        sourceEditionId: String,
        candidateEditionId: String,
        metadataPassed: Boolean,
        original: PcmBuffer,
        candidate: PcmBuffer,
        nowMs: Long,
        ttl: VerificationTtlDays = VerificationTtlDays.MEDIUM_30_DAYS,
    ): AcousticVerificationReport {
        val started = System.nanoTime()

        if (!metadataPassed) {
            return reportRejected(
                reason = AcousticRejectionReason.METADATA_NOT_PASSED,
                alignment = AlignmentResult(0, 0.0),
                identity = AcousticIdentityResult(0.0, 0, 0),
                vocal = VocalCorrespondenceResult(0.0, 0.0, false, false, false, false),
                started = started,
            )
        }

        // Step 1: Temporal alignment (strictly separate from acoustic identity).
        val alignment = estimateAlignment(original, candidate)

        // Step 2: Strategic progressive window selection skipping silence (D17).
        val frameSize = (original.sampleRateHz * 0.25).toInt().coerceAtLeast(128)
        val lagSamples = (alignment.lagMs.toLong() * candidate.sampleRateHz.toLong() / 1_000L).toInt()
        val maxUsableLength = minOf(original.samples.size, candidate.samples.size - lagSamples)
        if (maxUsableLength < frameSize) {
            return reportRejected(
                reason = AcousticRejectionReason.INSUFFICIENT_NON_SILENT_AUDIO,
                alignment = alignment,
                identity = AcousticIdentityResult(0.0, 0, 0),
                vocal = VocalCorrespondenceResult(0.0, 0.0, false, false, false, false),
                started = started,
            )
        }

        val candidateWindowStarts = strategicWindowStarts(maxUsableLength, frameSize)
        var skippedSilent = 0
        val similarities = mutableListOf<Double>()
        var origVocalSum = 0.0
        var candVocalSum = 0.0
        var maxOrigVocal = 0.0
        var maxCandVocal = 0.0

        for (start in candidateWindowStarts) {
            val origSlice = original.samples.sliceArray(start until start + frameSize)
            val candStart = (start + lagSamples).coerceIn(0, candidate.samples.size - frameSize)
            val candSlice = candidate.samples.sliceArray(candStart until candStart + frameSize)

            if (rms(origSlice) < silenceRmsThreshold || rms(candSlice) < silenceRmsThreshold) {
                skippedSilent++
                continue
            }

            // Step 3: Multi-band spectral fingerprint similarity.
            val origBands = bandEnergies(origSlice, original.sampleRateHz)
            val candBands = bandEnergies(candSlice, candidate.sampleRateHz)
            similarities += cosineSimilarity(origBands, candBands)

            // Step 4: Vocal-band ratio (300 Hz - 3.4 kHz, bands index 2..4).
            val oVocal = vocalRatio(origBands)
            val cVocal = vocalRatio(candBands)
            origVocalSum += oVocal
            candVocalSum += cVocal
            if (oVocal > maxOrigVocal) maxOrigVocal = oVocal
            if (cVocal > maxCandVocal) maxCandVocal = cVocal
        }

        if (similarities.isEmpty()) {
            return reportRejected(
                reason = AcousticRejectionReason.INSUFFICIENT_NON_SILENT_AUDIO,
                alignment = alignment,
                identity = AcousticIdentityResult(0.0, 0, skippedSilent),
                vocal = VocalCorrespondenceResult(0.0, 0.0, false, false, false, false),
                started = started,
            )
        }

        val meanSimilarity = similarities.average()
        val identity = AcousticIdentityResult(
            spectralSimilarity = meanSimilarity,
            windowsEvaluated = similarities.size,
            silentWindowsSkipped = skippedSilent,
        )

        // Use peak vocal evidence across strategic windows so late vocals are not missed (D17).
        val effectiveOrigVocal = maxOf(origVocalSum / similarities.size, maxOrigVocal)
        val effectiveCandVocal = maxOf(candVocalSum / similarities.size, maxCandVocal)
        val origHasVoice = effectiveOrigVocal >= vocalEnergyRatioThreshold
        val candHasVoice = effectiveCandVocal >= vocalEnergyRatioThreshold
        val bothInstrumental = !origHasVoice && !candHasVoice
        val vocalDeltaOk = abs(effectiveOrigVocal - effectiveCandVocal) <= maxVocalRatioDelta
        val vocalMatch = (origHasVoice == candHasVoice) && vocalDeltaOk
        val vocal = VocalCorrespondenceResult(
            originalVocalRatio = effectiveOrigVocal,
            candidateVocalRatio = effectiveCandVocal,
            originalHasVoice = origHasVoice,
            candidateHasVoice = candHasVoice,
            vocalMatch = vocalMatch,
            legitimateInstrumentalPair = bothInstrumental && vocalMatch,
        )

        val rejection = when {
            alignment.alignmentConfidence < minAlignmentConfidence -> AcousticRejectionReason.ALIGNMENT_TOO_LOW
            !vocalMatch && origHasVoice && !candHasVoice -> AcousticRejectionReason.VOCAL_MISMATCH_CANDIDATE_MISSING_VOICE
            !vocalMatch && !origHasVoice && candHasVoice -> AcousticRejectionReason.VOCAL_MISMATCH_UNEXPECTED_VOICE
            meanSimilarity < minSpectralSimilarity -> AcousticRejectionReason.IDENTITY_MISMATCH
            !vocalMatch -> AcousticRejectionReason.IDENTITY_MISMATCH
            else -> null
        }

        if (rejection != null) {
            return reportRejected(rejection, alignment, identity, vocal, started)
        }

        val equivalence = VerifiedEquivalenceEntry(
            trackId = trackId,
            providerId = providerId,
            sourceEditionId = sourceEditionId,
            candidateEditionId = candidateEditionId,
            verifierVersion = verifierVersion,
            passedMetadataAndAcoustic = true,
            passedVocalCheck = true,
            expiresAtMs = nowMs + ttl.millis,
        )

        return AcousticVerificationReport(
            verified = true,
            rejectionReason = null,
            alignment = alignment,
            identity = identity,
            vocal = vocal,
            elapsedNanos = (System.nanoTime() - started).coerceAtLeast(0L),
            equivalence = equivalence,
        )
    }

    private fun reportRejected(
        reason: AcousticRejectionReason,
        alignment: AlignmentResult,
        identity: AcousticIdentityResult,
        vocal: VocalCorrespondenceResult,
        started: Long,
    ) = AcousticVerificationReport(
        verified = false,
        rejectionReason = reason,
        alignment = alignment,
        identity = identity,
        vocal = vocal,
        elapsedNanos = (System.nanoTime() - started).coerceAtLeast(0L),
    )

    internal fun estimateAlignment(original: PcmBuffer, candidate: PcmBuffer): AlignmentResult {
        val hopMs = 25
        val origEnv = energyEnvelope(original, hopMs)
        val candEnv = energyEnvelope(candidate, hopMs)
        if (origEnv.isEmpty() || candEnv.isEmpty()) return AlignmentResult(0, 0.0)

        val maxLagSteps = (maxLagMs / hopMs).coerceAtLeast(1)
        var bestLag = 0
        var bestCorr = -1.0
        for (lag in 0..maxLagSteps) {
            val overlap = minOf(origEnv.size, candEnv.size - lag)
            if (overlap < 4) continue
            val corr = normalizedCorrelation(origEnv, candEnv, lag, overlap)
            if (corr > bestCorr) {
                bestCorr = corr
                bestLag = lag
            }
        }
        return AlignmentResult(
            lagMs = bestLag * hopMs,
            alignmentConfidence = bestCorr.coerceIn(0.0, 1.0),
        )
    }

    private fun strategicWindowStarts(usableLength: Int, frameSize: Int): List<Int> {
        val maxStart = (usableLength - frameSize).coerceAtLeast(0)
        if (maxStart == 0) return listOf(0)
        // Spread across start, early-mid, mid, late-mid, and late passages to catch late vocals.
        val fractions = listOf(0.0, 0.2, 0.4, 0.6, 0.8, 1.0)
        return fractions.map { f -> (f * maxStart).toInt() }.distinct().sorted()
    }

    private fun energyEnvelope(buffer: PcmBuffer, hopMs: Int): DoubleArray {
        val hopSamples = (buffer.sampleRateHz * hopMs / 1_000).coerceAtLeast(1)
        val frames = buffer.samples.size / hopSamples
        if (frames <= 0) return DoubleArray(0)
        return DoubleArray(frames) { idx ->
            val start = idx * hopSamples
            var sumSq = 0.0
            for (i in start until start + hopSamples) {
                val s = buffer.samples[i].toDouble()
                sumSq += s * s
            }
            sqrt(sumSq / hopSamples)
        }
    }

    private fun normalizedCorrelation(a: DoubleArray, b: DoubleArray, lagB: Int, length: Int): Double {
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in 0 until length) {
            val x = a[i]
            val y = b[i + lagB]
            dot += x * y
            normA += x * x
            normB += y * y
        }
        if (normA <= 1e-12 || normB <= 1e-12) return 0.0
        return dot / sqrt(normA * normB)
    }

    private fun bandEnergies(slice: FloatArray, sampleRateHz: Int): DoubleArray {
        val bins = DoubleArray(bandEdgesHz.size - 1)
        var fftSize = 1
        while (fftSize * 2 <= slice.size && fftSize < 2048) fftSize *= 2
        if (fftSize < 16) return bins

        val real = DoubleArray(fftSize)
        val imag = DoubleArray(fftSize)
        val startOffset = (slice.size - fftSize) / 2
        val denom = (fftSize - 1).coerceAtLeast(1).toDouble()
        for (i in 0 until fftSize) {
            val hann = 0.5 * (1.0 - cos(2.0 * PI * i / denom))
            real[i] = slice[startOffset + i].toDouble() * hann
        }

        fftInPlace(real, imag)

        val binWidthHz = sampleRateHz.toDouble() / fftSize.toDouble()
        val nyquistBin = fftSize / 2
        for (k in 1..nyquistBin) {
            val freq = k * binWidthHz
            if (freq < bandEdgesHz.first() || freq >= bandEdgesHz.last()) continue
            val mag = sqrt(real[k] * real[k] + imag[k] * imag[k])
            for (b in bins.indices) {
                if (freq >= bandEdgesHz[b] && freq < bandEdgesHz[b + 1]) {
                    bins[b] += mag
                    break
                }
            }
        }
        return bins
    }

    private fun fftInPlace(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val angle = -2.0 * PI / len
            val wLenReal = cos(angle)
            val wLenImag = sin(angle)
            var i = 0
            while (i < n) {
                var wReal = 1.0
                var wImag = 0.0
                val half = len / 2
                for (k in 0 until half) {
                    val uReal = real[i + k]
                    val uImag = imag[i + k]
                    val vReal = real[i + k + half] * wReal - imag[i + k + half] * wImag
                    val vImag = real[i + k + half] * wImag + imag[i + k + half] * wReal
                    real[i + k] = uReal + vReal
                    imag[i + k] = uImag + vImag
                    real[i + k + half] = uReal - vReal
                    imag[i + k + half] = uImag - vImag
                    val nextWReal = wReal * wLenReal - wImag * wLenImag
                    wImag = wReal * wLenImag + wImag * wLenReal
                    wReal = nextWReal
                }
                i += len
            }
            len = len shl 1
        }
    }

    private fun vocalRatio(bands: DoubleArray): Double {
        val total = bands.sum()
        if (total <= 1e-12) return 0.0
        // Bands 5..11 span 300 Hz .. 3400 Hz (primary vocal band).
        var vocal = 0.0
        for (i in 5..11) {
            if (i < bands.size) vocal += bands[i]
        }
        return (vocal / total).coerceIn(0.0, 1.0)
    }

    private fun cosineSimilarity(a: DoubleArray, b: DoubleArray): Double {
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        if (normA <= 1e-12 || normB <= 1e-12) return 0.0
        return (dot / sqrt(normA * normB)).coerceIn(0.0, 1.0)
    }

    private fun rms(slice: FloatArray): Double {
        if (slice.isEmpty()) return 0.0
        var sumSq = 0.0
        for (sample in slice) {
            val v = sample.toDouble()
            sumSq += v * v
        }
        return sqrt(sumSq / slice.size)
    }

    companion object {
        const val VERIFIER_VERSION = "p5-isolated-v1"
    }
}

/** Evaluates false positives, false negatives, and per-track cost on labeled pairs. */
object AcousticPrototypeBenchmarker {
    fun evaluate(
        prototype: IsolatedAcousticPrototype,
        pairs: List<AcousticPairLabel>,
        nowMs: Long,
    ): AcousticBenchmarkSummary {
        var tp = 0
        var tn = 0
        var fp = 0
        var fn = 0
        var totalNanos = 0L

        for (pair in pairs) {
            val report = prototype.verify(
                trackId = pair.trackId,
                providerId = pair.providerId,
                sourceEditionId = pair.sourceEditionId,
                candidateEditionId = pair.candidateEditionId,
                metadataPassed = pair.metadataPassed,
                original = pair.original,
                candidate = pair.candidate,
                nowMs = nowMs,
            )
            totalNanos += report.elapsedNanos
            when {
                report.verified && pair.expectedSameRecording -> tp++
                !report.verified && !pair.expectedSameRecording -> tn++
                report.verified && !pair.expectedSameRecording -> fp++
                !report.verified && pair.expectedSameRecording -> fn++
            }
        }

        val meanMs = if (pairs.isEmpty()) 0.0 else (totalNanos / pairs.size.toDouble()) / 1_000_000.0
        return AcousticBenchmarkSummary(
            totalPairs = pairs.size,
            truePositives = tp,
            trueNegatives = tn,
            falsePositives = fp,
            falseNegatives = fn,
            meanLatencyMs = meanMs,
        )
    }
}
