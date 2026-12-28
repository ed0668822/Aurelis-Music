// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.radiobrowser

/**
 * Fixed stations that stay listed when the Radio Browser directory is down.
 * Radio Paradise publishes these stream links for third-party players. AAC is
 * used instead of FLAC because stability matters more than quality on radio.
 */
object CuratedStations {
    val all: List<RadioStation> = listOf(
        paradise("main", "Main Mix", "aac-320"),
        paradise("mellow", "Mellow Mix", "mellow-320"),
        paradise("rock", "Rock Mix", "rock-320"),
        paradise("global", "Global Mix", "global-320"),
    )

    fun byUuid(uuid: String): RadioStation? = all.firstOrNull { it.uuid == uuid }

    private fun paradise(id: String, mix: String, path: String) = RadioStation(
        uuid = "curated-radioparadise-$id",
        name = "Radio Paradise · $mix",
        urlResolved = "https://stream.radioparadise.com/$path",
        codec = "AAC",
        bitrate = 320,
    )
}
