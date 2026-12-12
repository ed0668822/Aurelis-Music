package com.music.aurelis.intelligence

import android.os.PowerManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class IntelligenceComputeBudgetTest {
    @Before
    fun resetBefore() {
        IntelligenceComputeBudget.configure(IntelligenceComputeBudget.DEFAULT_THREADS)
    }

    @After
    fun resetAfter() {
        IntelligenceComputeBudget.configure(IntelligenceComputeBudget.DEFAULT_THREADS)
    }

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

    @Test
    fun maximumModeEnforcesThreeIntelligenceAndTwoDedicatedAutomixThreads() {
        val plan = IntelligenceThreadPolicy.resolve(
            mode = IntelligencePerformanceMode.MAXIMUM,
            availableCpus = 8,
            availableRamBytes = 2_048L * 1024L * 1024L,
        )
        assertEquals(5, plan.totalThreads)
        assertEquals(3, plan.intelligenceThreads)
        assertEquals(2, plan.automixThreads)
        assertTrue(plan.dedicatedSplit)
        assertFalse(plan.throttledByLoad)

        IntelligenceComputeBudget.configureProfile(
            totalWorkers = plan.totalThreads,
            intelligenceLimit = plan.intelligenceThreads,
            automixLimit = plan.automixThreads,
            dedicatedSplit = plan.dedicatedSplit,
            throttledByLoad = plan.throttledByLoad,
        )

        val ai = IntelligenceComputeBudget.reserveUpTo(5, IntelligenceComputeBudget.Pool.INTELLIGENCE)
        val automix = IntelligenceComputeBudget.reserveUpTo(5, IntelligenceComputeBudget.Pool.AUTOMIX)
        try {
            assertEquals(3, ai)
            assertEquals(2, automix)
            assertEquals(5, IntelligenceComputeBudget.reservedSlots())
            assertEquals(3, IntelligenceComputeBudget.snapshot.value.intelligenceActive)
            assertEquals(2, IntelligenceComputeBudget.snapshot.value.automixActive)
        } finally {
            IntelligenceComputeBudget.release(automix, IntelligenceComputeBudget.Pool.AUTOMIX)
        }
        // Once AutoMix finishes analyzing, its 2 dedicated threads drop back to 0 while AI keeps its 3 slots.
        assertEquals(0, IntelligenceComputeBudget.snapshot.value.automixActive)
        assertEquals(3, IntelligenceComputeBudget.snapshot.value.intelligenceActive)
        IntelligenceComputeBudget.release(ai, IntelligenceComputeBudget.Pool.INTELLIGENCE)
        assertEquals(0, IntelligenceComputeBudget.reservedSlots())
    }

    @Test
    fun lowModeCapsAtThreeSharedThreadsAndMaximumStepsDownUnderOverload() {
        val low = IntelligenceThreadPolicy.resolve(
            mode = IntelligencePerformanceMode.REDUCED,
            availableCpus = 8,
            availableRamBytes = 2_048L * 1024L * 1024L,
        )
        assertEquals(3, low.totalThreads)
        assertFalse(low.dedicatedSplit)

        val balancedHigh = IntelligenceThreadPolicy.resolve(
            mode = IntelligencePerformanceMode.BALANCED,
            availableCpus = 8,
            availableRamBytes = 2_048L * 1024L * 1024L,
        )
        assertEquals(5, balancedHigh.totalThreads)

        val balancedMid = IntelligenceThreadPolicy.resolve(
            mode = IntelligencePerformanceMode.BALANCED,
            availableCpus = 6,
            availableRamBytes = 1_024L * 1024L * 1024L,
        )
        assertEquals(4, balancedMid.totalThreads)

        val balancedTight = IntelligenceThreadPolicy.resolve(
            mode = IntelligencePerformanceMode.BALANCED,
            availableCpus = 8,
            availableRamBytes = 384L * 1024L * 1024L,
        )
        assertEquals(3, balancedTight.totalThreads)

        val maxModerateThermal = IntelligenceThreadPolicy.resolve(
            mode = IntelligencePerformanceMode.MAXIMUM,
            availableCpus = 8,
            availableRamBytes = 2_048L * 1024L * 1024L,
            thermalStatus = PowerManager.THERMAL_STATUS_MODERATE,
        )
        assertEquals(4, maxModerateThermal.totalThreads)
        assertTrue(maxModerateThermal.throttledByLoad)

        val maxSevereThermal = IntelligenceThreadPolicy.resolve(
            mode = IntelligencePerformanceMode.MAXIMUM,
            availableCpus = 8,
            availableRamBytes = 2_048L * 1024L * 1024L,
            thermalStatus = PowerManager.THERMAL_STATUS_SEVERE,
        )
        assertEquals(3, maxSevereThermal.totalThreads)
        assertTrue(maxSevereThermal.throttledByLoad)
    }
}
