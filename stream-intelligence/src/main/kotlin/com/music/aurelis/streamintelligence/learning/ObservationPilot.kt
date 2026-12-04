// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.learning

import com.music.aurelis.streamintelligence.validation.Evidence
import com.music.aurelis.streamintelligence.validation.FailureCode
import com.music.aurelis.streamintelligence.validation.ValidationSnapshot
import com.music.aurelis.streamintelligence.validation.ValidationState
import java.io.File
import java.io.OutputStream
import java.util.UUID

/** Host-supplied aliases belong to the reviewed pilot corpus, never to an account or a media locator. */
data class PilotSample(
    val providerId: String,
    val providerVersion: String,
    val recordingGroup: UUID,
    val sessionGroup: UUID,
    val dayGroup: UUID,
    val normalizedFeatures: List<Double>,
    val resolveMs: Int,
    val requestStartedMs: Long,
    val quality: Double? = null,
    val cpuMs: Double? = null,
    val ramDeltaMiB: Double? = null,
    val attemptId: UUID = UUID.randomUUID(),
) {
    init {
        require(providerId.matches(Regex("[a-z0-9_-]{1,40}")))
        require(providerVersion.matches(Regex("[A-Za-z0-9._-]{1,32}")))
        require(normalizedFeatures.size == 64 && normalizedFeatures.all { it in 0.0..1.0 })
        require(resolveMs in 0..60_000 && requestStartedMs >= 0L)
        require(quality == null || quality in 0.0..1.0)
        require(cpuMs == null || cpuMs in 0.0..10_000.0)
        require(ramDeltaMiB == null || ramDeltaMiB in 0.0..512.0)
    }
}

/** Optional local drafts, kept apart from adaptive state and usable only after independent review. */
class ObservationPilot(private val directory: File, private val approvedProviders: () -> Set<String>) {
    private val file = File(directory, "pilot-draft-v1.jsonl")
    private val staged = File(directory, "pilot-draft-v1.tmp")

    @set:Synchronized
    @Volatile
    var enabled = false

    @Synchronized
    fun count(): Int = if (file.isFile) file.useLines { it.count() } else 0

    @Synchronized
    fun record(sample: PilotSample, outcome: ValidationSnapshot): Boolean {
        if (!enabled || sample.providerId !in approvedProviders()) return false
        if (outcome.state != ValidationState.FINISHED && outcome.state != ValidationState.FAILED) return false
        if (Evidence.AUTHORIZATION !in outcome.evidence) return false
        if (outcome.failure == FailureCode.E018) return false
        val prefix = """{"observation_id":"${sample.attemptId}","""
        if (file.isFile && file.useLines { lines -> lines.any { it.startsWith(prefix) } }) return false
        val firstAudioMs = outcome.firstConfirmedAtMs?.minus(sample.requestStartedMs)
            ?.takeIf { it in sample.resolveMs.toLong()..60_000L }
        val audible = firstAudioMs != null && outcome.evidence.containsAll(Evidence.entries)
        if (outcome.state == ValidationState.FINISHED && (!audible || outcome.failure != null)) return false
        val stable = audible && outcome.stableMs >= 10_000
        val transient = outcome.failure in setOf(FailureCode.E006, FailureCode.E007, FailureCode.E012, FailureCode.E017)
        val labels = listOf(
            if (audible) 1 else 0, sample.resolveMs, firstAudioMs.takeIf { audible },
            if (stable) 1 else 0, sample.quality.takeIf { audible }, sample.cpuMs, sample.ramDeltaMiB,
            if (transient) 1 else 0,
        )
        val row = """{"observation_id":"${sample.attemptId}","recording_group":"${sample.recordingGroup}","session_group":"${sample.sessionGroup}","day_group":"${sample.dayGroup}","provider":"${sample.providerId}","provider_version":"${sample.providerVersion}","features":${sample.normalizedFeatures},"labels":$labels}""" + "\n"
        return persist(row)
    }

    private fun persist(row: String): Boolean {
        val bytes = row.toByteArray(Charsets.UTF_8)
        if (file.length() + bytes.size > ExperienceStore.MAX_BYTES || count() >= 10_000) return false
        check(directory.isDirectory || directory.mkdirs())
        try {
            staged.outputStream().use { out ->
                if (file.isFile) file.inputStream().use { it.copyTo(out) }
                out.write(bytes)
                out.fd.sync()
            }
            java.nio.file.Files.move(staged.toPath(), file.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally {
            java.nio.file.Files.deleteIfExists(staged.toPath())
        }
        return true
    }

    @Synchronized
    fun export(output: OutputStream): Boolean {
        if (!enabled || !file.isFile) return false
        file.inputStream().use { it.copyTo(output) }
        return true
    }

    @Synchronized
    fun clear(confirmed: Boolean): Boolean {
        if (!confirmed) return false
        java.nio.file.Files.deleteIfExists(staged.toPath())
        java.nio.file.Files.deleteIfExists(file.toPath())
        return true
    }
}
