// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.intelligence

import com.music.aurelis.intelligence.model.IntelligenceStartupState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntelligenceStartupStateTest {
    @Test
    fun sessionCreationDoesNotDeclareReadyButSuccessfulInferenceDoes() {
        val machine = IntelligenceStartupState()
        val generation = machine.begin(enabled = true)
        machine.transition(generation, IntelligenceStartupState.Stage.INITIALIZING)
        machine.sessionCreated(generation)
        assertTrue(machine.state.value.sessionCreated)
        assertFalse(machine.state.value.inferenceReady)
        assertEquals(IntelligenceStartupState.Stage.WARMING_UP, machine.state.value.stage)
        machine.transition(generation, IntelligenceStartupState.Stage.READY)
        assertEquals(IntelligenceStartupState.Stage.WARMING_UP, machine.state.value.stage)
        machine.inferenceSucceeded(generation)
        assertEquals(IntelligenceStartupState.Stage.READY, machine.state.value.stage)
        assertTrue(machine.state.value.inferenceReady)
    }

    @Test
    fun failureRetryAndRecoveryAreGenerationScoped() {
        val machine = IntelligenceStartupState()
        val first = machine.begin(enabled = true)
        machine.failed(first, IllegalStateException("session"))
        assertEquals(IntelligenceStartupState.Stage.FAILED, machine.state.value.stage)
        assertEquals(IllegalStateException::class.java.name, machine.state.value.failureType)
        val second = machine.begin(enabled = true)
        machine.transition(second, IntelligenceStartupState.Stage.RETRYING, attempt = 2)
        machine.sessionCreated(second)
        machine.inferenceSucceeded(second)
        machine.failed(first, IllegalStateException("stale"))
        assertEquals(IntelligenceStartupState.Stage.READY, machine.state.value.stage)
        assertEquals(2, machine.state.value.attempt)
    }

    @Test
    fun disabledAndCancelledStartsCannotBeMarkedReadyByLateCallbacks() {
        val machine = IntelligenceStartupState()
        val disabled = machine.begin(enabled = false)
        machine.sessionCreated(disabled)
        machine.inferenceSucceeded(disabled)
        assertEquals(IntelligenceStartupState.Stage.DISABLED, machine.state.value.stage)
        assertFalse(machine.state.value.inferenceReady)

        val running = machine.begin(enabled = true)
        machine.sessionCreated(running)
        machine.cancel(running)
        machine.inferenceSucceeded(running)
        assertEquals(IntelligenceStartupState.Stage.DEFERRED, machine.state.value.stage)
        assertFalse(machine.state.value.inferenceReady)
    }

    @Test
    fun unavailablePackageCanRemainNotInstalledAndThenRecover() {
        val machine = IntelligenceStartupState()
        val first = machine.begin(enabled = true)
        machine.transition(first, IntelligenceStartupState.Stage.NOT_INSTALLED)
        assertEquals(IntelligenceStartupState.Stage.NOT_INSTALLED, machine.state.value.stage)
        val recovered = machine.begin(enabled = true)
        machine.transition(recovered, IntelligenceStartupState.Stage.RETRYING, attempt = 1)
        machine.sessionCreated(recovered)
        machine.inferenceSucceeded(recovered)
        assertEquals(IntelligenceStartupState.Stage.READY, machine.state.value.stage)
    }
}
