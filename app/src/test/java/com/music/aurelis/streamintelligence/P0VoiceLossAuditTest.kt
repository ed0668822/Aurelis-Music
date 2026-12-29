// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence

import com.music.aurelis.data.sources.SourceConfig
import com.music.aurelis.data.sources.SourceKind
import com.music.aurelis.data.sources.SourceRegistry
import com.music.aurelis.streamintelligence.android.P0EffectsState
import com.music.aurelis.streamintelligence.android.P0VoiceLossDiagnosticRecord
import com.music.aurelis.streamintelligence.android.V21FeatureFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class P0VoiceLossAuditTest {

    @Test
    fun `JioSaavn remains an optional catalogue outside audio routing`() {
        assertTrue(SourceKind.JIOSAAVN in SourceRegistry.BUILT_IN_KINDS)
        assertTrue(SourceKind.JIOSAAVN in SourceRegistry.OPT_IN_BUILT_IN_KINDS)
        assertTrue(SourceKind.JIOSAAVN.isCatalogOnly)
        val catalogue = SourceConfig(kind = SourceKind.JIOSAAVN, enabled = true, catalogOptIn = true)
        assertTrue(SourceRegistry.enabledAudioConfigs(listOf(catalogue)).isEmpty())
    }

    @Test
    fun `sourcesForInit revokes legacy JioSaavn activation and downloads`() {
        val saved = listOf(
            SourceConfig(id = "saved-jiosaavn", kind = SourceKind.JIOSAAVN, label = "Old", enabled = true, allowDownloads = true),
            SourceConfig(id = "saved-yt", kind = SourceKind.YOUTUBE, label = "YouTube", enabled = false),
        )
        val initialized = SourceRegistry.sourcesForInit(saved, applyProviderOptIn = true)
        val catalogue = initialized.single { it.kind == SourceKind.JIOSAAVN }
        assertFalse(catalogue.enabled)
        assertFalse(catalogue.catalogOptIn)
        assertFalse(catalogue.allowDownloads)
        assertTrue(SourceRegistry.enabledAudioConfigs(initialized).none { it.kind == SourceKind.JIOSAAVN })
        assertTrue(initialized.any { it.kind == SourceKind.YOUTUBE && it.enabled })
    }

    @Test
    fun `all V21 feature flags default to false and disableAll reverts cleanly`() {
        V21FeatureFlags.disableAll()
        assertTrue(V21FeatureFlags.snapshot().allDisabled)
        assertFalse(V21FeatureFlags.isP0DiagnosticCaptureEnabled())
        assertFalse(V21FeatureFlags.isP1StrictMetadataIdentityEnabled())
        assertFalse(V21FeatureFlags.isP2DeterministicSelectorEnabled())
        assertFalse(V21FeatureFlags.isP2PassiveObserverEnabled())
        assertFalse(V21FeatureFlags.isP3RecoveryPilotEnabled())
        assertFalse(V21FeatureFlags.isP5AcousticPrototypeEnabled())
        assertFalse(V21FeatureFlags.isP6LocalLearningEnabled())
        assertFalse(V21FeatureFlags.isP7DualSelectorRollbackReadyEnabled())
    }

    @Test
    fun `diagnostic record sanitizes cookies auth headers tokens and temporary urls`() {
        val record = P0VoiceLossDiagnosticRecord.sanitize(
            appVersion = "2.2.0",
            deviceModel = "TestPhone",
            androidRelease = "15",
            outputRoute = "Bluetooth AAC",
            authorizedTrackId = "track_123?sig=secret&expire=999",
            passageSecond = 45,
            effectiveSource = "youtube https://rr1.example.invalid/videoplayback?token=abc",
            servedFormat = "opus 160kbps",
            effects = P0EffectsState(karaokeEnabled = false, spatialEnabled = true, equalizerEnabled = false),
            voiceObserved = false,
            notes = "Cookie: SAPISID=topsecret Authorization: Bearer xyz123 url=https://audio.invalid/a?pot=99",
        )

        val serialized = record.toString()
        assertFalse(serialized.contains("topsecret"))
        assertFalse(serialized.contains("xyz123"))
        assertFalse(serialized.contains("rr1.example.invalid"))
        assertFalse(serialized.contains("audio.invalid"))
        assertFalse(serialized.contains("expire=999"))
        assertFalse(serialized.contains("pot=99"))
        assertTrue(record.notes.contains("[REDACTED]"))
        assertEquals(45, record.passageSecond)
    }
}
