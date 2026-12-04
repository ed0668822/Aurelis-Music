// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import kotlinx.serialization.json.*

enum class ListeningAction { PLAY, SKIP, FAVORITE, UNFAVORITE, REPEAT, SEARCH }

data class ListeningEvent(val artist: String, val album: String? = null, val action: ListeningAction, val time: Long) {
    init { require(artist.length in 1..200 && (album?.length ?: 0) <= 200 && time >= 0) }
}

data class ListeningSnapshot(val revision: Long, val events: List<ListeningEvent>) {
    internal fun observations(): List<Observation> =
        events.groupBy { it.artist to it.album }.map { (identity, stream) ->
            Observation(identity.first, identity.second,
                stream.count { it.action == ListeningAction.PLAY || it.action == ListeningAction.REPEAT },
                stream.count { it.action == ListeningAction.SKIP },
                if (stream.lastOrNull {
                        it.action == ListeningAction.FAVORITE || it.action == ListeningAction.UNFAVORITE
                    }?.action == ListeningAction.FAVORITE) 1 else 0,
                stream.last().time,
            )
        }

    internal fun features(): FloatArray {
        val counts = FloatArray(8)
        events.takeLast(128).forEach {
            counts[it.action.ordinal] += 1
            val bucket = 6 + ((31 * it.artist.hashCode() + (it.album?.hashCode() ?: 0)) and 1)
            counts[bucket] += 1
        }
        return counts.map { kotlin.math.ln1p(it) / 5f }.toFloatArray()
    }
}

class LocalProfile(private val privateDirectory: Path) {
    private val current = privateDirectory.resolve("listening.json")
    private val previous = privateDirectory.resolve("listening.previous")

    @Synchronized
    fun read(): ListeningSnapshot {
        for (location in listOf(current, previous)) {
            if (!Files.isRegularFile(location)) continue
            val parsed = runCatching { readChecked(location) }.getOrNull()
            if (parsed != null) return parsed
        }
        check(!Files.exists(current) && !Files.exists(previous)) { "Listening profile recovery failed" }
        return ListeningSnapshot(0, emptyList())
    }

    @Synchronized
    fun record(event: ListeningEvent): ListeningSnapshot {
        val snapshot = read()
        val next = ListeningSnapshot(Math.addExact(snapshot.revision, 1), (snapshot.events + event).takeLast(4096))
        val payload = buildJsonObject {
            put("schema", 2)
            put("revision", next.revision)
            put("events", buildJsonArray {
                for (item in next.events) add(buildJsonObject {
                    put("artist", item.artist); item.album?.let { put("album", it) }
                    put("action", item.action.name); put("time", item.time)
                })
            })
        }.toString()
        Files.createDirectories(privateDirectory)
        val temp = Files.createTempFile(privateDirectory, "profile-", ".pending")
        try {
            temp.toFile().writeText(buildJsonObject { put("sha256", digest(payload)); put("payload", payload) }.toString())
            FileChannel.open(temp, WRITE).use { it.force(true) }
            if (Files.isRegularFile(current) && runCatching { readChecked(current) }.isSuccess) {
                Files.move(current, previous, ATOMIC_MOVE, REPLACE_EXISTING)
            }
            Files.move(temp, current, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
        return next
    }

    @Synchronized
    fun erase(confirmed: Boolean) {
        require(confirmed) { "Explicit confirmation required to erase the local profile" }
        Files.deleteIfExists(previous)
        Files.deleteIfExists(current)
        if (Files.isDirectory(privateDirectory)) Files.newDirectoryStream(privateDirectory, "profile-*.pending").use {
            it.forEach(Files::deleteIfExists)
        }
    }

    private fun readChecked(location: Path): ListeningSnapshot {
        check(Files.size(location) <= 3L * 1024 * 1024)
        val wrapper = readJson(location)
        val raw = wrapper.text("payload")
        check(digest(raw) == wrapper.text("sha256"))
        val content = Json.parseToJsonElement(raw).jsonObject
        val schema = content.int("schema")
        check(schema in 1..2)
        val revision = content.long("revision")
        val events = content.getValue("events").jsonArray
        check(revision >= 0 && events.size <= 4096)
        return ListeningSnapshot(revision, events.map {
            val event = it.jsonObject
            val action = event.text(if (schema == 1) "type" else "action").uppercase()
            ListeningEvent(event.text("artist"), event["album"]?.jsonPrimitive?.contentOrNull,
                ListeningAction.valueOf(action), event.long("time"))
        })
    }

    private fun digest(value: String) = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
}
