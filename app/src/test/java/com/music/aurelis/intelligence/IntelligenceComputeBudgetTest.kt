package com.music.aurelis.intelligence

import org.junit.Assert.assertEquals
import org.junit.Test

class IntelligenceComputeBudgetTest {
    @Test
    fun reservesOnlyFreeThreadsAndReleasesThemForTheNextWorker() {
        val training = IntelligenceComputeBudget.reserveUpTo(1)
        val analysis = IntelligenceComputeBudget.reserveUpTo(4)
        try {
            assertEquals(1, training)
            assertEquals(3, analysis)
            assertEquals(0, IntelligenceComputeBudget.reserveUpTo(1))
            assertEquals(4, IntelligenceComputeBudget.reservedSlots())
        } finally {
            IntelligenceComputeBudget.release(analysis)
            IntelligenceComputeBudget.release(training)
        }

        assertEquals(0, IntelligenceComputeBudget.reservedSlots())
        val solo = IntelligenceComputeBudget.reserveUpTo(4)
        try {
            assertEquals(4, solo)
        } finally {
            IntelligenceComputeBudget.release(solo)
        }
    }
}
