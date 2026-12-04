// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.android

import android.content.Context
import android.content.SharedPreferences
import com.music.aurelis.streamintelligence.StreamIntelligenceBoundary
import com.music.aurelis.streamintelligence.diagnostics.PlaybackDiagnosticEvent
import com.music.aurelis.streamintelligence.diagnostics.PlaybackDiagnostics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Independent opt-in. No provider calls, upload or persistent playback history. */
internal object AsiDiagnostics {
    private const val KEY = "diagnostics_enabled"
    private var prefs: SharedPreferences? = null
    private val counters = PlaybackDiagnostics()
    private val mutable = MutableStateFlow(counters.snapshot())
    val state = mutable.asStateFlow()

    @Synchronized fun initialize(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences(
            StreamIntelligenceBoundary.PREFERENCES_NAMESPACE, Context.MODE_PRIVATE)
        prefs = store
        mutable.value = counters.enable(store.getBoolean(KEY, false))
    }
    @Synchronized fun setEnabled(value: Boolean) {
        val store = prefs ?: return
        store.edit().putBoolean(KEY, value).apply()
        mutable.value = counters.enable(value)
    }
    @Synchronized fun attached(value: Boolean) { mutable.value = counters.attach(value) }
    @Synchronized fun record(event: PlaybackDiagnosticEvent) { mutable.value = counters.record(event) }
    @Synchronized fun reset() { mutable.value = counters.reset() }
}
