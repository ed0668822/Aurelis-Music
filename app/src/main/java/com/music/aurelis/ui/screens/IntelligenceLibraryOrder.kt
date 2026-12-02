// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import com.music.aurelis.intelligence.runtime.AurelisWorkers
import com.music.aurelis.intelligence.runtime.IntelligenceWorker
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

/** Never use this order for saved playlists or to mutate a queue. */
@Composable
internal fun rememberIntelligentLibrarySongs(conventional: List<Song>): List<Song> {
    val enabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val sortedByTaste by AppSettings.intelligenceLibrary.collectAsStateWithLifecycle()
    if (!enabled || !sortedByTaste || conventional.size < 2) return conventional

    val snapshot by IntelligenceMemory.snapshot.collectAsStateWithLifecycle()
    val performance by AppSettings.intelligencePerformance.collectAsStateWithLifecycle()
    val preparedProfile by IntelligenceMemory.preparedProfile.collectAsStateWithLifecycle()
    val context = LocalContext.current.applicationContext
    val ordered = key(conventional, snapshot.resetEpoch, performance) {
        val latest by produceState(conventional, snapshot.revision, preparedProfile) {
            val ranked = AurelisWorkers.run(IntelligenceWorker.RECOMMENDATIONS) {
                val budget = IntelligenceBudget.resolve(context, performance)
                IntelligenceLibraryRanker.rank(conventional, snapshot, budget, SystemClock.elapsedRealtime())
            }
            if (IntelligenceMemory.snapshot.value.revision == snapshot.revision) value = ranked
        }
        latest
    }
    return ordered
}
