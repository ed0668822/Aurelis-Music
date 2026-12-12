// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.intelligence

import com.music.aurelis.intelligence.model.AcousticThreadEfficiency
import org.junit.Assert.assertEquals
import org.junit.Test

class AcousticThreadEfficiencyTest {
    @Test fun choosesTheFewestThreadsNearTheFastestMedian() {
        assertEquals(1, AcousticThreadEfficiency.choose(mapOf(1 to 109L, 2 to 105L, 4 to 100L)))
        assertEquals(2, AcousticThreadEfficiency.choose(mapOf(1 to 120L, 2 to 105L, 4 to 100L)))
        assertEquals(4, AcousticThreadEfficiency.choose(mapOf(1 to 140L, 2 to 112L, 4 to 100L)))
        assertEquals(2, AcousticThreadEfficiency.choose(emptyMap()))
    }
}
