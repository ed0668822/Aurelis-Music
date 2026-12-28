// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.sources.IdentityRejectionCode
import com.music.aurelis.data.sources.IdentityVerdict
import com.music.aurelis.data.sources.SourceResolver
import com.music.aurelis.data.sources.TrackMatcher
import com.music.aurelis.streamintelligence.android.V21FeatureFlagSnapshot
import com.music.aurelis.streamintelligence.android.V21FeatureFlags
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class P1MetadataIdentityIntegrationTest {

    @After
    fun tearDown() {
        V21FeatureFlags.disableAll()
    }

    @Test
    fun `SourceResolver strict audit stays inactive while P1 flag is disabled`() {
        V21FeatureFlags.disableAll()
        val target = TrackMatcher.Target("Cancion", "Artista", 180, isExplicit = true)
        val candidate = Song(
            videoId = "wrong-id",
            title = "Cancion (Clean)",
            artist = "Artista",
            thumbnailUrl = null,
            durationText = "3:00",
            isExplicit = false,
        )
        assertNull(
            SourceResolver.auditStrictCandidate(
                target = target,
                candidate = candidate,
                requestedCatalogId = "req-1",
                returnedCatalogId = "req-2",
            ),
        )
    }

    @Test
    fun `SourceResolver strict audit vetoes mismatches when P1 flag is enabled`() {
        V21FeatureFlags.update(V21FeatureFlagSnapshot(p1StrictMetadataIdentity = true))
        val target = TrackMatcher.Target("Cancion", "Artista", 180, isExplicit = true)
        val candidate = Song(
            videoId = "wrong-id",
            title = "Cancion",
            artist = "Artista",
            thumbnailUrl = null,
            durationText = "3:00",
            isExplicit = false,
        )
        val verdict = SourceResolver.auditStrictCandidate(
            target = target,
            candidate = candidate,
            requestedCatalogId = "req-1",
            returnedCatalogId = "req-1",
        )
        assertTrue(verdict is IdentityVerdict.Rejected)
        assertEquals(IdentityRejectionCode.EXPLICIT_MISMATCH, (verdict as IdentityVerdict.Rejected).code)
    }
}
