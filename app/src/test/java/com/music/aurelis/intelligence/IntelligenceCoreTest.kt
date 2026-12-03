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
}
