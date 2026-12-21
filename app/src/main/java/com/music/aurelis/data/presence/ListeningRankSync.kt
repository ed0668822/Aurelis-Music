// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.presence

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import com.music.aurelis.AurelisApplication
import com.music.aurelis.data.settings.AppSettings
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Privacy-preserving global listening rank transport.
 *
 * Only real playback-sampler milliseconds are accepted. Track metadata and
 * playback history never leave the device. The local queue is an aggregate
 * counter and is retained across process restarts.
 */
internal object ListeningRankSync {
    private const val BASE_URL = "https://aurelis-presence.ed0668822.workers.dev"
    private const val PENDING_KEY = "pending_listening_ms"
    private const val SYNC_INTERVAL_MS = 60_000L
    private const val MAX_DELTA_SECONDS = 86_400
    private const val JSON_MEDIA_TYPE = "application/json; charset=utf-8"

    data class Standing(
        val enrolled: Boolean,
        val rank: Int?,
        val totalParticipants: Int,
        val totalSeconds: Long,
        val totalHours: Long,
        val topPercent: Double?,
        val updatedAt: String?,
    )

    data class Entry(val rank: Int, val totalHours: Long)

    val myStanding = MutableStateFlow<Standing?>(null)
    val globalTop = MutableStateFlow<List<Entry>>(emptyList())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client by lazy {
        OkHttpClient.Builder()
            .callTimeout(20, TimeUnit.SECONDS)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
    private lateinit var appContext: Context
    private val pendingMs = AtomicLong(0L)
    @Volatile private var initialized = false
    @Volatile private var cachedProfileId: String? = null
    @Volatile private var cachedAccountIn: String? = null
    @Volatile private var accountIdentityCheckedAt = 0L
    @Volatile private var ambiguousBaseline: Long? = null
    @Volatile private var ambiguousDeltaSeconds = 0

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appContext = context.applicationContext
            val prefs = appContext.getSharedPreferences("aurelis_global_rank", Context.MODE_PRIVATE)
            pendingMs.set(prefs.getLong(PENDING_KEY, 0L).coerceAtLeast(0L))
            initialized = true
            scope.launch {
                while (isActive) {
                    if (AppSettings.shareUsageData.value) {
                        reconcileAmbiguousRequest()
                        syncPending()
                        refreshRank()
                    } else {
                        pendingMs.set(0L)
                        appContext.getSharedPreferences("aurelis_global_rank", Context.MODE_PRIVATE)
                            .edit().putLong(PENDING_KEY, 0L).apply()
                    }
                    delay(SYNC_INTERVAL_MS)
                }
            }
        }
    }

    /** Called only with milliseconds measured by ListeningRecorder's live sampler. */
    fun recordListeningMs(milliseconds: Long) {
        if (!initialized || milliseconds <= 0L || !AppSettings.shareUsageData.value) return
        val next = pendingMs.updateAndGet { current ->
            (current + milliseconds).coerceAtMost(Long.MAX_VALUE / 2)
        }
        appContext.getSharedPreferences("aurelis_global_rank", Context.MODE_PRIVATE)
            .edit().putLong(PENDING_KEY, next).apply()
    }

    fun flush() {
        if (initialized) {
            appContext.getSharedPreferences("aurelis_global_rank", Context.MODE_PRIVATE)
                .edit().putLong(PENDING_KEY, pendingMs.get()).apply()
        }
    }

    private fun localProfileId(): String? = runCatching {
        val store = AurelisApplication.authStore
        if (!store.isSignedIn) return null
        val account = store.activeSession ?: return null
        val profile = account.profiles.firstOrNull { it.profileId == store.activeProfileId }
            ?: account.profiles.firstOrNull { it.profileId == account.activeProfileId }
            ?: account.profiles.singleOrNull()
        (profile?.pageId?.takeIf(String::isNotBlank) ?: profile?.dataSyncId)
            ?.takeIf { it.isNotBlank() && it.length <= 256 }
    }.getOrNull()

    private suspend fun accountPseudonym(): String? {
        val profileId = localProfileId() ?: run {
            cachedProfileId = null
            cachedAccountIn = null
            return null
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val identityCacheMs = if (cachedAccountIn != null) 15 * 60_000L else 60_000L
        if (cachedProfileId == profileId && now - accountIdentityCheckedAt < identityCacheMs) {
            return cachedAccountIn
        }
        val derived = PrivateAccountIdentity.derive(client, profileId)
        cachedProfileId = profileId
        cachedAccountIn = derived
        accountIdentityCheckedAt = now
        return derived
    }

    private suspend fun requestBuilder(path: String): Request.Builder {
        val installation = AndroidPresence.installationId(appContext)
        val builder = Request.Builder()
            .url(BASE_URL + path)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-store")
        installation?.let { builder.header("X-Aurelis-Installation", it) }
        val profileId = localProfileId()
        if (profileId != null) {
            val accountIn = accountPseudonym() ?: throw IllegalStateException("Private account identity is not available yet.")
            builder.header("X-Aurelis-Signed-In", "1")
                .header("X-Aurelis-Account-IN", accountIn)
        }
        return builder
    }

    private suspend fun readMyStanding(): Standing? = runCatching {
        val request = requestBuilder("/v2/rank/me").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val json = JSONObject(response.body?.string() ?: return null)
            Standing(
                enrolled = json.optBoolean("enrolled"),
                rank = if (json.isNull("rank")) null else json.optInt("rank"),
                totalParticipants = json.optInt("totalParticipants").coerceAtLeast(0),
                totalSeconds = json.optLong("totalSeconds").coerceAtLeast(0L),
                totalHours = json.optJSONObject("breakdown")?.optLong("totalHours")
                    ?: (json.optLong("totalSeconds") / 3_600L),
                topPercent = if (json.isNull("topPercent")) null else json.optDouble("topPercent"),
                updatedAt = json.optString("updatedAt").takeIf { it.isNotBlank() && it != "null" },
            )
        }
    }.getOrNull()

    private suspend fun reconcileAmbiguousRequest() {
        val baseline = ambiguousBaseline ?: return
        val delta = ambiguousDeltaSeconds
        val standing = readMyStanding() ?: return
        // A fresh server read is used only to avoid blindly replaying a request
        // whose response was lost. Compare exact seconds, not rounded display hours.
        if (standing.totalSeconds > baseline && delta > 0) {
            val observedSeconds = (standing.totalSeconds - baseline).coerceAtMost(delta.toLong())
            if (observedSeconds > 0) subtractPending(observedSeconds * 1_000L)
        }
        ambiguousBaseline = null
        ambiguousDeltaSeconds = 0
        myStanding.value = standing
    }

    private suspend fun syncPending() {
        val seconds = (pendingMs.get() / 1_000L).coerceAtMost(MAX_DELTA_SECONDS.toLong()).toInt()
        if (seconds <= 0) return
        val before = readMyStanding()
        if (before != null) myStanding.value = before
        val request = runCatching {
            requestBuilder("/v2/rank/sync")
                .post(JSONObject().put("deltaSeconds", seconds).toString()
                    .toRequestBody(JSON_MEDIA_TYPE.toMediaType()))
                .build()
        }.getOrNull() ?: return
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    // A server error can happen after D1 committed but before the
                    // standing response was assembled. Reconcile before retrying.
                    if (response.code >= 500 && before != null) {
                        ambiguousBaseline = before.totalSeconds
                        ambiguousDeltaSeconds = seconds
                    }
                    return
                }
                val json = JSONObject(response.body?.string() ?: return)
                val accepted = json.optInt("acceptedDeltaSeconds").coerceIn(0, seconds)
                if (accepted > 0) subtractPending(accepted * 1_000L)
                myStanding.value = parseStanding(json)
                ambiguousBaseline = null
                ambiguousDeltaSeconds = 0
            }
        } catch (_: Exception) {
            if (before != null) {
                ambiguousBaseline = before.totalSeconds
                ambiguousDeltaSeconds = seconds
            }
        }
    }

    private fun parseStanding(json: JSONObject): Standing {
        val breakdown = json.optJSONObject("breakdown")
        return Standing(
            enrolled = json.optBoolean("enrolled"),
            rank = if (json.isNull("rank")) null else json.optInt("rank"),
            totalParticipants = json.optInt("totalParticipants").coerceAtLeast(0),
            totalSeconds = json.optLong("totalSeconds").coerceAtLeast(0L),
            totalHours = breakdown?.optLong("totalHours") ?: (json.optLong("totalSeconds") / 3_600L),
            topPercent = if (json.isNull("topPercent")) null else json.optDouble("topPercent"),
            updatedAt = json.optString("updatedAt").takeIf { it.isNotBlank() && it != "null" },
        )
    }

    private fun subtractPending(milliseconds: Long) {
        val remaining = pendingMs.updateAndGet { (it - milliseconds).coerceAtLeast(0L) }
        appContext.getSharedPreferences("aurelis_global_rank", Context.MODE_PRIVATE)
            .edit().putLong(PENDING_KEY, remaining).apply()
    }

    private suspend fun refreshRank() {
        readMyStanding()?.let { myStanding.value = it }
        runCatching {
            val request = Request.Builder()
                .url("$BASE_URL/v2/rank/top")
                .header("Accept", "application/json")
                .header("Cache-Control", "no-store")
                .get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return
                val json = JSONObject(response.body?.string() ?: return)
                val entries = json.optJSONArray("entries") ?: return
                globalTop.value = buildList {
                    for (index in 0 until entries.length()) {
                        val item = entries.optJSONObject(index) ?: continue
                        add(Entry(item.optInt("rank"), item.optLong("totalHours").coerceAtLeast(0L)))
                    }
                }
            }
        }
    }
}
