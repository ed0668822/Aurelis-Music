// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import kotlinx.serialization.json.*
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.ceil

private fun tags(tags: List<Tag>): JsonArray = buildJsonArray {
    for (tag in tags) add(buildJsonObject { put("label", tag.label); put("score", tag.score) })
}

private fun decision(item: Decision): JsonObject = buildJsonObject {
    put("task", item.task.name)
    put("expert", item.expert.key)
    put("status", item.status.name)
    item.confidence?.let { put("confidence", it) }
    item.detail?.let { put("detail", it) }
    item.neural?.let { assessment -> put("neural", buildJsonObject {
        put("proposal", assessment.proposal.name)
        put("confidence", assessment.confidence)
        put("attention", JsonArray(assessment.attention.map(::JsonPrimitive)))
    }) }
    when (val evidence = item.evidence) {
        is Evidence.Rhythm -> {
            put("beats", JsonArray(evidence.beats.map(::JsonPrimitive)))
            put("downbeats", JsonArray(evidence.downbeats.map(::JsonPrimitive)))
            evidence.bpm?.let { put("bpm", it) }
            evidence.beatsPerBar?.let { put("beatsPerBar", it) }
        }
        is Evidence.Tags -> put("tags", tags(evidence.values))
        is Evidence.Acoustic -> put("events", tags(evidence.events))
        is Evidence.Transcript -> {
            put("text", evidence.text)
            put("language", evidence.language)
        }
        is Evidence.Harmony -> {
            put("chroma", JsonArray(evidence.chroma.map(::JsonPrimitive)))
            put("notes", buildJsonArray {
                for (note in evidence.notes) add(buildJsonObject {
                    put("midi", note.midi)
                    put("start", note.startSeconds)
                    put("end", note.endSeconds)
                    put("score", note.score)
                })
            })
        }
        is Evidence.Equalization -> {
            put("gainsDb", JsonArray(evidence.gainsDb.map(::JsonPrimitive)))
            put("preampDb", evidence.preampDb)
            put("method", evidence.method)
        }
        is Evidence.Similarity -> {
            put("similarity", evidence.score)
            put("method", evidence.method)
            put("preferenceBoost", evidence.preferenceBoost)
            evidence.neuralCandidateScore?.let { put("neuralCandidateScore", it) }
        }
        else -> Unit
    }
}

private fun runs(items: List<ExpertRun>) = buildJsonArray {
    for (item in items) add(buildJsonObject {
        put("expert", item.expert.key)
        put("status", item.status.name)
        put("milliseconds", item.milliseconds)
        put("parametersUsed", item.parametersUsed)
        put("cached", item.cached)
        item.version?.let { put("version", it) }
        item.detail?.let { put("detail", it) }
    })
}

private fun report(core: FusionCore, analysis: Analysis) = buildJsonObject {
    put("decisions", JsonArray(analysis.decisions.map(::decision)))
    put("runs", runs(analysis.runs))
    put("parametersUsedThisRequest", analysis.runs.groupBy { it.expert }.values.sumOf { entries ->
        entries.maxOf { it.parametersUsed }
    })
    put("residentParameters", core.metrics.residentParameters)
    put("parametersAvailable", core.providedParameters)
    put("peakResidentParameters", core.metrics.peakResidentParameters)
    put("workers", core.metrics.workerLimit)
    put("peakWorkers", core.metrics.peakWorkers)
}

private fun statusValue(key: String): Long? = runCatching {
    Files.readAllLines(Path.of("/proc/self/status")).firstOrNull { it.startsWith("$key:") }
        ?.substringAfter(':')?.trim()?.substringBefore(' ')?.substringBefore('\t')?.toLongOrNull()
}.getOrNull()

private fun benchmark(models: Path, mode: Mode, inputs: List<AudioInput>) = FusionCore(models, mode).use { core ->
    val tasks = setOf(Task.RHYTHM, Task.ACOUSTIC, Task.HARMONY, Task.TAGS, Task.EQ)
    val cases = inputs.map { input ->
        val start = System.nanoTime()
        val result = core.analyze(input, tasks, priority = Priority.ANALYSIS)
        (System.nanoTime() - start) / 1e6 to result
    }
    val sorted = cases.map { it.first }.sorted()
    fun quantile(q: Double) = sorted[(ceil(q * sorted.size).toInt() - 1).coerceIn(sorted.indices)]
    buildJsonObject {
        put("mode", mode.name)
        put("cases", sorted.size)
        put("p50Ms", quantile(0.5))
        put("p95Ms", quantile(0.95))
        put("p99Ms", quantile(0.99))
        put("peakWorkers", core.metrics.peakWorkers)
        put("workerLimit", core.metrics.workerLimit)
        put("processThreadsAtEnd", statusValue("Threads"))
        put("peakRssKiB", statusValue("VmHWM"))
        put("parametersAvailable", core.providedParameters)
        put("peakResidentParameters", core.metrics.peakResidentParameters)
        put("casesReports", buildJsonArray { for ((_, result) in cases) add(report(core, result)) })
    }
}

fun main(args: Array<String>) {
    if (args.firstOrNull() == "install") {
        require(args.size == 4) { "install ARCHIVE PUBLIC_MANIFEST PRIVATE_STORE" }
        val archive = Path.of(args[1])
        val manifest = readJson(Path.of(args[2]))
        val expected = AipExpectation(manifest.text("sha256"), manifest.long("compressed_bytes"),
            manifest.long("uncompressed_bytes"))
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val installer = AipInstaller(Path.of(args[3]))
            val result = installer.installAsync(executor, expected) { Files.newInputStream(archive) }.get()
            println(result)
        } finally {
            executor.shutdown()
        }
        return
    }
    require(args.size >= 2) {
        "Usage: fusion-core MODEL_DIRECTORY MODE [analyze PCM.wav TASK[,TASK] [language] | compare A.wav B.wav | bench PCM.wav ...]"
    }
    val models = Path.of(args[0])
    val mode = Mode.valueOf(args[1].uppercase())
    val output = when (args.getOrNull(2)) {
        "bench" -> {
            require(args.size >= 4)
            benchmark(models, mode, args.drop(3).map { AudioInput(Path.of(it)) })
        }
        else -> FusionCore(models, mode).use { core ->
            when (args.getOrNull(2)) {
                "analyze" -> {
                    require(args.size in 5..6)
                    val tasks = args[4].split(',').map { Task.valueOf(it.uppercase()) }.toSet()
                    report(core, core.analyze(AudioInput(Path.of(args[3])), tasks, args.getOrNull(5)))
                }
                "compare" -> {
                    require(args.size == 5)
                    report(core, core.compare(AudioInput(Path.of(args[3])), AudioInput(Path.of(args[4]))))
                }
                null -> buildJsonObject {
                    put("parametersAvailable", core.providedParameters)
                    put("experts", buildJsonObject { for ((id, version) in core.versions) put(id.key, version) })
                }
                else -> error("Unsupported command")
            }
        }
    }
    println(output)
}
