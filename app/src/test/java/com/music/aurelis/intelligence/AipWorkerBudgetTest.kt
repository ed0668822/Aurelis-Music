// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.intelligence

import com.music.aurelis.fusion.DeviceCapacity
import com.music.aurelis.fusion.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AipWorkerBudgetTest {
    @Test
    fun releasesReservationsWithoutGrantingSlotsAboveTheNewMode() {
        val previous = IntelligenceComputeBudget.workerLimit()
        for (workers in listOf(2, 4, 6)) {
            IntelligenceComputeBudget.configure(workers)
            val held = IntelligenceComputeBudget.reserveUpTo(8)
            try {
                assertEquals(workers, held)
                assertEquals(0, IntelligenceComputeBudget.reserveUpTo(1))
                IntelligenceComputeBudget.configure(2)
                assertEquals(0, IntelligenceComputeBudget.reserveUpTo(2))
            } finally {
                if (held > 0) IntelligenceComputeBudget.release(held)
                IntelligenceComputeBudget.configure(previous)
            }
        }
        assertEquals(0, IntelligenceComputeBudget.reservedSlots())
    }

    @Test
    fun exactAdmissionNeverLeaksPartialReservations() {
        val previous = IntelligenceComputeBudget.workerLimit()
        IntelligenceComputeBudget.configure(2)
        var held = 0
        try {
            assertFalse(IntelligenceComputeBudget.reserveExactly(4))
            assertEquals(0, IntelligenceComputeBudget.reservedSlots())
            assertTrue(IntelligenceComputeBudget.reserveExactly(1))
            held = 1
            assertFalse(IntelligenceComputeBudget.reserveExactly(2))
            assertEquals(1, IntelligenceComputeBudget.reservedSlots())
            assertTrue(IntelligenceComputeBudget.reserveExactly(1))
            held = 2
            assertFalse(IntelligenceComputeBudget.reserveExactly(1))
        } finally {
            if (held > 0) IntelligenceComputeBudget.release(held)
            IntelligenceComputeBudget.configure(previous)
        }
        assertEquals(0, IntelligenceComputeBudget.reservedSlots())
    }

    @Test
    fun automaticModeRespectsPowerAndAvailableResources() {
        assertEquals(2, DeviceCapacity(12, 4096, hot = true).workers(Mode.AUTOMATIC))
        assertEquals(4, DeviceCapacity(6, 768).workers(Mode.AUTOMATIC))
        assertEquals(6, DeviceCapacity(12, 4096).workers(Mode.AUTOMATIC))
    }
}
