// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence

/**
 * Phase A identity only. No model, runtime, provider, IO, or playback side effects.
 * The app does not depend on this module yet.
 */
object StreamIntelligenceBoundary {
    const val ENGINE_VERSION = "1.0"
    const val MODEL_ASSET_DIRECTORY = "aurelis_stream_intelligence"
    const val PRIVATE_STORAGE_DIRECTORY = "stream_intelligence"
    const val PREFERENCES_NAMESPACE = "asi_operational_v1"
    const val ENABLED_BY_DEFAULT = false
}
