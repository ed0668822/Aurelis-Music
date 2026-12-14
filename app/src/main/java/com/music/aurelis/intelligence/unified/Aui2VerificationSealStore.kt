// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import android.content.Context
import com.music.aurelis.BuildConfig
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class Aui2SealedFile(
    val fileName: String,
    val bytes: Long,
    val lastModifiedMs: Long,
    val sha256: String,
    val isBundledAsset: Boolean,
)

@Serializable
internal data class Aui2VerificationSeal(
    val schemaVersion: Int = Aui2VerificationSealStore.CURRENT_SCHEMA_VERSION,
    val appVersionCode: Int,
    val catalogVersion: String,
    val releaseTag: String,
    val verifiedAtMs: Long,
    val verifiedWithVercel: Boolean,
    val pendingReverification: Boolean = false,
    val verifiedModelCount: Int,
    val totalModelCount: Int,
    val verifiedBytes: Long,
    val files: List<Aui2SealedFile>,
)

internal sealed interface Aui2SealEvaluation {
    data class Valid(val seal: Aui2VerificationSeal) : Aui2SealEvaluation
    data class ValidUpdatePending(val seal: Aui2VerificationSeal) : Aui2SealEvaluation
    data object MissingOrStale : Aui2SealEvaluation
}

/**
 * Non-expiring persistent verification seal for AUI 2.0 models (all 5 ONNX models + SmolLM2 tokenizer).
 *
 * Once Aurelis Intelligence is verified against Vercel, this seal keeps the models verified
 * across process restarts, active playback, and offline/airplane-mode sessions without
 * re-hashing ~180 MB on disk or hitting Vercel on every Settings visit.
 *
 * Re-verification is only requested when the app version or model catalog version changes
 * (or when the user manually triggers "Re-verify"), and even then the current verified state
 * is preserved while offline.
 */
internal object Aui2VerificationSealStore {
    const val CURRENT_SCHEMA_VERSION = 1
    const val SEAL_FILE_NAME = "aui2_verification_seal.json"
    const val TOKENIZER_FILE_NAME = "smollm2_135m_tokenizer.json"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun sealFile(storageDir: File): File = File(storageDir, SEAL_FILE_NAME)

    fun read(context: Context): Aui2VerificationSeal? =
        read(Aui2ModelCatalog.localStorageDir(context.applicationContext))

    fun read(storageDir: File): Aui2VerificationSeal? {
        val file = sealFile(storageDir)
        if (!file.isFile || file.length() !in 1L..262_144L) return null
        return runCatching {
            val seal = json.decodeFromString<Aui2VerificationSeal>(file.readText())
            seal.takeIf {
                it.schemaVersion == CURRENT_SCHEMA_VERSION &&
                    it.catalogVersion.isNotBlank() &&
                    it.releaseTag.isNotBlank() &&
                    it.verifiedAtMs > 0L
            }
        }.getOrNull()
    }

    fun write(context: Context, seal: Aui2VerificationSeal): Boolean =
        write(Aui2ModelCatalog.localStorageDir(context.applicationContext), seal)

    fun write(storageDir: File, seal: Aui2VerificationSeal): Boolean = runCatching {
        if (!storageDir.isDirectory && !storageDir.mkdirs()) return false
        val target = sealFile(storageDir)
        val tmp = File(storageDir, "$SEAL_FILE_NAME.tmp")
        tmp.writeText(json.encodeToString(Aui2VerificationSeal.serializer(), seal))
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return false
            }
        }
        true
    }.getOrDefault(false)

    fun clear(context: Context): Boolean =
        clear(Aui2ModelCatalog.localStorageDir(context.applicationContext))

    fun clear(storageDir: File): Boolean = runCatching {
        val file = sealFile(storageDir)
        !file.exists() || file.delete()
    }.getOrDefault(false)

    fun evaluate(
        context: Context,
        currentAppVersionCode: Int = BuildConfig.VERSION_CODE,
        currentCatalogVersion: String = Aui2ModelCatalog.CATALOG_VERSION,
    ): Aui2SealEvaluation {
        val app = context.applicationContext
        val storageDir = Aui2ModelCatalog.localStorageDir(app)
        return evaluate(
            storageDir = storageDir,
            currentAppVersionCode = currentAppVersionCode,
            currentCatalogVersion = currentCatalogVersion,
            bundledAssetExists = { assetPath ->
                runCatching { app.assets.open(assetPath).use { true } }.getOrDefault(false)
            },
        )
    }

    fun evaluate(
        storageDir: File,
        currentAppVersionCode: Int,
        currentCatalogVersion: String,
        bundledAssetExists: (assetPath: String) -> Boolean,
    ): Aui2SealEvaluation {
        val seal = read(storageDir) ?: return Aui2SealEvaluation.MissingOrStale
        if (seal.schemaVersion != CURRENT_SCHEMA_VERSION) return Aui2SealEvaluation.MissingOrStale

        val requiredSpecCount = Aui2ModelCatalog.specs.size
        if (seal.verifiedModelCount != requiredSpecCount || seal.totalModelCount != requiredSpecCount) {
            return Aui2SealEvaluation.MissingOrStale
        }

        val entriesByName = seal.files.associateBy { it.fileName }
        val specsByFile = Aui2ModelCatalog.specs.associateBy { it.fileName }
        val requiredFileNames = specsByFile.keys + TOKENIZER_FILE_NAME
        if (!requiredFileNames.all { it in entriesByName }) {
            return Aui2SealEvaluation.MissingOrStale
        }

        for (fileName in requiredFileNames) {
            val entry = entriesByName[fileName] ?: return Aui2SealEvaluation.MissingOrStale
            if (entry.bytes <= 0L || entry.sha256.length != 64) {
                return Aui2SealEvaluation.MissingOrStale
            }
            if (entry.isBundledAsset) {
                val assetPath = specsByFile[fileName]?.assetPath ?: Aui2ModelCatalog.SMOLLM2_TOKENIZER_ASSET_PATH
                if (!bundledAssetExists(assetPath)) {
                    return Aui2SealEvaluation.MissingOrStale
                }
            } else {
                val local = File(storageDir, fileName)
                if (!local.isFile || local.length() != entry.bytes) {
                    return Aui2SealEvaluation.MissingOrStale
                }
                if (entry.lastModifiedMs > 0L && local.lastModified() != entry.lastModifiedMs) {
                    return Aui2SealEvaluation.MissingOrStale
                }
            }
        }

        val versionChanged = seal.appVersionCode != currentAppVersionCode ||
            seal.catalogVersion != currentCatalogVersion
        return if (versionChanged || seal.pendingReverification) {
            Aui2SealEvaluation.ValidUpdatePending(seal.copy(pendingReverification = true))
        } else {
            Aui2SealEvaluation.Valid(seal)
        }
    }

    fun buildSummaryFromSeal(seal: Aui2VerificationSeal): Aui2CatalogSummary =
        Aui2CatalogSummary(
            verifiedCount = seal.verifiedModelCount,
            totalCount = seal.totalModelCount,
            verifiedBytes = seal.verifiedBytes,
            brainModelReady = true,
            allSpecialistsReady = true,
            missingModelIds = emptyList(),
        )
}
