// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.ui.components.buildStableKeyedItems
import com.music.aurelis.ui.components.isReducedMotionActive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CompactMotionTest {

    private fun resolveAppFile(relative: String): File {
        val direct = File(relative)
        if (direct.exists()) return direct
        val fromRoot = File("app/$relative")
        if (fromRoot.exists()) return fromRoot
        error("Could not locate $relative from ${File(".").absolutePath}")
    }

    @Test
    fun reducedMotionHonorsAppSettingAndSystemAnimatorScale() {
        assertFalse(isReducedMotionActive(appReduceAnimation = false, animatorDurationScale = 1.0f))
        assertFalse(isReducedMotionActive(appReduceAnimation = false, animatorDurationScale = 0.5f))
        assertTrue(isReducedMotionActive(appReduceAnimation = true, animatorDurationScale = 1.0f))
        assertTrue(isReducedMotionActive(appReduceAnimation = false, animatorDurationScale = 0.0f))
        assertTrue(isReducedMotionActive(appReduceAnimation = true, animatorDurationScale = 0.0f))
    }

    @Test
    fun stableKeysRemainOrderIndependentAndUniqueOnDuplicates() {
        val initial = listOf("trk_a", "trk_b", "trk_c")
        val reordered = listOf("trk_c", "trk_a", "trk_b")
        val keyedInitial = buildStableKeyedItems(initial, "lib") { it }.toMap()
        val keyedReordered = buildStableKeyedItems(reordered, "lib") { it }.toMap()
        assertEquals(keyedInitial.keys, keyedReordered.keys)

        val withDupes = buildStableKeyedItems(listOf("trk_a", "trk_a", "trk_b"), "lib") { it }
        assertEquals(3, withDupes.map { it.first }.toSet().size)
        assertEquals(listOf("lib:trk_a", "lib:trk_a#1", "lib:trk_b"), withDupes.map { it.first })
    }

    @Test
    fun compactComponentsWireLongPressMenuAndAnimatedPlayingBars() {
        val components = resolveAppFile("src/main/java/com/music/aurelis/ui/components/CompactUiComponents.kt").readText()
        assertTrue(components.contains(".longPressMenuClickable("))
        assertTrue(components.contains("SearchPlayingBars("))
        assertFalse(components.contains("Icons.Rounded.GraphicEq"))
    }
}
