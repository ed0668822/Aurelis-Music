// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.listentogether

/**
 * The public invite URL for a party, and the only shape that is accepted back.
 *
 * Shared because both applications have to agree on it exactly: a link built on one and opened on
 * the other must resolve to the same code, and a link that is not this shape must be refused on
 * both rather than half-parsed into a join attempt.
 */
object JamInvite {

    const val ORIGIN = "https://rooms.aurelis-together.workers.dev"
    const val BACKUP_ORIGIN = "https://aurelis-listen-together.onrender.com"

    /** Cloudflare codes start with 0, which Render has never issued. */
    fun originFor(code: String): String =
        if (code.startsWith('0')) ORIGIN else BACKUP_ORIGIN

    /** How many characters a party code carries. */
    const val CODE_LENGTH = 6

    /** The normalized party code, for the public invite URL shape only. */
    fun parse(value: String?): String? {
        val text = value?.trim() ?: return null
        val prefix = listOf(ORIGIN, BACKUP_ORIGIN)
            .map { "$it/invite/" }
            .firstOrNull { text.startsWith(it, ignoreCase = true) } ?: return null
        val code = text.substring(prefix.length).substringBefore('?').substringBefore('#')
        if (code.length != CODE_LENGTH || !code.all(Char::isLetterOrDigit)) return null
        return code.uppercase()
    }

    fun url(code: String): String = "${originFor(code)}/invite/${code.uppercase()}"
}
