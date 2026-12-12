// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import android.content.Context
import com.music.aurelis.intelligence.unified.Aui2ModelCatalog
import com.music.aurelis.intelligence.unified.Aui2RuntimeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class IntelligenceModelAudit(
    val installedBytes: Long?,
    val sha256: String?,
    val runtimeVersion: String?,
    val verifiedModelCount: Int = 0,
    val totalModelCount: Int = Aui2ModelCatalog.specs.size,
) {
    val assetValid: Boolean
        get() = installedBytes != null && installedBytes > 0L && verifiedModelCount > 0

    companion object {
        suspend fun inspect(context: Context): IntelligenceModelAudit = withContext(Dispatchers.IO) {
            val verification = Aui2RuntimeState.refresh(context, verifyAgain = true)
            val summary = verification.summary
            val verified = verification.verifiedCurrent && summary != null
            Aui2RuntimeState.checkOnnx()
            IntelligenceModelAudit(
                installedBytes = summary?.verifiedBytes?.takeIf { verified },
                sha256 = Aui2ModelCatalog.RANKER_SHA256.takeIf { verified },
                runtimeVersion = Aui2RuntimeState.onnxState.value.version,
                verifiedModelCount = summary?.verifiedCount ?: 0,
                totalModelCount = summary?.totalCount ?: Aui2ModelCatalog.specs.size,
            )
        }
    }
}
