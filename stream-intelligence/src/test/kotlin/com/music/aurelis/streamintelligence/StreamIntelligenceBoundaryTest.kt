// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

class StreamIntelligenceBoundaryTest {
    @Test
    fun phaseAIsInactiveAndUsesSeparateNamespaces() {
        assertFalse(StreamIntelligenceBoundary.ENABLED_BY_DEFAULT)
        assertEquals("1.0", StreamIntelligenceBoundary.ENGINE_VERSION)
        assertEquals("aurelis_stream_intelligence", StreamIntelligenceBoundary.MODEL_ASSET_DIRECTORY)
        assertNotEquals("aurelis_models", StreamIntelligenceBoundary.MODEL_ASSET_DIRECTORY)
        assertNotEquals("intelligence", StreamIntelligenceBoundary.PRIVATE_STORAGE_DIRECTORY)
        assertNotEquals("approved_acoustic_runtime", StreamIntelligenceBoundary.PREFERENCES_NAMESPACE)
    }
}
