// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.providers

/**
 * Pure summary of independently collected, authorized observations.
 * No network calls or benchmark scheduling. Missing audio confirmation is
 * not a successful playback, regardless of resolver response.
 */
object ProviderReferenceBenchmark {
    data class Observation(
        val providerId: String,
        val resolveMs: Long,
        val audioConfirmed: Boolean,
        val firstAudioMs: Long? = null,
    ) {
        init {
            require(providerId.isNotBlank() && resolveMs >= 0)
            require(firstAudioMs == null || firstAudioMs >= resolveMs)
            require(audioConfirmed == (firstAudioMs != null))
        }
    }

    data class Summary(
        val providerId: String,
        val attempts: Int,
        val audioConfirmed: Int,
        val resolveP50Ms: Long,
        val resolveP95Ms: Long,
        val firstAudioP50Ms: Long?,
        val firstAudioP95Ms: Long?,
    )

    fun summarize(samples: List<Observation>): List<Summary> =
        samples.groupBy { it.providerId }.toSortedMap().map { (id, values) ->
            val resolve = values.map { it.resolveMs }.sorted()
            val audio = values.mapNotNull { it.firstAudioMs }.sorted()
            Summary(id, values.size, audio.size, percentile(resolve, 50)!!,
                percentile(resolve, 95)!!, percentile(audio, 50), percentile(audio, 95))
        }

    private fun percentile(sorted: List<Long>, percentage: Int): Long? {
        if (sorted.isEmpty()) return null
        val index = ((sorted.size.toLong() * percentage + 99) / 100 - 1).toInt()
        return sorted[index]
    }
}
