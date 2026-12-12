// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback.smart

import android.content.Context
import android.net.Uri
import com.music.aurelis.data.model.Song
import com.music.aurelis.intelligence.AcousticSignature
import com.music.aurelis.playback.resolvePlaybackUri

/** Read the same revision-scoped entry that analysis wrote. Call from a catalogue worker. */
internal class LocalAcousticCache(private val context: Context) {
    private val store = AnalysisStore { context.filesDir }

    fun read(song: Song): AcousticSignature? {
        val local = song.localUri ?: return null
        val uri = Uri.parse(resolvePlaybackUri(local, song.localPath))
        val revision = LocalAudioSource.revision(context.contentResolver, uri) ?: return null
        val key = AutomixAnalysisSource.localStorageKey(song.videoId, uri.toString(), revision)
        return store.load(key)?.let(AcousticSignature::from)
    }

    companion object {
        const val MAX_LOOKUPS = 64
    }
}
