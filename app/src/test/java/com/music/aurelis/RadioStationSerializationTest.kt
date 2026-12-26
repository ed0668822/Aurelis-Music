// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis

import com.music.aurelis.data.radiobrowser.RadioStation
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class RadioStationSerializationTest {
    @Test
    fun decodesStationListFromOutsideModel() {
        val body = """
            [{"stationuuid":"abc","name":"Radio Uno","url_resolved":"https://example.org/live",
              "codec":"AAC","bitrate":128},{"stationuuid":"def"}]
        """.trimIndent()
        val stations = Json.decodeFromString<List<RadioStation>>(body)
        assertEquals(2, stations.size)
        assertEquals("abc", stations.first().uuid)
        assertEquals("Radio Uno", stations.first().name)
        assertEquals("https://example.org/live", stations.first().urlResolved)
        assertEquals("AAC", stations.first().codec)
        assertEquals(128, stations.first().bitrate)
        assertEquals(RadioStation(uuid = "def"), stations.last())
    }
}
