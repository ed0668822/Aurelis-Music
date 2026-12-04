// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

/** Requests an analysis capability without granting authority over any player feature. */
enum class MusicFeature(val required: Set<Task>) {
    AUTOMIX(setOf(Task.RHYTHM, Task.HARMONY, Task.ACOUSTIC)),
    AUTOPLAY(setOf(Task.SIMILARITY)),
    RECOMMENDATIONS(setOf(Task.SIMILARITY, Task.TAGS)),
    HOME(setOf(Task.SIMILARITY, Task.TAGS)),
    SEARCH(setOf(Task.TAGS, Task.SIMILARITY)),
    LOCAL_MOOD(setOf(Task.TAGS, Task.ACOUSTIC)),
    LIBRARY(setOf(Task.TAGS, Task.ACOUSTIC)),
    PLAYLISTS(setOf(Task.TAGS, Task.SIMILARITY)),
    BEST_PART(setOf(Task.RHYTHM, Task.ACOUSTIC)),
    LYRICS(setOf(Task.TRANSCRIPTION)),
    EQUALIZER(setOf(Task.EQ)),
    MUSIC_PROFILE(setOf(Task.SIMILARITY)),
}
