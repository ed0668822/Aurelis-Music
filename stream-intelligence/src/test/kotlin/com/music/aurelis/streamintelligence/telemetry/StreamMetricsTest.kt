// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.telemetry

import com.music.aurelis.streamintelligence.learning.ProviderArm
import com.music.aurelis.streamintelligence.validation.FailureCode
import kotlin.test.*

class StreamMetricsTest {
    @Test fun consentRevocationClears() {
        val a = TelemetryAggregator()
        assertTrue(a.record(true, ProviderArm.NEWPIPE, 100, true, null))
        assertTrue(a.drain(false).isEmpty())
        assertTrue(a.drain(true).isEmpty())
        assertFalse(a.record(false, ProviderArm.NEWPIPE, 100, true, null))
    }
    @Test fun confirmedOnlyAndPercentiles() {
        val a = TelemetryAggregator(2)
        assertTrue(a.record(true, ProviderArm.NEWPIPE, 100, true, null))
        assertTrue(a.record(true, ProviderArm.NEWPIPE, 500, false, FailureCode.E007))
        assertFalse(a.record(true, ProviderArm.NEWPIPE, 200, true, null))
        val m = a.drain(true).single()
        assertEquals(2, m.attempts); assertEquals(1, m.successful)
        assertEquals(100, m.p50Ms); assertEquals(500, m.p95Ms)
        assertEquals(mapOf(FailureCode.E007 to 1), m.errorCounts)
    }
    @Test fun cancellationAndOfflineExcluded() {
        val a = TelemetryAggregator()
        assertFalse(a.record(true, ProviderArm.NEWPIPE, 0, false, FailureCode.E018))
        assertFalse(a.record(true, ProviderArm.NEWPIPE, 0, false, FailureCode.E017))
        assertTrue(a.drain(true).isEmpty())
    }
}
