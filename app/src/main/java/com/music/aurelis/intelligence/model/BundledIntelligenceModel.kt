// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

/** Build-verified CED-Mini candidate shipped as one read-only APK asset. */
internal object BundledIntelligenceModel {
    const val VERSION = 1
    const val PARAMETERS = 9_560_704
    const val SIZE_BYTES = 38_464_640L
    const val SHA_256 = "a5cbed99d4c99f5b30b43c6ce5a2d6b2c70833cc66885139f4f0d48c3a3b2929"
    const val ASSET_PATH = "aurelis_models/ced-mini-fp32-v1.onnx"

    // Inclusion alone does not validate the ONNX runtime or enable Intelligence.
    const val runtimeReady = false
}
