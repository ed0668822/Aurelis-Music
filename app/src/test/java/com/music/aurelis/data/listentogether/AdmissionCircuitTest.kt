package com.music.aurelis.data.listentogether

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdmissionCircuitTest {
    @Test fun opensAfterTwoFailuresAndRecovers() {
        val c = AdmissionCircuit()
        c.record(AdmissionResult.Unavailable, 0)
        assertTrue(c.allow(1))
        c.record(AdmissionResult.Unavailable, 1)
        assertFalse(c.allow(15000))
        assertTrue(c.allow(15001))
        c.record(AdmissionResult.Available, 15001)
        c.record(AdmissionResult.Unavailable, 15002)
        assertTrue(c.allow(15003))
    }

    @Test fun fullIsNotFailure() {
        val c = AdmissionCircuit()
        c.record(AdmissionResult.Unavailable, 0)
        c.record(AdmissionResult.Full, 1)
        c.record(AdmissionResult.Unavailable, 2)
        assertTrue(c.allow(3))
    }

    @Test fun repeatedFailuresHaveBoundedBackoff() {
        val c = AdmissionCircuit()
        c.record(AdmissionResult.Unavailable, 0)
        c.record(AdmissionResult.Unavailable, 1)
        c.record(AdmissionResult.Unavailable, 15001)
        assertFalse(c.allow(45000))
        assertTrue(c.allow(45001))
        c.record(AdmissionResult.Unavailable, 45001)
        assertTrue(c.allow(105001))
        c.record(AdmissionResult.Unavailable, 105001)
        assertTrue(c.allow(165001))
    }

    @Test fun circuitsAreIndependent() {
        val primary = AdmissionCircuit()
        val backup = AdmissionCircuit()
        primary.record(AdmissionResult.Unavailable, 0)
        primary.record(AdmissionResult.Unavailable, 1)
        assertFalse(primary.allow(2))
        assertTrue(backup.allow(2))
    }
}
