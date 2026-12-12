// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class AutoplayDiscovery(val familiarity: Double, val diversity: Double) {
    FAMILIAR(1.55, 0.70),
    BALANCED(1.00, 1.00),
    EXPLORE(0.55, 1.55);

    companion object {
        fun fromKey(key: String?): AutoplayDiscovery = entries.firstOrNull { it.name == key } ?: BALANCED
    }
}


internal object AutoplayDiscoverySettings {
    private const val KEY = "mode"
    private val mutableMode = MutableStateFlow(AutoplayDiscovery.BALANCED)
    val mode = mutableMode.asStateFlow()
    private var initialized = false

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences("autoplay_discovery", Context.MODE_PRIVATE)

    @Synchronized
    fun load(context: Context): AutoplayDiscovery {
        if (!initialized) {
            mutableMode.value = AutoplayDiscovery.fromKey(preferences(context).getString(KEY, null))
            initialized = true
        }
        return mutableMode.value
    }

    @Synchronized
    fun set(context: Context, mode: AutoplayDiscovery) {
        preferences(context).edit().putString(KEY, mode.name).apply()
        initialized = true
        mutableMode.value = mode
    }
}
