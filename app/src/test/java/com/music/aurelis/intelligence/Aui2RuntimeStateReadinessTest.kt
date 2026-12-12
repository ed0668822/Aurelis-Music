// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.intelligence

import com.music.aurelis.intelligence.unified.Aui2RuntimeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Aui2RuntimeStateReadinessTest {

    @Test
    fun `onPlaybackChanged defers on urgent playback and clears deferral when playback stabilizes`() {
        Aui2RuntimeState.onPlaybackChanged(urgent = true)
        assertEquals(Aui2RuntimeState.Deferred.PLAYBACK, Aui2RuntimeState.onnxState.value.deferred)

        Aui2RuntimeState.onPlaybackChanged(urgent = false)
        assertNull(Aui2RuntimeState.onnxState.value.deferred)
    }
}
