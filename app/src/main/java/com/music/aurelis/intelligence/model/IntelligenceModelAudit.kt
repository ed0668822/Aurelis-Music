// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import android.content.Context
import com.music.aurelis.fusion.AndroidFusionCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class IntelligenceModelAudit(
    val installedBytes: Long?,
    val sha256: String?,
    val runtimeVersion: String?,
) {
    val assetValid: Boolean
        get() = installedBytes == AndroidFusionCore.ARCHIVE_BYTES && sha256 == AndroidFusionCore.SHA256

    companion object {
        suspend fun inspect(context: Context): IntelligenceModelAudit = withContext(Dispatchers.IO) {
            val verification = AndroidFusionCore.refresh(context, verifyAgain = true)
            val verified = verification.archiveValid == true
            AndroidFusionCore.checkOnnx()
            IntelligenceModelAudit(
                AndroidFusionCore.ARCHIVE_BYTES.takeIf { verified },
                AndroidFusionCore.SHA256.takeIf { verified },
                AndroidFusionCore.onnxState.value.version,
            )
        }
    }
}
