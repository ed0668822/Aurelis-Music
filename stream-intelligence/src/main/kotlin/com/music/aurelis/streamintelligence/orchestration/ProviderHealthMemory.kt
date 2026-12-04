// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.orchestration

import com.music.aurelis.streamintelligence.validation.FailureCode

enum class OperationalState { INITIALIZING, HEALTHY, DEGRADED, SUSPENDED, RECOVERING, DISABLED }

data class HealthKey(val serviceId: String, val providerId: String, val version: String, val networkProfile: String)
data class HealthSnapshot(val state: OperationalState, val consecutiveFailures: Int, val untilMs: Long?)

/** Process-local, bounded memory. No content IDs. Persistence is phase H. */
class ProviderHealthMemory(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val initialDelayMs: Long = 60_000,
    private val maxDelayMs: Long = 900_000,
    private val maxEntries: Int = 256,
) {
    init { require(initialDelayMs in 1..maxDelayMs && maxDelayMs <= 86_400_000 && maxEntries > 0) }
    private data class Entry(
        var state: OperationalState = OperationalState.INITIALIZING,
        var failures: Int = 0,
        var delayMs: Long = 0,
        var until: Long = 0,
    )
    private val entries = LinkedHashMap<HealthKey, Entry>()
    private val serviceUntil = LinkedHashMap<String, Long>()

    private fun entry(key: HealthKey): Entry? {
        entries[key]?.let { return it }
        // Fail closed at capacity; never evict an active breaker to admit a new key.
        if (entries.size >= maxEntries) return null
        return Entry().also { entries[key] = it }
    }

    @Synchronized fun tryAcquire(key: HealthKey): Boolean {
        val now = clock()
        if ((serviceUntil[key.serviceId] ?: Long.MIN_VALUE) > now) return false
        val e = entry(key) ?: return false
        return when (e.state) {
            OperationalState.DISABLED, OperationalState.RECOVERING -> false
            OperationalState.SUSPENDED -> if (now >= e.until) {
                e.state = OperationalState.RECOVERING
                true
            } else false
            else -> true
        }
    }

    @Synchronized fun recordSuccess(key: HealthKey) {
        val e = entry(key) ?: return
        if (e.state == OperationalState.DISABLED || e.state == OperationalState.SUSPENDED) return
        e.state = OperationalState.HEALTHY
        e.failures = 0
        e.delayMs = 0
        e.until = 0
    }

    @Synchronized fun recordFailure(key: HealthKey, code: FailureCode, retryAfterMs: Long? = null) {
        require(retryAfterMs == null || retryAfterMs >= 0)
        val now = clock()
        if (code == FailureCode.E005 || retryAfterMs != null) {
            val wait = retryAfterMs ?: initialDelayMs
            val deadline = if (now > Long.MAX_VALUE - wait) Long.MAX_VALUE else now + wait
            serviceUntil.entries.removeAll { it.value <= now }
            // Service keys originate from the bounded registered provider set.
            serviceUntil[key.serviceId] = maxOf(serviceUntil[key.serviceId] ?: Long.MIN_VALUE, deadline)
        }
        val e = entry(key) ?: return
        if (e.state == OperationalState.DISABLED || e.state == OperationalState.SUSPENDED) return
        if (code == FailureCode.E020) {
            e.state = OperationalState.DISABLED
            return
        }
        if (!code.penalizesProvider) {
            if (e.state == OperationalState.RECOVERING) {
                e.state = OperationalState.SUSPENDED
                e.until = now + initialDelayMs
            }
            return
        }
        e.failures = (e.failures + 1).coerceAtMost(3)
        if (e.failures >= 3 || e.state == OperationalState.RECOVERING) {
            e.delayMs = if (e.delayMs == 0L) initialDelayMs else (e.delayMs * 2).coerceAtMost(maxDelayMs)
            e.until = now + e.delayMs
            e.state = OperationalState.SUSPENDED
        } else e.state = OperationalState.DEGRADED
    }

    /** Release a recovery permit if no attributable outcome exists. */
    @Synchronized fun abandon(key: HealthKey) {
        val e = entries[key] ?: return
        if (e.state == OperationalState.RECOVERING) {
            e.state = OperationalState.SUSPENDED
            e.until = clock() + initialDelayMs
        }
    }

    @Synchronized fun snapshot(key: HealthKey): HealthSnapshot {
        val e = entries[key] ?: return HealthSnapshot(OperationalState.INITIALIZING, 0, null)
        return HealthSnapshot(e.state, e.failures, e.until.takeIf { e.state == OperationalState.SUSPENDED })
    }
}
