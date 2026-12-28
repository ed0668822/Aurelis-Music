// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.android

import com.music.aurelis.streamintelligence.v21.validation.CutoverEvidence
import com.music.aurelis.streamintelligence.v21.validation.CutoverReadinessGate
import com.music.aurelis.streamintelligence.v21.validation.CutoverReadinessResult
import com.music.aurelis.streamintelligence.v21.validation.CutoverReadinessStatus

enum class ActiveSelectorMode {
    LEGACY,
    DETERMINISTIC_V21_PILOT,
}

/**
 * Dual-selector rollback controller for V2.1 P7 (D38, D39, D49).
 *
 * Defaults permanently to [ActiveSelectorMode.LEGACY] — cutover is NOT
 * performed by this change. The legacy selector cannot be retired unless
 * [CutoverReadinessGate] reports [CutoverReadinessStatus.READY_FOR_OWNER_APPROVAL]
 * with explicit owner approval and rehearsed rollback.
 */
internal object V21SelectorCutoverController {
    @Volatile
    private var activeMode: ActiveSelectorMode = ActiveSelectorMode.LEGACY

    @Volatile
    private var legacySelectorRetirable: Boolean = false

    fun currentMode(): ActiveSelectorMode = activeMode

    fun canRetireLegacySelector(): Boolean = legacySelectorRetirable

    fun evaluateReadiness(evidence: CutoverEvidence): CutoverReadinessResult =
        CutoverReadinessGate.evaluate(evidence)

    /**
     * Checks whether a requested retirement of the legacy selector is allowed.
     * Never activates the new selector automatically.
     */
    fun canProceedWithCutover(evidence: CutoverEvidence): Boolean {
        val result = CutoverReadinessGate.evaluate(evidence)
        return result.status == CutoverReadinessStatus.READY_FOR_OWNER_APPROVAL &&
            evidence.ownerApprovedCutover &&
            evidence.rollbackRehearsed
    }

    /** Immediately reverts every V2.1 flag to `false` and restores [ActiveSelectorMode.LEGACY]. */
    @Synchronized
    fun rollbackToLegacy() {
        V21FeatureFlags.disableAll()
        V21PassiveObserverBridge.reset()
        V21LocalLearningBridge.revertToFixedRules()
        activeMode = ActiveSelectorMode.LEGACY
        legacySelectorRetirable = false
    }
}
