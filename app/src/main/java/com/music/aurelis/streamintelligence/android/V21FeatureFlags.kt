// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.android

import android.content.Context
import android.content.SharedPreferences
import com.music.aurelis.streamintelligence.StreamIntelligenceBoundary

/**
 * Immutable snapshot of Stream Intelligence V2.1 internal feature flags.
 *
 * Every flag defaults to `false` and is stored strictly inside the isolated
 * [StreamIntelligenceBoundary.PREFERENCES_NAMESPACE] preference file.
 * Remote telemetry is explicitly excluded from V2.1 authorization: there is no
 * telemetry flag, endpoint, or sender in this registry.
 */
internal data class V21FeatureFlagSnapshot(
    val p0DiagnosticCapture: Boolean = false,
    val p1StrictMetadataIdentity: Boolean = false,
    val p2DeterministicSelector: Boolean = false,
    val p2PassiveObserver: Boolean = false,
    val p3RecoveryPilot: Boolean = false,
    val p5AcousticPrototype: Boolean = false,
    val p6LocalLearning: Boolean = false,
    val p7DualSelectorRollbackReady: Boolean = false,
) {
    val allDisabled: Boolean
        get() = !p0DiagnosticCapture &&
            !p1StrictMetadataIdentity &&
            !p2DeterministicSelector &&
            !p2PassiveObserver &&
            !p3RecoveryPilot &&
            !p5AcousticPrototype &&
            !p6LocalLearning &&
            !p7DualSelectorRollbackReady
}

/**
 * Centralized reversible gate for V2.1 (P0–P7) components.
 *
 * All functions return `false` until explicitly initialized and toggled on
 * during authorized validation. Calling [disableAll] immediately reverts every
 * flag back to `false` without touching playback history, statistics, or UI.
 */
internal object V21FeatureFlags {
    const val KEY_P0_DIAGNOSTIC_CAPTURE = "v21_p0_diagnostic_capture"
    const val KEY_P1_STRICT_METADATA_IDENTITY = "v21_p1_strict_metadata_identity"
    const val KEY_P2_DETERMINISTIC_SELECTOR = "v21_p2_deterministic_selector"
    const val KEY_P2_PASSIVE_OBSERVER = "v21_p2_passive_observer"
    const val KEY_P3_RECOVERY_PILOT = "v21_p3_recovery_pilot"
    const val KEY_P5_ACOUSTIC_PROTOTYPE = "v21_p5_acoustic_prototype"
    const val KEY_P6_LOCAL_LEARNING = "v21_p6_local_learning"
    const val KEY_P7_DUAL_SELECTOR_ROLLBACK_READY = "v21_p7_dual_selector_rollback_ready"

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var current: V21FeatureFlagSnapshot = V21FeatureFlagSnapshot()

    fun snapshot(): V21FeatureFlagSnapshot = current

    fun isP0DiagnosticCaptureEnabled(): Boolean = current.p0DiagnosticCapture

    fun isP1StrictMetadataIdentityEnabled(): Boolean = current.p1StrictMetadataIdentity

    fun isP2DeterministicSelectorEnabled(): Boolean = current.p2DeterministicSelector

    fun isP2PassiveObserverEnabled(): Boolean = current.p2PassiveObserver

    fun isP3RecoveryPilotEnabled(): Boolean = current.p3RecoveryPilot

    fun isP5AcousticPrototypeEnabled(): Boolean = current.p5AcousticPrototype

    fun isP6LocalLearningEnabled(): Boolean = current.p6LocalLearning

    fun isP7DualSelectorRollbackReadyEnabled(): Boolean = current.p7DualSelectorRollbackReady

    @Synchronized
    fun initialize(context: Context) {
        val store = context.applicationContext.getSharedPreferences(
            StreamIntelligenceBoundary.PREFERENCES_NAMESPACE,
            Context.MODE_PRIVATE,
        )
        prefs = store
        current = V21FeatureFlagSnapshot(
            p0DiagnosticCapture = store.getBoolean(KEY_P0_DIAGNOSTIC_CAPTURE, false),
            p1StrictMetadataIdentity = store.getBoolean(KEY_P1_STRICT_METADATA_IDENTITY, false),
            p2DeterministicSelector = store.getBoolean(KEY_P2_DETERMINISTIC_SELECTOR, false),
            p2PassiveObserver = store.getBoolean(KEY_P2_PASSIVE_OBSERVER, false),
            p3RecoveryPilot = store.getBoolean(KEY_P3_RECOVERY_PILOT, false),
            p5AcousticPrototype = store.getBoolean(KEY_P5_ACOUSTIC_PROTOTYPE, false),
            p6LocalLearning = store.getBoolean(KEY_P6_LOCAL_LEARNING, false),
            p7DualSelectorRollbackReady = store.getBoolean(KEY_P7_DUAL_SELECTOR_ROLLBACK_READY, false),
        )
    }

    @Synchronized
    fun update(next: V21FeatureFlagSnapshot) {
        current = next
        prefs?.edit()
            ?.putBoolean(KEY_P0_DIAGNOSTIC_CAPTURE, next.p0DiagnosticCapture)
            ?.putBoolean(KEY_P1_STRICT_METADATA_IDENTITY, next.p1StrictMetadataIdentity)
            ?.putBoolean(KEY_P2_DETERMINISTIC_SELECTOR, next.p2DeterministicSelector)
            ?.putBoolean(KEY_P2_PASSIVE_OBSERVER, next.p2PassiveObserver)
            ?.putBoolean(KEY_P3_RECOVERY_PILOT, next.p3RecoveryPilot)
            ?.putBoolean(KEY_P5_ACOUSTIC_PROTOTYPE, next.p5AcousticPrototype)
            ?.putBoolean(KEY_P6_LOCAL_LEARNING, next.p6LocalLearning)
            ?.putBoolean(KEY_P7_DUAL_SELECTOR_ROLLBACK_READY, next.p7DualSelectorRollbackReady)
            ?.apply()
    }

    /** Immediately reverts every V2.1 flag to `false`. */
    @Synchronized
    fun disableAll() {
        update(V21FeatureFlagSnapshot())
    }
}
