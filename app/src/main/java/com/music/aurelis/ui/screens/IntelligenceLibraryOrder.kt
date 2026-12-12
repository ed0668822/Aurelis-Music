// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import com.music.aurelis.intelligence.DecisionMode
import com.music.aurelis.intelligence.IntelligenceWorker
import com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligenceBudget
import com.music.aurelis.intelligence.IntelligenceLibraryRanker
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.model.BundledIntelligenceModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Never use this order for saved playlists or to mutate a queue. */
@Composable
internal fun rememberIntelligentLibrarySongs(conventional: List<Song>): List<Song> {
    val enabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val sortedByTaste by AppSettings.intelligenceLibrary.collectAsStateWithLifecycle()
    if (!enabled || !sortedByTaste || !BundledIntelligenceModel.runtimeReady || conventional.size < 2) return conventional

    val snapshot by IntelligenceMemory.snapshot.collectAsStateWithLifecycle()
    val performance by AppSettings.intelligencePerformance.collectAsStateWithLifecycle()
    val preparedProfile by IntelligenceMemory.preparedProfile.collectAsStateWithLifecycle()
    val context = LocalContext.current.applicationContext
    val ordered = key(conventional, snapshot.resetEpoch, performance) {
        val latest by produceState(conventional, snapshot.revision, preparedProfile) {
            var mode = DecisionMode.FALLBACK
            val ranked = withContext(Dispatchers.Default) {
                val budget = IntelligenceBudget.resolve(context, performance)
                IntelligenceLibraryRanker.rank(conventional, snapshot, budget, SystemClock.elapsedRealtime()) { mode = it }
            }
            if (IntelligenceMemory.snapshot.value.revision == snapshot.revision &&
                AppSettings.intelligenceEnabled.value && AppSettings.intelligenceLibrary.value &&
                AppSettings.intelligencePerformance.value == performance
            ) {
                value = ranked
                AurelisUnifiedIntelligence.recordDecision(IntelligenceWorker.LIBRARY, mode)
            }
        }
        latest
    }
    return ordered
}
