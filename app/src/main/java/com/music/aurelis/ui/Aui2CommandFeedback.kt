// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui

/**
 * Local result shown by the AUI 2.0 command sheet.
 *
 * This is presentation-only feedback: it contains no prompt, track title,
 * account identifier, or other user content.
 */
internal data class Aui2CommandFeedback(
    val executed: Boolean,
    val detail: String,
    val toolName: String,
    val backend: String,
    val latencyMs: Double,
)
