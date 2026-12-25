// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis

import com.music.aurelis.data.settings.AurelisFeatures
import com.music.aurelis.data.sources.SourceConfig
import com.music.aurelis.data.sources.SourceKind
import com.music.aurelis.data.sources.SourceRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProvidersReachableTest {

    /** Opt-in providers are only usable while Settings offers a way to turn them on. */
    @Test
    fun `providers settings stay discoverable`() {
        assertTrue(AurelisFeatures.ADVANCED_STREAMING_SETTINGS)
    }

    @Test
    fun `only providers the listener turned on take part`() {
        val sources = SourceRegistry.sourcesForInit(emptyList(), applyProviderOptIn = true)
        val chosen = sources.map { if (it.kind == SourceKind.AUDIUS) it.copy(enabled = true) else it }

        assertEquals(
            setOf(SourceKind.YOUTUBE, SourceKind.AUDIUS),
            SourceRegistry.enabledConfigs(chosen).map(SourceConfig::kind).toSet(),
        )
    }
}
