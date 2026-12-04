// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import com.music.aurelis.intelligence.ApprovedPreference
import java.nio.file.Path
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

class FusionCore(
    packageDirectory: Path, mode: Mode = Mode.BALANCED, capacity: DeviceCapacity = DeviceCapacity(),
    private val localProfile: LocalProfile? = null,
) : AutoCloseable {
    private companion object { val active = AtomicBoolean() }

    init {
        check(active.compareAndSet(false, true)) { "Fusion Core already owns the process AI worker budget" }
    }

    private var closed = false
    private val scheduler = Scheduler(capacity.workers(mode))
    private val features = Features()
    private val models = ModelRuntime(packageDirectory)
    private val neural = NeuralCore(packageDirectory, models)
    private val experts = Experts(models, features, neural)
    private val preference = ApprovedPreference()
    @Volatile private var profileSignals = FloatArray(8)
    private data class Key(val audio: String, val id: ExpertId, val version: String, val language: String?)
    private data class Outcome(val run: ExpertRun, val result: Result?, val assessment: NeuralAssessment? = null)
    private val completed = MemoryCache<Key, Result>(8L * 1024 * 1024)
    private val inFlight = ConcurrentHashMap<Key, CompletableFuture<Result>>()

    val metrics get() =
        RuntimeMetrics(scheduler.limit, scheduler.peakWorkers, models.residentParameters(), models.peakParameters)
    val providedParameters get() = models.totalParameters
    val versions get() = if (neural.eqEnabled) models.availableExperts
        else models.availableExperts + (ExpertId.EQ to "DSP provisional v1")

    private fun routed(task: Task): ExpertId = when (task) {
        Task.RHYTHM -> ExpertId.BEAT
        Task.ACOUSTIC -> ExpertId.YAMNET
        Task.HARMONY -> ExpertId.PITCH
        Task.TAGS -> ExpertId.MUSICNN
        Task.TRANSCRIPTION -> ExpertId.WHISPER
        Task.EQ -> ExpertId.EQ
        Task.SIMILARITY -> ExpertId.CED
    }

    private fun timeout(id: ExpertId) = when (id) {
        ExpertId.WHISPER -> 60_000L
        ExpertId.EQ -> 5_000L
        else -> 25_000L
    }

    private fun status(error: Throwable): Status = when (error) {
        is ModelUnavailable -> Status.UNAVAILABLE
        is TimeoutException -> Status.TIMED_OUT
        is CancellationException -> Status.CANCELLED
        else -> Status.FAILED
    }

    private fun measured(id: ExpertId, action: () -> Pair<Result, Boolean>): Outcome {
        val start = System.nanoTime()
        val model = models.modelOrNull(id)
        val version = if (id == ExpertId.EQ) "DSP provisional v1" else model?.version
        fun elapsed() = (System.nanoTime() - start) / 1e6
        return try {
            val (result, cached) = action()
            val dsp = (result.evidence as? Evidence.Equalization)?.method == "DSP provisional"
            val code = if (dsp) Status.FALLBACK else Status.READY
            val actualVersion = if (dsp) version else model?.version
            Outcome(ExpertRun(id, actualVersion, code, elapsed(), if (cached || dsp) 0 else model?.parameters ?: 0, cached), result)
        } catch (error: Exception) {
            val cause = if (error is ExecutionException) error.cause ?: error else error
            Outcome(ExpertRun(id, version, status(cause), elapsed(), 0, false, cause.message), null)
        }
    }

    private fun bytes(result: Result) = when (val evidence = result.evidence) {
        is Evidence.Harmony -> 1024L + evidence.notes.size * 96L
        is Evidence.Acoustic -> 2048L + evidence.embedding.size * 4L
        is Evidence.Vector -> 256L + evidence.values.size * 4L
        is Evidence.Transcript -> 256L + evidence.text.length * 2L
        is Evidence.Rhythm -> 1024L + (evidence.beats.size + evidence.downbeats.size) * 32L
        else -> 4096L
    }

    private fun run(id: ExpertId, audio: Audio, language: String?, context: WorkContext): Outcome = measured(id) {
        val version = if (id == ExpertId.EQ) "DSP provisional v1" else models.descriptor(id).version
        val key = Key(audio.key, id, version, language)
        completed.get(key)?.let { return@measured it to true }
        val ready = CompletableFuture<Result>()
        val previous = inFlight.putIfAbsent(key, ready)
        if (previous != null) {
            return@measured previous.get(context.remaining().coerceAtLeast(0), TimeUnit.NANOSECONDS) to true
        }
        try {
            // A first caller may have populated the cache between the lookup and put.
            val existing = completed.get(key)
            val result = existing ?: experts.run(id, audio, language, context)
            context.check()
            completed.put(key, result, bytes(result))
            ready.complete(result)
            result to (existing != null)
        } catch (error: Throwable) {
            ready.completeExceptionally(error)
            throw error
        } finally {
            inFlight.remove(key, ready)
        }
    }

    private fun resolve(task: Task, outcome: Outcome, hint: TempoHint?): Decision {
        val run = outcome.run
        val result = outcome.result
        val threshold = when (task) {
            Task.RHYTHM -> 0.55
            Task.ACOUSTIC, Task.TAGS -> 0.10
            Task.HARMONY -> 0.30
            Task.TRANSCRIPTION -> 0.35
            else -> 0.0
        }
        val rhythm = result?.evidence as? Evidence.Rhythm
        val tempo = rhythm?.bpm
        val disagree = hint != null && tempo != null && abs(tempo - hint.bpm) > hint.bpm * 0.10
        val uncertainty = result?.confidence?.let { it < threshold } ?: (threshold > 0)
        if (task == Task.RHYTHM && hint != null && hint.confidence >= 0.6 &&
            (tempo == null || uncertainty || (disagree && (result?.confidence ?: 0.0) < 0.75))) {
            return Decision(task, run.expert, Status.FALLBACK, Evidence.Rhythm(emptyList(), emptyList(), hint.bpm),
                hint.confidence, "Conventional tempo; missing or conflicting beat evidence")
        }
        if (result == null) return Decision(task, run.expert, run.status, detail = run.detail)
        if (uncertainty) return Decision(task, run.expert, Status.FALLBACK, confidence = result.confidence,
            detail = "Confidence below the provisional threshold")
        val evidence = result.evidence.let {
            if (it is Evidence.Acoustic) it.copy(embedding = it.embedding.copyOf()) else it
        }
        return Decision(task, run.expert, run.status, evidence, result.confidence,
            if (disagree) "Beat expert prevailed over the conflicting tempo cue" else null)
    }

    fun analyze(
        audio: AudioInput, tasks: Set<Task>, language: String? = null,
        priority: Priority = Priority.INTERACTIVE, tempoHint: TempoHint? = null,
    ): Analysis {
        require(Task.SIMILARITY !in tasks) { "Use compare for similarity" }
        if (tasks.isEmpty()) return Analysis(emptyList(), emptyList())
        val decoding = scheduler.submit(priority, 8_000) { features.audio(audio, it) }
        val pcm = scheduler.await(decoding)
        val jobs = mutableListOf<Pair<Task, Scheduler.Job<Outcome>>>()
        val outcomes = try {
            tasks.sortedBy { it.ordinal }.forEach { task ->
                val id = routed(task)
                jobs += task to scheduler.submit(priority, timeout(id)) {
                    val expert = runCatching { neural.route(task, id, it) }.getOrDefault(id)
                    val result = run(expert, pcm, language.takeIf { task == Task.TRANSCRIPTION }, it)
                    val estimate = if (neural.routingEnabled && neural.available) runCatching {
                        neural.observe(task, expert, result.result, profileSignals, it)
                    }.getOrNull() else null
                    result.copy(assessment = estimate)
                }
            }
            jobs.map { (task, job) ->
                val id = routed(task)
                task to try {
                    scheduler.await(job)
                } catch (error: Exception) {
                    val cause = if (error is ExecutionException) error.cause ?: error else error
                    Outcome(ExpertRun(id, versions[id], status(cause), 0.0, 0, false, cause.message), null)
                }
            }
        } finally {
            jobs.filterNot { (_, job) -> job.isDone }.forEach { (_, job) -> scheduler.cancel(job) }
        }
        return Analysis(outcomes.map { (task, outcome) ->
            resolve(task, outcome, tempoHint).copy(neural = outcome.assessment)
        }, outcomes.map { it.second.run })
    }

    fun compare(a: AudioInput, b: AudioInput, artist: String = "", album: String? = null): Analysis {
        val job = scheduler.submit(Priority.INTERACTIVE, 45_000) { context ->
            val one = run(ExpertId.CED, features.audio(a, context), null, context)
            val other = run(ExpertId.CED, features.audio(b, context), null, context)
            val runs = mutableListOf(one.run, other.run)
            val left = (one.result?.evidence as? Evidence.Vector)?.values
            val right = (other.result?.evidence as? Evidence.Vector)?.values
            if (left == null || right == null) {
                return@submit Analysis(
                    listOf(Decision(Task.SIMILARITY, ExpertId.CED, Status.UNAVAILABLE, detail = "CED features unavailable")),
                    runs,
                )
            }
            val ranked = measured(ExpertId.RANKER) {
                val first = experts.rank(left, context)
                val second = experts.rank(right, context)
                val score = experts.cosine(first, second)
                val candidate = if (neural.available) runCatching {
                    experts.cosine(neural.representation(left, first, context), neural.representation(right, second, context))
                }.getOrNull() else null
                Result(Evidence.Similarity(score, "CED + approved ranker", preference.boost(artist, album), candidate)) to false
            }
            runs += ranked.run
            val decision = if (ranked.result != null) {
                Decision(Task.SIMILARITY, ExpertId.RANKER, Status.READY, ranked.result.evidence)
            } else {
                Decision(Task.SIMILARITY, ExpertId.CED, Status.FALLBACK,
                    Evidence.Similarity(experts.cosine(left, right), "CED cosine", preference.boost(artist, album)),
                    detail = ranked.run.detail)
            }
            Analysis(listOf(decision), runs)
        }
        return scheduler.await(job)
    }

    fun setPlaybackActive(active: Boolean) = scheduler.playback(active)

    @Synchronized
    fun record(event: ListeningEvent): Preference {
        val profile = checkNotNull(localProfile)
        val snapshot = profile.record(event)
        return restore(snapshot)
    }

    @Synchronized
    fun restoreProfile(): Preference = restore(checkNotNull(localProfile).read())

    private fun restore(snapshot: ListeningSnapshot): Preference {
        profileSignals = snapshot.features()
        return learn(snapshot.observations(), snapshot.revision)
    }

    @Synchronized
    fun eraseProfile(confirmed: Boolean) {
        checkNotNull(localProfile).erase(confirmed)
        preference.clear()
        profileSignals = FloatArray(8)
    }

    @Synchronized
    fun learn(observations: List<Observation>, revision: Long): Preference {
        require(revision >= 0 && observations.size <= 10_000)
        return scheduler.await(scheduler.submit(Priority.LEARNING, 10_000) { preference.learn(observations, revision, it) })
    }

    @Synchronized
    override fun close() {
        if (closed) return
        scheduler.close()
        models.close()
        closed = true
        active.set(false)
    }
}

data class TempoHint(val bpm: Double, val confidence: Double) {
    init { require(bpm in 40.0..240.0 && confidence in 0.0..1.0) }
}
