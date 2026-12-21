// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.playback

import androidx.media3.common.C

/**
 * Resolves the target playback position on a companion video stream for a given [audioPositionMs].
 *
 * - While [targetDurationMs] is unknown (`<= 0L` or [C.TIME_UNSET]), preserves `audioPositionMs.coerceAtLeast(0L)`
 *   so the video is not truncated to 0 before preparation completes.
 * - Once [audioPositionMs] reaches or exceeds a known [targetDurationMs], returns `null` so callers pause
 *   the shorter video cleanly instead of looping seeks past its end while audio continues.
 */
internal fun resolveVideoSyncPositionMs(
    audioPositionMs: Long,
    targetDurationMs: Long,
): Long? {
    val safePos = audioPositionMs.coerceAtLeast(0L)
    if (targetDurationMs == C.TIME_UNSET || targetDurationMs <= 0L) return safePos
    return if (safePos >= targetDurationMs) null else safePos
}

/**
 * Clamps an initial seek position when swapping between audio and video versions whose durations differ.
 *
 * When [targetDurationMs] is known (`> 0L` and not [C.TIME_UNSET]), clamps into
 * `0L..(targetDurationMs - tailMarginMs).coerceAtLeast(0L)`. When unknown, preserves `positionMs.coerceAtLeast(0L)`.
 */
internal fun clampVersionSwapPositionMs(
    positionMs: Long,
    targetDurationMs: Long,
    tailMarginMs: Long = 250L,
): Long {
    val safePos = positionMs.coerceAtLeast(0L)
    if (targetDurationMs == C.TIME_UNSET || targetDurationMs <= 0L) return safePos
    val maxPos = (targetDurationMs - tailMarginMs).coerceAtLeast(0L)
    return safePos.coerceIn(0L, maxPos)
}
