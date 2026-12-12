package com.music.aurelis.intelligence

import org.junit.Assert.assertEquals
import org.junit.Test

class IntelligenceCoreTest {
    @Test
    fun countsEachLaneIndependently() {
        val before = IntelligenceCore.activity.value
        IntelligenceWorker.entries.forEach { worker ->
            IntelligenceCore.record(worker)
            IntelligenceCore.record(worker)
        }
        val after = IntelligenceCore.activity.value
        IntelligenceWorker.entries.forEach { worker ->
            assertEquals((before[worker] ?: 0L) + 2L, after.getValue(worker))
        }
    }

    @Test
    fun decisionLanesStillCountWhenFusionCoreHasNoContext() {
        val before = IntelligenceCore.decisionActivity.value
        IntelligenceWorker.entries.forEach { IntelligenceCore.decided(it, DecisionMode.RULES) }
        val after = IntelligenceCore.decisionActivity.value
        IntelligenceWorker.entries.forEach { worker ->
            val previous = before[worker]?.get(DecisionMode.RULES) ?: 0L
            assertEquals(previous + 1L, after.getValue(worker).getValue(DecisionMode.RULES))
        }
    }
}
