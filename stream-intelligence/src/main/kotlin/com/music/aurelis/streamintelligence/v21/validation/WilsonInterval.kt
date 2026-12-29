// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21.validation

import kotlin.math.sqrt

data class ConfidenceInterval(
    val lower: Double,
    val upper: Double,
    val pointEstimate: Double,
)

/**
 * Exact two-sided Wilson score confidence interval calculator (D20).
 *
 * Used to determine whether an observed success rate on a representative
 * independent sample provides statistical evidence above 90%.
 */
object WilsonInterval {
    const val Z_95_TWO_SIDED = 1.959963984540054

    fun compute(
        successes: Int,
        trials: Int,
        z: Double = Z_95_TWO_SIDED,
    ): ConfidenceInterval {
        require(trials > 0) { "trials must be positive" }
        require(successes in 0..trials) { "successes must be within 0..trials" }
        require(z > 0.0) { "z must be positive" }

        val n = trials.toDouble()
        val p = successes.toDouble() / n
        val z2 = z * z
        val denominator = 1.0 + z2 / n
        val center = (p + z2 / (2.0 * n)) / denominator
        val margin = (z / denominator) * sqrt((p * (1.0 - p) / n) + (z2 / (4.0 * n * n)))
        return ConfidenceInterval(
            lower = (center - margin).coerceIn(0.0, 1.0),
            upper = (center + margin).coerceIn(0.0, 1.0),
            pointEstimate = p,
        )
    }
}
