// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.routing

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackRouteIntelligenceTest {
    @Test
    fun coldStartKeepsConventionalPrimaryRoute() {
        PlaybackRouteIntelligence.reset()
        assertFalse(PlaybackRouteIntelligence.shouldPreferNewPipe())
    }

    @Test
    fun repeatedPrimaryFailuresAndHealthyAlternateSelectNewPipe() {
        PlaybackRouteIntelligence.reset()
        repeat(3) {
            PlaybackRouteIntelligence.record("innertubex", 3_000, false)
            PlaybackRouteIntelligence.record("newpipe", 350, true)
        }
        assertTrue(PlaybackRouteIntelligence.shouldPreferNewPipe())
    }

    @Test
    fun unknownProviderCannotInfluenceDecision() {
        PlaybackRouteIntelligence.reset()
        repeat(4) { PlaybackRouteIntelligence.record("unapproved-provider", 1, true) }
        assertFalse(PlaybackRouteIntelligence.shouldPreferNewPipe())
    }
}
