// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import android.content.Context

/**
 * 32-bit (armeabi-v7a) no-op stub: LiteRT-LM is excluded from 32-bit builds
 * because Aurelis Unified Intelligence 2.0 requires a 64-bit runtime.
 */
internal class LiteRtFunctionGemmaEngine(
    @Suppress("UNUSED_PARAMETER") context: Context,
    @Suppress("UNUSED_PARAMETER") backendPreference: FunctionGemmaBackendPreference = FunctionGemmaBackendPreference.CPU,
) : FunctionGemmaEngine {
    override val isLoaded: Boolean = false
    override val activeBackend: String = "UNAVAILABLE_32BIT"

    fun warmUp(): Boolean = false

    override suspend fun inferToolCall(prompt: String): RawModelToolResponse? = null

    override fun close() = Unit
}
