// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.android

/**
 * Local-only, sanitized diagnostic record for reproducing the P0 voice-loss
 * incident on the owner's device.
 *
 * Strictly excludes cookies, authorization headers, bearer tokens, and
 * temporary streaming URLs (including query parameters). Inactive unless
 * [V21FeatureFlags.isP0DiagnosticCaptureEnabled] is explicitly enabled.
 */
internal data class P0EffectsState(
    val karaokeEnabled: Boolean,
    val spatialEnabled: Boolean,
    val equalizerEnabled: Boolean,
)

internal data class P0VoiceLossDiagnosticRecord(
    val appVersion: String,
    val deviceModel: String,
    val androidRelease: String,
    val outputRoute: String,
    val authorizedTrackId: String,
    val passageSecond: Int,
    val effectiveSource: String,
    val servedFormat: String,
    val effects: P0EffectsState,
    val voiceObserved: Boolean?,
    val notes: String = "",
) {
    init {
        require(passageSecond >= 0) { "passageSecond must be non-negative" }
    }

    companion object {
        private const val MAX_FIELD_LEN = 128
        private const val MAX_NOTES_LEN = 240
        private const val REDACTED = "[REDACTED]"

        private val URL_PATTERN = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
        private val BEARER_PATTERN = Regex(
            """(?i)\b(authorization\s*[:=]\s*bearer|bearer)\s+[^\s;,&]+""",
        )
        private val SENSITIVE_KV_PATTERN = Regex(
            """(?i)\b(cookie|set-cookie|authorization|token|sig|signature|sapisid|sid|expire|pot|po_token)\s*[:=]\s*[^\s;,&]+""",
        )
        private val QUERY_STRING_PATTERN = Regex("""\?[^\s]+""")
        private val WHITESPACE_PATTERN = Regex("""\s+""")

        /**
         * Sanitizes all fields so no cookie, auth header, token, or temporary URL
         * can enter a local P0 diagnostic record.
         */
        fun sanitize(
            appVersion: String,
            deviceModel: String,
            androidRelease: String,
            outputRoute: String,
            authorizedTrackId: String,
            passageSecond: Int,
            effectiveSource: String,
            servedFormat: String,
            effects: P0EffectsState,
            voiceObserved: Boolean?,
            notes: String = "",
        ): P0VoiceLossDiagnosticRecord = P0VoiceLossDiagnosticRecord(
            appVersion = cleanField(appVersion, MAX_FIELD_LEN),
            deviceModel = cleanField(deviceModel, MAX_FIELD_LEN),
            androidRelease = cleanField(androidRelease, MAX_FIELD_LEN),
            outputRoute = cleanField(outputRoute, MAX_FIELD_LEN),
            authorizedTrackId = cleanField(authorizedTrackId, MAX_FIELD_LEN),
            passageSecond = passageSecond.coerceAtLeast(0),
            effectiveSource = cleanField(effectiveSource, MAX_FIELD_LEN),
            servedFormat = cleanField(servedFormat, MAX_FIELD_LEN),
            effects = effects,
            voiceObserved = voiceObserved,
            notes = cleanField(notes, MAX_NOTES_LEN),
        )

        /** Rejects or redacts URLs, query parameters, cookies, and auth tokens. */
        internal fun cleanField(raw: String, maxLength: Int): String {
            val withoutUrls = raw
                .replace(URL_PATTERN, REDACTED)
                .replace(BEARER_PATTERN, "$1=$REDACTED")
                .replace(SENSITIVE_KV_PATTERN, "$1=$REDACTED")
                .replace(QUERY_STRING_PATTERN, REDACTED)
                .replace(WHITESPACE_PATTERN, " ")
                .trim()
            return if (withoutUrls.length <= maxLength) withoutUrls else withoutUrls.take(maxLength)
        }
    }
}
