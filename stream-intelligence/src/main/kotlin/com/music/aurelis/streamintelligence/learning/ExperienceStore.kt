// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.learning

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import com.music.aurelis.streamintelligence.validation.FailureCode

enum class ProviderArm { INNERTUBEX, NEWPIPE, YTDLPDROID, YTDLP_ANDROID, RUSTYPIPE, YOUTUBE_JS, YOUTUBE_EXPLODE, KMEP }
enum class NetworkContext { WIFI, MOBILE, ETHERNET, OTHER }
enum class RequestContext { FOREGROUND, PRELOAD, AUTOMIX, AUTOPLAY }
data class LearningContext(val network: NetworkContext, val request: RequestContext)

/** Only bounded operational data; no content identifiers, locators, or credentials. */
data class Experience(
    val arm: ProviderArm,
    val context: LearningContext,
    val version: String,
    val confirmed: Boolean,
    val stable: Boolean,
    val latencyMs: Int,
    val failure: FailureCode? = null,
    val recordedAtMs: Long = System.currentTimeMillis(),
) {
    init {
        require(version.matches(Regex("[A-Za-z0-9._-]{1,32}")))
        require(latencyMs in 0..60_000 && recordedAtMs >= 0)
        require(!stable || confirmed)
        require(!confirmed || failure == null)
        require(confirmed || failure?.penalizesProvider == true)
    }
}

/** Single owner, app-private directory. Invoke on an IO dispatcher, not the audio thread. */
class ExperienceStore(directory: File, private val capacity: Int = 10_000) {
    companion object {
        const val MAX_BYTES = 5_000_000L
        private const val MAGIC = 0x41534931
        private const val VERSION = 2
    }
    init { require(capacity in 1..10_000) }
    private val target = File(directory, "experiences-v1.bin")
    private val temp = File(directory, "experiences-v1.tmp")
    private var cache: List<Experience>? = null
    private var epoch = 0L

    @Synchronized fun snapshot(): List<Experience> {
        cache?.let { return it.toList() }
        if (!target.exists()) return emptyList<Experience>().also { cache = it }
        check(target.length() in 12..MAX_BYTES) { "Invalid ASI experience file size" }
        val rows = DataInputStream(BufferedInputStream(FileInputStream(target))).use { input ->
            check(input.readInt() == MAGIC) { "Invalid ASI memory header" }
            val version = input.readInt()
            check(version in 1..VERSION) { "Unsupported ASI memory format" }
            val count = input.readInt()
            check(count in 0..10_000)
            List(count) {
                Experience(ProviderArm.entries[input.readUnsignedByte()],
                    LearningContext(NetworkContext.entries[input.readUnsignedByte()], RequestContext.entries[input.readUnsignedByte()]),
                    input.readUTF(), input.readBoolean(), input.readBoolean(), input.readInt(),
                    input.readUnsignedByte().let { if (it == 0) null else FailureCode.entries[it - 1] },
                    if (version >= 2) input.readLong() else 0L)
            }.also { check(input.read() == -1) { "Unexpected trailing memory data" } }
        }.takeLast(capacity)
        cache = rows
        return rows.toList()
    }

    @Synchronized fun append(experience: Experience) {
        val next = (snapshot() + experience).takeLast(capacity)
        persist(next)
        cache = next
    }

    @Synchronized internal fun generation() = epoch

    @Synchronized internal fun appendIfCurrent(experience: Experience, generation: Long): Boolean {
        if (generation != epoch) return false
        append(experience)
        return true
    }

    private fun persist(rows: List<Experience>) {
        val parent = target.parentFile ?: error("No private directory")
        check(parent.isDirectory || parent.mkdirs())
        try {
            FileOutputStream(temp).use { file ->
                val output = DataOutputStream(BufferedOutputStream(file))
                output.writeInt(MAGIC); output.writeInt(VERSION); output.writeInt(rows.size)
                for (r in rows) {
                    output.writeByte(r.arm.ordinal); output.writeByte(r.context.network.ordinal)
                    output.writeByte(r.context.request.ordinal); output.writeUTF(r.version)
                    output.writeBoolean(r.confirmed); output.writeBoolean(r.stable); output.writeInt(r.latencyMs)
                    output.writeByte(r.failure?.let { it.ordinal + 1 } ?: 0)
                    output.writeLong(r.recordedAtMs)
                }
                output.flush()
                file.fd.sync()
            }
            check(temp.length() <= MAX_BYTES)
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temp.toPath()) }
    }

    /** Only the ASI memory files are touched; no recursive deletion. */
    @Synchronized fun clear(confirmed: Boolean): Boolean {
        if (!confirmed) return false
        Files.deleteIfExists(temp.toPath())
        Files.deleteIfExists(target.toPath())
        cache = emptyList()
        epoch++
        return true
    }
}
