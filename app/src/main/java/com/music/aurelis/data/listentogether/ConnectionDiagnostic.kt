// SPDX-FileCopyrightText: © 2026 Aurelis
package com.music.aurelis.data.listentogether

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal enum class DiagnosticStatus { Reachable, HttpError, InvalidResponse, Unconfirmed }
internal data class ConnectionDiagnostic(
    val provider: String,
    val status: DiagnosticStatus,
    val httpStatus: Int?,
    val elapsedMs: Long,
) {
    companion object {
        fun fromResponse(provider: String, http: Int, payload: JsonObject?, elapsedMs: Long): ConnectionDiagnostic {
            val ok = payload?.get("ok") as? JsonPrimitive
            val actual = payload?.get("provider") as? JsonPrimitive
            val status = when {
                http !in 200..299 -> DiagnosticStatus.HttpError
                ok?.isString != false || ok.content != "true" || actual?.isString != true || actual.content != provider -> DiagnosticStatus.InvalidResponse
                else -> DiagnosticStatus.Reachable
            }
            return ConnectionDiagnostic(provider, status, http, elapsedMs.coerceAtLeast(0))
        }
    }
}
