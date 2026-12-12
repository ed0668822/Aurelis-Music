// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.stats

import android.content.Context
import android.net.Uri
import com.music.aurelis.BuildConfig
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.LocalProfile
import com.music.aurelis.data.settings.SearchHistory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Required
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.File
import java.time.YearMonth
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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
 * Every preference except credentials (see [AppSettings.exportPrefs]), and every
 * month of listening. Not the audio cache, the downloads or the artwork: those
 * are megabytes that re-fetch themselves, and a backup that is mostly cache is
 * one nobody keeps.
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

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val compactJson = Json(json) { prettyPrint = false }

    /** A suggested filename for an encrypted backup. */
    fun suggestedName(): String =
        "aurelis-backup-${DateTimeFormatter.ofPattern("yyyy-MM-dd").format(
            Instant.now().atZone(ZoneId.systemDefault()),
        )}.aurelisbackup"

    /**
     * Writes a backup to [target], a document the user picked.
     *
     * Through the content resolver rather than a [java.io.File] because the
     * destination is wherever they chose — Drive, a USB stick, a folder this app
     * has no path to and no permission for. The picker grants access to that one
     * document and nothing else, which is the correct amount.
     */
    @OptIn(ExperimentalSerializationApi::class)
    suspend fun exportTo(context: Context, target: Uri, password: CharArray): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            restoreLock.withLock {
                val buckets = ListeningStats.exportAll()
                val file = BackupFile(
                    versionName = BuildConfig.VERSION_NAME,
                    exportedAt = Instant.now().toString(),
                    settings = AppSettings.exportPrefs().mapNotNull { (key, value) ->
                        PrefValue.of(value)?.let { key to it }
                    }.toMap(),
                    listening = buckets,
                    localProfileName = LocalProfile.exportDisplayName(),
                )
                require(password.size in 12..128) { "Invalid backup passphrase length" }
                context.contentResolver.openOutputStream(target, "wt")
                    ?.buffered()?.use { out ->
                        BackupEncryption.encrypt(out, password, MAX_ENCRYPTED_PLAINTEXT_BYTES) { plaintext ->
                            compactJson.encodeToStream(BackupFile.serializer(), file, plaintext)
                        }
                    } ?: error("Couldn't open that file for writing")
                buckets.size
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

    internal fun parseDocument(input: InputStream, password: CharArray? = null): BackupFile {
        val buffered = input.buffered()
        buffered.mark(8)
        val encrypted = BackupEncryption.hasMagic(buffered)
        buffered.reset()
        if (!encrypted) {
            // A file unlocked with a password must still be encrypted if the provider changed it.
            if (password != null) throw BackupEncryption.AuthenticationFailed()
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
        AppSettings.importPrefs(context, file.settings.mapValues { requireNotNull(it.value.decoded()) })
        file.localProfileName?.let { LocalProfile.importDisplayName(context, it) }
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
                        settings = AppSettings.exportPrefs().mapValues { requireNotNull(PrefValue.of(it.value)) },
                        localProfileName = LocalProfile.exportDisplayName(),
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
     * from a *newer* schema is refused rather than partially read; one from an
     * version-one backup may omit optional fields such as the profile name.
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
