// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.navigation

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.ui.replay.v2.data.AndroidLocalTrackResolver
import com.music.aurelis.ui.replay.v2.data.ArtistFactsMetadataProvider
import com.music.aurelis.ui.replay.v2.data.DefaultReplayDataEngine
import com.music.aurelis.ui.replay.v2.data.DefaultReplayFactsRepository
import com.music.aurelis.ui.replay.v2.data.ListeningStatsBucketSource
import com.music.aurelis.ui.replay.v2.data.ReplayDataEngine
import com.music.aurelis.ui.replay.v2.data.ReplayMemoryTrimLevel
import com.music.aurelis.ui.replay.v2.data.ReplayPeriodSpec
import com.music.aurelis.ui.replay.v2.data.ReplayQuery
import com.music.aurelis.ui.replay.v2.motion.MonotonicReplaySceneClock
import com.music.aurelis.ui.replay.v2.motion.ReplaySceneClock
import com.music.aurelis.ui.replay.v2.story.DefaultReplayStoryEngine
import com.music.aurelis.ui.replay.v2.story.ReplayStoryConfig
import com.music.aurelis.ui.replay.v2.story.ReplayStoryEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong

/**
 * Pure serialized state reducer and lifecycle controller for Replay v2.
 *
 * Frame ticks stay exclusively inside [sceneClock]; [state] emits only semantic transitions and
 * [continuityStore] is written only on explicit semantic navigation/lifecycle events.
 */
class ReplayController(
    private val scope: CoroutineScope,
    private val dataEngine: ReplayDataEngine,
    private val storyEngine: ReplayStoryEngine,
    val sceneClock: ReplaySceneClock,
    private val continuityStore: ReplayContinuityStore,
    private val todayProvider: () -> LocalDate = { LocalDate.now() },
    private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() },
    private val storyConfigProvider: () -> ReplayStoryConfig = { ReplayStoryConfig() },
) {
    private val reducerMutex = Mutex()
    private val loadToken = AtomicLong(0L)

    @Volatile
    private var activeLoadJob: Job? = null

    private var hasEntered: Boolean = false
    private var transitionCounter: Long = 0L

    private val _state = MutableStateFlow(ReplayUiState())
    val state: StateFlow<ReplayUiState> = _state.asStateFlow()

    private val _effects = MutableSharedFlow<ReplayEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<ReplayEffect> = _effects.asSharedFlow()

    fun dispatch(intent: ReplayIntent): Job = scope.launch {
        handleIntent(intent)
    }

    suspend fun handleIntent(intent: ReplayIntent) {
        reducerMutex.withLock {
            when (intent) {
                ReplayIntent.Enter -> handleEnterLocked()
                is ReplayIntent.SelectPeriod -> handleSelectPeriodLocked(
                    period = intent.period,
                    targetMonth = intent.targetMonth,
                    targetYear = intent.targetYear,
                )
                ReplayIntent.Next -> handleStepSceneLocked(delta = 1)
                ReplayIntent.Previous -> handleStepSceneLocked(delta = -1)
                ReplayIntent.Pause -> handlePauseLocked()
                ReplayIntent.Resume -> handleResumeLocked()
                ReplayIntent.OpenDashboard -> handleOpenDashboardLocked()
                ReplayIntent.CloseDashboard -> handleCloseDashboardLocked()
                ReplayIntent.StartStory -> handleStartStoryLocked()
                ReplayIntent.Export -> handleExportLocked()
                ReplayIntent.CloseExport -> handleCloseExportLocked()
                ReplayIntent.SavePlaylist -> handleSavePlaylistLocked()
                ReplayIntent.PlayTop -> handlePlayTopLocked()
                ReplayIntent.Retry -> handleRetryLocked()
                ReplayIntent.BackPressed -> handleBackPressedLocked()
                ReplayIntent.Close -> handleExitLocked()
                ReplayIntent.OnAppBackgrounded -> handleBackgroundedLocked()
                is ReplayIntent.OnMemoryTrim -> dataEngine.trimMemory(intent.level)
            }
        }
    }

    suspend fun enterDashboard(period: ReplayPeriod?) {
        reducerMutex.withLock {
            hasEntered = true
            val selected = period ?: parseSavedPeriod(continuityStore.read().lastPeriod)
            sceneClock.pause()
            _state.value = ReplayUiState(surface = ReplaySurface.DASHBOARD)
            startLoadLocked(
                period = selected ?: ReplayPeriod.THIS_YEAR,
                targetMonth = null,
                targetYear = null,
                allowFirstVisitFallback = selected == null,
            )
        }
    }

    private fun handleEnterLocked() {
        if (hasEntered && _state.value.snapshot != null && _state.value.error == null) {
            return
        }
        hasEntered = true
        val bundle = continuityStore.read()
        val savedPeriod = parseSavedPeriod(bundle.lastPeriod)
        val initialPeriod = savedPeriod ?: ReplayPeriod.THIS_YEAR
        val allowFirstVisitFallback = savedPeriod == null && initialPeriod == ReplayPeriod.THIS_YEAR
        startLoadLocked(
            period = initialPeriod,
            targetMonth = null,
            targetYear = null,
            allowFirstVisitFallback = allowFirstVisitFallback,
        )
    }

    private fun handleSelectPeriodLocked(
        period: ReplayPeriod,
        targetMonth: YearMonth?,
        targetYear: Int?,
    ) {
        persistCurrentPointerLocked(_state.value)
        hasEntered = true
        startLoadLocked(
            period = period,
            targetMonth = targetMonth,
            targetYear = targetYear,
            allowFirstVisitFallback = false,
        )
    }

    private fun handleRetryLocked() {
        val current = _state.value
        val query = current.query
        startLoadLocked(
            period = current.selectedPeriod,
            targetMonth = query?.targetMonth,
            targetYear = query?.targetYear,
            allowFirstVisitFallback = false,
        )
    }

    private fun startLoadLocked(
        period: ReplayPeriod,
        targetMonth: YearMonth?,
        targetYear: Int?,
        allowFirstVisitFallback: Boolean,
    ) {
        activeLoadJob?.cancel()
        val token = loadToken.incrementAndGet()
        val anchor = todayProvider()
        val zone = zoneProvider()
        val query = ReplayQuery(
            period = period,
            anchor = anchor,
            zone = zone,
            targetMonth = if (period == ReplayPeriod.THIS_MONTH) targetMonth ?: YearMonth.from(anchor) else null,
            targetYear = if (period == ReplayPeriod.THIS_YEAR) targetYear ?: anchor.year else null,
        )
        sceneClock.pause()
        _state.value = _state.value.copy(
            loading = true,
            error = null,
            selectedPeriod = period,
            query = query,
            modal = ReplayModal.NONE,
        )

        activeLoadJob = scope.launch {
            try {
                val snapshot = dataEngine.load(query)
                val scenes = storyEngine.build(snapshot, storyConfigProvider())
                reducerMutex.withLock {
                    if (token != loadToken.get()) return@withLock
                    if (allowFirstVisitFallback && snapshot.isEmpty && snapshot.availableMonths.isNotEmpty()) {
                        startLoadLocked(
                            period = ReplayPeriod.ALL_TIME,
                            targetMonth = null,
                            targetYear = null,
                            allowFirstVisitFallback = false,
                        )
                        return@withLock
                    }

                    val continuityKey = ReplayPeriodSpec.continuityKey(query)
                    val bundle = continuityStore.read()
                    val pointer = bundle.pointers[continuityKey]
                    val restored = resolveRestoredScene(pointer, scenes, snapshot.signature)
                    val targetScene = restored?.let { pos -> scenes.firstOrNull { it.id == pos.sceneId } }
                    val elapsedMs = restored?.elapsedMs ?: 0L
                    val paused = restored?.paused ?: false

                    if (targetScene != null) {
                        val isVisibleStory = _state.value.surface == ReplaySurface.STORIES &&
                            _state.value.modal == ReplayModal.NONE
                        sceneClock.reset(
                            durationUs = targetScene.durationMs * 1_000L,
                            startPaused = paused || !isVisibleStory,
                        )
                        sceneClock.seekToUs(elapsedMs * 1_000L)
                    } else {
                        sceneClock.reset(durationUs = 0L, startPaused = true)
                    }

                    _state.value = _state.value.copy(
                        snapshot = snapshot,
                        scenes = scenes,
                        sceneId = targetScene?.id,
                        paused = paused,
                        loading = false,
                        error = null,
                        selectedPeriod = query.period,
                        query = query,
                        empty = snapshot.isEmpty,
                        restoredElapsedMs = elapsedMs,
                        sceneTransitionNonce = ++transitionCounter,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                reducerMutex.withLock {
                    if (token != loadToken.get()) return@withLock
                    sceneClock.pause()
                    _state.value = _state.value.copy(
                        loading = false,
                        error = ReplayError.DataLoadFailed(
                            message = error.message ?: "Unable to load Replay data",
                            recoverable = true,
                        ),
                    )
                }
            }
        }
    }

    private fun handleStepSceneLocked(delta: Int) {
        val current = _state.value
        val scenes = current.scenes
        if (scenes.isEmpty() || current.surface != ReplaySurface.STORIES || current.modal != ReplayModal.NONE) {
            return
        }
        val currentIdx = current.activeSceneIndex.coerceAtLeast(0)
        val nextIdx = (currentIdx + delta).coerceIn(0, scenes.lastIndex)
        if (nextIdx == currentIdx && current.sceneId == scenes[nextIdx].id) {
            return
        }
        val targetScene = scenes[nextIdx]
        sceneClock.reset(
            durationUs = targetScene.durationMs * 1_000L,
            startPaused = current.paused,
        )
        val updated = current.copy(
            sceneId = targetScene.id,
            restoredElapsedMs = 0L,
            sceneTransitionNonce = ++transitionCounter,
            error = null,
        )
        _state.value = updated
        persistCurrentPointerLocked(updated, explicitElapsedMs = 0L)
    }

    private fun handlePauseLocked() {
        val current = _state.value
        if (current.paused) return
        val elapsedMs = captureElapsedMsLocked(current)
        sceneClock.pause()
        val updated = current.copy(
            paused = true,
            restoredElapsedMs = elapsedMs,
        )
        _state.value = updated
        persistCurrentPointerLocked(updated, explicitElapsedMs = elapsedMs)
    }

    private fun handleResumeLocked() {
        val current = _state.value
        if (!current.paused) return
        val activeScene = current.activeScene
        if (activeScene != null && current.surface == ReplaySurface.STORIES && current.modal == ReplayModal.NONE) {
            sceneClock.resume()
        }
        val updated = current.copy(paused = false)
        _state.value = updated
        persistCurrentPointerLocked(updated)
    }

    private fun handleOpenDashboardLocked() {
        val current = _state.value
        if (current.surface == ReplaySurface.DASHBOARD) return
        val elapsedMs = captureElapsedMsLocked(current)
        sceneClock.pause()
        val updated = current.copy(
            surface = ReplaySurface.DASHBOARD,
            restoredElapsedMs = elapsedMs,
        )
        _state.value = updated
        persistCurrentPointerLocked(updated, explicitElapsedMs = elapsedMs)
    }

    private fun handleCloseDashboardLocked() {
        val current = _state.value
        if (current.surface != ReplaySurface.DASHBOARD) return
        restoreStoryClockLocked(current)
        _state.value = current.copy(
            surface = ReplaySurface.STORIES,
            modal = ReplayModal.NONE,
        )
    }

    private fun handleStartStoryLocked() {
        val current = _state.value
        if (current.loading || current.empty || current.error != null ||
            current.surface != ReplaySurface.DASHBOARD || current.modal != ReplayModal.NONE
        ) return
        val first = current.scenes.firstOrNull() ?: return
        sceneClock.reset(durationUs = first.durationMs * 1_000L, startPaused = false)
        val updated = current.copy(
            surface = ReplaySurface.STORIES,
            sceneId = first.id,
            paused = false,
            restoredElapsedMs = 0L,
            sceneTransitionNonce = ++transitionCounter,
        )
        _state.value = updated
        persistCurrentPointerLocked(updated, explicitElapsedMs = 0L)
    }

    private fun handleExportLocked() {
        val current = _state.value
        val snapshot = current.snapshot
        if (snapshot == null || snapshot.isEmpty) {
            _effects.tryEmit(ReplayEffect.ActionRejected(ReplayActionErrorReason.EMPTY_SNAPSHOT))
            return
        }
        val elapsedMs = captureElapsedMsLocked(current)
        sceneClock.pause()
        val updated = current.copy(
            modal = ReplayModal.EXPORT_PREVIEW,
            modalOriginSurface = current.surface,
            restoredElapsedMs = elapsedMs,
        )
        _state.value = updated
        persistCurrentPointerLocked(updated, explicitElapsedMs = elapsedMs)
        _effects.tryEmit(
            ReplayEffect.OpenExportRequested(
                snapshotKey = snapshot.key,
                snapshotSignature = snapshot.signature,
            ),
        )
    }

    private fun handleCloseExportLocked() {
        val current = _state.value
        if (current.modal == ReplayModal.NONE) return
        val returnSurface = current.modalOriginSurface
        val updated = current.copy(
            modal = ReplayModal.NONE,
            surface = returnSurface,
        )
        _state.value = updated
        if (returnSurface == ReplaySurface.STORIES) {
            restoreStoryClockLocked(updated)
        }
    }

    private fun handlePlayTopLocked() {
        val current = _state.value
        val snapshot = current.snapshot
        if (snapshot == null || snapshot.isEmpty) {
            _effects.tryEmit(ReplayEffect.ActionRejected(ReplayActionErrorReason.EMPTY_SNAPSHOT))
            return
        }
        val playableSongs = snapshot.playableTracks.mapNotNull { it.song }
        if (playableSongs.isEmpty()) {
            _state.value = current.copy(
                error = ReplayError.ActionUnavailable(ReplayActionErrorReason.NO_PLAYABLE_TRACKS),
            )
            _effects.tryEmit(ReplayEffect.ActionRejected(ReplayActionErrorReason.NO_PLAYABLE_TRACKS))
            return
        }
        _effects.tryEmit(ReplayEffect.PlayTracks(songs = playableSongs, sourcePeriod = snapshot.period))
    }

    private fun handleSavePlaylistLocked() {
        val current = _state.value
        val snapshot = current.snapshot
        if (snapshot == null || snapshot.isEmpty) {
            _effects.tryEmit(ReplayEffect.ActionRejected(ReplayActionErrorReason.EMPTY_SNAPSHOT))
            return
        }
        val playableSongs = snapshot.playableTracks.mapNotNull { it.song }
        if (playableSongs.isEmpty()) {
            _state.value = current.copy(
                error = ReplayError.ActionUnavailable(ReplayActionErrorReason.NO_PLAYABLE_TRACKS),
            )
            _effects.tryEmit(ReplayEffect.ActionRejected(ReplayActionErrorReason.NO_PLAYABLE_TRACKS))
            return
        }
        _effects.tryEmit(
            ReplayEffect.SavePlaylistRequested(
                songs = playableSongs,
                periodKey = snapshot.key,
            ),
        )
    }

    private fun handleBackPressedLocked() {
        val current = _state.value
        when (ReplayNavigation.resolveBack(current.surface, current.modal, current.modalOriginSurface)) {
            is ReplayNavigation.BackResolution.CloseModal -> handleCloseExportLocked()
            ReplayNavigation.BackResolution.CloseDashboard -> handleCloseDashboardLocked()
            ReplayNavigation.BackResolution.ExitRoute -> handleExitLocked()
        }
    }

    private fun handleExitLocked() {
        val current = _state.value
        val elapsedMs = captureElapsedMsLocked(current)
        sceneClock.pause()
        persistCurrentPointerLocked(current, explicitElapsedMs = elapsedMs)
        activeLoadJob?.cancel()
        dataEngine.trimMemory(ReplayMemoryTrimLevel.MODERATE)
        _effects.tryEmit(ReplayEffect.NavigateBack)
    }

    private fun handleBackgroundedLocked() {
        val current = _state.value
        val elapsedMs = captureElapsedMsLocked(current)
        sceneClock.pause()
        val updated = current.copy(
            paused = true,
            restoredElapsedMs = elapsedMs,
        )
        _state.value = updated
        persistCurrentPointerLocked(updated, explicitElapsedMs = elapsedMs)
        dataEngine.trimMemory(ReplayMemoryTrimLevel.MODERATE)
    }

    /** Synchronously cancels active work, persists continuity, pauses clock, and clears caches. */
    fun releaseOnCleared() {
        activeLoadJob?.cancel()
        activeLoadJob = null
        loadToken.incrementAndGet()
        val current = _state.value
        val elapsedMs = captureElapsedMsLocked(current)
        sceneClock.pause()
        persistCurrentPointerLocked(current, explicitElapsedMs = elapsedMs)
        dataEngine.trimMemory(ReplayMemoryTrimLevel.COMPLETE)
    }

    private fun restoreStoryClockLocked(state: ReplayUiState) {
        val scene = state.activeScene
        if (scene == null) {
            sceneClock.reset(durationUs = 0L, startPaused = true)
            return
        }
        val clampedMs = state.restoredElapsedMs.coerceIn(0L, scene.durationMs)
        sceneClock.reset(
            durationUs = scene.durationMs * 1_000L,
            startPaused = state.paused,
        )
        sceneClock.seekToUs(clampedMs * 1_000L)
    }

    private fun captureElapsedMsLocked(state: ReplayUiState): Long {
        val scene = state.activeScene ?: return 0L
        return if (state.surface == ReplaySurface.STORIES && state.modal == ReplayModal.NONE) {
            (sceneClock.elapsedUs / 1_000L).coerceIn(0L, scene.durationMs)
        } else {
            state.restoredElapsedMs.coerceIn(0L, scene.durationMs)
        }
    }

    private fun persistCurrentPointerLocked(
        state: ReplayUiState,
        explicitElapsedMs: Long? = null,
    ) {
        val snapshot = state.snapshot ?: return
        val scene = state.activeScene ?: return
        val query = state.query ?: return
        val continuityKey = ReplayPeriodSpec.continuityKey(query)
        val elapsedMs = (explicitElapsedMs ?: captureElapsedMsLocked(state)).coerceIn(0L, scene.durationMs)
        val pointer = ReplayContinuityPointer(
            periodKey = continuityKey,
            sceneId = scene.id,
            elapsedMs = elapsedMs,
            snapshotSignature = snapshot.signature,
            paused = state.paused,
        )
        val updated = continuityStore.read().withPointer(
            pointer = pointer,
            lastPeriodName = query.period.name,
        )
        continuityStore.write(updated)
    }

    private fun parseSavedPeriod(raw: String?): ReplayPeriod? {
        if (raw.isNullOrBlank()) return null
        return ReplayPeriod.entries.firstOrNull { it.name == raw }
    }
}

/** Android ViewModel host wiring the pure [ReplayController] to read-only local data sources. */
class ReplayViewModel internal constructor(
    controllerFactory: (CoroutineScope) -> ReplayController,
) : ViewModel() {

    val controller: ReplayController = controllerFactory(viewModelScope)
    val state: StateFlow<ReplayUiState> = controller.state
    val effects: SharedFlow<ReplayEffect> = controller.effects
    val sceneClock: ReplaySceneClock = controller.sceneClock

    fun dispatch(intent: ReplayIntent): Job = controller.dispatch(intent)

    override fun onCleared() {
        controller.releaseOnCleared()
        super.onCleared()
    }

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(ReplayViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    val vm = ReplayViewModel { scope ->
                        val repository = DefaultReplayFactsRepository(
                            bucketSource = ListeningStatsBucketSource(),
                            artistMetadata = ArtistFactsMetadataProvider(),
                            localTrackResolver = AndroidLocalTrackResolver(appContext),
                        )
                        val dataEngine = DefaultReplayDataEngine(repository = repository)
                        ReplayController(
                            scope = scope,
                            dataEngine = dataEngine,
                            storyEngine = DefaultReplayStoryEngine(),
                            sceneClock = MonotonicReplaySceneClock(),
                            continuityStore = SharedPrefsReplayContinuityStore(appContext),
                        )
                    }
                    return requireNotNull(modelClass.cast(vm))
                }
            }
        }
    }
}
