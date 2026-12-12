// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.learning

import com.music.aurelis.streamintelligence.validation.FailureCode
import kotlin.math.ln
import kotlin.math.sqrt

data class ProviderStatistics(val attempts: Int, val confirmed: Int, val stable: Int, val meanLatencyMs: Double)
data class EligibleArm(val arm: ProviderArm, val version: String)
data class ArmScore(val candidate: EligibleArm, val score: Double, val samples: Int)

/** No exploration outside the caller's already authorized and resource-eligible set. */
object ContextualBandit {
    private const val transientWindowMs = 900_000L

    fun statistics(
        rows: List<Experience>,
        context: LearningContext,
        arm: EligibleArm,
        nowMs: Long = System.currentTimeMillis(),
    ): ProviderStatistics {
        val r = rows.filter {
            it.context == context && it.arm == arm.arm && it.version == arm.version &&
                (it.failure != FailureCode.E007 || nowMs - it.recordedAtMs in 0..transientWindowMs)
        }
        return ProviderStatistics(r.size, r.count { it.confirmed }, r.count { it.stable },
            if (r.isEmpty()) 0.0 else r.map { it.latencyMs }.average())
    }

    fun rank(rows: List<Experience>, context: LearningContext, eligible: List<EligibleArm>,
             explore: Boolean = false): List<ArmScore> {
        require(eligible.map { it.arm }.distinct().size == eligible.size)
        val total = eligible.sumOf { statistics(rows, context, it).attempts }.coerceAtLeast(1)
        return eligible.map { a ->
            val s = statistics(rows, context, a)
            val success = (s.confirmed + 1.0)/(s.attempts + 2.0)
            val stability = (s.stable + 1.0)/(s.attempts + 2.0)
            val speed = if (s.attempts == 0) .5 else 1.0 - (s.meanLatencyMs / 4000.0).coerceIn(0.0, 1.0)
            val bonus = if (explore) .1 * sqrt(ln(total + 1.0)/(s.attempts + 1.0)) else 0.0
            ArmScore(a, .6*success + .2*stability + .2*speed + bonus, s.attempts)
        }.sortedWith(compareByDescending<ArmScore> { it.score }.thenBy { eligible.indexOf(it.candidate) })
    }
}
