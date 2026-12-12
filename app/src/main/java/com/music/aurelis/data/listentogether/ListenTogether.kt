// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.listentogether

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import android.os.SystemClock
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import com.music.aurelis.AurelisApplication
import com.music.aurelis.R
import com.music.aurelis.auth.EncryptedPrefs
import com.music.aurelis.data.DebugLog as Log
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.LocalProfile
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.coroutines.CoroutineStart
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

sealed interface ServerConnectionState {
    data object Checking : ServerConnectionState
    data class Online(val latencyMs: Long) : ServerConnectionState
    data object Offline : ServerConnectionState
}

/**
 * Listen together: one party, shared by signed-in and guest devices.
 *
 * This object is the whole client half of the feature — membership, the socket,
 * the clock, and the controls any member may send. It does **not** touch the
 * player. What it publishes instead is [partyPositionMs]: where this device
 * ought to be, right now, on its own clock.
 * [PartySync][com.music.aurelis.playback.PartySync] is what binds that to
 * Media3, and it lives in the playback service rather than here, because
 * everything above that line is testable and everything below it is not.
 *
 * ## A party lasts as long as the app is open
 *
 * Backgrounding, the screen going off, a tunnel, a handover — none of those end
 * a party; that is most of what listening together looks like and the whole
 * reconnect loop below exists for it. Closing the app does end it. The slot is
 * given back at the next launch (see [init]) rather than kept warm, because a
 * party nobody is in is a party of five that only holds four.
 *
 * ## How it stays in time
 *
 * Nothing here acts on "play now" messages, and correctness never depends on
 * when a frame arrived. The server holds a position and the server time that
 * position was true at; [ServerClock] measures this device's offset from that
 * clock; and the playhead is arithmetic from the two. A frame delayed 300 ms
 * carries an anchor 300 ms older and still lands in exactly the right place —
 * which is what makes a party survive one member being on bad mobile data.
 *
 * Three things back that up:
 *
 *  - **Sequence numbers.** Every state the server sends carries a [seq]
 *    [PartyPlayback.seq] that only climbs. Anything not newer than what has
 *    already been applied is dropped unread, so two people pressing pause at
 *    the same moment settle instead of fighting.
 *  - **A heartbeat from the server.** Every few seconds the party is re-told
 *    where it is, unprompted. Lost frames, a phone back from doze, an offset
 *    that has wandered — none of those announce themselves, so nothing waits
 *    to be asked.
 *  - **A reconnect loop that assumes the socket will die.** On a phone it will:
 *    tunnels, handovers, screen-off. The membership outlives the socket (the
 *    server holds the slot through a grace period), so reconnecting is
 *    invisible to everyone else, and the clock is re-sampled on arrival rather
 *    than trusted across the gap.
 *
 * ## Identity
 *
 * Creating or joining uses either the signed-in profile or a per-install
 * guest identity. The server cannot verify the profile claim; what it
 * can do is refuse anyone without the token it minted, which is why the token
 * is stored and never shown.
 */
object ListenTogether {

    internal const val MAX_UPCOMING_TRACKS = 25
    internal const val MAX_QUEUE_TRACKS = 100

    enum class Connection { OFFLINE, CONNECTING, LIVE }

    data class State(
        val code: String? = null,
        val you: PartyMember? = null,
        val members: List<PartyMember> = emptyList(),
        val maxMembers: Int = 5,
        /** @see controlsLocked */
        val hostOnlyControl: Boolean = false,
        val playback: PartyPlayback = PartyPlayback(),
        /**
         * Held separately from [playback] because it arrives separately: the
         * state frame carries only a sequence number for it, and this is
         * replaced when the server says the list has actually changed.
         */
        val queue: PartyQueue = PartyQueue(),
        val connection: Connection = Connection.OFFLINE,
        /** False until the first round trip; the playhead is a guess until then. */
        val clockSynced: Boolean = false,
        val roundTripMs: Long = 0,
        /** The last thing that went wrong, for the screen to show. */
        val error: String? = null,
    ) {
        val inParty: Boolean get() = code != null
        val isFull: Boolean get() = members.size >= maxMembers
        val upcomingTracks: Int get() = (queue.items.size - queue.index - 1).coerceAtLeast(0)
        val availableQueueSlots: Int
            get() = minOf(MAX_UPCOMING_TRACKS - upcomingTracks, MAX_QUEUE_TRACKS - queue.items.size)
                .coerceAtLeast(0)

        /**
         * Whether this device may not drive the music.
         *
         * True only for a listener in a party whose host has taken control of
         * it — the host is never locked out of their own party, and a device
         * that is not in one is not in this feature's business at all. The
         * server enforces the same rule, so this is what the app shows rather
         * than what makes it true; see `backend/party.MayControl`.
         *
         * Host is reassigned when a host leaves, so this can go false under a
         * listener mid-party. Everything reading it has to follow.
         */
        val controlsLocked: Boolean
            get() = inParty && hostOnlyControl && you?.isHost != true
    }

    /** A refusal from the server, carrying the machine-readable half. */
    class PartyException(val code: String, message: String, val statusCode: Int? = null) : Exception(message)

    sealed interface SwitchPartyResult {
        data class Success(val partyCode: String) : SwitchPartyResult
        data class TargetFailedRecovered(val partyCode: String, val targetError: String) : SwitchPartyResult
        data class TargetFailedNoParty(val targetError: String) : SwitchPartyResult
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val http = HttpClient(OkHttp) {
        followRedirects = false
        engine {
            config {
                // Not the shared [Http.client]: that one is tuned for streaming
                // media, and its read timeout would take down a socket that is
                // merely quiet. A party can sit paused for ten minutes and the
                // connection is not in trouble — the server's own heartbeat and
                // the ping below are what say whether it is.
                followRedirects(false)
                followSslRedirects(false)
                readTimeout(0, TimeUnit.MILLISECONDS)
                connectTimeout(15, TimeUnit.SECONDS)
                pingInterval(20, TimeUnit.SECONDS)
                retryOnConnectionFailure(false)
            }
        }
        install(ContentNegotiation) { json(json) }
        // Installed with no defaults so it changes nothing on its own — the
        // socket in particular must stay open indefinitely. It exists so the
        // health check can set a bound of its own; every other request is
        // left to OkHttp's connect timeout above.
        install(HttpTimeout)
        install(WebSockets)
        // Off, so a 409 "party full" can be read out of the body and shown as
        // itself rather than arriving as a transport exception.
        expectSuccess = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clock = ServerClock(SystemClock::elapsedRealtime)
    private val switchMutex = Mutex()

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _activity = MutableStateFlow<List<PartyActivity>>(emptyList())
    /** Last 100 actions for this app session only. */
    val activity: StateFlow<List<PartyActivity>> = _activity.asStateFlow()

    const val defaultServer = JamInvite.ORIGIN
    private val _serverConnectionState = MutableStateFlow<ServerConnectionState>(ServerConnectionState.Offline)
    val serverConnectionState: StateFlow<ServerConnectionState> = _serverConnectionState.asStateFlow()

    private var isScreenActive: Boolean = false
    private var healthMonitorJob: Job? = null
    private var lastHealthProbeMs = 0L
    private val resolutionMutex = Mutex()
    private var activeResolutionJob: Job? = null
    private var resolutionGeneration = 0L

    fun setScreenActive(active: Boolean) {
        isScreenActive = active
        if (active && !shouldSkipIdleProbe(
                screenActive = true,
                connectionLive = _state.value.connection == Connection.LIVE,
                inParty = _state.value.code != null,
                metered = runCatching { AppSettings.meteredConnection.value }.getOrNull(),
            )
        ) {
            refreshServerHealth(showChecking = false)
        }
    }

    /**
     * Whether the periodic idle health poll should be skipped.
     *
     * Pure so it can be unit-tested without Android. Issue #788: the old
     * monitor polled `/healthz` every 10s whenever the screen was open, even
     * on metered data with no party. The socket itself proves reachability
     * while live, and nothing reads the status row unless the screen is open.
     */
    internal fun shouldSkipIdleProbe(
        screenActive: Boolean,
        connectionLive: Boolean,
        inParty: Boolean,
        metered: Boolean?,
    ): Boolean {
        // Never hit Cloudflare/Render /healthz unless actively in a party whose socket dropped.
        if (!inParty) return true
        if (!screenActive) return true
        if (connectionLive) return true
        return false
    }

    private fun startHealthMonitor() {
        healthMonitorJob?.cancel()
        healthMonitorJob = scope.launch {
            while (isActive) {
                delay(HEALTH_POLL_INTERVAL_MS)
                // Nobody is looking at the status row unless the screen is open,
                // and every poll is a request to a server shared by every install.
                // A live party socket already proves the server is reachable.
                // Off-party polls are also skipped on metered connections (#788).
                val snapshot = _state.value
                if (!shouldSkipIdleProbe(
                        screenActive = isScreenActive,
                        connectionLive = snapshot.connection == Connection.LIVE,
                        inParty = snapshot.code != null,
                        metered = runCatching { AppSettings.meteredConnection.value }.getOrNull(),
                    )
                ) {
                    refreshServerHealth(showChecking = false)
                }
            }
        }
    }

    private suspend fun checkServerHealth(showChecking: Boolean, generation: Long) {
        if (showChecking) {
            resolutionMutex.withLock {
                if (generation == resolutionGeneration) {
                    _serverConnectionState.value = ServerConnectionState.Checking
                }
            }
        }

        val start = clock.nowMs()
        val room = _state.value.code
        val online = if (room != null) {
            probe(JamInvite.originFor(room), HEALTH_TIMEOUT_MS)
        } else {
            probe(defaultServer, PRIMARY_PROBE_MS) || probe(JamInvite.BACKUP_ORIGIN, BACKUP_PROBE_MS)
        }
        val result = if (online) {
            ServerConnectionState.Online((clock.nowMs() - start).coerceAtLeast(0L))
        } else {
            ServerConnectionState.Offline
        }
        resolutionMutex.withLock {
            if (generation == resolutionGeneration) _serverConnectionState.value = result
        }
    }

    // Manual diagnostics do not use admission circuits or create/join rooms.
    internal suspend fun diagnoseProvider(backup: Boolean): ConnectionDiagnostic {
        val origin = if (backup) JamInvite.BACKUP_ORIGIN else defaultServer
        val expected = if (backup) "render" else "cloudflare"
        val started = SystemClock.elapsedRealtime()
        fun elapsed() = (SystemClock.elapsedRealtime() - started).coerceAtLeast(0)
        return try {
            val response = http.get("$origin/healthz") {
                timeout { requestTimeoutMillis = if (backup) 20_000L else PRIMARY_PROBE_MS }
            }
            val payload = if (response.status.isSuccess()) runCatching {
                json.parseToJsonElement(response.bodyAsText()).jsonObject
            }.getOrNull() else null
            ConnectionDiagnostic.fromResponse(expected, response.status.value, payload, elapsed())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ConnectionDiagnostic(expected, DiagnosticStatus.Unconfirmed, null, elapsed())
        }
    }

    private suspend fun probe(origin: String, limitMs: Long): Boolean = try {
        val response = http.get("$origin/healthz") {
            timeout { requestTimeoutMillis = limitMs }
        }
        response.status.isSuccess() && response.bodyAsText().contains("\"ok\":true")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    // The creation mutex serializes admission checks. Never apply these circuits
    // to existing room joins, control messages or reconnects.
    private val primaryAdmissionCircuit = AdmissionCircuit()
    private val backupAdmissionCircuit = AdmissionCircuit()

    private suspend fun acceptsNewRooms(origin: String, limitMs: Long): Boolean {
        val circuit = if (origin == defaultServer) primaryAdmissionCircuit else backupAdmissionCircuit
        if (!circuit.allow(SystemClock.elapsedRealtime())) return false
        val result = try {
            val response = http.get("$origin/capacity") {
                timeout { requestTimeoutMillis = limitMs }
            }
            if (!response.status.isSuccess()) {
                AdmissionResult.Unavailable
            } else {
                val data = json.parseToJsonElement(response.bodyAsText()).jsonObject
                val expected = if (origin == defaultServer) "cloudflare" else "render"
                val version = data["schemaVersion"]?.jsonPrimitive
                val provider = data["provider"]?.jsonPrimitive
                val accepting = data["acceptingNewRooms"]?.jsonPrimitive
                if (version?.isString != false || version.content != "1" ||
                    provider?.isString != true || provider.content != expected ||
                    accepting?.isString != false) {
                    AdmissionResult.Unavailable
                } else when (accepting.content) {
                    "true" -> AdmissionResult.Available
                    "false" -> AdmissionResult.Full
                    else -> AdmissionResult.Unavailable
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            AdmissionResult.Unavailable
        }
        circuit.record(result, SystemClock.elapsedRealtime())
        return result == AdmissionResult.Available
    }

    private suspend fun originForCreate(): String {
        if (acceptsNewRooms(defaultServer, PRIMARY_PROBE_MS)) return defaultServer
        if (acceptsNewRooms(JamInvite.BACKUP_ORIGIN, BACKUP_PROBE_MS)) return JamInvite.BACKUP_ORIGIN
        throw PartyException("server_unreachable", UNREACHABLE)
    }

    fun refreshServerHealth(showChecking: Boolean = false) {
        val now = clock.nowMs()
        if (!showChecking && now - lastHealthProbeMs < HEALTH_MIN_GAP_MS) return
        lastHealthProbeMs = now
        scope.launch {
            val job = resolutionMutex.withLock {
                activeResolutionJob?.cancel()
                val generation = ++resolutionGeneration
                scope.launch(start = CoroutineStart.LAZY) {
                    checkServerHealth(showChecking, generation)
                }.also { activeResolutionJob = it }
            }
            job.start()
        }
    }

    private lateinit var applicationContext: Context
    private lateinit var prefs: SharedPreferences
    private var membershipPrefs: SharedPreferences? = null

    private fun keepMembership(membership: PartyMembership) {
        // A live room can still work if this device cannot persist its token securely.
        runCatching {
            membershipPrefs?.edit()
                ?.putString(KEY_CODE, membership.code)
                ?.putString(KEY_TOKEN, membership.token)
                ?.putString(KEY_MEMBERSHIP_ORIGIN, JamInvite.originFor(membership.code))
                ?.apply()
        }
    }

    private fun takeStoredMembership(store: SharedPreferences?): Pair<String, String>? = runCatching {
        store ?: return@runCatching null
        val code = store.getString(KEY_CODE, null)
        val sameOrigin = code != null && store.getString(KEY_MEMBERSHIP_ORIGIN, null) == JamInvite.originFor(code)
        val saved = store.getString(KEY_TOKEN, null)
        store.edit().remove(KEY_CODE).remove(KEY_TOKEN).apply()
        if (sameOrigin && code != null && ROOM_CODE.matches(code) && !saved.isNullOrBlank()) {
            code to saved
        } else {
            null
        }
    }.getOrNull()

    @Volatile
    private var token: String? = null

    @Volatile
    private var session: DefaultClientWebSocketSession? = null
    private var socketJob: Job? = null

    fun init(context: Context) {
        applicationContext = context.applicationContext
        prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        membershipPrefs = EncryptedPrefs.openStrict(applicationContext, MEMBERSHIP_PREFS)
        // Clear the legacy cleartext token as well as the saved encrypted token.
        // A previous session can only be released at the origin that issued it.
        val legacyOrigin = prefs.getString(KEY_MEMBERSHIP_ORIGIN, null)
        val legacy = takeStoredMembership(prefs)
        val stored = takeStoredMembership(membershipPrefs)
        prefs.edit()
            .remove(KEY_LEGACY_SERVER)
            .remove(KEY_MEMBERSHIP_ORIGIN)
            .apply {
                if (legacyOrigin != null && legacyOrigin !in listOf(defaultServer, JamInvite.BACKUP_ORIGIN)) remove(KEY_KICKED)
            }
            .apply()
        (stored ?: legacy)?.let { (code, saved) -> releaseSlot(code, saved) }

        val manager = context.getSystemService(ConnectivityManager::class.java)
        if (manager != null) {
            runCatching {
                manager.registerDefaultNetworkCallback(
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) {
                            // A real network switch is worth one recheck, unless
                            // it would be skipped as idle anyway (#788).
                            val snapshot = _state.value
                            if (!shouldSkipIdleProbe(
                                    screenActive = isScreenActive,
                                    connectionLive = snapshot.connection == Connection.LIVE,
                                    inParty = snapshot.code != null,
                                    metered = runCatching { AppSettings.meteredConnection.value }.getOrNull(),
                                )
                            ) {
                                refreshServerHealth(showChecking = false)
                            }
                        }
                        override fun onLost(network: Network) {
                            _serverConnectionState.value = ServerConnectionState.Offline
                        }
                        // onCapabilitiesChanged is deliberately not handled: it fires on
                        // every signal-strength change, and each one used to cost a
                        // /healthz request. onAvailable covers a real network switch.
                    }
                )
            }
        }

        startHealthMonitor()
    }

    /**
     * Hands a previous process's slot back, so the others see them leave now
     * rather than when the server's disconnect grace sweeps it.
     */
    private fun releaseSlot(code: String, held: String) {
        if (code.isBlank() || held.isBlank()) return
        scope.launch {
            runCatching {
                http.post("${JamInvite.originFor(code)}/api/parties/$code/leave") {
                    header("Authorization", "Bearer $held")
                }
            }.onFailure { failure ->
                Log.i(TAG, "stale party slot left to the server's grace: ${failure.javaClass.simpleName}")
            }
        }
    }

    /** Whether this device has an account it can jam as. */
    fun canJoin(): Boolean = identity() != null

    fun nickname(): String = prefs.getString(KEY_NICKNAME, null).orEmpty()

    fun setNickname(value: String) {
        prefs.edit().putString(KEY_NICKNAME, value.trim().take(80)).apply()
    }

    /**
     * Opens the socket for a membership that was restored from storage.
     */
    fun ensureConnected() {
        if (_state.value.code == null || token == null) return
        if (socketJob?.isActive == true) return
        connect()
    }

    // ------------------------------------------------------------ joining --

    suspend fun createParty(nickname: String = nickname(), maxMembers: Int = 5): Result<String> = switchMutex.withLock {
        runCatching { doCreateParty(nickname, maxMembers) }
            .onFailure { failure -> _state.update { it.copy(error = failure.displayMessage()) } }
    }

    private suspend fun doCreateParty(nickname: String, maxMembers: Int): String {
        _state.value.code?.let { return it }
        val who = identity(nickname) ?: throw PartyException("not_signed_in", "Sign in to listen together.")
        val request = JoinRequest(
            who.userId, who.deviceId, who.name,
            maxMembers = maxMembers,
            autoplayEnabled = AppSettings.autoplay.value,
            avatarJpeg = encodeAvatar(who.avatar),
        )
        val origin = originForCreate()
        val membership = try {
            post("$origin/api/parties", request)
        } catch (failure: PartyException) {
            // Only a definitive pre-commit refusal permits a second POST.
            if (origin != defaultServer || failure.code != "capacity_no_room_created" ||
                !acceptsNewRooms(JamInvite.BACKUP_ORIGIN, BACKUP_PROBE_MS)) throw failure
            post("${JamInvite.BACKUP_ORIGIN}/api/parties", request)
        }

        withContext(NonCancellable) {
            token = membership.token
            keepMembership(membership)
            clock.reset()
            _state.value = State(
                code = membership.code,
                you = membership.you,
                members = membership.party.members,
                maxMembers = membership.party.maxMembers,
                playback = membership.party.playback,
                queue = membership.party.queue,
                connection = Connection.CONNECTING,
            )
        }
        connect()
        return membership.code
    }

    /**
     * Joins a party from the currently active server.
     *
     * Architectural contract:
     * - Precondition: IDLE only.
     * - Used by manual party-code entry.
     * - Performs a direct Idle -> Live transition.
     *
     * Do not merge this with [switchPartyWithRecovery]. Deep-link invites
     * require target-first transactional semantics and recovery guarantees
     * that are intentionally not part of this API.
     */
    suspend fun joinParty(code: String, nickname: String = nickname()): Result<String> = switchMutex.withLock {
        runCatching {
            doJoinParty(code, nickname)
        }.onFailure { failure ->
            Log.w(TAG, "could not enter a party: ${redact(failure.message)}")
            _state.update { it.copy(error = failure.displayMessage()) }
        }
    }

    private suspend fun doJoinParty(code: String, nickname: String): String {
        val who = identity(nickname) ?: throw PartyException("not_signed_in", "Sign in to listen together.")
        val cleaned = code.filter { it.isLetterOrDigit() }.uppercase()
        if (cleaned.length != CODE_LENGTH) {
            throw PartyException("bad_code", "A party code is six letters or digits.")
        }
        refuseIfRecentlyKicked(cleaned)
        val membership = post(
            "${JamInvite.originFor(cleaned)}/api/parties/$cleaned/join",
            JoinRequest(who.userId, who.deviceId, who.name, avatarJpeg = encodeAvatar(who.avatar)),
            rejoinToken = token.takeIf { _state.value.code == cleaned },
        )

        withContext(NonCancellable) {
            token = membership.token
            keepMembership(membership)
            clock.reset()
            _state.value = State(
                code = membership.code,
                you = membership.you,
                members = membership.party.members,
                maxMembers = membership.party.maxMembers,
                playback = membership.party.playback,
                queue = membership.party.queue,
                connection = Connection.CONNECTING,
            )
        }
        connect()
        return membership.code
    }

    /**
     * Transactionally transitions to an invite target.
     *
     * Architectural contract:
     *
     * Keep the current party until the new server membership has been granted.
     */
    suspend fun switchPartyWithRecovery(
        targetCode: String,
        nickname: String = nickname(),
    ): SwitchPartyResult = switchMutex.withLock {
        withContext(Dispatchers.IO) {
            val who = identity(nickname)
                ?: return@withContext if (_state.value.inParty) {
                    SwitchPartyResult.TargetFailedRecovered(_state.value.code.orEmpty(), "Sign in to listen together.")
                } else {
                    SwitchPartyResult.TargetFailedNoParty("Sign in to listen together.")
                }

            val cleanedTargetCode = targetCode.filter { it.isLetterOrDigit() }.uppercase()
            if (cleanedTargetCode.length != CODE_LENGTH) {
                return@withContext if (_state.value.inParty) {
                    SwitchPartyResult.TargetFailedRecovered(_state.value.code.orEmpty(), "A party code is six letters or digits.")
                } else {
                    SwitchPartyResult.TargetFailedNoParty("A party code is six letters or digits.")
                }
            }

            if (recentKicks().containsKey(cleanedTargetCode)) {
                val refusal = "Couldn’t let you in — you’ve recently been kicked out of this party."
                return@withContext if (_state.value.inParty) {
                    SwitchPartyResult.TargetFailedRecovered(_state.value.code.orEmpty(), refusal)
                } else {
                    SwitchPartyResult.TargetFailedNoParty(refusal)
                }
            }

            val oldCode = _state.value.code
            val oldToken = token

            // Step 1: Join Target First while old party stays connected & playing
            val targetJoinResult = runCatching {
                post(
                    "${JamInvite.originFor(cleanedTargetCode)}/api/parties/$cleanedTargetCode/join",
                    JoinRequest(who.userId, who.deviceId, who.name, avatarJpeg = encodeAvatar(who.avatar)),
                    rejoinToken = token.takeIf { _state.value.code == cleanedTargetCode },
                )
            }

            val membership = targetJoinResult.getOrElse { failure ->
                Log.w(TAG, "failed to join target party: ${redact(failure.message)}")
                val errorMsg = failure.displayMessage()
                return@withContext if (oldCode != null) {
                    SwitchPartyResult.TargetFailedRecovered(oldCode, errorMsg)
                } else {
                    SwitchPartyResult.TargetFailedNoParty(errorMsg)
                }
            }

            // Step 2: Target join succeeded! Commit switch & leave old party inside NonCancellable
            withContext(NonCancellable) {
                if (!oldCode.isNullOrBlank() && !oldToken.isNullOrBlank() &&
                    !oldCode.equals(membership.code, ignoreCase = true)
                ) {
                    releaseSlot(oldCode, oldToken)
                }

                // Stop old socket
                socketJob?.cancel()
                socketJob = null
                session = null

                // Commit new party session
                token = membership.token
                keepMembership(membership)
                clock.reset()
                _state.value = State(
                    code = membership.code,
                    you = membership.you,
                    members = membership.party.members,
                    maxMembers = membership.party.maxMembers,
                    playback = membership.party.playback,
                    queue = membership.party.queue,
                    connection = Connection.CONNECTING,
                )
            }

            // Outside NonCancellable: establish socket connection
            connect()

            SwitchPartyResult.Success(membership.code)
        }
    }

    /** Give up this device's slot. The party carries on without it. */
    suspend fun leaveParty() = switchMutex.withLock {
        withContext(Dispatchers.IO) {
            val code = _state.value.code
            val held = token
            socketJob?.cancel()
            socketJob = null
            session = null
            clock.reset()
            token = null
            runCatching { membershipPrefs?.edit()?.remove(KEY_CODE)?.remove(KEY_TOKEN)?.apply() }
            _state.value = State()
            if (code != null && held != null) {
                releaseSlot(code, held)
            }
        }
    }

    // ------------------------------------------------------------ controls --
    //
    // Any member may send any of these, unless the host has taken control of
    // the party — see [State.controlsLocked] and [setHostOnlyControl]. The
    // server enforces that independently of anything the app does, so a control
    // sent anyway comes back refused rather than quietly obeyed.

    fun play(positionMs: Long? = null) = control("play") { positionMs?.let { put("positionMs", it) } }

    fun pause(positionMs: Long? = null) = control("pause") { positionMs?.let { put("positionMs", it) } }

    fun seek(positionMs: Long) = control("seek") { put("positionMs", positionMs) }

    fun next() = control("next") {}

    fun previous() = control("previous") {}

    fun setTrack(track: PartyTrack, positionMs: Long = 0, isPlaying: Boolean = true) =
        control("setTrack") {
            put("track", json.encodeToJsonElement(PartyTrack.serializer(), track))
            put("positionMs", positionMs)
            put("isPlaying", isPlaying)
        }

    fun setQueue(queue: List<PartyTrack>, index: Int) = control("setQueue") {
        put("queue", json.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(PartyTrack.serializer()), queue))
        put("queueIndex", index)
    }

    fun queueAdd(tracks: List<PartyTrack>, playNext: Boolean = false) = control("queueAdd") {
        put("tracks", json.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(PartyTrack.serializer()), tracks))
        put("playNext", playNext)
    }

    fun queueRemove(videoId: String) = control("queueRemove") {
        put("videoId", videoId)
    }

    fun queueClear() = control("queueClear") {}

    fun queueMove(fromIndex: Int, toIndex: Int, videoId: String? = null) = control("queueMove") {
        put("fromIndex", fromIndex)
        put("toIndex", toIndex)
        if (videoId != null) put("videoId", videoId)
    }

    fun setMaxMembers(value: Int) = control("setMaxMembers") { put("maxMembers", value) }

    fun kick(memberId: String) = control("kick") { put("memberId", memberId) }

    fun setAutoplay(enabled: Boolean) = control("setAutoplay") { put("enabled", enabled) }

    /** Host only, and refused by the server from anybody else. @see State.controlsLocked */
    fun setHostOnlyControl(enabled: Boolean) =
        control("setHostOnlyControl") { put("enabled", enabled) }

    private fun control(action: String, body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) {
        val frame = buildJsonObject {
            put("type", "control")
            put("action", action)
            body()
        }
        send(frame)
    }

    private fun send(frame: JsonObject) {
        val live = session ?: return
        scope.launch {
            runCatching { live.send(Frame.Text(frame.toString())) }
                .onFailure { Log.w(TAG, "control not sent: ${redact(it.message)}") }
        }
    }

    /**
     * A resume this device has accepted but is not allowed to perform yet.
     *
     * In a party a local `play()` is withheld and performed later, on the
     * instant the server schedules for everyone — see `PartySync.shouldDeferPlay`.
     * Nothing about the player moves during that wait, so a play button reading
     * `isPlaying` sat on "play" and then snapped to "pause" once the echo landed,
     * which reads as a glitch rather than as the deliberate wait it is.
     *
     * Written only by `PartySync`, which owns the wait; held here because the
     * player screen is the only thing that needs to see it and the playback
     * service is not something the UI can reach.
     */
    private val _awaitingStart = MutableStateFlow(false)
    val awaitingStart: StateFlow<Boolean> = _awaitingStart.asStateFlow()

    /** @see awaitingStart */
    fun setAwaitingStart(value: Boolean) {
        _awaitingStart.value = value
    }

    // --------------------------------------------------------- the playhead --

    /**
     * Where this device should be in the current track, right now.
     *
     * The one number the player layer will need, and the reason the rest of
     * this class exists. Null when there is no party, or nothing playing in it.
     *
     * Before the first pong lands there is no offset to convert with, and this
     * falls back to the server's own reading at the moment it sent the frame —
     * which is right to within the age of that frame, and wrong by exactly the
     * amount the clock sync exists to remove. So it is a starting point, not a
     * thing to seek to: wait for [State.clockSynced] before acting on it.
     */
    fun partyPositionMs(): Long? {
        val playback = _state.value.playback
        val track = playback.track ?: return null
        if (!playback.isPlaying) return playback.positionMs
        val serverNow = clock.serverNowMs() ?: return playback.effectivePositionMs
        val elapsed = (serverNow - playback.anchorMs).coerceAtLeast(0)
        val position = playback.positionMs + elapsed
        val duration = track.durationMs
        return if (duration != null) minOf(position, duration) else position
    }

    /**
     * How far in the future the party's next resume is scheduled, or 0 if it is
     * already under way. The player layer waits this out rather than starting
     * early and seeking.
     */
    fun msUntilStart(): Long {
        val playback = _state.value.playback
        if (!playback.isPlaying) return 0
        val serverNow = clock.serverNowMs() ?: return 0
        return (playback.anchorMs - serverNow).coerceAtLeast(0)
    }

    // ------------------------------------------------------------- socket --

    private fun connect() {
        socketJob?.cancel()
        socketJob = scope.launch { runSocketLoop() }
    }

    /**
     * Connect, pump frames until the connection goes away for any reason, back
     * off, go round again.
     *
     * The loop is the design, not error handling bolted onto one. A socket held
     * by a backgrounded music app will be dropped repeatedly over a listening
     * session — the radio sleeping, a Wi-Fi handover, a captive portal, the
     * server's free instance spinning down — and every one of those has to heal
     * without anyone reopening the app.
     */
    private suspend fun runSocketLoop() {
        var backoffMs = 1_000L
        while (currentScopeActive()) {
            val code = _state.value.code ?: return
            val held = token ?: return
            try {
                _state.update { it.copy(connection = Connection.CONNECTING) }
                http.webSocket(
                    urlString = "${wsBase(code)}/ws/parties/$code",
                    request = { header("Authorization", "Bearer $held") },
                ) {
                    session = this
                    backoffMs = 1_000L
                    _state.update { it.copy(connection = Connection.LIVE, error = null) }
                    launch { pingLoop() }
                    launch { reportLoop() }
                    for (frame in incoming) {
                        if (frame is Frame.Text) onFrame(frame.readText())
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w(TAG, "party socket dropped: ${redact(failure.message)}")
            } finally {
                session = null
            }
            if (!currentScopeActive()) return
            _state.update { it.copy(connection = Connection.CONNECTING) }
            // The clock is not carried across a gap. Whatever the offset was
            // before the socket died, the only honest thing to say afterwards is
            // that it has not been measured since.
            clock.reset()
            _state.update { it.copy(clockSynced = false) }
            // Jittered, or every client that lost the socket in the same outage
            // retries at the same instants and a recovering server is hit by the
            // whole crowd at once.
            delay(backoffMs / 2 + Random.nextLong(backoffMs + 1))
            backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
        }
    }

    private suspend fun currentScopeActive(): Boolean =
        kotlinx.coroutines.currentCoroutineContext().isActive

    /**
     * A burst on arrival, then a slow trickle.
     *
     * The burst is what makes the first seconds of a party accurate: the best of
     * several quick round trips is a far better offset than the first one, and
     * the first one is what the playhead would otherwise be built on. After
     * that the offset only has to keep up with clock drift, which on a phone is
     * milliseconds per minute.
     */
    private suspend fun DefaultClientWebSocketSession.pingLoop() {
        repeat(4) {
            ping()
            delay(300)
        }
        while (true) {
            delay(PING_INTERVAL_MS)
            ping()
        }
    }

    private suspend fun DefaultClientWebSocketSession.ping() {
        val sentAt = clock.nowMs()
        val frame = buildJsonObject {
            put("type", "ping")
            put("clientMs", sentAt)
        }
        runCatching { send(Frame.Text(frame.toString())) }
    }

    /**
     * Tells the server where this device actually is.
     *
     * Nothing is decided by it — the server's state is the truth, and a party
     * averaged towards its slowest member would be a party that drags. It keeps
     * the membership alive and makes real drift visible in the server log,
     * which is the only place the two halves of this feature can be compared.
     */
    private suspend fun DefaultClientWebSocketSession.reportLoop() {
        while (true) {
            delay(REPORT_INTERVAL_MS)
            val position = partyPositionMs() ?: continue
            val frame = buildJsonObject {
                put("type", "report")
                put("positionMs", position)
                put("isPlaying", _state.value.playback.isPlaying)
            }
            runCatching { send(Frame.Text(frame.toString())) }
        }
    }

    private fun onFrame(text: String) {
        val received = clock.nowMs()
        val frame = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        when (frame["type"]?.jsonPrimitive?.content) {
            "welcome" -> {
                val party = frame["party"]?.let {
                    runCatching { json.decodeFromJsonElement(PartySnapshot.serializer(), it) }.getOrNull()
                } ?: return
                val you = frame["you"]?.let {
                    runCatching { json.decodeFromJsonElement(PartyMember.serializer(), it) }.getOrNull()
                }
                _state.update { it.copy(
                    code = party.code,
                    you = you ?: it.you,
                    members = party.members,
                    maxMembers = party.maxMembers,
                    hostOnlyControl = party.hostOnlyControl,
                    playback = party.playback,
                    // A snapshot is the one message that carries the queue
                    // unconditionally — a device that has just arrived has no
                    // other way to learn it.
                    queue = party.queue,
                    connection = Connection.LIVE,
                    error = null,
                ) }
            }

            "pong" -> {
                val sentAt = frame["clientMs"]?.jsonPrimitive?.content?.toLongOrNull() ?: return
                val serverMs = frame["serverMs"]?.jsonPrimitive?.content?.toLongOrNull() ?: return
                clock.record(sentAt, serverMs, received)
                _state.update { it.copy(
                    clockSynced = clock.synced,
                    roundTripMs = clock.roundTripMs,
                ) }
                _serverConnectionState.value = ServerConnectionState.Online(clock.roundTripMs)
            }

            "state" -> {
                val playback = frame["playback"]?.let {
                    runCatching { json.decodeFromJsonElement(PartyPlayback.serializer(), it) }.getOrNull()
                } ?: return
                // Older than what is already applied, so it says nothing. This
                // is the guard that keeps two simultaneous controllers from
                // sending each other backwards.
                if (playback.seq < _state.value.playback.seq) return
                _state.update { it.copy(playback = playback) }
                // The queue does not ride along with the state — only its
                // sequence number does. Disagreeing with the copy held here
                // means a queue frame was missed, which the heartbeat therefore
                // heals within a few seconds rather than leaving the running
                // order wrong until somebody happens to change it.
                if (playback.queueSeq != _state.value.queue.seq) {
                    send(buildJsonObject { put("type", "syncQueue") })
                }
            }

            "queue" -> {
                val queue = frame["queue"]?.let {
                    runCatching { json.decodeFromJsonElement(PartyQueue.serializer(), it) }.getOrNull()
                } ?: return
                if (queue.seq < _state.value.queue.seq) return
                _state.update { it.copy(queue = queue) }
            }

            "members" -> {
                val members = frame["members"]?.let {
                    runCatching {
                        json.decodeFromJsonElement(
                            kotlinx.serialization.builtins.ListSerializer(PartyMember.serializer()),
                            it,
                        )
                    }.getOrNull()
                } ?: return
                val maxMembers = frame["maxMembers"]?.jsonPrimitive?.content?.toIntOrNull() ?: _state.value.maxMembers
                // Absent on a server that predates the setting, which is not
                // the same as "off": keeping the value already held means an
                // upgrade mid-party does not silently unlock the party.
                val hostOnly = frame["hostOnlyControl"]?.jsonPrimitive?.content?.toBooleanStrictOrNull()
                    ?: _state.value.hostOnlyControl
                _state.update { current ->
                    current.copy(
                        members = members,
                        maxMembers = maxMembers,
                        hostOnlyControl = hostOnly,
                        // This frame is the only place a promotion is ever
                        // announced — the server hands the role to an arbitrary
                        // survivor when a host leaves and says so nowhere else.
                        // Left unread, [State.you] keeps saying "not the host"
                        // for the rest of the party, which hides the host's own
                        // controls from them and, with [hostOnlyControl] on,
                        // locks them out of a party they now own.
                        you = current.you
                            ?.let { mine -> members.firstOrNull { it.memberId == mine.memberId } }
                            ?: current.you,
                    )
                }
            }

            "activity" -> {
                val action = frame["action"]?.jsonPrimitive?.content ?: return
                val by = frame["by"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return
                val atMs = frame["atMs"]?.jsonPrimitive?.content?.toLongOrNull() ?: received
                val detail = frame["detail"]?.jsonPrimitive?.content.orEmpty()
                recordActivity(PartyActivity(action, by, atMs, detail))
            }

            "error" -> {
                val reason = frame["error"]?.jsonPrimitive?.content
                val message = frame["message"]?.jsonPrimitive?.content
                val safeMessage = message?.let(::redact)
                Log.w(TAG, "party server refused a frame: ${redact(reason)} $safeMessage")
                _state.update { it.copy(error = safeMessage) }
                // These two are terminal, and the reconnect loop cannot learn
                // that on its own — it would keep dialling a party that no
                // longer knows this device for as long as the app is open. The
                // ordinary way to reach here is the server having restarted,
                // which on a free instance is every idle spin-down.
                if (reason == "bad_token" || reason == "no_such_party") {
                    scope.launch { leaveParty() }
                }
            }

            "bye" -> {
                // The server has let this membership go — the slot was swept, or
                // the party ended. Reconnecting would be answered with 4401
                // forever, so the loop is stopped rather than left spinning.
                //
                // A removal is the one kind worth remembering: the code goes on
                // this device's own shut-out list before the state carrying it
                // is torn down. See [recentKicks].
                if (frame["reason"]?.jsonPrimitive?.content == "kicked") {
                    _state.value.code?.let(::recordKick)
                }
                scope.launch { leaveParty() }
            }
        }
    }

    // ------------------------------------------------------------- plumbing --

    private data class Identity(
        val userId: String,
        val deviceId: String,
        val name: String,
        val avatar: String?,
    )

    /**
     * Who this device is jamming as, or null if it cannot.
     *
     * [AuthStore.isSignedIn][com.music.aurelis.auth.AuthStore.isSignedIn]
     * rather than "is there a cookie": a jar with no signable secret in it is a
     * session the app is already treating as signed out everywhere else, and a
     * party is not the place to start disagreeing with that.
     *
     * [userId] is a hash of the account and profile ids, not either of them. It
     * only has to be stable and comparable — the server never needs to know
     * which Google account it stands for, and a party server that accumulated
     * real account identifiers would be holding something it has no use for.
     */
    private fun identity(nickname: String = nickname()): Identity? {
        val store = AurelisApplication.authStore
        val account = store.activeSession.takeIf { store.isSignedIn }
        if (account == null) {
            val device = deviceId()
            val name = nickname.trim().takeIf { it.isNotBlank() }
                ?: LocalProfile.displayName.value.takeIf { it.isNotBlank() }
                ?: applicationContext.getString(R.string.default_replay_holder)
            return Identity(sha256("guest:$device").take(32), device, name.take(80), LocalProfile.photoUri.value)
        }
        val profile = account.profiles.firstOrNull { it.profileId == account.activeProfileId }
            ?: account.profiles.firstOrNull()
        val name = nickname.trim().takeIf { it.isNotBlank() }
            ?: profile?.name?.takeIf { it.isNotBlank() }
            ?: account.name.takeIf { it.isNotBlank() }
            ?: applicationContext.getString(R.string.default_replay_holder)
        return Identity(
            userId = sha256("${account.accountId}:${profile?.profileId.orEmpty()}").take(32),
            deviceId = deviceId(),
            name = name.take(80),
            avatar = profile?.avatar?.takeIf { it.startsWith("https://") },
        )
    }

    /** Re-encode the device's own profile photo before it leaves the device. */
    private suspend fun encodeAvatar(source: String?): String? {
        if (source == null) return null
        return withTimeoutOrNull(3_000L) {
            withContext(Dispatchers.IO) {
                try {
                    val request = ImageRequest.Builder(applicationContext)
                        .data(source)
                        .size(96)
                        .allowHardware(false)
                        .build()
                    val result = SingletonImageLoader.get(applicationContext).execute(request)
                    val bitmap = (result as? SuccessResult)?.image?.toBitmap() ?: return@withContext null
                    val scale = minOf(1f, 96f / maxOf(bitmap.width, bitmap.height))
                    val resized = Bitmap.createScaledBitmap(
                        bitmap,
                        (bitmap.width * scale).toInt().coerceAtLeast(1),
                        (bitmap.height * scale).toInt().coerceAtLeast(1),
                        true,
                    )
                    val bytes = ByteArrayOutputStream()
                    if (resized.compress(Bitmap.CompressFormat.JPEG, 75, bytes) && bytes.size() <= 10_240) {
                        Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
                    } else null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    // ------------------------------------------------------- recent kicks --

    /**
     * Parties this device was removed from, and when it may ask again.
     *
     * Held here rather than on the server, which forgets a party minutes after
     * it empties and would have to keep a list of who is not welcome where for
     * far longer than it keeps the party itself. A host who removes somebody
     * gets a door that stays shut for a day without the server carrying a
     * grudge; somebody determined to get back in can clear the app's data, and
     * that is an acceptable trade for a guard rail rather than a ban.
     *
     * Stored as code → the epoch millisecond it lapses, pruned on every read.
     */
    private fun recentKicks(): Map<String, Long> {
        val raw = prefs.getString(KEY_KICKED, null) ?: return emptyMap()
        val stored = runCatching {
            json.decodeFromString(MapSerializer(String.serializer(), Long.serializer()), raw)
        }.getOrNull() ?: return emptyMap()
        val now = System.currentTimeMillis()
        val live = stored.filterValues { it > now }
        if (live.size != stored.size) writeKicks(live)
        return live
    }

    private fun writeKicks(entries: Map<String, Long>) {
        if (entries.isEmpty()) {
            prefs.edit().remove(KEY_KICKED).apply()
            return
        }
        val encoded = json.encodeToString(
            MapSerializer(String.serializer(), Long.serializer()),
            entries,
        )
        prefs.edit().putString(KEY_KICKED, encoded).apply()
    }

    /** @see recentKicks */
    private fun recordKick(code: String) {
        val normalised = code.filter { it.isLetterOrDigit() }.uppercase()
        if (normalised.isEmpty()) return
        writeKicks(recentKicks() + (normalised to System.currentTimeMillis() + KICK_BLOCK_MS))
    }

    /**
     * Refuses a party this device was recently removed from.
     *
     * The refusal says it was removed and not for how long: a countdown is an
     * invitation to wait it out, and the listener's business is with the host
     * rather than with a timer.
     */
    private fun refuseIfRecentlyKicked(code: String) {
        if (recentKicks().containsKey(code)) {
            throw PartyException(
                "recently_kicked",
                "Couldn’t let you in — you’ve recently been kicked out of this party.",
            )
        }
    }

    /**
     * The picture the rest of the party will see against this device's name.
     *
     * Read off [identity] rather than the account directly, so the settings
     * screen shows what will actually be sent rather than a second guess at it
     * — including answering null in the cases a party cannot be joined at all.
     */
    fun myAvatarUrl(): String? = if (AurelisApplication.authStore.isSignedIn) {
        identity()?.avatar
    } else {
        LocalProfile.photoUri.value
    }

    fun defaultDisplayName(): String? = identity(nickname = "")?.name

    /**
     * This install's identity to the party, independent of who is signed in.
     *
     * The server counts devices, not people, and uses this to tell a rejoin
     * from a sixth device — so it has to survive a sign-out, an account switch
     * and a process death, and must not survive an uninstall.
     */
    @Synchronized
    private fun deviceId(): String {
        prefs.getString(KEY_DEVICE, null)?.let { return it }
        return UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_DEVICE, it).apply()
        }
    }

    private fun recordActivity(entry: PartyActivity) {
        val next = (listOf(entry) + _activity.value).take(100)
        _activity.value = next
    }

    /**
     * Who is in a party, before committing a slot to it.
     *
     * Unauthenticated on both sides — see the server's `handlePreviewParty` for
     * why that is safe — so this works from the code somebody read out as
     * readily as from a tapped link. A party this device was recently removed
     * from is refused here too, so the refusal arrives while the code is still
     * on screen rather than after a confirmation the listener cannot act on.
     */
    suspend fun previewParty(code: String): Result<PartyPreview> {
        val cleaned = code.filter { it.isLetterOrDigit() }.uppercase()
        if (cleaned.length != CODE_LENGTH) {
            return Result.failure(PartyException("bad_code", "A party code is six letters or digits."))
        }
        return runCatching {
            refuseIfRecentlyKicked(cleaned)
            val response = http.get("${JamInvite.originFor(cleaned)}/api/parties/$cleaned/preview")
            if (!response.status.isSuccess()) throw response.toPartyException()
            response.body<PartyPreview>()
        }.onFailure {
            Log.w(TAG, "could not look up a party: ${redact(it.message)}")
        }
    }

    private suspend fun post(url: String, body: JoinRequest, rejoinToken: String? = null): PartyMembership {
        val response = http.post(url) {
            rejoinToken?.let { header("Authorization", "Bearer $it") }
            contentType(ContentType.Application.Json)
            setBody(body)
            timeout { requestTimeoutMillis = BACKUP_PROBE_MS }
        }
        if (response.status.value == 503 && url == "$defaultServer/api/parties") {
            val raw = response.bodyAsText()
            val refusal = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            if (refusal?.get("code")?.jsonPrimitive?.content == "server_full" &&
                refusal["created"]?.jsonPrimitive?.content == "false") {
                throw PartyException("capacity_no_room_created", "Primary room capacity reached.", 503)
            }
            throw PartyException("http_503", UNREACHABLE, 503)
        }
        if (!response.status.isSuccess()) throw response.toPartyException()
        return response.body()
    }

    private suspend fun HttpResponse.toPartyException(): PartyException {
        val body = runCatching { bodyAsText() }.getOrDefault("")
        val parsed = runCatching { json.decodeFromString(ApiError.serializer(), body) }.getOrNull()
        return PartyException(
            code = parsed?.code.orEmpty().ifBlank { "http_${status.value}" },
            message = parsed?.message?.takeIf { it.isNotBlank() }
                // 422 is the server rejecting an identity, which here can only
                // mean the account layer handed over something blank.
                ?: if (status.value == 422) "This account can't be used to jam."
                else "The party server said ${status.value}.",
            statusCode = status.value,
        )
    }

    /**
     * A message with every server address taken out of it.
     *
     * Failures from the HTTP and WebSocket layers name the host they were
     * talking to — that is what they are for — and those messages end up in two
     * places that must not carry it: logcat, and the error line on the Listen
     * Together screen. So nothing from below this class reaches either without
     * passing through here.
     */
    private fun redact(text: String?): String {
        var out = text.orEmpty()
        if (out.isEmpty()) return out
        token?.takeIf { it.isNotBlank() }?.let { out = out.replace(it, "<party token>") }
        out = out.replace(defaultServer, SERVER_PLACEHOLDER, ignoreCase = true)
            .replace(defaultServer.substringAfter("://"), SERVER_PLACEHOLDER, ignoreCase = true)
        return out.replace(ABSOLUTE_URL, SERVER_PLACEHOLDER)
    }

    /**
     * What the listener is told when the transport fails.
     */
    private fun Throwable.displayMessage(): String = when (this) {
        is PartyException -> message ?: UNREACHABLE
        else -> UNREACHABLE
    }

    private fun wsBase(code: String): String = JamInvite.originFor(code).replaceFirst("https://", "wss://")

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray())
        .joinToString("") { "%02x".format(it) }

    const val CODE_LENGTH = 6

    private const val TAG = "ListenTogether"
    private const val PREFS = "aurelis_listen_together"
    private const val MEMBERSHIP_PREFS = "aurelis_listen_membership_secure"
    private val ROOM_CODE = Regex("[A-Z0-9]{6}")
    private const val KEY_LEGACY_SERVER = "server_url"
    private const val KEY_MEMBERSHIP_ORIGIN = "membership_origin"

    /** What a redacted address reads as. Not a hostname, so it cannot be resolved back. */
    private const val SERVER_PLACEHOLDER = "<party server>"

    private const val UNREACHABLE = "Couldn’t reach the party server."

    private val ABSOLUTE_URL = Regex("""(?:https?|wss?)://[^\s,;)\]}'\"]+""", RegexOption.IGNORE_CASE)
    private const val KEY_CODE = "party_code"
    private const val KEY_TOKEN = "party_token"
    private const val KEY_DEVICE = "device_id"
    private const val KEY_NICKNAME = "party_nickname"
    private const val KEY_KICKED = "party_kicked_until"

    /** How long a removal keeps this device out of that party. */
    private const val KICK_BLOCK_MS = 24L * 60 * 60 * 1000

    private const val PING_INTERVAL_MS = 15_000L
    // Polled only while the Listen Together screen is open and no party socket is
    // live (see shouldSkipIdleProbe), so 10s costs nothing when nobody is looking.
    private const val HEALTH_POLL_INTERVAL_MS = 10_000L
    // Debounces rapid screen toggles and network-callback bursts. Must stay at or
    // below the poll interval, or the debounce silently stretches the poll.
    private const val HEALTH_MIN_GAP_MS = 5_000L
    private const val REPORT_INTERVAL_MS = 10_000L
    private const val HEALTH_TIMEOUT_MS = 30_000L
    private const val PRIMARY_PROBE_MS = 5_000L
    private const val BACKUP_PROBE_MS = 75_000L
}
