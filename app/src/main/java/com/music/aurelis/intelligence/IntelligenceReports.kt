// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.data.settings.AppSettings
import org.json.JSONObject

internal enum class IntelligenceReportError(val wireName: String) {
    IO("io"), INFERENCE_FAILED("inference_failed"), UNSUPPORTED("unsupported"),
}

/** Fixed telemetry fields for the current 15-minute interval. No personal music data. */
internal object IntelligenceReports {
    private const val WINDOW_MS = 900_000L
    private const val MAX_EVENTS = 10_000
    private var windowStart = Long.MIN_VALUE
    private val components = mutableMapOf<String, Counts>()
    private var wasEnabled = false
    private var integrityPassed = 0

    private class Counts {
        var total = 0
        var success = 0
        var fallback = 0
        val errors = mutableMapOf<IntelligenceReportError, Int>()
    }

    private fun allowed() = AppSettings.shareIntelligenceReports.value && AppSettings.shareLivePresence.value

    @Synchronized
    fun clear() {
        components.clear()
        wasEnabled = false
        integrityPassed = 0
    }

    private fun advanceWindow() {
        val now = System.currentTimeMillis()
        val start = now - now % WINDOW_MS
        if (windowStart != start) {
            clear()
            windowStart = start
        }
    }

    @Synchronized
    fun record(
        component: String,
        fallback: Boolean = false,
        verifiedModel: Boolean = false,
        error: IntelligenceReportError? = null,
    ) {
        if (!allowed() || !AppSettings.intelligenceEnabled.value) return
        advanceWindow()
        wasEnabled = true
        val counts = components.getOrPut(component) { Counts() }
        if (counts.total < MAX_EVENTS) {
            counts.total++
            when {
                error != null -> counts.errors[error] = (counts.errors[error] ?: 0) + 1
                fallback -> counts.fallback++
                else -> counts.success++
            }
        }
        if (verifiedModel) integrityPassed = 1
    }

    @Synchronized
    fun snapshot(modelReady: Boolean): String? {
        if (!allowed()) return null
        advanceWindow()
        wasEnabled = wasEnabled || AppSettings.intelligenceEnabled.value
        return JSONObject()
            .put("type", "intelligence-report-v1")
            .put("windowStart", windowStart)
            .put("enabled", wasEnabled)
            .put("modelReady", wasEnabled && modelReady)
            .put("integrityPassed", integrityPassed)
            .put("components", JSONObject().apply {
                components.forEach { (name, counts) ->
                    put(name, JSONObject().apply {
                        put("success", counts.success)
                        put("fallback", counts.fallback)
                        put("errors", JSONObject().apply {
                            counts.errors.forEach { (error, count) -> put(error.wireName, count) }
                        })
                    })
                }
            })
            .toString()
    }
}
