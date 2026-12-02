// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

@Serializable
internal data class LearnedTrack(
    val artist: String,
    val album: String? = null,
    val plays: Int = 0,
    val skips: Int = 0,
    val rating: Int = 0,
    val last: Long = 0,
    val acoustic: AcousticSignature? = null,
) {
    fun evidence() = TasteEvidence(artist, album, plays, rating == 1, skips, rating == -1)
}

internal data class IntelligenceSnapshot(
    val tracks: Map<String, LearnedTrack> = emptyMap(),
    val revision: Long = 0,
    val resetEpoch: Long = 0,
    val session: IntelligenceSession = IntelligenceSession(),
) {
    private val adaptive by lazy { AdaptiveTasteModel.fit(tracks.values.sortedByDescending { it.last }.map { it.evidence() }) }
    private val balancedNeural by lazy { NeuralPreferenceModel.fit(tracks.values, 48) }
    private val maximumNeural by lazy { NeuralPreferenceModel.fit(tracks.values, 128) }
    fun model() = adaptive
    // Called only from bounded recommendation workers, not the UI/audio thread.
    fun neural(limit: Int): NeuralPreferenceModel? = when {
        limit >= 128 -> maximumNeural
        limit >= 48 -> balancedNeural
        else -> null
    }
}

internal data class IntelligenceDiagnostics(
    val homeRuns: Long = 0,
    val autoplayRuns: Long = 0,
    val lastCandidates: Int = 0,
    val lastRun: Long = 0,
    val storageError: Boolean = false,
    val neuralExamples: Int = 0,
    val neuralLoss: Double? = null,
)

/** Separate, bounded, private memory. Never imports listening history after reset. */
internal object IntelligenceMemory {
    private const val MAX_TRACKS = 1_000
    private var prefs: SharedPreferences? = null
    private val json = Json { ignoreUnknownKeys = true }
    private val mutableSnapshot = MutableStateFlow(IntelligenceSnapshot())
    val snapshot = mutableSnapshot.asStateFlow()
    private val mutableDiagnostics = MutableStateFlow(IntelligenceDiagnostics())
    val diagnostics = mutableDiagnostics.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences("aurelis_intelligence_memory_v1", Context.MODE_PRIVATE)
        prefs = store
        val loaded = mutableMapOf<String, LearnedTrack>()
        var damaged = false
        for ((key, raw) in store.all) {
            try {
                if (raw is String) loaded[key] = json.decodeFromString<LearnedTrack>(raw)
            } catch (_: Exception) { damaged = true }
        }
        mutableSnapshot.value = IntelligenceSnapshot(
            loaded.entries.sortedByDescending { it.value.last }.take(MAX_TRACKS).associate { it.toPair() },
            1,
        )
        mutableDiagnostics.value = IntelligenceDiagnostics(storageError = damaged)
    }

    fun play(song: Song, acoustic: AcousticSignature? = null, expectedEpoch: Long? = null) =
        update(song, played = true, expectedEpoch = expectedEpoch) {
            it.copy(plays = (it.plays + 1).coerceAtMost(10_000), acoustic = acoustic ?: it.acoustic)
        }
    @Synchronized
    fun enrichAcoustic(song: Song, acoustic: AcousticSignature, expectedEpoch: Long? = null) {
        val key = song.localUri ?: song.videoId
        val existing = mutableSnapshot.value.tracks[key] ?: return
        if (existing.acoustic == acoustic) return
        update(song, expectedEpoch = expectedEpoch) { it.copy(acoustic = acoustic) }
    }
    fun skip(song: Song, expectedEpoch: Long? = null) =
        update(song, played = false, expectedEpoch = expectedEpoch) { it.copy(skips = (it.skips + 1).coerceAtMost(10_000)) }
    fun rate(song: Song, rating: Int) = update(song) { it.copy(rating = rating.coerceIn(-1, 1)) }

    @Synchronized
    private fun update(
        song: Song,
        played: Boolean? = null,
        expectedEpoch: Long? = null,
        change: (LearnedTrack) -> LearnedTrack,
    ) {
        if (!AppSettings.intelligenceEnabled.value) return
        val store = prefs ?: return
        val key = (song.localUri ?: song.videoId).takeIf { it.isNotBlank() } ?: return
        val old = mutableSnapshot.value
        if (expectedEpoch != null && expectedEpoch != old.resetEpoch) return
        val rows = old.tracks.toMutableMap()
        val before = rows[key] ?: LearnedTrack(song.artist, song.albumName)
        val updated = change(before).copy(
            artist = song.artist, album = song.albumName ?: before.album, last = System.currentTimeMillis(),
        )
        val editor = store.edit()
        if (updated.plays == 0 && updated.skips == 0 && updated.rating == 0) {
            rows.remove(key)
            editor.remove(key)
        } else {
            rows[key] = updated
            editor.putString(key, json.encodeToString(updated))
        }
        if (rows.size > MAX_TRACKS) {
            rows.entries.minByOrNull { it.value.last }?.key?.let {
                rows.remove(it)
                editor.remove(it)
            }
        }
        editor.apply()
        val session = if (played == null) old.session else {
            old.session.record(key, song.artist, played, SystemClock.elapsedRealtime())
        }
        mutableSnapshot.value = IntelligenceSnapshot(rows.toMap(), old.revision + 1, old.resetEpoch, session)
    }

    /** Keep learned taste, but invalidate any in-flight listening work when pausing. */
    @Synchronized
    fun pauseSession() {
        val old = mutableSnapshot.value
        mutableSnapshot.value = old.copy(
            revision = old.revision + 1,
            resetEpoch = old.resetEpoch + 1,
            session = IntelligenceSession(),
        )
    }

    @Synchronized
    fun evaluated(revision: Long, home: Boolean, candidates: Int, neural: NeuralPreferenceModel? = null) {
        if (!AppSettings.intelligenceEnabled.value || revision != mutableSnapshot.value.revision) return
        if (home && !AppSettings.intelligenceHome.value || !home && !AppSettings.intelligenceAutoplay.value) return
        val old = mutableDiagnostics.value
        mutableDiagnostics.value = old.copy(
            homeRuns = old.homeRuns + if (home) 1 else 0,
            autoplayRuns = old.autoplayRuns + if (home) 0 else 1,
            lastCandidates = candidates.coerceAtLeast(0),
            lastRun = System.currentTimeMillis(),
            neuralExamples = neural?.examples ?: old.neuralExamples,
            neuralLoss = neural?.trainingLoss ?: old.neuralLoss,
        )
    }

    /** Call on IO. The lock serializes reset with recording; stale evaluations are rejected. */
    @Synchronized
    fun clear(): Boolean {
        val store = prefs ?: return false
        val ok = store.edit().clear().commit()
        val old = mutableSnapshot.value
        mutableSnapshot.value = IntelligenceSnapshot(revision = old.revision + 1, resetEpoch = old.resetEpoch + 1)
        mutableDiagnostics.value = IntelligenceDiagnostics(storageError = !ok)
        return ok
    }
}
