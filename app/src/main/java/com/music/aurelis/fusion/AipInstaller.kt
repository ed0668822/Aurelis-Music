// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import com.github.luben.zstd.ZstdInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.IOException
import java.security.MessageDigest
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

data class AipExpectation(
    val sha256: String,
    val compressedBytes: Long,
    val uncompressedBytes: Long,
    val sumsSha256: String,
) {
    init {
        require(listOf(sha256, sumsSha256).all { it.matches(Regex("[0-9a-f]{64}")) })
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
    ): CompletableFuture<Path> = CompletableFuture.supplyAsync({ install(specification, openAsset = openAsset) }, executor)

    internal enum class Stage { PRIVATE_STORAGE, ARCHIVE, EXTRACT, PAYLOAD, ACTIVATE }

    internal fun recoverActive(specification: AipExpectation): Path? = locked {
        (listOf(specification.sha256) + pointers()).distinct().firstNotNullOfOrNull { name ->
            val directory = privateStore.resolve(name)
            directory.takeIf { isVerified(directory, specification.sumsSha256.takeIf { name == specification.sha256 }) }
        }
    }

    internal fun install(
        specification: AipExpectation,
        verifyBundled: Boolean = false,
        onStage: (Stage) -> Unit = {},
        openAsset: () -> InputStream,
    ): Path = locked {
        val name = specification.sha256
        val destination = privateStore.resolve(name)
        onStage(Stage.PAYLOAD)
        if (isVerified(destination, specification.sumsSha256)) {
            if (verifyBundled) {
                onStage(Stage.ARCHIVE)
                openAsset().use { verifyArchive(it, specification) }
            }
            onStage(Stage.ACTIVATE)
            val previous = pointers().firstOrNull { it != name && isVerified(privateStore.resolve(it)) }
            activate(name, previous)
            return@locked destination
        }

        onStage(Stage.PRIVATE_STORAGE)
        val staging = privateStore.resolve("stage-$name")
        deleteTree(staging)
        val required = specification.uncompressedBytes + 16L * 1024 * 1024
        val available = privateStore.toFile().usableSpace
        if (available < required) throw IOException("Insufficient private storage: $available bytes available, $required required")
        try {
            onStage(Stage.ARCHIVE)
            openAsset().use { verifyArchive(it, specification) }
            onStage(Stage.EXTRACT)
            Files.createDirectory(staging)
            // The bundled AssetManager stream can be reopened. The pinned checksum
            // manifest authenticates the extracted bytes from this second stream.
            openAsset().use { extract(it, staging, specification.uncompressedBytes) }
            onStage(Stage.PAYLOAD)
            verify(staging, specification.sumsSha256)
            onStage(Stage.ACTIVATE)
            val previous = pointers().firstOrNull { it != name && isVerified(privateStore.resolve(it)) }
            val damaged = privateStore.resolve("damaged-$name")
            deleteTree(damaged)
            if (Files.exists(destination, NOFOLLOW_LINKS)) Files.move(destination, damaged, ATOMIC_MOVE)
            Files.move(staging, destination, ATOMIC_MOVE)
            activate(name, previous)
            runCatching { deleteTree(damaged) }
            destination
        } finally {
            runCatching { deleteTree(staging) }
        }
    }

    private fun isVerified(path: Path, sumsSha256: String? = null): Boolean =
        try {
            verify(path, sumsSha256)
            true
        } catch (_: IOException) {
            false
        } catch (_: IllegalStateException) {
            false
        }

    private fun verifyArchive(source: InputStream, specification: AipExpectation) {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = ByteArray(128 * 1024)
        var read = 0L
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val count = source.read(bytes)
            if (count < 0) break
            read += count
            check(read <= specification.compressedBytes) { "AIP archive exceeds declared length" }
            digest.update(bytes, 0, count)
        }
        check(read == specification.compressedBytes &&
            digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == specification.sha256
        ) { "AIP checksum or length mismatch" }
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
        if (Files.isRegularFile(marker, NOFOLLOW_LINKS) && Files.size(marker) in 1..132) {
            marker.toFile().useLines { lines -> lines.take(2).filter(gate::matches).toList() }
        } else emptyList()

    private fun activate(current: String, previous: String?) {
        if (pointers().firstOrNull() == current) return
        val staged = privateStore.resolve("active.pending")
        Files.deleteIfExists(staged)
        Files.write(staged, listOfNotNull(current, previous), CREATE_NEW, WRITE)
        FileChannel.open(staged, WRITE).use { it.force(true) }
        Files.move(staged, marker, ATOMIC_MOVE, REPLACE_EXISTING)
    }

    private fun extract(source: InputStream, output: Path, expectedBytes: Long) {
        var remaining = expectedBytes
        val entries = mutableSetOf<String>()
        fun into(name: String, stream: InputStream) {
            check(safe.matches(name) && entries.add(name) && entries.size <= 128) { "Unexpected archive entry" }
            val file = output.resolve(name)
            Files.createDirectories(file.parent)
            remaining -= copyBounded(stream, file, remaining)
        }
        ZstdInputStream(BufferedInputStream(source)).use { decompressed ->
            TarArchiveInputStream(decompressed).use { tar ->
                while (true) {
                    val entry = tar.nextEntry ?: break
                    check(entry.isFile && !entry.isLink && !entry.isSymbolicLink && !entry.isSparse) {
                        "Unsupported AIP TAR entry: ${entry.name}"
                    }
                    into(entry.name, tar)
                }
            }
        }
        check(remaining == 0L) { "AIP unpacked length mismatch" }
    }

    private fun verify(directory: Path, expectedSums: String?) {
        check(Files.isDirectory(directory, NOFOLLOW_LINKS)) { "Missing private AIP directory" }
        val sums = directory.resolve("SHA256SUMS")
        check(Files.isRegularFile(sums, NOFOLLOW_LINKS) && Files.size(sums) in 1..32768) {
            "Missing or invalid AIP checksum manifest"
        }
        check(expectedSums == null || hash(sums) == expectedSums) { "AIP checksum manifest does not match the bundled release" }
        val verified = HashSet<String>()
        for (line in sums.toFile().readLines()) {
            val values = line.split("  ", limit = 2)
            check(values.size == 2) { "Malformed AIP checksum entry" }
            val (expected, name) = values
            check(gate.matches(expected) && safe.matches(name) && name != "SHA256SUMS" && verified.add(name)) {
                "Invalid or duplicate AIP checksum entry: $name"
            }
            val file = directory.resolve(name)
            check((file.parent == directory || Files.isDirectory(file.parent, NOFOLLOW_LINKS)) &&
                Files.isRegularFile(file, NOFOLLOW_LINKS) && hash(file) == expected) { "Invalid AIP payload: $name" }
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
