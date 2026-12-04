// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import com.github.luben.zstd.ZstdInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.BufferedInputStream
import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor

data class AipExpectation(val sha256: String, val compressedBytes: Long, val uncompressedBytes: Long) {
    init {
        require(sha256.matches(Regex("[0-9a-f]{64}")))
        require(compressedBytes in 1..MAX_PAYLOAD && uncompressedBytes in 1..MAX_PAYLOAD)
    }
    companion object { private const val MAX_PAYLOAD = 2L * 1024 * 1024 * 1024 }
}

/** All copying, checks and decompression are dispatched to the supplied installation executor. */
class AipInstaller(private val privateStore: Path) {
    private val gate = Regex("[0-9a-f]{64}")
    private val safe = Regex("(?:[a-z][a-z0-9_-]*/)?[a-zA-Z0-9][a-zA-Z0-9_.-]*")
    private val marker = privateStore.resolve("active")
    private val lockFile = privateStore.resolve("install.lock")

    fun installAsync(
        executor: Executor, specification: AipExpectation, openAsset: () -> InputStream,
    ): CompletableFuture<Path> = CompletableFuture.supplyAsync({ install(specification, openAsset) }, executor)

    @Synchronized
    fun recoverActive(): Path? = locked {
        pointers().firstNotNullOfOrNull { name ->
            val directory = privateStore.resolve(name)
            directory.takeIf { runCatching { verify(directory) }.isSuccess }
        }
    }

    @Synchronized
    internal fun install(specification: AipExpectation, openAsset: () -> InputStream): Path = locked {
        val name = specification.sha256
        val destination = privateStore.resolve(name)
        val previous = pointers().firstOrNull { it != name && runCatching { verify(privateStore.resolve(it)) }.isSuccess }
        if (Files.isDirectory(destination, NOFOLLOW_LINKS) && runCatching { verify(destination) }.isSuccess) {
            activate(name, previous)
            return@locked destination
        }
        val required = specification.compressedBytes + specification.uncompressedBytes + 16L * 1024 * 1024
        // Android denies Files.getFileStore(Path) even for app-private paths.
        check(privateStore.toFile().usableSpace >= required) { "Insufficient private storage for Aurelis Intelligence" }
        val staging = privateStore.resolve("stage-$name")
        deleteTree(staging)
        Files.createDirectory(staging)
        try {
            val archive = staging.resolve("archive.aip")
            val bytes = openAsset().use { stream -> copyBounded(stream, archive, specification.compressedBytes) }
            check(bytes == specification.compressedBytes && hash(archive) == name) { "AIP checksum or length mismatch" }
            val contents = Files.createDirectory(staging.resolve("payload"))
            extract(archive, contents, specification.uncompressedBytes)
            verify(contents)
            val damaged = privateStore.resolve("damaged-$name")
            deleteTree(damaged)
            if (Files.exists(destination, NOFOLLOW_LINKS)) Files.move(destination, damaged, ATOMIC_MOVE)
            Files.move(contents, destination, ATOMIC_MOVE)
            activate(name, previous)
            deleteTree(damaged)
            return@locked destination
        } finally {
            deleteTree(staging)
        }
    }

    private inline fun <T> locked(action: () -> T): T {
        synchronized(INSTALL_LOCK) {
            Files.createDirectories(privateStore)
            FileChannel.open(lockFile, CREATE, WRITE).use { file ->
                file.lock().use { return action() }
            }
        }
    }

    private fun pointers(): List<String> =
        if (Files.isRegularFile(marker, NOFOLLOW_LINKS)) marker.toFile().readLines().take(2).filter(gate::matches)
        else emptyList()

    private fun activate(current: String, previous: String?) {
        if (pointers().firstOrNull() == current) return
        val staged = privateStore.resolve("active.pending")
        Files.deleteIfExists(staged)
        Files.write(staged, listOfNotNull(current, previous), CREATE_NEW, WRITE)
        FileChannel.open(staged, WRITE).use { it.force(true) }
        Files.move(staged, marker, ATOMIC_MOVE, REPLACE_EXISTING)
    }

    private fun extract(archive: Path, output: Path, expectedBytes: Long) {
        var remaining = expectedBytes
        val entries = mutableSetOf<String>()
        fun into(name: String, stream: InputStream) {
            check(safe.matches(name) && entries.add(name) && entries.size <= 128) { "Unexpected archive entry" }
            val file = output.resolve(name)
            Files.createDirectories(file.parent)
            remaining -= copyBounded(stream, file, remaining)
        }
        BufferedInputStream(Files.newInputStream(archive)).use { source ->
            ZstdInputStream(source).use { decompressed ->
                TarArchiveInputStream(decompressed).use { tar ->
                    while (true) {
                        val entry = tar.nextEntry ?: break
                        check(entry.isFile && !entry.isLink && !entry.isSymbolicLink && !entry.isSparse)
                        into(entry.name, tar)
                    }
                }
            }
        }
        check(remaining == 0L) { "AIP unpacked length mismatch" }
    }

    private fun verify(directory: Path) {
        val sums = directory.resolve("SHA256SUMS")
        check(Files.isRegularFile(sums, NOFOLLOW_LINKS) && Files.size(sums) in 1..32768)
        val verified = HashSet<String>()
        for (line in sums.toFile().readLines()) {
            val values = line.split("  ", limit = 2)
            check(values.size == 2)
            val (expected, name) = values
            check(gate.matches(expected) && safe.matches(name) && name != "SHA256SUMS" && verified.add(name))
            val file = directory.resolve(name)
            check(Files.isRegularFile(file, NOFOLLOW_LINKS) && hash(file) == expected) { "Invalid AIP payload: $name" }
        }
        check(setOf("manifest.json", "configuration.json").all(verified::contains))
        Files.walk(directory).use { paths ->
            val actual = paths.filter { !Files.isDirectory(it, NOFOLLOW_LINKS) }
                .map { directory.relativize(it).toString() }.collect(java.util.stream.Collectors.toSet())
            check(actual == verified + "SHA256SUMS") { "Unmanifested AIP payload" }
        }
    }

    private fun copyBounded(source: InputStream, destination: Path, limit: Long): Long {
        return FileChannel.open(destination, CREATE_NEW, WRITE).use { file ->
            val output = java.nio.channels.Channels.newOutputStream(file)
            val chunk = ByteArray(128 * 1024)
            var bytes = 0L
            while (true) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                val count = source.read(chunk)
                if (count < 0) break
                bytes += count
                check(bytes <= limit) { "AIP member exceeds declared length" }
                output.write(chunk, 0, count)
            }
            file.force(true)
            bytes
        }
    }

    private fun deleteTree(path: Path) {
        if (!Files.exists(path, NOFOLLOW_LINKS)) return
        Files.walk(path).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
    }

    companion object { private val INSTALL_LOCK = Any() }
}
