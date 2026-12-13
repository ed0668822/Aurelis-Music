// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import android.content.Context
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Identifiers for every model in the AUI 2.0 Full Mode catalog. */
internal enum class Aui2ModelId {
    SMOLLM2_135M_INSTRUCT,
    CED_TINY,
    BALANCED_MUSIC_RANKER,
    BEAT_THIS_AUTOMIX,
    VOCALS_UMXHQ_AUTOMIX,
}

internal enum class Aui2ModelRuntime {
    LITERT_LM,
    ONNX_RUNTIME,
}

/**
 * Immutable catalog specification for an AUI 2.0 Full Mode model artifact.
 */
internal data class Aui2ModelSpec(
    val id: Aui2ModelId,
    val fileName: String,
    val assetPath: String,
    val runtime: Aui2ModelRuntime,
    val quantization: String,
    val approxBytes: Long,
    val exactBytes: Long? = null,
    val pinnedSha256: String? = null,
    val parameters: Long,
    val license: String,
    val reusedFromAutomix: Boolean = false,
    val heavySessionRamMb: Int = 0,
)

internal enum class Aui2ArtifactState {
    VERIFIED,
    NOT_PACKAGED,
    CHECKSUM_MISMATCH,
    IO_ERROR,
}

internal data class Aui2ModelStatus(
    val spec: Aui2ModelSpec,
    val state: Aui2ArtifactState,
    val resolvedPath: String? = null,
    val actualBytes: Long? = null,
    val actualSha256: String? = null,
) {
    val isReady: Boolean get() = state == Aui2ArtifactState.VERIFIED
}

internal data class Aui2CatalogSummary(
    val verifiedCount: Int,
    val totalCount: Int,
    val verifiedBytes: Long,
    val brainModelReady: Boolean,
    val allSpecialistsReady: Boolean,
    val missingModelIds: List<Aui2ModelId>,
) {
    val functionGemmaReady: Boolean get() = brainModelReady
}

/**
 * Streamlined AUI 2.0 catalog (5 ONNX models: SmolLM2-135M-Instruct brain + CED-Tiny + Ranker + 2 AutoMix models).
 * Whisper Tiny, MusiCNN, and Basic Pitch were retired to maximize AutoMix RAM/CPU headroom.
 */
internal object Aui2ModelCatalog {
    const val CATALOG_VERSION = "2.1.0-automix-focus"
    const val TOTAL_APPROX_BYTES: Long = 180_052_595L // ~172 MiB (SmolLM2-135M + CED-Tiny + Ranker + AutoMix)
    const val TOTAL_PARAMETERS: Long = 175_132_482L // SmolLM2-135M + CED-Tiny + Ranker + AutoMix
    const val ASSET_DIR = "aurelis_models"

    const val SMOLLM2_BYTES = 137_147_867L
    const val SMOLLM2_SHA256 = "a7c33f9ef85d06734cc9d1f943f7e2ba57c77e769df727f4d3e217d9f672b0cc"
    const val SMOLLM2_PARAMETERS = 134_515_008L

    const val SMOLLM2_TOKENIZER_ASSET_PATH = "$ASSET_DIR/smollm2_135m_tokenizer.json"
    const val SMOLLM2_TOKENIZER_BYTES = 2_104_556L
    const val SMOLLM2_TOKENIZER_SHA256 = "9ca9acddb6525a194ec8ac7a87f24fbba7232a9a15ffa1af0c1224fcd888e47c"

    const val BEAT_THIS_BYTES = 23_138_816L
    const val BEAT_THIS_SHA256 = "7801f9c1adfd5ff193f37ececa3320bf1fda1ddee2bf7de341cea4c25ffd0acd"

    const val VOCALS_UMXHQ_BYTES = 9_054_206L
    const val VOCALS_UMXHQ_SHA256 = "a2be987b55a29bc149d3a6ae99b08175d81f85ee292a8ea21f96c3a473bc94cb"

    const val CED_TINY_BYTES = 10_081_809L
    const val CED_TINY_SHA256 = "f83bacdacef1cc4a0afd6d86bf5582f0ccaef297879937af2912a72d08fc017b"

    const val RANKER_BYTES = 629_897L
    const val RANKER_SHA256 = "5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7"
    const val RANKER_PARAMETERS = 156_770L

    val specs: List<Aui2ModelSpec> = listOf(
        Aui2ModelSpec(
            id = Aui2ModelId.SMOLLM2_135M_INSTRUCT,
            fileName = "smollm2_135m_instruct_int8.onnx",
            assetPath = "$ASSET_DIR/smollm2_135m_instruct_int8.onnx",
            runtime = Aui2ModelRuntime.ONNX_RUNTIME,
            quantization = "INT8",
            approxBytes = SMOLLM2_BYTES,
            exactBytes = SMOLLM2_BYTES,
            pinnedSha256 = SMOLLM2_SHA256,
            parameters = SMOLLM2_PARAMETERS,
            license = "Apache-2.0 (HuggingFaceTB/SmolLM2-135M-Instruct)",
            heavySessionRamMb = 280,
        ),
        Aui2ModelSpec(
            id = Aui2ModelId.CED_TINY,
            fileName = "ced_tiny_int8.onnx",
            assetPath = "$ASSET_DIR/ced_tiny_int8.onnx",
            runtime = Aui2ModelRuntime.ONNX_RUNTIME,
            quantization = "INT8",
            approxBytes = CED_TINY_BYTES,
            exactBytes = CED_TINY_BYTES,
            pinnedSha256 = CED_TINY_SHA256,
            parameters = 9_560_704L,
            license = "Apache-2.0 (CED-Mini INT8)",
            heavySessionRamMb = 40,
        ),
        Aui2ModelSpec(
            id = Aui2ModelId.BALANCED_MUSIC_RANKER,
            fileName = "balanced_music_ranker_fp32.onnx",
            assetPath = "$ASSET_DIR/balanced_music_ranker_fp32.onnx",
            runtime = Aui2ModelRuntime.ONNX_RUNTIME,
            quantization = "FP32",
            approxBytes = RANKER_BYTES,
            exactBytes = RANKER_BYTES,
            pinnedSha256 = RANKER_SHA256,
            parameters = RANKER_PARAMETERS,
            license = "LGPL-3.0-or-later (Aurelis)",
            heavySessionRamMb = 10,
        ),
        Aui2ModelSpec(
            id = Aui2ModelId.BEAT_THIS_AUTOMIX,
            fileName = "beat_this_final0_q8.onnx",
            assetPath = "beat_this_final0_q8.onnx",
            runtime = Aui2ModelRuntime.ONNX_RUNTIME,
            quantization = "INT8",
            approxBytes = BEAT_THIS_BYTES,
            exactBytes = BEAT_THIS_BYTES,
            pinnedSha256 = BEAT_THIS_SHA256,
            parameters = 22_000_000L,
            license = "MIT (Beat This!)",
            reusedFromAutomix = true,
            heavySessionRamMb = 80,
        ),
        Aui2ModelSpec(
            id = Aui2ModelId.VOCALS_UMXHQ_AUTOMIX,
            fileName = "vocals_umxhq_int8.onnx",
            assetPath = "vocals_umxhq_int8.onnx",
            runtime = Aui2ModelRuntime.ONNX_RUNTIME,
            quantization = "INT8",
            approxBytes = VOCALS_UMXHQ_BYTES,
            exactBytes = VOCALS_UMXHQ_BYTES,
            pinnedSha256 = VOCALS_UMXHQ_SHA256,
            parameters = 8_900_000L,
            license = "MIT (Open-Unmix UMX-HQ)",
            reusedFromAutomix = true,
            heavySessionRamMb = 60,
        ),
    )

    val byId: Map<Aui2ModelId, Aui2ModelSpec> = specs.associateBy { it.id }

    fun spec(id: Aui2ModelId): Aui2ModelSpec = requireNotNull(byId[id])

    fun localStorageDir(context: Context): File =
        File(context.noBackupFilesDir, "aui2_models")

    fun localFile(context: Context, id: Aui2ModelId): File =
        File(localStorageDir(context), spec(id).fileName)

    /**
     * Verifies all models strictly offline against bundled APK assets and/or extracted
     * app-private files. Never initiates any network transfer.
     */
    fun verifyAllOffline(
        context: Context,
        remoteOverrides: Map<String, VercelModelManifestEntry> = emptyMap(),
    ): Map<Aui2ModelId, Aui2ModelStatus> {
        val out = linkedMapOf<Aui2ModelId, Aui2ModelStatus>()
        for (spec in specs) {
            out[spec.id] = verifyModelOffline(context, spec, remoteOverrides[spec.fileName])
        }
        return out
    }

    fun summarizeOffline(context: Context): Aui2CatalogSummary =
        summarize(verifyAllOffline(context))

    fun summarize(statuses: Map<Aui2ModelId, Aui2ModelStatus>): Aui2CatalogSummary {
        val verified = statuses.values.filter { it.isReady }
        val brainModelReady = statuses[Aui2ModelId.SMOLLM2_135M_INSTRUCT]?.isReady == true
        val specialistIds = specs.map { it.id }.filterNot { it == Aui2ModelId.SMOLLM2_135M_INSTRUCT }
        val allSpecialistsReady = specialistIds.all { statuses[it]?.isReady == true }
        val missing = specs.map { it.id }.filter { statuses[it]?.isReady != true }
        return Aui2CatalogSummary(
            verifiedCount = verified.size,
            totalCount = specs.size,
            verifiedBytes = verified.sumOf { it.actualBytes ?: it.spec.exactBytes ?: it.spec.approxBytes },
            brainModelReady = brainModelReady,
            allSpecialistsReady = allSpecialistsReady,
            missingModelIds = missing,
        )
    }

    fun verifyModelOffline(
        context: Context,
        spec: Aui2ModelSpec,
        remoteOverride: VercelModelManifestEntry? = null,
    ): Aui2ModelStatus {
        val local = File(localStorageDir(context), spec.fileName)
        if (local.isFile) {
            val check = verifyFile(local, spec, remoteOverride)
            if (check.isReady) return check
        }
        // Check bundled APK asset (offline only)
        return try {
            context.assets.open(spec.assetPath).use { stream ->
                val (bytes, sha) = measureAndHash(stream)
                if (bytes <= 0L) {
                    return Aui2ModelStatus(spec, Aui2ArtifactState.NOT_PACKAGED)
                }
                if (!matchesSpecOrRemote(bytes, sha, spec, remoteOverride)) {
                    return Aui2ModelStatus(spec, Aui2ArtifactState.CHECKSUM_MISMATCH, null, bytes, sha)
                }
                Aui2ModelStatus(
                    spec = spec,
                    state = Aui2ArtifactState.VERIFIED,
                    resolvedPath = "asset://${spec.assetPath}",
                    actualBytes = bytes,
                    actualSha256 = sha,
                )
            }
        } catch (_: java.io.FileNotFoundException) {
            Aui2ModelStatus(spec, Aui2ArtifactState.NOT_PACKAGED)
        } catch (_: Exception) {
            Aui2ModelStatus(spec, Aui2ArtifactState.IO_ERROR)
        }
    }

    /**
     * Extracts a bundled asset into app-private noBackup storage atomically with SHA-256 check,
     * for runtimes that require a filesystem path (LiteRT-LM / ORT file-backed sessions).
     */
    fun ensureLocalFile(context: Context, id: Aui2ModelId): File? {
        val spec = spec(id)
        val dir = localStorageDir(context)
        if (!dir.isDirectory && !dir.mkdirs()) return null
        val target = File(dir, spec.fileName)
        if (target.isFile && verifyFile(target, spec).isReady) return target
        val tmp = File(dir, "${spec.fileName}.part")
        return try {
            context.assets.open(spec.assetPath).use { input ->
                tmp.outputStream().use { output ->
                    val md = MessageDigest.getInstance("SHA-256")
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        output.write(buf, 0, n)
                        md.update(buf, 0, n)
                    }
                    val sha = md.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    if (total <= 0L) return null
                    if (spec.exactBytes != null && total != spec.exactBytes) return null
                    if (spec.pinnedSha256 != null && sha != spec.pinnedSha256) return null
                }
            }
            if (!tmp.renameTo(target)) {
                if (!target.delete() || !tmp.renameTo(target)) return null
            }
            target
        } catch (_: Exception) {
            null
        } finally {
            tmp.delete()
        }
    }

    /**
     * Resolves or extracts `smollm2_135m_tokenizer.json` from bundled assets (if packaged)
     * into app-private noBackup storage with byte-count and SHA-256 verification.
     */
    fun ensureLocalTokenizerFile(context: Context): File? {
        val dir = localStorageDir(context)
        if (!dir.isDirectory && !dir.mkdirs()) return null
        val target = File(dir, "smollm2_135m_tokenizer.json")
        if (target.isFile && target.length() == SMOLLM2_TOKENIZER_BYTES) {
            val actualSha = runCatching { sha256Of(target) }.getOrNull()
            if (actualSha == SMOLLM2_TOKENIZER_SHA256) return target
        }
        val tmp = File(dir, "smollm2_135m_tokenizer.json.part")
        return try {
            context.assets.open(SMOLLM2_TOKENIZER_ASSET_PATH).use { input ->
                tmp.outputStream().use { output ->
                    val md = MessageDigest.getInstance("SHA-256")
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        output.write(buf, 0, n)
                        md.update(buf, 0, n)
                    }
                    val sha = md.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    if (total != SMOLLM2_TOKENIZER_BYTES || sha != SMOLLM2_TOKENIZER_SHA256) return null
                }
            }
            if (!tmp.renameTo(target)) {
                if (!target.delete() || !tmp.renameTo(target)) return null
            }
            target
        } catch (_: Exception) {
            null
        } finally {
            tmp.delete()
        }
    }

    fun verifyFile(
        file: File,
        spec: Aui2ModelSpec,
        remoteOverride: VercelModelManifestEntry? = null,
    ): Aui2ModelStatus {
        if (!file.isFile) return Aui2ModelStatus(spec, Aui2ArtifactState.NOT_PACKAGED)
        return try {
            file.inputStream().use { stream ->
                val (bytes, sha) = measureAndHash(stream)
                if (bytes <= 0L) return Aui2ModelStatus(spec, Aui2ArtifactState.NOT_PACKAGED)
                if (!matchesSpecOrRemote(bytes, sha, spec, remoteOverride)) {
                    return Aui2ModelStatus(spec, Aui2ArtifactState.CHECKSUM_MISMATCH, null, bytes, sha)
                }
                Aui2ModelStatus(spec, Aui2ArtifactState.VERIFIED, file.absolutePath, bytes, sha)
            }
        } catch (_: Exception) {
            Aui2ModelStatus(spec, Aui2ArtifactState.IO_ERROR)
        }
    }

    private fun matchesSpecOrRemote(
        bytes: Long,
        sha: String,
        spec: Aui2ModelSpec,
        remoteOverride: VercelModelManifestEntry?,
    ): Boolean {
        val pinnedOk = (spec.exactBytes == null || bytes == spec.exactBytes) &&
            (spec.pinnedSha256 == null || sha == spec.pinnedSha256)
        if (pinnedOk) return true
        if (remoteOverride == null) return false
        val remoteHasConstraint = remoteOverride.expectedBytes != null || remoteOverride.expectedSha256 != null
        if (!remoteHasConstraint) return false
        val remoteBytesOk = remoteOverride.expectedBytes == null || bytes == remoteOverride.expectedBytes
        val remoteShaOk = remoteOverride.expectedSha256 == null || sha == remoteOverride.expectedSha256
        return remoteBytesOk && remoteShaOk
    }

    fun sha256Of(file: File): String = file.inputStream().use { measureAndHash(it).second }

    private fun measureAndHash(input: InputStream): Pair<Long, String> {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            md.update(buf, 0, n)
        }
        val hex = md.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return total to hex
    }
}
