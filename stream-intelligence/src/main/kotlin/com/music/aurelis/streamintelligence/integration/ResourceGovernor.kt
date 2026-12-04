// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.integration

enum class PerformanceProfile { SAVER, BALANCED, MAXIMUM, AUTOMATIC }
enum class WorkKind { FOREGROUND_RESOLVE, PRELOAD, NEURAL_INFERENCE, LEARNING }
data class ResourceSnapshot(
    val availableRamMiB: Int,
    val thermalSeverity: Int,
    val batterySaver: Boolean,
    val playbackAtRisk: Boolean,
    val availableCpuThreads: Int,
) {
    init { require(availableRamMiB >= 0 && thermalSeverity in 0..6 && availableCpuThreads >= 0) }
}

/** Advisory ASI-only admission; does not change central runtime, OS priorities or audio scheduling. */
class ResourceGovernor {
    private val inUse = mutableMapOf<WorkKind, Int>()

    @Synchronized fun acquire(kind: WorkKind, profile: PerformanceProfile, resources: ResourceSnapshot): Permit? {
        val risky = resources.availableRamMiB < 128 || resources.thermalSeverity >= 3 || resources.playbackAtRisk
        if (risky && kind != WorkKind.FOREGROUND_RESOLVE) return null
        if (resources.availableRamMiB < 64 || resources.thermalSeverity >= 5 || resources.availableCpuThreads == 0) return null
        val cap = if (risky || resources.batterySaver) 1 else when (profile) {
            PerformanceProfile.SAVER -> 1
            PerformanceProfile.BALANCED -> 2
            PerformanceProfile.MAXIMUM -> 3
            PerformanceProfile.AUTOMATIC -> if (resources.availableRamMiB >= 512 && resources.availableCpuThreads >= 4) 2 else 1
        }
        val active = inUse.values.sum()
        if (active >= minOf(cap, resources.availableCpuThreads)) return null
        if (kind == WorkKind.NEURAL_INFERENCE && (inUse[kind] ?: 0) >= 1) return null
        if (kind == WorkKind.LEARNING && (inUse[kind] ?: 0) >= 1) return null
        inUse[kind] = (inUse[kind] ?: 0) + 1
        return Permit(this, kind)
    }

    class Permit internal constructor(private val owner: ResourceGovernor, private val kind: WorkKind) : AutoCloseable {
        private var closed = false
        @Synchronized override fun close() {
            if (!closed) { owner.release(kind); closed = true }
        }
    }
    @Synchronized private fun release(kind: WorkKind) {
        val count = inUse[kind] ?: return
        if (count <= 1) inUse.remove(kind) else inUse[kind] = count - 1
    }
}
