// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.radio

/** Fixed normalized genre catalogue mapped to Radio Browser directory tags. */
enum class RadioGenre(
    val tag: String,
    val label: String,
) {
    POP("pop", "Pop"),
    ROCK("rock", "Rock"),
    ELECTRONIC("electronic", "Electronic"),
    JAZZ("jazz", "Jazz"),
    HIP_HOP("hiphop", "Hip-Hop"),
    LO_FI("lofi", "Lo-Fi"),
    CLASSICAL("classical", "Classical"),
    CHILL("chillout", "Chill"),
    LATIN("latin", "Latin"),
}
