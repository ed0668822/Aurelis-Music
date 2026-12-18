// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import android.content.Context
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

internal data class MusiCnnTagResult(
    val tags: List<String>,
    val fromOnnx: Boolean,
)

internal data class BasicPitchKeyResult(
    val camelotKey: String?,
    val confidence: Double,
    val fromOnnx: Boolean,
)

internal data class WhisperTranscriptResult(
    val text: String?,
    val language: String,
    val fromOnnx: Boolean,
)

/**
 * Specialist compatibility layer for AUI 2.0.
 * MusiCNN, Basic Pitch, and Whisper Tiny ONNX models (and their dead DSP helpers) were retired so
 * RAM/CPU stay focused on AutoMix (Beat This! + Vocals UMX-HQ), Karaoke (SCNet), SmolLM2-135M,
 * CED-Tiny, and Balanced Music Ranker under the strict < 2 GB RAM budget.
 */
internal object Aui2Specialists {
    private const val MAX_CACHE_ENTRIES = 256

    private val tagCache = ConcurrentHashMap<String, MusiCnnTagResult>()
    private val keyCache = ConcurrentHashMap<String, BasicPitchKeyResult>()
    private val lyricsCache = ConcurrentHashMap<String, WhisperTranscriptResult>()

    suspend fun extractMusiCnnTags(
        @Suppress("UNUSED_PARAMETER") context: Context,
        trackId: String,
        melOrWaveFeatures: FloatArray,
        @Suppress("UNUSED_PARAMETER") scheduler: AurelisUnifiedIntelligenceScheduler = AurelisUnifiedIntelligence.scheduler,
    ): MusiCnnTagResult {
        tagCache[trackId]?.let { return it }
        // MusiCNN retired to preserve RAM/CPU headroom; CED-Tiny already provides track tags.
        val result = MusiCnnTagResult(emptyList(), fromOnnx = false)
        if (melOrWaveFeatures.isNotEmpty() && melOrWaveFeatures.all { it.isFinite() }) {
            if (tagCache.size >= MAX_CACHE_ENTRIES) tagCache.clear()
            tagCache[trackId] = result
        }
        return result
    }

    suspend fun detectBasicPitchKey(
        @Suppress("UNUSED_PARAMETER") context: Context,
        trackId: String,
        audioWindow: FloatArray,
        @Suppress("UNUSED_PARAMETER") scheduler: AurelisUnifiedIntelligenceScheduler = AurelisUnifiedIntelligence.scheduler,
    ): BasicPitchKeyResult {
        keyCache[trackId]?.let { return it }
        // Basic Pitch retired to avoid duplicate audio decoding; TrackAnalyzer computes key natively.
        val result = BasicPitchKeyResult(null, 0.0, fromOnnx = false)
        if (audioWindow.isNotEmpty() && audioWindow.all { it.isFinite() }) {
            if (keyCache.size >= MAX_CACHE_ENTRIES) keyCache.clear()
            keyCache[trackId] = result
        }
        return result
    }

    suspend fun transcribeOfflineLyrics(
        @Suppress("UNUSED_PARAMETER") context: Context,
        trackId: String,
        languageHint: String? = null,
        @Suppress("UNUSED_PARAMETER") pcm16k: FloatArray = FloatArray(0),
        @Suppress("UNUSED_PARAMETER") scheduler: AurelisUnifiedIntelligenceScheduler = AurelisUnifiedIntelligence.scheduler,
    ): WhisperTranscriptResult {
        lyricsCache[trackId]?.let { return it }
        val lang = languageHint?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() } ?: "en"
        // Whisper Tiny retired to preserve RAM/thermal headroom for Karaoke, AutoMix, and SmolLM2-135M.
        val result = WhisperTranscriptResult(null, lang, fromOnnx = false)
        if (lyricsCache.size >= MAX_CACHE_ENTRIES) lyricsCache.clear()
        lyricsCache[trackId] = result
        return result
    }

    fun cachedTags(trackId: String): List<String> = tagCache[trackId]?.tags.orEmpty()
    fun cachedKey(trackId: String): BasicPitchKeyResult? = keyCache[trackId]
    fun clearCaches() {
        tagCache.clear()
        keyCache.clear()
        lyricsCache.clear()
    }
}
