// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.data.listentogether.ListenTogether
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenTogetherIdleHealthTest {
    @Test
    fun `screen closed never probes`() {
        assertTrue(ListenTogether.shouldSkipIdleProbe(false, false, false, null))
        assertTrue(ListenTogether.shouldSkipIdleProbe(false, false, true, false))
        assertTrue(ListenTogether.shouldSkipIdleProbe(false, true, true, false))
    }

    @Test
    fun `live socket never probes idle server`() {
        assertTrue(ListenTogether.shouldSkipIdleProbe(true, true, true, false))
        assertTrue(ListenTogether.shouldSkipIdleProbe(true, true, false, null))
    }

    @Test
    fun `idle screen outside a party never probes server`() {
        assertTrue(ListenTogether.shouldSkipIdleProbe(true, false, false, true))
        assertTrue(ListenTogether.shouldSkipIdleProbe(true, false, false, false))
        assertTrue(ListenTogether.shouldSkipIdleProbe(true, false, false, null))
    }

    @Test
    fun `in party probes when socket down and screen active`() {
        assertFalse(ListenTogether.shouldSkipIdleProbe(true, false, true, true))
        assertFalse(ListenTogether.shouldSkipIdleProbe(true, false, true, false))
    }
}
