// SPDX-FileCopyrightText: © 2026 Aurelis
package com.music.aurelis.data.listentogether

internal enum class AdmissionResult { Available, Full, Unavailable }

/** In-memory admission-only circuit, using elapsed realtime supplied by the caller.
 *  Full is a valid response, not an outage. Calls are serialized by the creation mutex.
 */
internal class AdmissionCircuit {
    private var failures = 0
    private var openUntilMs = 0L

    fun allow(nowMs: Long): Boolean = nowMs >= openUntilMs

    fun record(result: AdmissionResult, nowMs: Long) {
        if (result != AdmissionResult.Unavailable) {
            failures = 0
            openUntilMs = 0L
            return
        }
        failures = (failures + 1).coerceAtMost(4)
        if (failures >= 2) {
            val delayMs = when (failures) {
                2 -> 15_000L
                3 -> 30_000L
                else -> 60_000L
            }
            openUntilMs = nowMs + delayMs
        }
    }
}
