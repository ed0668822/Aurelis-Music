// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.sources

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.music.aurelis.auth.EncryptedPrefs
import com.music.aurelis.data.TrackLog
import com.music.aurelis.data.jellyfin.JellyfinService
import com.music.aurelis.data.opensubsonic.OpenSubsonicService
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.AudioQuality
import com.music.aurelis.data.settings.permits
import com.music.aurelis.data.sources.addon.AddonAuth
import com.music.aurelis.data.sources.addon.AddonClient
import com.music.aurelis.data.sources.addon.AddonException
import com.music.aurelis.data.sources.addon.AddonQualityOption
import com.music.aurelis.data.sources.addon.DetectedFormat
import com.music.aurelis.data.sources.addon.SourceFormats
import com.music.aurelis.playback.audio.LosslessOutput
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import java.util.UUID

/**
 * One configured source: which protocol, which index.
 *
 * Stored in encrypted prefs — [baseUrl] may hold a private addon token or
 * OpenSubsonic server credentials, never plain-text SharedPreferences.
 */
@Serializable
data class SourceConfig(
    val id: String = UUID.randomUUID().toString(),
    val kind: SourceKind,
    /** What the user called it. Blank falls back to the server's host, or the kind's own label. */
    val label: String = "",
    val baseUrl: String = "",
    /**
     * Every provider is opt-in. Only YouTube Music (the permanent fallback) and
     * an addon the listener just added themselves start on.
     */
    val enabled: Boolean = kind == SourceKind.YOUTUBE || kind == SourceKind.ADDON,
    val allowDownloads: Boolean = !kind.isCatalogOnly,
    val checkValidLossless: Boolean = false,
    val qualityOptions: List<AddonQualityOption> = emptyList(),
    val pickedQuality: String? = null,
    val aurelisAuth: Boolean? = null,
    /** A separate consent prevents a legacy audio opt-in from enabling the new catalogue. */
    val catalogOptIn: Boolean = false,
) {
    val activeQuality: AddonQualityOption?
        get() = qualityOptions.firstOrNull { it.value == pickedQuality } ?: qualityOptions.firstOrNull()

    val lacksLosslessOutput: Boolean
        get() = checkValidLossless && !LosslessOutput.capable

    val needsAddonUpdate: Boolean
        get() = kind == SourceKind.ADDON && aurelisAuth == false

    internal fun withPolicyOf(other: SourceConfig) =
        copy(
            allowDownloads = other.allowDownloads,
            checkValidLossless = other.checkValidLossless,
            qualityOptions = other.qualityOptions,
            aurelisAuth = other.aurelisAuth,
        )

    val displayName: String
        get() = label.ifBlank {
            baseUrl.takeIf { it.isNotBlank() }
                ?.let { runCatching { Uri.parse(it).host }.getOrNull() }
                ?: kind.label
        }

    val isComplete: Boolean
        get() = !kind.needsServer || baseUrl.isNotBlank()
}

/**
 * The user's sources, tried in [SourceKind.rank] order and dynamically ranked
 * by Aurelis Unified Intelligence (ASI) based on observed quality, latency, and
 * reliability.
 *
 * Every provider except [SourceKind.YOUTUBE] is off until the listener turns
 * it on from the sources screen.
 */
object SourceRegistry {

    private const val TAG = "Aurelis Music"

    private lateinit var prefs: SharedPreferences

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val configs = MutableStateFlow<List<SourceConfig>>(emptyList())

    private var instances: Map<String, MusicSource> = emptyMap()

    fun init(context: Context) {
        prefs = EncryptedPrefs.open(context, "aurelis_sources", "aurelis_sources_plain")

        val stored = prefs.getString(KEY_SOURCES, null)?.let(::decodeStored) ?: emptyList()
        val optInDone = prefs.getBoolean(KEY_PROVIDERS_OPT_IN_V4, false)
        val after = sourcesForInit(stored, applyProviderOptIn = !optInDone)

        publish(after, persist = false)
        if (after != stored || !optInDone) {
            prefs.edit()
                .putString(KEY_SOURCES, json.encodeToString(ListSerializer(SourceConfig.serializer()), after))
                .putBoolean(KEY_PROVIDERS_OPT_IN_V4, true)
                .apply()
        }
    }

    /**
     * Built-in seeding and one-time source migrations, kept pure for tests.
     *
     * [applyProviderOptIn] runs once on fresh installs and upgrades: it turns
     * off every built-in provider except YouTube. Servers and addons the
     * listener configured are left as they are, and anything turned on
     * afterwards stays on.
     */
    internal fun sourcesForInit(
        stored: List<SourceConfig>,
        applyProviderOptIn: Boolean = false,
    ): List<SourceConfig> {
        val seeded = stored + BUILT_IN_KINDS
            .filter { kind -> stored.none { it.kind == kind } }
            .map { SourceConfig(kind = it) }

        return seeded
            .filterNot { it.kind == SourceKind.MODULE }
            .map { config ->
                when {
                    config.kind.isCatalogOnly -> {
                        val consent = !applyProviderOptIn && config.enabled && config.catalogOptIn
                        config.copy(
                            enabled = consent,
                            catalogOptIn = consent,
                            allowDownloads = false,
                        )
                    }
                    config.kind == SourceKind.YOUTUBE && !config.enabled -> config.copy(enabled = true)
                    applyProviderOptIn && config.kind in OPT_IN_BUILT_IN_KINDS ->
                        config.copy(enabled = false)
                    else -> config
                }
            }
    }

    private fun decodeStored(raw: String): List<SourceConfig> {
        val elements = runCatching { json.parseToJsonElement(raw).jsonArray }
            .getOrElse { return emptyList() }
        return elements.mapNotNull { element ->
            runCatching { json.decodeFromJsonElement(SourceConfig.serializer(), element) }
                .onFailure { TrackLog.w(TAG, "dropping unreadable stored source: ${it.message}") }
                .getOrNull()
        }
    }

    fun active(): List<MusicSource> {
        val unverified = AddonAuth.standingRefusal() != null
        return enabledAudioConfigs(configs.value)
            .filterNot { unverified && it.kind == SourceKind.ADDON && it.aurelisAuth == true }
            .sortedBy { it.kind.rank }
            .mapNotNull { instances[it.id] }
    }

    fun activeForDownload(): List<MusicSource> =
        active().filter { config(it.configId)?.allowDownloads != false }

    enum class DownloadExclusion {
        DOWNLOADS_NOT_ALLOWED,
    }

    fun addonsLeftOutOfDownloads(): List<Pair<SourceConfig, DownloadExclusion>> =
        enabledConfigs(configs.value)
            .filter { it.kind == SourceKind.ADDON }
            .mapNotNull { config ->
                when {
                    !config.allowDownloads -> config to DownloadExclusion.DOWNLOADS_NOT_ALLOWED
                    else -> null
                }
            }

    fun updatePolicy(
        configId: String,
        allowDownloads: Boolean,
        checkValidLossless: Boolean,
        qualityOptions: List<AddonQualityOption>,
        aurelisAuth: Boolean,
    ) {
        val current = config(configId) ?: return
        if (current.allowDownloads == allowDownloads &&
            current.checkValidLossless == checkValidLossless &&
            current.qualityOptions == qualityOptions &&
            current.aurelisAuth == aurelisAuth
        ) {
            return
        }
        TrackLog.d(
            TAG,
            "${current.displayName}: manifest now says allowDownloads=$allowDownloads " +
                "checkValidLossless=$checkValidLossless qualityOptions=${qualityOptions.map { it.value }} " +
                "aurelisAuth=$aurelisAuth",
        )
        publish(
            configs.value.map {
                if (it.id == configId) {
                    it.copy(
                        allowDownloads = allowDownloads,
                        checkValidLossless = checkValidLossless,
                        qualityOptions = qualityOptions,
                        aurelisAuth = aurelisAuth,
                    )
                } else {
                    it
                }
            },
        )
    }

    fun markAddonOutdated(configId: String) {
        val current = config(configId) ?: return
        if (current.aurelisAuth == false) return
        TrackLog.d(TAG, "${current.displayName}: no usable manifest, so it can't declare aurelisAuth")
        publish(configs.value.map { if (it.id == configId) it.copy(aurelisAuth = false) else it })
    }

    internal fun enabledConfigs(configs: List<SourceConfig>): List<SourceConfig> =
        configs.filter { it.enabled && it.isComplete }

    /** Opt-in catalogue links never enter search-to-play, substitution, prefetch or download routing. */
    internal fun enabledAudioConfigs(configs: List<SourceConfig>): List<SourceConfig> =
        enabledConfigs(configs).filterNot { it.kind.isCatalogOnly }

    fun activeForPlayback(): List<MusicSource> {
        val ceiling = AppSettings.effectiveAudioQuality
        return active().filter { ceiling.permits(it.kind) }
    }

    fun permitsForPlayback(
        configId: String?,
        ceiling: AudioQuality = AppSettings.effectiveAudioQuality,
    ): Boolean {
        val kind = configId?.let { config(it)?.kind } ?: return true
        return ceiling.permits(kind)
    }

    fun instance(configId: String): MusicSource? = instances[configId]

    fun config(configId: String): SourceConfig? = configs.value.firstOrNull { it.id == configId }

    fun clearCompletedAddonTrackCalls() {
        instances.values
            .filterIsInstance<AddonSource>()
            .forEach(AddonSource::clearCompletedTrackCalls)
    }

    // ── Editing ─────────────────────────────────────────────────────────

    fun add(config: SourceConfig) = publish(configs.value + config.tidied())

    fun update(config: SourceConfig) =
        config.tidied().let { tidied ->
            publish(configs.value.map { if (it.id == tidied.id) tidied else it })
        }

    private fun SourceConfig.tidied(): SourceConfig = when (kind) {
        SourceKind.ADDON -> copy(baseUrl = AddonClient.normalizeBase(baseUrl))
        SourceKind.OPENSUBSONIC, SourceKind.JELLYFIN -> copy(baseUrl = baseUrl.trim().trimEnd('/'))
        else -> this
    }

    fun remove(configId: String) {
        val target = config(configId) ?: return
        if (target.kind == SourceKind.OPENSUBSONIC || target.kind == SourceKind.JELLYFIN) {
            publish(
                configs.value.map {
                    if (it.id == configId) it.copy(baseUrl = "", label = "", enabled = false) else it
                },
            )
            return
        }
        if (target.kind in BUILT_IN_KINDS) return
        publish(configs.value.filterNot { it.id == configId })
    }

    fun setEnabled(configId: String, enabled: Boolean) {
        if (!enabled && config(configId)?.kind == SourceKind.YOUTUBE) return
        publish(configs.value.map { if (it.id == configId) it.withUserEnabled(enabled) else it })
    }

    internal fun SourceConfig.withUserEnabled(enabled: Boolean): SourceConfig =
        if (kind.isCatalogOnly) {
            copy(enabled = enabled, catalogOptIn = enabled, allowDownloads = false)
        } else {
            copy(enabled = enabled)
        }

    fun reorderAddons(orderedIds: List<String>) {
        val addons = configs.value.filter { it.kind.isUserAdded }
        if (addons.size < 2) return
        val byId = addons.associateBy { it.id }
        val moved = orderedIds.mapNotNull(byId::get)
        val missed = addons.filterNot { config -> moved.any { it.id == config.id } }
        val reordered = moved + missed
        if (reordered.map { it.id } == addons.map { it.id }) return
        publish(reordered + configs.value.filterNot { it.kind.isUserAdded })
    }

    private fun publish(next: List<SourceConfig>, persist: Boolean = true) {
        configs.value = next
        val previous = instances
        instances = next.associate { config ->
            val existing = previous[config.id]?.takeIf { it.configuredBy(config) }
            config.id to (existing ?: build(config))
        }
        previous.values.filterNot { it in instances.values }
            .filterIsInstance<AddonSource>()
            .forEach { it.release() }
        if (persist && ::prefs.isInitialized) {
            prefs.edit()
                .putString(KEY_SOURCES, json.encodeToString(ListSerializer(SourceConfig.serializer()), next))
                .apply()
        }
    }

    suspend fun identify(url: String, existing: SourceConfig? = null): Result<SourceConfig> {
        if (existing?.kind == SourceKind.OPENSUBSONIC) {
            val parsed = OpenSubsonicService.parseEndpoint(url)
                ?: return Result.failure(
                    AddonException("Use https://user:password@your-server.example format"),
                )
            val ping = OpenSubsonicService.ping(parsed.normalizedUrl)
            val label = ping.getOrNull()?.let { info ->
                info.type?.takeIf { it.isNotBlank() }?.let { "OpenSubsonic · $it" }
            } ?: existing.label
            return Result.success(
                existing.copy(
                    kind = SourceKind.OPENSUBSONIC,
                    baseUrl = parsed.normalizedUrl,
                    label = label,
                    enabled = true,
                ),
            )
        }
        if (existing?.kind == SourceKind.JELLYFIN) {
            val parsed = JellyfinService.parseEndpoint(url)
                ?: return Result.failure(
                    AddonException("Use https://user:password@your-server.example or https://apikey@your-server.example format"),
                )
            val info = JellyfinService.health(parsed.normalizedUrl).getOrNull()
            val label = info?.serverName?.takeIf { it.isNotBlank() }?.let { "Jellyfin · $it" }
                ?: existing.label
            return Result.success(
                existing.copy(
                    kind = SourceKind.JELLYFIN,
                    baseUrl = parsed.normalizedUrl,
                    label = label,
                    enabled = true,
                ),
            )
        }
        val detected = SourceFormats.identify(url).getOrElse { return Result.failure(it) }
        return when (detected) {
            is DetectedFormat.Addon -> Result.success(
                (existing ?: SourceConfig(kind = SourceKind.ADDON)).copy(
                    kind = SourceKind.ADDON,
                    baseUrl = detected.baseUrl,
                    label = detected.manifest.displayName,
                    allowDownloads = detected.manifest.downloadsAllowed,
                    checkValidLossless = detected.manifest.requiresLosslessOutput,
                    qualityOptions = detected.manifest.qualityOptions,
                    aurelisAuth = detected.manifest.requiresAurelisAuth,
                    pickedQuality = existing?.pickedQuality?.takeIf { picked ->
                        detected.manifest.qualityOptions.any { it.value == picked }
                    },
                ),
            )
            is DetectedFormat.ModuleIndex -> Result.success(
                (existing ?: SourceConfig(kind = SourceKind.CUSTOM_MODULE)).copy(
                    kind = SourceKind.CUSTOM_MODULE,
                    baseUrl = detected.url,
                    label = existing?.label.orEmpty(),
                    qualityOptions = emptyList(),
                    pickedQuality = null,
                ),
            )
            is DetectedFormat.Unsupported -> Result.failure(AddonException(detected.reason))
        }
    }

    fun duplicateOf(url: String, exceptId: String? = null): SourceConfig? {
        val wanted = canonicalUrl(url)
        if (wanted.isEmpty()) return null
        return configs.value.firstOrNull { it.id != exceptId && canonicalUrl(it.baseUrl) == wanted }
    }

    private fun canonicalUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        val parsed = trimmed.toHttpUrlOrNull() ?: return trimmed
        val path = parsed.encodedPath.trimEnd('/')
        val query = parsed.encodedQuery?.let { "?$it" }.orEmpty()
        return "${parsed.scheme}://${parsed.host}${if (parsed.port != defaultPort(parsed.scheme)) ":${parsed.port}" else ""}$path$query"
    }

    private fun defaultPort(scheme: String) = if (scheme == "https") 443 else 80

    suspend fun probeCandidate(config: SourceConfig): SourceHealth = build(config).health()

    private fun build(config: SourceConfig): MusicSource = when (config.kind) {
        SourceKind.ADDON -> AddonSource(config)
        SourceKind.CUSTOM_MODULE -> ModuleSource(config)
        SourceKind.MODULE -> ModuleSource(config)
        SourceKind.JIOSAAVN -> JioSaavnSource(config)
        SourceKind.AUDIUS -> AudiusSource(config)
        SourceKind.SOUNDCLOUD -> SoundCloudSource(config)
        SourceKind.BANDCAMP -> BandcampSource(config)
        SourceKind.INTERNET_ARCHIVE -> InternetArchiveSource(config)
        SourceKind.OPENSUBSONIC -> OpenSubsonicSource(config)
        SourceKind.JELLYFIN -> JellyfinSource(config)
        SourceKind.RADIO_BROWSER -> RadioBrowserSource(config)
        SourceKind.YOUTUBE -> YouTubeSource(config)
    }

    private fun MusicSource.configuredBy(config: SourceConfig): Boolean =
        this is ConfigBacked && this.config.withPolicyOf(config) == config

    internal interface ConfigBacked {
        val config: SourceConfig
    }

    // ── Track identity ──────────────────────────────────────────────────

    fun trackKey(configId: String, trackId: String) = "$PREFIX$configId$SEPARATOR$trackId"

    fun parseTrackKey(key: String): Pair<String, String>? = SourceTrackKeys.parse(key)

    fun trackUri(configId: String, trackId: String): String =
        Uri.Builder()
            .scheme("aurelis")
            .authority("source")
            .appendQueryParameter("s", configId)
            .appendQueryParameter("t", trackId)
            .build()
            .toString()

    internal val OPT_IN_BUILT_IN_KINDS = listOf(
        SourceKind.JIOSAAVN,
        SourceKind.AUDIUS,
        SourceKind.SOUNDCLOUD,
        SourceKind.BANDCAMP,
        SourceKind.INTERNET_ARCHIVE,
        SourceKind.RADIO_BROWSER,
    )

    internal val BUILT_IN_KINDS = listOf(
        SourceKind.JIOSAAVN,
        SourceKind.AUDIUS,
        SourceKind.SOUNDCLOUD,
        SourceKind.BANDCAMP,
        SourceKind.INTERNET_ARCHIVE,
        SourceKind.OPENSUBSONIC,
        SourceKind.JELLYFIN,
        SourceKind.YOUTUBE,
        SourceKind.RADIO_BROWSER,
    )

    private const val KEY_SOURCES = "sources"
    private const val KEY_PROVIDERS_OPT_IN_V4 = "providers_opt_in_v4"
    private const val PREFIX = "src:"
    private const val SEPARATOR = "::"
}
