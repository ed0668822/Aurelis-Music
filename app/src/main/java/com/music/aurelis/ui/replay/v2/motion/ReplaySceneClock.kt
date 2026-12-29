// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.motion

/**
 * Monotonic single-scene clock decoupled from Compose recomposition and semantic StateFlow.
 * Frame consumers pass choreographer frameTimeNanos directly; wall-clock time is never used.
 */
interface ReplaySceneClock {
    val elapsedUs: Long
    val durationUs: Long
    val progress: Float
    val isPaused: Boolean
    val isCompleted: Boolean

    fun pause()
    fun resume()
    fun seekToUs(value: Long)
    fun reset(durationUs: Long, startPaused: Boolean = false)
    fun setStoryRate(rate: Float) {}
    fun onFrame(frameTimeNanos: Long): Long
}

class MonotonicReplaySceneClock(
    initialDurationUs: Long = 0L,
    initialPaused: Boolean = false,
    private val maxFrameDeltaUs: Long = DEFAULT_MAX_FRAME_DELTA_US,
) : ReplaySceneClock {

    @Volatile
    private var _durationUs: Long = initialDurationUs.coerceAtLeast(0L)

    @Volatile
    private var _elapsedUs: Long = 0L

    @Volatile
    private var _isPaused: Boolean = initialPaused

    private var lastFrameTimeNanos: Long? = null
    private var storyRate = 1f

    override fun setStoryRate(rate: Float) {
        require(rate in 0.75f..1.25f)
        storyRate = rate
    }

    init {
        require(maxFrameDeltaUs > 0L) { "maxFrameDeltaUs must be positive" }
    }

    override val elapsedUs: Long
        get() = _elapsedUs

    override val durationUs: Long
        get() = _durationUs

    override val progress: Float
        get() {
            val dur = _durationUs
            if (dur <= 0L) return 1f
            return (_elapsedUs.toDouble() / dur.toDouble()).toFloat().coerceIn(0f, 1f)
        }

    override val isPaused: Boolean
        get() = _isPaused

    override val isCompleted: Boolean
        get() = _durationUs > 0L && _elapsedUs >= _durationUs

    override fun pause() {
        _isPaused = true
        lastFrameTimeNanos = null
    }

    override fun resume() {
        if (!_isPaused) return
        _isPaused = false
        lastFrameTimeNanos = null
    }

    override fun seekToUs(value: Long) {
        val dur = _durationUs
        _elapsedUs = if (dur <= 0L) 0L else value.coerceIn(0L, dur)
        lastFrameTimeNanos = null
    }

    override fun reset(durationUs: Long, startPaused: Boolean) {
        _durationUs = durationUs.coerceAtLeast(0L)
        _elapsedUs = 0L
        _isPaused = startPaused
        lastFrameTimeNanos = null
    }

    override fun onFrame(frameTimeNanos: Long): Long {
        if (_isPaused) {
            lastFrameTimeNanos = null
            return _elapsedUs
        }
        val previousNanos = lastFrameTimeNanos
        if (previousNanos == null) {
            lastFrameTimeNanos = frameTimeNanos
            return _elapsedUs
        }
        if (frameTimeNanos <= previousNanos) {
            return _elapsedUs
        }
        val deltaUs = ((frameTimeNanos - previousNanos) / 1_000L).coerceAtMost(maxFrameDeltaUs)
        lastFrameTimeNanos = frameTimeNanos
        val dur = _durationUs
        _elapsedUs = if (dur <= 0L) {
            0L
        } else {
            val sum = _elapsedUs + (deltaUs * storyRate.toDouble()).toLong()
            if (sum < 0L || sum > dur) dur else sum
        }
        return _elapsedUs
    }

    companion object {
        const val DEFAULT_MAX_FRAME_DELTA_US: Long = 250_000L
    }
}
