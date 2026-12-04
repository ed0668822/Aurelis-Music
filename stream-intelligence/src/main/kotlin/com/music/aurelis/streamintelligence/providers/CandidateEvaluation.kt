// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.providers

enum class CandidateStatus { NOT_APPROVED, REJECTED, APPROVED }
enum class CandidateRuntime { KOTLIN_QUICKJS, PYTHON, RUST_JNI, JAVASCRIPT, JVM, DOTNET, DART }

data class CandidateEvaluation(
    val id: String,
    val runtime: CandidateRuntime,
    val upstream: String,
    val blocker: String,
    val status: CandidateStatus = CandidateStatus.NOT_APPROVED,
)

/** Evaluation metadata only. No binary dependencies, dynamic loading or network. */
object PhaseECandidates {
    val candidates: List<CandidateEvaluation> = listOf(
        CandidateEvaluation("ytdlpdroid", CandidateRuntime.KOTLIN_QUICKJS,
            "https://github.com/HLahwani/yt-dlp-android",
            "Independent authorization, redistribution license, duplicate JNI and 16 KiB compatibility unverified"),
        CandidateEvaluation("yt-dlp-android", CandidateRuntime.PYTHON,
            "https://github.com/yausername/youtubedl-android",
            "Additional Python runtime, GPL obligations, authorization and measured size unverified"),
        CandidateEvaluation("rustypipe", CandidateRuntime.RUST_JNI,
            "https://codeberg.org/ThetaDev/rustypipe",
            "Android JNI, ABI, GPL obligations, authorization and measured size unverified"),
        CandidateEvaluation("youtube-js", CandidateRuntime.JAVASCRIPT,
            "https://github.com/LuanRT/YouTube.js",
            "QuickJS host API compatibility, authorization and measured size unverified"),
    )

    // No provider is registered or loaded on the basis of metadata alone.
    val approvedIds: Set<String> = emptySet()
}
