// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.android

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.music.aurelis.streamintelligence.StreamIntelligenceBoundary
import com.music.aurelis.streamintelligence.learning.ExperienceStore
import com.music.aurelis.streamintelligence.learning.ObservationPilot
import com.music.aurelis.streamintelligence.learning.PilotSample
import com.music.aurelis.streamintelligence.providers.AllProviderCandidates
import com.music.aurelis.streamintelligence.validation.ValidationSnapshot
import com.music.aurelis.streamintelligence.validation.AudioValidationEngine
import com.music.aurelis.streamintelligence.validation.Evidence
import com.music.aurelis.streamintelligence.validation.ProviderFailureClassifier
import com.music.aurelis.streamintelligence.api.FailureReason
import com.music.aurelis.streamintelligence.learning.EligibleArm
import com.music.aurelis.streamintelligence.learning.LearningContext
import com.music.aurelis.streamintelligence.learning.LearningFeedback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Installed pilot adapters can supply authenticated measurements once approved. This never starts a provider. */
internal object AsiPilot {
    private const val KEY = "observation_pilot_enabled"
    private data class Store(
        val preferences: SharedPreferences,
        val pilot: ObservationPilot,
        val learning: ExperienceStore,
    ) {
        val feedback = LearningFeedback(learning)
    }
    data class State(val enabled: Boolean = false, val drafts: Int = 0)
    @Volatile private var store: Store? = null
    @Volatile private var generation = 0L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutable = MutableStateFlow(State())
    val state = mutable.asStateFlow()

    suspend fun initialize(context: Context) = withContext(Dispatchers.IO) {
        synchronized(this@AsiPilot) {
            if (store != null) return@synchronized
            val app = context.applicationContext
            val dir = app.noBackupFilesDir.resolve(StreamIntelligenceBoundary.PRIVATE_STORAGE_DIRECTORY)
            val preferences = app.getSharedPreferences(StreamIntelligenceBoundary.PREFERENCES_NAMESPACE, Context.MODE_PRIVATE)
            val pilot = ObservationPilot(dir, AllProviderCandidates::permitsPilot)
            pilot.enabled = preferences.getBoolean(KEY, false)
            store = Store(preferences, pilot, ExperienceStore(dir))
            mutable.value = State(pilot.enabled, pilot.count())
        }
    }

    suspend fun setEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        synchronized(this@AsiPilot) {
            val current = store ?: return@synchronized
            current.pilot.enabled = enabled
            current.preferences.edit().putBoolean(KEY, enabled).apply()
            mutable.value = mutable.value.copy(enabled = enabled)
        }
    }

    fun beginLearning(providerId: String, arm: EligibleArm, context: LearningContext): LearningFeedback.Attempt? {
        if (providerId !in AllProviderCandidates.approvedIds) return null
        return store?.feedback?.begin(arm, context)
    }

    /** Adapter entry point for a classified failure before Media3 receives a candidate.
     * Authorization must already have been independently established by the adapter.
     */
    fun finishResolutionFailure(sample: PilotSample, learning: LearningFeedback.Attempt?,
        validator: AudioValidationEngine, reason: FailureReason) {
        if (!AllProviderCandidates.permitsPilot(sample.providerId, sample.providerVersion) ||
            Evidence.AUTHORIZATION !in validator.snapshot().evidence) return
        val code = ProviderFailureClassifier.fromReason(reason) ?: return
        validator.fail(code)
        finish(sample, learning, validator.snapshot(), sample.resolveMs)
    }

    fun finish(sample: PilotSample?, learning: LearningFeedback.Attempt?, outcome: ValidationSnapshot, latencyMs: Int) {
        if (sample == null && learning == null) return
        val observedGeneration = generation
        scope.launch {
            try {
                if (learning != null) store?.feedback?.complete(learning, outcome, latencyMs)
                if (sample != null) record(sample, outcome, observedGeneration)
            } catch (error: java.io.IOException) {
                android.util.Log.w("AurelisASI", "Local ASI observation could not be saved: ${error.javaClass.simpleName}")
            } catch (error: IllegalStateException) {
                android.util.Log.w("AurelisASI", "Local ASI observation rejected: ${error.javaClass.simpleName}")
            }
        }
    }

    private fun record(sample: PilotSample, outcome: ValidationSnapshot, observedGeneration: Long): Boolean =
        synchronized(this@AsiPilot) {
            if (generation != observedGeneration) return@synchronized false
            val pilot = store?.pilot ?: return@synchronized false
            val accepted = pilot.record(sample, outcome)
            if (accepted) mutable.value = State(pilot.enabled, pilot.count())
            accepted
        }

    suspend fun export(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val pilot = store?.pilot ?: return@withContext false
        context.contentResolver.openOutputStream(uri)?.use(pilot::export) == true
    }

    suspend fun clear(confirmed: Boolean): Boolean = withContext(Dispatchers.IO) {
        synchronized(this@AsiPilot) {
            val current = store ?: return@synchronized false
            if (!confirmed) return@synchronized false
            current.pilot.clear(true)
            current.learning.clear(true)
            generation++
            mutable.value = State(current.pilot.enabled, 0)
            true
        }
    }
}
