// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.intelligence

import com.music.aurelis.fusion.Observation
import com.music.aurelis.fusion.Preference
import com.music.aurelis.fusion.WorkContext

// The approved learner is compiled from its unchanged source. These inputs
// provide its narrow dependencies outside the Android application.
internal data class LearnedTrack(
    val artist: String,
    val album: String?,
    val plays: Int,
    val skips: Int,
    val rating: Int,
    val last: Long,
    val acoustic: AcousticSignature?,
)

internal data class AcousticSignature(
    val bpm: Double?,
    val dynamics: Double?,
    val vocalActivity: Double?,
    val neural: NeuralMusicEmbedding?,
)

internal data class NeuralMusicEmbedding(val values: List<Double?>) {
    companion object {
        fun isBeatConfidence(index: Int): Boolean = index == 3 || index == 7
    }
}

internal object IntelligenceComputeBudget {
    // A Fusion worker already owns this execution slot.
    fun reserveUpTo(requested: Int): Int = if (requested == 1 && WorkContext.onWorker()) 1 else 0
    fun release(reserved: Int) { check(reserved == 1 && WorkContext.onWorker()) }
}

internal class ApprovedPreference {
    private var current: NeuralPreferenceModel? = null
    private var revision = Long.MIN_VALUE

    @Synchronized
    fun learn(rows: List<Observation>, version: Long, context: WorkContext): Preference {
        if (version > revision) {
            val input = rows.map {
                LearnedTrack(it.artist, it.album, it.plays, it.skips, it.rating, it.last, it.features)
            }
            val trained = NeuralPreferenceModel.fit(input, 128, context::check)
            context.check()
            revision = version
            current = trained
        }
        return Preference(current?.examples ?: 0, current?.trainingLoss, revision,
            if (current == null) 0 else NeuralPreferenceModel.PARAMETERS)
    }

    @Synchronized
    fun clear() {
        current = null
        revision = Long.MIN_VALUE
    }

    @Synchronized
    fun boost(artist: String, album: String?): Double = current?.boost(artist, album) ?: 0.0
}
