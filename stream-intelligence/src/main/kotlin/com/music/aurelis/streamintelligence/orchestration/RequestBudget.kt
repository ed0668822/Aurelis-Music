// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.orchestration

/** Limits are per orchestrator instance. ResourceGovernor integration is a later phase. */
data class RequestBudget(
    val maxConcurrentRequests: Int = 2,
    val maxAttempts: Int = 3,
    val totalTimeoutMs: Long = 4_000,
    val attemptTimeoutMs: Long = 1_500,
    val cleanupTimeoutMs: Long = 250,
    val parallelProviders: Boolean = false,
    val qualityWindowMs: Long = 120,
    val hedgeDelayMs: Long = 0,
) {
    init {
        require(maxConcurrentRequests in 1..(if (parallelProviders) 8 else 3))
        require(qualityWindowMs in 0..500)
        require(maxAttempts in 1..8)
        require(totalTimeoutMs in 1..60_000)
        require(attemptTimeoutMs in 1..totalTimeoutMs)
        require(cleanupTimeoutMs in 1..2_000)
        require(hedgeDelayMs in 0..totalTimeoutMs)
    }
}
