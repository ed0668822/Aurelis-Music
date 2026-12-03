package com.music.aurelis.data.listentogether

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI
import java.net.URLDecoder

data class ParsedJamInvite(
    val code: String,
)

/** Relays a web or app invite from [com.music.aurelis.MainActivity] to Compose. */
object JamInviteLink {

    const val ORIGIN = JamInvite.ORIGIN

    private const val EXTRA_CONSUMED = "aurelis.jamInviteConsumed"
    private const val CUSTOM_SCHEME = "aurelis"
    private const val CUSTOM_HOST = "party"

    private val _pending = MutableStateFlow<ParsedJamInvite?>(null)
    val pending: StateFlow<ParsedJamInvite?> = _pending.asStateFlow()

    /** Reads a web invite from a cold launch or a new intent on the existing task. */
    fun consume(intent: Intent?): Boolean {
        if (
            intent == null ||
            intent.action != Intent.ACTION_VIEW ||
            intent.getBooleanExtra(EXTRA_CONSUMED, false)
        ) return false

        val invite = parseInvite(intent.dataString) ?: return false
        intent.putExtra(EXTRA_CONSUMED, true)
        _pending.value = invite
        return true
    }

    fun handled() {
        _pending.value = null
    }

    /** Returns the normalized party code from either supported invite link. */
    fun parse(value: String?): String? = parseInvite(value)?.code

    fun parseInvite(value: String?): ParsedJamInvite? {
        val uri = runCatching { URI(value ?: return null) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (uri.rawUserInfo != null || uri.port != -1 || hasServerParameter(uri.rawQuery)) return null

        val path = when {
            scheme == CUSTOM_SCHEME && host == CUSTOM_HOST -> APP_INVITE_PATH
            scheme == "https" && host in listOf(ORIGIN, JamInvite.BACKUP_ORIGIN).map { it.substringAfter("://") } -> WEB_INVITE_PATH
            else -> return null
        }
        val match = path.matchEntire(uri.rawPath.orEmpty()) ?: return null
        return ParsedJamInvite(match.groupValues[1].uppercase())
    }

    fun url(code: String): String = JamInvite.url(code)

    private fun hasServerParameter(query: String?): Boolean = query.orEmpty().split('&').any {
        val key = URLDecoder.decode(it.substringBefore('='), "UTF-8")
        key.equals("server", ignoreCase = true)
    }

    private const val CODE_PATTERN = "([A-Za-z0-9]{${JamInvite.CODE_LENGTH}})"
    private val WEB_INVITE_PATH = Regex("/invite/$CODE_PATTERN")
    private val APP_INVITE_PATH = Regex("/$CODE_PATTERN")
}

