// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.Base64
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.sqrt

internal data class Result(val evidence: Evidence, val confidence: Double? = null)

internal class Experts(private val models: ModelRuntime, private val features: Features, private val neural: NeuralCore) {
    private val spectra = MemoryCache<List<Any>, FloatArray>(16L * 1024 * 1024)

    private fun flo(data: FloatArray, vararg shape: Long) = Tensor.Floats(data, shape)

    private fun mel(audio: Audio, model: Model, offset: Int, context: WorkContext): FloatArray {
        val config = checkNotNull(model.mel)
        val key = listOf(audio.key, model.id, model.version, model.extras.getValue(config.file), offset)
        spectra.get(key)?.let { return it }
        val frontend = MelFrontend(config, model.asset(config.file))
        val samples = features.pcm(audio, config.rate)
        val signal = when (model.id) {
            ExpertId.WHISPER -> window(samples, 0, 480000)
            ExpertId.BEAT -> window(samples, 0, 661059)
            else -> samples
        }
        return frontend.compute(signal, offset, context).also { spectra.put(key, it, it.size * 4L) }
    }

    private fun tags(labels: List<String>, vector: FloatArray): List<Tag> {
        require(labels.size == vector.size)
        return labels.zip(vector.toList()).map { (label, score) -> Tag(label, score.toDouble()) }
            .sortedByDescending { it.score }.take(10)
    }

    private fun average(vectors: List<FloatArray>): FloatArray = FloatArray(vectors.first().size) { i ->
        vectors.sumOf { it[i].toDouble() }.div(vectors.size).toFloat()
    }

    private fun tagging(id: ExpertId, audio: Audio, context: WorkContext): Result =
        models.using(id, context) { model, graph ->
            val config = checkNotNull(model.mel)
            val labels = Json.parseToJsonElement(model.asset("labels.json").toFile().readText()).jsonArray
                .map { it.jsonPrimitive.content }
            val samples = features.pcm(audio, config.rate)
            val windows = offsets(samples, config.frames * config.hop, 5)
            val batches = windows.map { start ->
                graph.run(0, flo(mel(audio, model, start, context), 1, config.frames.toLong(), config.bands.toLong()))
            }
            val top = tags(labels, average(batches.map { it[0].data }))
            val evidence = if (id == ExpertId.YAMNET) {
                Evidence.Acoustic(top, average(batches.map { it[1].data }))
            } else Evidence.Tags(top)
            Result(evidence, top.firstOrNull()?.score)
        }

    private fun rhythm(audio: Audio, context: WorkContext): Result = models.using(ExpertId.BEAT, context) { model, graph ->
        val config = checkNotNull(model.mel)
        val (beat, downbeat) = graph.run(0, flo(mel(audio, model, 0, context), 1, config.frames.toLong(), config.bands.toLong()))
        fun probability(logit: Float) = 1.0 / (1.0 + exp(-logit.toDouble()))
        fun peaks(values: FloatArray, radius: Int): List<Int> {
            val end = minOf(values.size, (audio.duration * config.rate / config.hop).toInt())
            return (0 until end).filter { i ->
                values[i] >= 0f && (maxOf(0, i - radius)..minOf(end - 1, i + radius)).none { j ->
                    values[j] > values[i] || (values[j] == values[i] && j < i)
                }
            }
        }
        val beats = peaks(beat.data, 6)
        val rawDownbeats = peaks(downbeat.data, 12)
        val aligned = rawDownbeats.mapNotNull { down ->
            beats.minByOrNull { abs(it - down) }?.takeIf { abs(it - down) <= 4 }
        }.distinct()
        val intervals = beats.zipWithNext { a, b -> (b - a) * config.hop.toDouble() / config.rate }.sorted()
        val interval = intervals.getOrNull(intervals.size / 2)
        val bpm = interval?.takeIf { it in 0.25..1.5 }?.let { 60.0 / it }
        val quality = if (beats.isEmpty()) 0.0 else beats.map { probability(beat.data[it]) }.average()
        val agreement = if (rawDownbeats.isEmpty()) 1.0 else aligned.size.toDouble() / rawDownbeats.size
        val bars = aligned.zipWithNext { from, to -> beats.count { it in from until to } }
            .filter { it in 2..12 }.groupingBy { it }.eachCount()
        val meter = bars.maxByOrNull { it.value }?.takeIf { it.value >= 2 }?.key
        fun time(index: Int) = index * config.hop.toDouble() / config.rate
        Result(Evidence.Rhythm(beats.map(::time), aligned.map(::time), bpm, meter), quality * (0.5 + 0.5 * agreement))
    }

    private fun harmony(audio: Audio, context: WorkContext): Result = models.using(ExpertId.PITCH, context) { model, graph ->
        val rate = 22050
        val duration = 43844
        val hop = duration - 30 * 256
        val pcm = features.pcm(audio, rate)
        val notes = mutableListOf<Note>()
        val chroma = DoubleArray(12)
        val names = model.graphs[0].outputs
        for (start in pcm.indices step hop) {
            context.check()
            val output = graph.run(0, flo(window(pcm, start, duration), 1, duration.toLong(), 1))
            val frames = output[names.indexOf("StatefulPartitionedCall:1")].data
            val onsets = output[names.indexOf("StatefulPartitionedCall:2")].data
            val length = frames.size / 88
            for (pitch in 0 until 88) {
                var frame = 0
                while (frame < length) {
                    while (frame < length && (frames[frame * 88 + pitch] < 0.30 ||
                                onsets[frame * 88 + pitch] < 0.50)) frame++
                    if (frame == length) break
                    val begin = frame++
                    while (frame < length && frames[frame * 88 + pitch] >= 0.30) frame++
                    val beginTime = (start + begin * 256).toDouble() / rate
                    if (frame - begin < 11 || beginTime >= audio.duration || (start > 0 && begin < 15)) continue
                    val endTime = minOf(audio.duration, (start + frame * 256).toDouble() / rate)
                    val score = (begin until frame).map { frames[it * 88 + pitch].toDouble() }.average()
                    val midi = 21 + pitch
                    chroma[midi % 12] += score * (endTime - beginTime)
                    notes += Note(midi, beginTime, endTime, score)
                }
            }
            if (start + duration >= pcm.size) break
        }
        val total = chroma.sum()
        val normalised = if (total > 0) chroma.map { it / total } else chroma.toList()
        Result(Evidence.Harmony(notes.sortedBy { it.startSeconds }, normalised), notes.maxOfOrNull { it.score })
    }

    private fun transcript(audio: Audio, language: String?, context: WorkContext): Result =
        models.using(ExpertId.WHISPER, context) { model, graph ->
            val metadata = readJson(model.asset("tokens.json"))
            val languages = metadata.getValue("languages").jsonObject.mapValues { it.value.jsonPrimitive.long }
            val sot = metadata.long("sot")
            val eot = metadata.long("eot")
            val encoder = graph.run(0, flo(mel(audio, model, 0, context), 1, 80, 3000)).single()
            fun decode(tokens: List<Long>): FloatArray =
                graph.run(1, Tensor.Longs(tokens.toLongArray(), longArrayOf(1, tokens.size.toLong())), encoder).single().data

            val initial = decode(listOf(sot))
            val languageCode = language ?: languages.maxBy { initial[it.value.toInt()] }.key
            val languageToken = requireNotNull(languages[languageCode]) { "Unsupported language: $languageCode" }
            val prefix = listOf(sot, languageToken, metadata.long("transcribe"), metadata.long("no_timestamps"))
            val emitted = mutableListOf<Long>()
            val scores = mutableListOf<Double>()
            val first = decode(prefix)
            val noSpeech = metadata.int("no_speech")
            fun probability(logits: FloatArray, index: Int): Double {
                val max = logits.max()
                return exp((logits[index] - max).toDouble()) / logits.sumOf { exp((it - max).toDouble()) }
            }
            if (probability(first, noSpeech) > 0.65) return@using Result(Evidence.Transcript("", languageCode), 0.0)
            for (step in 0 until 64) {
                context.check()
                val logits = if (step == 0) first else decode(prefix + emitted)
                val next = (0..eot.toInt()).maxBy { logits[it] }
                if (next.toLong() == eot) break
                emitted += next.toLong()
                scores += probability(logits, next)
            }
            Result(Evidence.Transcript(decodeWhisperTokens(model.asset("multilingual.tiktoken"), emitted), languageCode),
                scores.takeIf { it.isNotEmpty() }?.average() ?: 0.0)
        }

    private fun bands(audio: Audio, context: WorkContext): FloatArray {
        val pcm = features.pcm(audio, 16000)
        val frequencies = doubleArrayOf(125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0)
        val smoothing = frequencies.map { 1.0 - exp(-2.0 * PI * it / 16000.0) }
        val filtered = DoubleArray(frequencies.size)
        val energy = DoubleArray(7)
        for (index in pcm.indices) {
            if (index % 8192 == 0) context.check()
            val sample = pcm[index].toDouble()
            for (i in filtered.indices) {
                filtered[i] += smoothing[i] * (sample - filtered[i])
                val band = filtered[i] - if (i == 0) 0.0 else filtered[i - 1]
                energy[i] += band * band
            }
            val highest = sample - filtered.last()
            energy[6] += highest * highest
        }
        return FloatArray(7) { i -> (10 * log10((energy[i] / pcm.size).coerceAtLeast(1e-10))).toFloat() }
    }

    private fun eq(audio: Audio, context: WorkContext): Result {
        val energy = bands(audio, context)
        val median = energy.sorted()[3]
        val proposed = if (neural.eqEnabled) runCatching {
            models.using(ExpertId.EQ, context) { _, graph ->
                val vector = FloatArray(14) { i -> if (i < 7) (energy[i] - median) / 24 else (energy[i - 7] + 45) / 40 }
                graph.run(0, flo(vector, 1, 14)).single().data.also { require(it.size == 7) }
                    .map { it.toDouble().coerceIn(-6.0, 6.0) }
            }
        }.getOrNull() else null
        val gains = proposed ?: energy.map { level -> (-(level - median - 4.0) * 0.25).coerceIn(-6.0, 0.0) }
        val preamp = (-1.0 - 20.0 * log10(peak(audio.pcm).coerceAtLeast(1e-5)) -
            gains.max().coerceAtLeast(0.0)).coerceAtMost(0.0)
        val method = if (proposed == null) "DSP provisional" else "Aurelis Neural EQ FP32"
        return Result(Evidence.Equalization(gains, preamp, method))
    }

    fun run(id: ExpertId, audio: Audio, language: String?, context: WorkContext): Result = when (id) {
        ExpertId.BEAT -> rhythm(audio, context)
        ExpertId.YAMNET, ExpertId.MUSICNN -> tagging(id, audio, context)
        ExpertId.PITCH -> harmony(audio, context)
        ExpertId.WHISPER -> transcript(audio, language, context)
        ExpertId.EQ -> eq(audio, context)
        ExpertId.CED -> models.using(id, context) { model, graph ->
            val samples = features.pcm(audio, 16000)
            val windows = offsets(samples, 160000, 3)
            val vector = average(windows.map { start ->
                graph.run(0, flo(window(samples, start, 160000), 1, 160000)).single().data
            })
            require(model.parameters > 0 && vector.size == 256)
            Result(Evidence.Vector(vector))
        }
        ExpertId.RANKER, ExpertId.FUSION -> error("This expert accepts feature tensors")
    }

    fun rank(vector: FloatArray, context: WorkContext): FloatArray =
        models.using(ExpertId.RANKER, context) { model, graph ->
            val position = model.graphs[0].outputs.indexOf("vector")
            graph.run(0, flo(vector, 1, 256))[position].data
        }

    fun cosine(left: FloatArray, right: FloatArray): Double {
        require(left.size == right.size)
        var xx = 0.0
        var yy = 0.0
        var xy = 0.0
        for (i in left.indices) {
            xx += left[i].toDouble() * left[i]
            yy += right[i].toDouble() * right[i]
            xy += left[i].toDouble() * right[i]
        }
        return if (xx <= 1e-12 || yy <= 1e-12) 0.0 else (xy / sqrt(xx * yy)).coerceIn(-1.0, 1.0)
    }
}


internal fun decodeWhisperTokens(vocabulary: java.nio.file.Path, emitted: List<Long>): String {
    if (emitted.isEmpty()) return ""
    val decoder = Base64.getDecoder()
    val tokens = Files.readAllLines(vocabulary).associate { line ->
        val (coded, id) = line.split(' ', limit = 2)
        // tiktoken represents vocabulary entry 50256 by a bare pad character.
        id.trim().toLong() to if (coded == "=") byteArrayOf() else decoder.decode(coded)
    }
    val output = ByteArrayOutputStream()
    emitted.forEach { output.write(tokens.getValue(it)) }
    return output.toByteArray().decodeToString().trim()
}
