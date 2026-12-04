// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.learning

import com.music.aurelis.streamintelligence.validation.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Terminal validated outcomes only. The host owns an attempt token, not a track ID. */
class LearningFeedback(private val store: ExperienceStore) {
    class Attempt internal constructor(
        internal val arm: EligibleArm,
        internal val context: LearningContext,
        internal val generation: Long,
    ) {
        internal var committed = false
    }
    fun begin(arm: EligibleArm, context: LearningContext) = Attempt(arm, context, store.generation())

    suspend fun complete(attempt: Attempt, snapshot: ValidationSnapshot, latencyMs: Int): Boolean =
        withContext(Dispatchers.IO) {
            synchronized(attempt) {
                if (attempt.committed) return@synchronized false
                val row = when (snapshot.state) {
                    ValidationState.FINISHED -> {
                        if (snapshot.failure != null || snapshot.evidence.size != Evidence.entries.size) return@synchronized false
                        Experience(attempt.arm.arm, attempt.context, attempt.arm.version, true,
                            snapshot.stableMs >= 10_000, latencyMs)
                    }
                    ValidationState.FAILED -> {
                        val code = snapshot.failure?.takeIf { it.penalizesProvider } ?: return@synchronized false
                        Experience(attempt.arm.arm, attempt.context, attempt.arm.version, false, false, latencyMs, code)
                    }
                    else -> return@synchronized false
                }
                val stored = store.appendIfCurrent(row, attempt.generation)
                attempt.committed = true
                stored
            }
        }
}
