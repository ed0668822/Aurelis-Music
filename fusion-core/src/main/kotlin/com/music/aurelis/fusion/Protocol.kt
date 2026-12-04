// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import com.music.aurelis.intelligence.AcousticSignature
import java.nio.file.Path

enum class Mode(val workers: Int) { REDUCED(2), BALANCED(4), MAXIMUM(6), AUTOMATIC(2) }

data class DeviceCapacity(
    val processors: Int = Runtime.getRuntime().availableProcessors(),
    val heapMiB: Long = Runtime.getRuntime().maxMemory() / (1024 * 1024),
    val hot: Boolean = false,
    val batterySaver: Boolean = false,
) {
    fun workers(mode: Mode): Int = if (mode != Mode.AUTOMATIC) mode.workers else when {
        hot || batterySaver || processors < 4 || heapMiB < 384 -> 2
        processors < 8 || heapMiB < 1024 -> 4
        else -> 6
    }
}

enum class Task { RHYTHM, ACOUSTIC, HARMONY, TAGS, TRANSCRIPTION, EQ, SIMILARITY }
enum class ExpertId(val key: String) {
    BEAT("beat"), YAMNET("yamnet"), PITCH("pitch"), MUSICNN("musicnn"), WHISPER("whisper"),
    EQ("eq"), CED("ced"), RANKER("ranker"), FUSION("fusion"),
}
enum class Priority { INTERACTIVE, ANALYSIS, LEARNING }
enum class Status { READY, FALLBACK, UNAVAILABLE, FAILED, TIMED_OUT, CANCELLED }

data class AudioInput(val file: Path, val startSeconds: Int = 0, val durationSeconds: Int = 30) {
    init {
        require(startSeconds >= 0 && durationSeconds in 1..30)
    }
}
data class Observation(
    val artist: String, val album: String? = null, val plays: Int = 0, val skips: Int = 0,
    val rating: Int = 0, val last: Long = 0, val bpm: Double? = null, val dynamics: Double? = null,
    val vocalActivity: Double? = null,
) {
    init { require(plays >= 0 && skips >= 0 && rating in -1..1) }
    internal val features get() = AcousticSignature(bpm, dynamics, vocalActivity, null)
}
data class Preference(val examples: Int, val loss: Double?, val revision: Long, val parameters: Int)
data class Tag(val label: String, val score: Double)
data class Note(val midi: Int, val startSeconds: Double, val endSeconds: Double, val score: Double)

sealed interface Evidence {
    data class Rhythm(
        val beats: List<Double>, val downbeats: List<Double>, val bpm: Double?, val beatsPerBar: Int? = null,
    ) : Evidence
    data class Acoustic(val events: List<Tag>, val embedding: FloatArray) : Evidence
    data class Harmony(val notes: List<Note>, val chroma: List<Double>) : Evidence
    data class Tags(val values: List<Tag>) : Evidence
    data class Transcript(val text: String, val language: String) : Evidence
    data class Equalization(val gainsDb: List<Double>, val preampDb: Double, val method: String) : Evidence
    data class Vector(val values: FloatArray) : Evidence
    data class Similarity(val score: Double, val method: String, val preferenceBoost: Double, val neuralCandidateScore: Double? = null) : Evidence
}

data class Decision(
    val task: Task,
    val expert: ExpertId,
    val status: Status,
    val evidence: Evidence? = null,
    val confidence: Double? = null,
    val detail: String? = null,
    val neural: NeuralAssessment? = null,
)

data class ExpertRun(
    val expert: ExpertId, val version: String?, val status: Status, val milliseconds: Double,
    val parametersUsed: Long, val cached: Boolean, val detail: String? = null,
)
data class Analysis(val decisions: List<Decision>, val runs: List<ExpertRun>)
data class RuntimeMetrics(
    val workerLimit: Int, val peakWorkers: Int, val residentParameters: Long, val peakResidentParameters: Long,
)
