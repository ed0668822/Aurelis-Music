// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.stats

import android.content.Context
import android.net.Uri
import android.os.Build
import com.music.aurelis.BuildConfig
import com.music.aurelis.data.OfflinePlaylists
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.LocalProfile
import com.music.aurelis.data.settings.SearchHistory
import com.music.aurelis.data.spotify.LocalPlaylistStore
import com.music.aurelis.intelligence.IntelligenceMemory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Selective categories included inside an encrypted `AURLBAK1` recovery container.
 *
 * Replay is not a separate toggle because monthly, annual, and all-time Replay
 * summaries derive deterministically from listening history and minutes.
 */
@Serializable
data class BackupScope(
    val includeHistoryAndMinutes: Boolean = true,
    val includePlaylistsAndAlbums: Boolean = true,
    val includeLikes: Boolean = true,
    val includeSettings: Boolean = true,
    val includeIntelligenceProfile: Boolean = true,
) {
    fun hasAnySelection(): Boolean =
        includeHistoryAndMinutes ||
            includePlaylistsAndAlbums ||
            includeLikes ||
            includeSettings ||
            includeIntelligenceProfile

    companion object {
        val ALL = BackupScope()
    }
}

/**
 * Your portable settings and listening history, in a file you own.
 *
 * Two errands, and they are the same errand: moving to a new phone, and being
 * able to see what is being kept. Everything Replay counts lives only on this
 * device, which is the point of it — and the flip side of that is that a factory
 * reset takes it with no way back, so there has to be a way out.
 *
 * ## What is in it
 *
 * Every preference except credentials (see [AppSettings.exportPrefs]), every
 * month of listening, the local profile name, local/offline playlists & likes,
 * and optionally the compact Aurelis Intelligence taste profile (never ONNX
 * model binaries, audio cache, downloads, or artwork).
 *
 * ## Typed values rather than a JSON object
 *
 * Preferences come off Android as `Map<String, Any?>` and go back the same way,
 * where the *type* decides which `put` is called. Written as plain JSON, `0.5`
 * comes back a Double and lands in a Float preference as a class-cast crash the
 * first time it is read — weeks later, in a settings screen, with nothing
 * pointing at the import. So each value carries its type and is parsed back into
 * exactly the type it left as. Invalid typed values abort the restore.
 */
object Backup {

    const val MIN_PASSPHRASE_LENGTH = 8
    const val MAX_PASSPHRASE_LENGTH = 128

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val compactJson = Json(json) { prettyPrint = false }

    /** A suggested filename for a local encrypted recovery export. */
    fun suggestedName(): String =
        "Aurelis-Recovery-${DateTimeFormatter.ofPattern("yyyy-MM-dd").format(
            Instant.now().atZone(ZoneId.systemDefault()),
        )}.aurelisbackup"

    /** Encrypted backup payload ready for SAF or Google Drive upload. */
    data class EncryptedBackupPayload(
        val bytes: ByteArray,
        val months: Int,
        val settingsCount: Int,
        val exportedAt: String,
        val sha256Hex: String,
    )

    /** Result metadata for a completed local encrypted export via SAF. */
    data class LocalExportSummary(
        val months: Int,
        val sizeBytes: Long,
        val exportedAt: String,
    )

    private suspend fun buildBackupFile(scope: BackupScope = BackupScope.ALL): BackupFile {
        val buckets = if (scope.includeHistoryAndMinutes) ListeningStats.exportAll() else emptyList()
        val device = listOfNotNull(
            Build.MANUFACTURER?.takeIf { it.isNotBlank() },
            Build.MODEL?.takeIf { it.isNotBlank() },
        ).joinToString(" ").takeIf { it.isNotBlank() }
        val exportedSettings = if (scope.includeSettings) {
            AppSettings.exportPrefs().mapNotNull { (key, value) ->
                PrefValue.of(value)?.let { key to it }
            }.toMap()
        } else {
            emptyMap()
        }
        return BackupFile(
            versionName = BuildConfig.VERSION_NAME,
            exportedAt = Instant.now().toString(),
            settings = exportedSettings,
            listening = buckets,
            localProfileName = if (scope.includeSettings) LocalProfile.exportDisplayName() else null,
            deviceModel = device,
            localPlaylistsJson = if (scope.includePlaylistsAndAlbums) LocalPlaylistStore.exportRawJson() else null,
            offlinePlaylistsJson = if (scope.includePlaylistsAndAlbums || scope.includeLikes) {
                OfflinePlaylists.exportRawJson()
            } else {
                null
            },
            intelligenceMemoryJson = if (scope.includeIntelligenceProfile) {
                IntelligenceMemory.exportRawJson()
            } else {
                null
            },
        )
    }

    /**
     * Produces an E2E-encrypted `AURLBAK1` payload in memory with a fresh PBKDF2
     * salt and AES-256-GCM nonce on every invocation.
     */
    @OptIn(ExperimentalSerializationApi::class)
    suspend fun exportEncryptedBytes(
        password: CharArray,
        scope: BackupScope = BackupScope.ALL,
    ): Result<EncryptedBackupPayload> =
        withContext(Dispatchers.IO) {
            runCatching {
                restoreLock.withLock {
                    require(password.size in MIN_PASSPHRASE_LENGTH..MAX_PASSPHRASE_LENGTH) {
                        "Invalid backup passphrase length"
                    }
                    val file = buildBackupFile(scope)
                    val buffer = ByteArrayOutputStream()
                    BackupEncryption.encrypt(buffer, password, MAX_ENCRYPTED_PLAINTEXT_BYTES) { plaintext ->
                        compactJson.encodeToStream(BackupFile.serializer(), file, plaintext)
                    }
                    val bytes = buffer.toByteArray()
                    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
                        .joinToString("") { "%02x".format(it) }
                    EncryptedBackupPayload(
                        bytes = bytes,
                        months = file.listening.size,
                        settingsCount = file.settings.size,
                        exportedAt = file.exportedAt,
                        sha256Hex = digest,
                    )
                }
            }.onFailure { if (it is CancellationException) throw it }
        }

    /**
     * Writes a backup to [target], a document the user picked.
     *
     * Through the content resolver rather than a [java.io.File] because the
     * destination is wherever they chose — Drive, a USB stick, a folder this app
     * has no path to and no permission for. The picker grants access to that one
     * document and nothing else, which is the correct amount.
     */
    /**
     * Writes an encrypted `AURLBAK1` backup to [target] using [scope] and returns
     * its month count, exact encrypted byte size, and ISO timestamp.
     */
    @OptIn(ExperimentalSerializationApi::class)
    suspend fun exportLocalEncrypted(
        context: Context,
        target: Uri,
        password: CharArray,
        scope: BackupScope = BackupScope.ALL,
    ): Result<LocalExportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            restoreLock.withLock {
                require(password.size in MIN_PASSPHRASE_LENGTH..MAX_PASSPHRASE_LENGTH) {
                    "Invalid backup passphrase length"
                }
                val file = buildBackupFile(scope)
                val buffer = ByteArrayOutputStream()
                BackupEncryption.encrypt(buffer, password, MAX_ENCRYPTED_PLAINTEXT_BYTES) { plaintext ->
                    compactJson.encodeToStream(BackupFile.serializer(), file, plaintext)
                }
                val encryptedBytes = buffer.toByteArray()
                context.contentResolver.openOutputStream(target, "wt")
                    ?.buffered()?.use { out ->
                        out.write(encryptedBytes)
                    } ?: error("Couldn't open that file for writing")
                LocalExportSummary(
                    months = file.listening.size,
                    sizeBytes = encryptedBytes.size.toLong(),
                    exportedAt = file.exportedAt,
                )
            }
        }.onFailure { if (it is CancellationException) throw it }
    }

    @OptIn(ExperimentalSerializationApi::class)
    suspend fun exportTo(
        context: Context,
        target: Uri,
        password: CharArray,
        scope: BackupScope = BackupScope.ALL,
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            restoreLock.withLock {
                val file = buildBackupFile(scope)
                require(password.size in MIN_PASSPHRASE_LENGTH..MAX_PASSPHRASE_LENGTH) {
                    "Invalid backup passphrase length"
                }
                context.contentResolver.openOutputStream(target, "wt")
                    ?.buffered()?.use { out ->
                        BackupEncryption.encrypt(out, password, MAX_ENCRYPTED_PLAINTEXT_BYTES) { plaintext ->
                            compactJson.encodeToStream(BackupFile.serializer(), file, plaintext)
                        }
                    } ?: error("Couldn't open that file for writing")
                file.listening.size
            }
        }.onFailure { if (it is CancellationException) throw it }
    }

    private val restoreLock = Mutex()

    internal fun parse(text: String): BackupFile = validate(json.decodeFromString(BackupFile.serializer(), text))

    private fun validate(file: BackupFile): BackupFile {
        require(file.app == APP_TAG && file.version == SCHEMA_VERSION) { "Unsupported backup" }
        val months = mutableSetOf<YearMonth>()
        for (bucket in file.listening) {
            val month = YearMonth.parse(bucket.month)
            require(month.toString() == bucket.month && months.add(month) && bucket.version == 1) {
                "Invalid or repeated listening month"
            }
            require(bucket.days.all { (day, ms) -> day in 1..month.lengthOfMonth() && ms >= 0 } &&
                bucket.hours.size == 24 && bucket.hours.all { it >= 0 }) { "Invalid daily or hourly totals" }
        }
        file.settings.values.forEach { requireNotNull(it.decoded()) { "Invalid setting value" } }
        return file
    }

    suspend fun preview(context: Context, source: Uri, password: CharArray? = null): Result<BackupFile> =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(source)?.use { parseDocument(it, password) }
                    ?: error("Could not open backup")
            }.onFailure { if (it is CancellationException) throw it }
        }

    /**
     * Authenticates and previews an encrypted backup stream (e.g. downloaded from
     * Google Drive). When [requireEncrypted] is true, any non-`AURLBAK1` payload
     * is rejected with [BackupEncryption.AuthenticationFailed].
     */
    suspend fun previewEncryptedStream(
        input: InputStream,
        password: CharArray,
        requireEncrypted: Boolean = true,
    ): Result<BackupFile> = withContext(Dispatchers.IO) {
        runCatching {
            parseDocument(input, password, requireEncrypted = requireEncrypted)
        }.onFailure { if (it is CancellationException) throw it }
    }

    suspend fun previewEncryptedBytes(bytes: ByteArray, password: CharArray): Result<BackupFile> =
        previewEncryptedStream(bytes.inputStream(), password, requireEncrypted = true)

    internal fun parseDocument(
        input: InputStream,
        password: CharArray? = null,
        requireEncrypted: Boolean = false,
    ): BackupFile {
        val buffered = input.buffered()
        buffered.mark(8)
        val encrypted = BackupEncryption.hasMagic(buffered)
        buffered.reset()
        if (!encrypted) {
            // A file unlocked with a password or fetched from cloud sync must be encrypted.
            if (requireEncrypted || password != null) throw BackupEncryption.AuthenticationFailed()
            return parseStream(buffered)
        }
        val passphrase = password ?: throw BackupEncryption.PasswordRequired()
        val plaintext = BackupEncryption.decrypt(buffered, passphrase, MAX_ENCRYPTED_PLAINTEXT_BYTES)
        return try {
            parseStream(plaintext.inputStream())
        } finally {
            plaintext.fill(0)
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    internal fun parseStream(input: InputStream, maxBytes: Long = MAX_IMPORT_BYTES): BackupFile =
        validate(json.decodeFromStream(BackupFile.serializer(), LimitedBackupInput(input, maxBytes)))

    private class LimitedBackupInput(input: InputStream, private var remaining: Long) : FilterInputStream(input) {
        override fun read(): Int {
            val value = super.read()
            if (value != -1) consume(1)
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val size = minOf(length.toLong(), remaining + 1).toInt()
            val count = super.read(buffer, offset, size)
            if (count > 0) consume(count)
            return count
        }

        private fun consume(count: Int) {
            remaining -= count.toLong()
            if (remaining < 0) throw IOException("Backup exceeds the 32 MiB import limit")
        }
    }

    private fun applySettings(context: Context, file: BackupFile) {
        if (file.settings.isNotEmpty()) {
            AppSettings.importPrefs(context, file.settings.mapValues { requireNotNull(it.value.decoded()) })
        }
        file.localProfileName?.let { LocalProfile.importDisplayName(context, it) }
        file.localPlaylistsJson?.let { LocalPlaylistStore.importRawJson(context, it) }
        file.offlinePlaylistsJson?.let { OfflinePlaylists.importRawJson(context, it) }
        file.intelligenceMemoryJson?.let { IntelligenceMemory.importRawJson(context, it) }
        AppSettings.reload()
        LocalProfile.reload()
        SearchHistory.reload()
    }

    /** Run before opening any preference-backed services after a process death. */
    fun recover(context: Context) {
        ListeningStats.transaction(context).recover { applySettings(context, parse(it)) }
    }

    internal suspend fun restore(context: Context, file: BackupFile): Result<Summary> = withContext(Dispatchers.IO) {
        runCatching {
            restoreLock.withLock {
                val transaction = ListeningStats.transaction(context)
                transaction.prepare()
                for (bucket in file.listening) {
                    val target = File(transaction.staged, "${bucket.month}.json")
                    target.writeText(json.encodeToString(StoredBucket.serializer(), bucket))
                }
                ListeningStats.replaceHistory {
                    val before = BackupFile(
                        settings = AppSettings.exportPrefs().mapNotNull { (key, value) ->
                            PrefValue.of(value)?.let { key to it }
                        }.toMap(),
                        localProfileName = LocalProfile.exportDisplayName(),
                        localPlaylistsJson = LocalPlaylistStore.exportRawJson(),
                        offlinePlaylistsJson = OfflinePlaylists.exportRawJson(),
                        intelligenceMemoryJson = IntelligenceMemory.exportRawJson(),
                    )
                    transaction.replace(json.encodeToString(BackupFile.serializer(), before),
                        { applySettings(context, file) },
                        { applySettings(context, parse(it)) })
                }
                Summary(file.listening.size, file.settings.size, file.versionName, file.exportedAt)
            }
        }
    }

    /** What an import turned out to contain, for the line shown afterwards. */
    data class Summary(
        val months: Int,
        val settings: Int,
        val from: String,
        val at: String,
    )

    // AEAD must authenticate the entire archive before the preview parses it.
    // Limit new encrypted archives separately without changing legacy JSON compatibility.
    private const val MAX_ENCRYPTED_PLAINTEXT_BYTES = 16 * 1024 * 1024
    private const val MAX_IMPORT_BYTES = 32L * 1024 * 1024
    private const val APP_TAG = "aurelis"

    /**
     * Bump when the shape below stops being readable by an older build. A file
     * from a *newer* schema is refused rather than partially read; one from a
     * version-one backup may omit optional fields such as the profile name,
     * local playlists, or Aurelis Intelligence memory.
     */
    private const val SCHEMA_VERSION = 1

    @Serializable
    data class BackupFile(
        @Required val app: String = APP_TAG,
        @Required val version: Int = SCHEMA_VERSION,
        /** Which build wrote it — for the reader, not for any logic here. */
        val versionName: String = "",
        val exportedAt: String = "",
        @Required val settings: Map<String, PrefValue> = emptyMap(),
        @Required val listening: List<StoredBucket> = emptyList(),
        // Added in A007. Nullable for backwards-compatible imports of v1 JSON.
        // The local photo stays in Android private backup, not portable JSON.
        val localProfileName: String? = null,
        // Added for Google Drive sync metadata & portable local/offline playlists.
        // All nullable so legacy v1 backups remain 100% compatible.
        val deviceModel: String? = null,
        val localPlaylistsJson: String? = null,
        val offlinePlaylistsJson: String? = null,
        // Compact Aurelis Intelligence taste weights (never ONNX model binaries).
        val intelligenceMemoryJson: String? = null,
    )

    /** One preference, with the type it has to be restored as. */
    @Serializable
    data class PrefValue(
        val type: String,
        val value: String? = null,
        val values: List<String> = emptyList(),
    ) {
        fun decoded(): Any? = when (type) {
            BOOLEAN -> value?.toBooleanStrictOrNull()
            INT -> value?.toIntOrNull()
            LONG -> value?.toLongOrNull()
            FLOAT -> value?.toFloatOrNull()?.takeIf { it.isFinite() }
            STRING -> value
            STRING_SET -> values.toSet()
            else -> null
        }

        companion object {
            /**
             * Numbers go out as strings on purpose. JSON has one number type and
             * every parser picks its own Kotlin type back off it, which is
             * exactly the ambiguity this whole class exists to remove.
             */
            fun of(value: Any?): PrefValue? = when (value) {
                is Boolean -> PrefValue(BOOLEAN, value.toString())
                is Int -> PrefValue(INT, value.toString())
                is Long -> PrefValue(LONG, value.toString())
                is Float -> PrefValue(FLOAT, value.toString())
                is String -> PrefValue(STRING, value)
                is Set<*> -> PrefValue(STRING_SET, values = value.filterIsInstance<String>())
                else -> null
            }

            private const val BOOLEAN = "bool"
            private const val INT = "int"
            private const val LONG = "long"
            private const val FLOAT = "float"
            private const val STRING = "string"
            private const val STRING_SET = "stringSet"
        }
    }
}
