// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import kotlinx.serialization.json.*
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
internal fun JsonObject.int(key: String) = getValue(key).jsonPrimitive.int
internal fun JsonObject.long(key: String) = getValue(key).jsonPrimitive.long
internal fun readJson(path: Path) = Json.parseToJsonElement(path.toFile().readText()).jsonObject

internal data class Graph(
    val file: String, val hash: String, val bytes: Long, val inputs: List<String>, val outputs: List<String>,
)
internal data class Model(
    val id: ExpertId, val version: String, val directory: Path, val parameters: Long,
    val graphs: List<Graph>, val extras: Map<String, String>, val mel: MelConfig?,
) {
    val residentCost: Long = graphs.sumOf { it.bytes } * 3L

    fun asset(name: String): Path {
        val expected = extras.getValue(name)
        val path = directory.resolve(name)
        check(hash(path) == expected) { "Asset checksum mismatch for ${id.key}/$name" }
        return path
    }

    companion object {
        fun load(id: ExpertId, dir: Path): Model? {
            val file = dir.resolve("manifest.json")
            if (!Files.isRegularFile(file)) return null
            val json = readJson(file)
            require(json.text("id") == id.key)
            val graphs = json.getValue("graphs").jsonArray.map {
                val graph = it.jsonObject
                val fileName = graph.text("file")
                require(java.nio.file.Paths.get(fileName).fileName.toString() == fileName)
                fun names(key: String) = graph.getValue(key).jsonArray.map { node -> node.jsonObject.text("name") }
                Graph(fileName, graph.text("sha256"), graph.long("bytes"), names("inputs"), names("outputs"))
            }
            val mel = json["mel"]?.jsonObject?.let {
                MelConfig(it.int("rate"), it.int("length"), it.int("fft"), it.int("hop"), it.int("frames"),
                    it.int("bands"), it.text("transform"), it.getValue("center").jsonPrimitive.boolean, it.text("file"))
            }
            val extras = json["additional_files"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty()
            require(extras.keys.all { java.nio.file.Paths.get(it).fileName.toString() == it })
            return Model(id, json.text("version"), dir, json.long("parameters"), graphs, extras, mel)
        }
    }
}

internal sealed interface Tensor {
    val shape: LongArray
    fun open(env: OrtEnvironment): OnnxTensor

    data class Floats(val data: FloatArray, override val shape: LongArray) : Tensor {
        override fun open(env: OrtEnvironment): OnnxTensor =
            OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape)
    }

    data class Longs(val data: LongArray, override val shape: LongArray) : Tensor {
        override fun open(env: OrtEnvironment): OnnxTensor =
            OnnxTensor.createTensor(env, LongBuffer.wrap(data), shape)
    }
}

internal class ModelUnavailable(message: String) : IllegalStateException(message)

internal class ModelRuntime(root: Path, private val budget: Long = 512L * 1024 * 1024) : AutoCloseable {
    private val models = ExpertId.entries.associateWith { id ->
        runCatching { Model.load(id, root.resolve(id.key)) }
    }
    private class Loaded(
        val model: Model, val sessions: List<OrtSession>, var users: Int = 0, var lastUse: Long = System.nanoTime(),
    ) : AutoCloseable {
        override fun close() { sessions.forEach { it.close() } }
    }
    private val environment by lazy { OrtEnvironment.getEnvironment() }
    private val loaded = LinkedHashMap<ExpertId, Loaded>()
    private val eviction = Executors.newSingleThreadScheduledExecutor {
        Thread(it, "fusion-session-eviction").apply { isDaemon = true }
    }
    @Volatile var peakParameters = 0L
        private set

    init { eviction.scheduleWithFixedDelay(::expire, 5, 5, TimeUnit.SECONDS) }

    fun descriptor(id: ExpertId): Model = models.getValue(id).getOrElse { error ->
        throw ModelUnavailable("Invalid ${id.key} manifest: ${error.message}")
    } ?: throw ModelUnavailable("${id.key} is absent from the verified package")

    fun modelOrNull(id: ExpertId): Model? = models.getValue(id).getOrNull()
    val totalParameters get() = models.values.sumOf { it.getOrNull()?.parameters ?: 0L }
    @Synchronized fun residentParameters() = loaded.values.sumOf { it.model.parameters }
    val availableExperts get() = models.mapValues { it.value.getOrNull()?.version }

    private fun remove(id: ExpertId) { loaded.remove(id)?.close() }

    @Synchronized
    private fun expire() {
        loaded.values.filter { it.users == 0 && System.nanoTime() - it.lastUse >= TimeUnit.SECONDS.toNanos(30) }
            .map { it.model.id }.forEach(::remove)
    }

    @Synchronized
    private fun acquire(model: Model, context: WorkContext): Loaded {
        context.check()
        loaded[model.id]?.let { it.users++; return it }
        require(model.graphs.isNotEmpty())
        val candidates = loaded.values.filter { it.users == 0 }.sortedBy { it.lastUse }.iterator()
        while (loaded.values.sumOf { it.model.residentCost } + model.residentCost > budget && candidates.hasNext()) {
            remove(candidates.next().model.id)
        }
        if (loaded.values.sumOf { it.model.residentCost } + model.residentCost > budget) {
            throw ModelUnavailable("Insufficient session memory budget for ${model.id.key}")
        }
        val opened = mutableListOf<OrtSession>()
        try {
            for (graph in model.graphs) {
                context.check()
                val path = model.directory.resolve(graph.file)
                check(Files.size(path) == graph.bytes && hash(path) == graph.hash) { "Model integrity check failed" }
                val session = OrtSession.SessionOptions().use { options ->
                    options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
                    options.setIntraOpNumThreads(1)
                    options.setInterOpNumThreads(1)
                    options.setMemoryPatternOptimization(false)
                    options.setCPUArenaAllocator(false)
                    if (model.id == ExpertId.WHISPER) {
                        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT)
                        options.addConfigEntry("session.disable_prepacking", "1")
                    }
                    environment.createSession(path.toString(), options)
                }
                opened += session
                check(session.inputNames == graph.inputs.toSet() && session.outputNames == graph.outputs.toSet()) {
                    "ONNX signature changed"
                }
            }
            val entry = Loaded(model, opened.toList(), users = 1)
            loaded[model.id] = entry
            peakParameters = maxOf(peakParameters, loaded.values.sumOf { it.model.parameters })
            return entry
        } catch (error: Exception) {
            opened.forEach { it.close() }
            throw error
        }
    }

    @Synchronized
    private fun release(entry: Loaded) {
        entry.users--
        entry.lastUse = System.nanoTime()
    }

    fun <T> using(id: ExpertId, context: WorkContext, action: (Model, GraphRunner) -> T): T {
        val model = descriptor(id)
        val entry = acquire(model, context)
        try {
            context.onSession()
            return action(model, GraphRunner(environment, model, entry.sessions, context))
        } finally {
            release(entry)
        }
    }

    override fun close() {
        eviction.shutdownNow()
        synchronized(this) {
            check(loaded.values.none { it.users != 0 })
            loaded.keys.toList().forEach(::remove)
        }
    }
}

internal class GraphRunner(
    private val env: OrtEnvironment, private val model: Model, private val sessions: List<OrtSession>,
    private val context: WorkContext,
) {
    fun run(index: Int = 0, vararg inputs: Tensor): List<Tensor.Floats> {
        context.check()
        val graph = model.graphs[index]
        require(inputs.size == graph.inputs.size)
        val tensors = linkedMapOf<String, OnnxTensor>()
        try {
            for ((position, input) in inputs.withIndex()) tensors[graph.inputs[position]] = input.open(env)
            return context.inference { options ->
                sessions[index].run(tensors, options).use { result ->
                    graph.outputs.map { name ->
                        val tensor = result.get(name).orElseThrow() as OnnxTensor
                        val data = tensor.floatBuffer
                        val output = FloatArray(data.remaining()).also { data.get(it) }
                        require(output.all { it.isFinite() }) { "Non-finite ONNX output" }
                        Tensor.Floats(output, (tensor.info as TensorInfo).shape)
                    }
                }
            }
        } finally {
            tensors.values.forEach { it.close() }
        }
    }
}
