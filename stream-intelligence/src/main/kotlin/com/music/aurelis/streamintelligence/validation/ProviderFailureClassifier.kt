// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.validation

import com.music.aurelis.streamintelligence.api.FailureReason

enum class FailureScope { RECORDING, PROVIDER, SERVICE, SESSION, NETWORK, DEVICE }

enum class FailureCode(val scope: FailureScope, val penalizesProvider: Boolean = false) {
    E001(FailureScope.RECORDING), // no audio
    E002(FailureScope.PROVIDER, true), // empty response
    E003(FailureScope.SERVICE), // forbidden
    E004(FailureScope.RECORDING), // not found
    E005(FailureScope.SERVICE), // rate limited
    E006(FailureScope.SERVICE), // server error
    E007(FailureScope.PROVIDER, true), // timeout
    E008(FailureScope.PROVIDER, true), // invalid format
    E009(FailureScope.DEVICE), // incompatible codec
    E010(FailureScope.DEVICE), // decoder error
    E011(FailureScope.SESSION), // no advance
    E012(FailureScope.NETWORK), // interruption
    E013(FailureScope.RECORDING), // wrong identity
    E014(FailureScope.RECORDING), // lower quality
    E015(FailureScope.SESSION), // authentication
    E016(FailureScope.SERVICE), // restricted
    E017(FailureScope.NETWORK), // offline
    E018(FailureScope.SESSION), // cancelled
    E019(FailureScope.DEVICE), // insufficient memory
    E020(FailureScope.PROVIDER, true), // library failure
    E021(FailureScope.DEVICE), // model unavailable
    E022(FailureScope.SESSION), // expired resource
}

object ProviderFailureClassifier {
    /** Unknown statuses stay unknown; never infer authorization from an exception message. */
    fun http(status: Int): FailureCode? = when (status) {
        401 -> FailureCode.E015
        403 -> FailureCode.E003
        404, 410 -> FailureCode.E004
        429 -> FailureCode.E005
        in 500..599 -> FailureCode.E006
        else -> null
    }

    fun fromReason(reason: FailureReason): FailureCode? = when (reason) {
        FailureReason.TRANSIENT_NETWORK -> FailureCode.E012
        FailureReason.TRANSIENT_SERVER -> FailureCode.E006
        FailureReason.TIMEOUT -> FailureCode.E007
        FailureReason.EMPTY_RESPONSE -> FailureCode.E002
        FailureReason.INCOMPATIBLE_FORMAT -> FailureCode.E008
        FailureReason.ACCESS_DENIED -> FailureCode.E003
        FailureReason.AUTHENTICATION_REQUIRED -> FailureCode.E015
        FailureReason.RESTRICTED_CONTENT, FailureReason.NOT_AUTHORIZED -> FailureCode.E016
        FailureReason.RATE_LIMITED -> FailureCode.E005
        FailureReason.NO_CONNECTION -> FailureCode.E017
        FailureReason.RECORDING_UNAVAILABLE -> FailureCode.E001
        FailureReason.IDENTITY_MISMATCH -> FailureCode.E013
        // Resource limit may be concurrency, not OOM; internal error is ambiguous.
        FailureReason.RESOURCE_LIMIT, FailureReason.INTERNAL_ERROR -> null
    }
}
