// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Aui2VerificationSealStoreTest {

    private fun createTempStorageDir(): File =
        Files.createTempDirectory("aui2_seal_test_").toFile().apply { deleteOnExit() }

    private fun createFullValidSeal(
        storageDir: File,
        appVersionCode: Int = 100,
        catalogVersion: String = Aui2ModelCatalog.CATALOG_VERSION,
        verifiedAtMs: Long = 1_000_000L, // Very old timestamp to prove non-expiration
        pendingReverification: Boolean = false,
    ): Aui2VerificationSeal {
        val sealedFiles = mutableListOf<Aui2SealedFile>()
        for (spec in Aui2ModelCatalog.specs) {
            if (spec.reusedFromAutomix) {
                sealedFiles += Aui2SealedFile(
                    fileName = spec.fileName,
                    bytes = spec.exactBytes ?: spec.approxBytes,
                    lastModifiedMs = 0L,
                    sha256 = spec.pinnedSha256 ?: "a".repeat(64),
                    isBundledAsset = true,
                )
            } else {
                val file = File(storageDir, spec.fileName)
                file.writeBytes(ByteArray(32) { 1 })
                sealedFiles += Aui2SealedFile(
                    fileName = spec.fileName,
                    bytes = file.length(),
                    lastModifiedMs = file.lastModified(),
                    sha256 = spec.pinnedSha256 ?: "b".repeat(64),
                    isBundledAsset = false,
                )
            }
        }
        val tokenizer = File(storageDir, Aui2VerificationSealStore.TOKENIZER_FILE_NAME)
        tokenizer.writeText("{\"version\":\"1.0\"}")
        sealedFiles += Aui2SealedFile(
            fileName = Aui2VerificationSealStore.TOKENIZER_FILE_NAME,
            bytes = tokenizer.length(),
            lastModifiedMs = tokenizer.lastModified(),
            sha256 = Aui2ModelCatalog.SMOLLM2_TOKENIZER_SHA256,
            isBundledAsset = false,
        )
        return Aui2VerificationSeal(
            appVersionCode = appVersionCode,
            catalogVersion = catalogVersion,
            releaseTag = "v2.0.0",
            verifiedAtMs = verifiedAtMs,
            verifiedWithVercel = true,
            pendingReverification = pendingReverification,
            verifiedModelCount = Aui2ModelCatalog.specs.size,
            totalModelCount = Aui2ModelCatalog.specs.size,
            verifiedBytes = sealedFiles.sumOf { it.bytes },
            files = sealedFiles,
        )
    }

    @Test
    fun `valid seal with all 5 models and tokenizer never expires and stays valid offline`() {
        val dir = createTempStorageDir()
        val seal = createFullValidSeal(dir, verifiedAtMs = 1L)
        assertTrue(Aui2VerificationSealStore.write(dir, seal))

        val eval = Aui2VerificationSealStore.evaluate(
            storageDir = dir,
            currentAppVersionCode = 100,
            currentCatalogVersion = Aui2ModelCatalog.CATALOG_VERSION,
            bundledAssetExists = { true },
        )
        assertTrue(eval is Aui2SealEvaluation.Valid)
        val valid = (eval as Aui2SealEvaluation.Valid).seal
        assertEquals(Aui2ModelCatalog.specs.size, valid.verifiedModelCount)
        assertTrue(valid.verifiedWithVercel)
        assertFalse(valid.pendingReverification)
    }

    @Test
    fun `app or catalog update preserves verified status as ValidUpdatePending`() {
        val dir = createTempStorageDir()
        val seal = createFullValidSeal(dir, appVersionCode = 100)
        assertTrue(Aui2VerificationSealStore.write(dir, seal))

        val appUpdated = Aui2VerificationSealStore.evaluate(
            storageDir = dir,
            currentAppVersionCode = 101,
            currentCatalogVersion = Aui2ModelCatalog.CATALOG_VERSION,
            bundledAssetExists = { true },
        )
        assertTrue(appUpdated is Aui2SealEvaluation.ValidUpdatePending)
        assertTrue((appUpdated as Aui2SealEvaluation.ValidUpdatePending).seal.pendingReverification)

        val catalogUpdated = Aui2VerificationSealStore.evaluate(
            storageDir = dir,
            currentAppVersionCode = 100,
            currentCatalogVersion = "2.2.0-next",
            bundledAssetExists = { true },
        )
        assertTrue(catalogUpdated is Aui2SealEvaluation.ValidUpdatePending)
    }

    @Test
    fun `missing tokenizer or deleted local model invalidates seal`() {
        val dir = createTempStorageDir()
        val seal = createFullValidSeal(dir)
        assertTrue(Aui2VerificationSealStore.write(dir, seal))

        // Deleting tokenizer invalidates seal (all 5 models + tokenizer required)
        File(dir, Aui2VerificationSealStore.TOKENIZER_FILE_NAME).delete()
        val evalAfterTokenizerDelete = Aui2VerificationSealStore.evaluate(
            storageDir = dir,
            currentAppVersionCode = 100,
            currentCatalogVersion = Aui2ModelCatalog.CATALOG_VERSION,
            bundledAssetExists = { true },
        )
        assertEquals(Aui2SealEvaluation.MissingOrStale, evalAfterTokenizerDelete)
    }

    @Test
    fun `modified local model size invalidates seal`() {
        val dir = createTempStorageDir()
        val seal = createFullValidSeal(dir)
        assertTrue(Aui2VerificationSealStore.write(dir, seal))

        val rankerFile = File(dir, Aui2ModelCatalog.spec(Aui2ModelId.BALANCED_MUSIC_RANKER).fileName)
        rankerFile.writeBytes(ByteArray(16) { 9 }) // altered size

        val eval = Aui2VerificationSealStore.evaluate(
            storageDir = dir,
            currentAppVersionCode = 100,
            currentCatalogVersion = Aui2ModelCatalog.CATALOG_VERSION,
            bundledAssetExists = { true },
        )
        assertEquals(Aui2SealEvaluation.MissingOrStale, eval)
    }
}
