// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis

import android.app.UiAutomation
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.model.BundledIntelligenceModel
import com.music.aurelis.intelligence.model.IntelligenceModelAudit
import kotlinx.coroutines.runBlocking
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsNavigationInstrumentedTest {
    @Test
    fun opensAndClosesSettingsWithLiquidGlass() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val oldOnboarding = AppSettings.onboardingComplete.value
        val oldGlass = AppSettings.liquidGlass.value
        val oldBlur = AppSettings.reduceDynamicBlur.value
        val oldMotion = AppSettings.reduceAnimation.value
        val oldPresence = AppSettings.shareLivePresence.value
        instrumentation.runOnMainSync {
            AppSettings.onboardingComplete.value = true
            AppSettings.liquidGlass.value = true
            AppSettings.reduceDynamicBlur.value = false
            AppSettings.reduceAnimation.value = false
            AppSettings.shareLivePresence.value = false
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    avatarLabel = activity.getString(R.string.account_integrations)
                    closeLabel = activity.getString(R.string.close)
                    laterLabel = activity.getString(R.string.later)
                }
                repeat(3) {
                    click(avatarLabel)
                    await(closeLabel)
                    SystemClock.sleep(550)
                    click(closeLabel)
                }
                await(avatarLabel)
            }
        } finally {
            instrumentation.runOnMainSync {
                AppSettings.onboardingComplete.value = oldOnboarding
                AppSettings.liquidGlass.value = oldGlass
                AppSettings.reduceDynamicBlur.value = oldBlur
                AppSettings.reduceAnimation.value = oldMotion
                AppSettings.shareLivePresence.value = oldPresence
            }
        }
    }

    @Test
    fun opensIntelligenceWithoutStartingDownload() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val oldOnboarding = AppSettings.onboardingComplete.value
        val oldPresence = AppSettings.shareLivePresence.value
        instrumentation.runOnMainSync {
            AppSettings.onboardingComplete.value = true
            AppSettings.shareLivePresence.value = false
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    avatarLabel = activity.getString(R.string.account_integrations)
                    closeLabel = activity.getString(R.string.close)
                    laterLabel = activity.getString(R.string.later)
                    searchLabel = activity.getString(R.string.settings_search_hint)
                    modelLabel = activity.getString(R.string.intelligence_title)
                    rankingPending = activity.getString(R.string.studio_home_ranking_pending)
                    downloadLabel = activity.getString(R.string.download_now)
                    backLabel = activity.getString(R.string.back)
                }
                assertBundledArtifact()
                click(avatarLabel)
                await(closeLabel)
                // Use the same Settings search and bundled model card as the user.
                enterSearch("onnx")
                click(modelLabel)
                awaitText(rankingPending)
                assertFalse(hasText(InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow, downloadLabel))
                assertFalse(AppSettings.intelligenceEnabled.value)
                val context = instrumentation.targetContext
                val coverage = context.getString(R.string.intelligence_v2_coverage)
                assertFalse(hasText(instrumentation.uiAutomation.rootInActiveWindow, coverage))
                click(context.getString(R.string.intelligence_v2_profile))
                awaitText(context.getString(R.string.intelligence_profile_title))
                val learning = context.getString(R.string.intelligence_studio_learning_signals)
                clickScrolling(learning)
                awaitHeading(learning)
                awaitTextScrolling(coverage)
                click(backLabel)
                awaitText(context.getString(R.string.intelligence_profile_title))
                val memory = context.getString(R.string.intelligence_memory_storage)
                click(memory)
                awaitHeading(memory)
                val exploreMemories = context.getString(R.string.studio_memory_explore)
                click(exploreMemories)
                awaitText(context.getString(R.string.intelligence_no_data))
                click(closeLabel)
                awaitHeading(memory)
                click(context.getString(R.string.activity))
                awaitHeading(context.getString(R.string.activity))
                click(context.getString(R.string.intelligence_v2_model))
                awaitHeading(context.getString(R.string.intelligence_v2_model))
                clickScrolling(context.getString(R.string.intelligence_autoplay_title))
                awaitTextScrolling(context.getString(R.string.intelligence_dashboard_autoplay))
                val automation = instrumentation.uiAutomation
                try {
                    assertTrue(automation.setRotation(UiAutomation.ROTATION_FREEZE_90))
                    val deadline = SystemClock.uptimeMillis() + 8_000L
                    var landscape = false
                    do {
                        scenario.onActivity {
                            landscape = it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                        }
                        if (!landscape) SystemClock.sleep(100)
                    } while (!landscape && SystemClock.uptimeMillis() < deadline)
                    assertTrue("Activity did not rotate to landscape", landscape)
                    click(context.getString(R.string.intelligence_v2_profile))
                    awaitText(context.getString(R.string.intelligence_profile_title))
                    click(context.getString(R.string.intelligence_v2_model))
                    awaitHeading(context.getString(R.string.intelligence_v2_model))
                    clickScrolling(context.getString(R.string.intelligence_autoplay_title))
                    awaitHeading(context.getString(R.string.intelligence_autoplay_title))
                } finally {
                    automation.setRotation(UiAutomation.ROTATION_UNFREEZE)
                }
                awaitHeading(context.getString(R.string.intelligence_autoplay_title))
                click(backLabel)
                awaitHeading(context.getString(R.string.intelligence_v2_model))
                clickScrolling(context.getString(R.string.smart_mix_title))
                awaitTextScrolling(context.getString(R.string.intelligence_dashboard_automix))
                click(backLabel)
                awaitTextScrolling(context.getString(R.string.intelligence_dashboard_model_name))
                clickScrolling(context.getString(R.string.intelligence_studio_engine_status))
                awaitTextScrolling(context.getString(R.string.intelligence_dashboard_model_name))
                click(backLabel)
                awaitText(context.getString(R.string.intelligence_dashboard_model_name))
                clickScrolling(context.getString(R.string.studio_resources))
                awaitTextScrolling(context.getString(R.string.studio_reserved_slots))
                click(backLabel)
                clickScrolling(context.getString(R.string.studio_model_technical))
                awaitTextScrolling(context.getString(R.string.studio_model_parameters))
                click(backLabel)
                clickScrolling(context.getString(R.string.intelligence_privacy))
                awaitHeading(context.getString(R.string.intelligence_privacy))
                awaitTextScrolling(context.getString(R.string.intelligence_online))
                assertFalse(AppSettings.intelligenceEnabled.value)
                click(backLabel)
                click(context.getString(R.string.home))
                awaitText(rankingPending)
                click(backLabel)
                await(closeLabel)
            }
        } finally {
            instrumentation.runOnMainSync {
                AppSettings.onboardingComplete.value = oldOnboarding
                AppSettings.shareLivePresence.value = oldPresence
            }
        }
    }

    @Test
    fun correctsAndDeletesIndividualIntelligenceMemories() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        IntelligenceMemory.init(context)
        val enabled = AppSettings.intelligenceEnabled.value
        val first = Song("studio-first-${System.nanoTime()}", "First", "Artist", null)
        val second = Song("studio-second-${System.nanoTime()}", "Second", "Artist", null)
        AppSettings.setIntelligenceEnabled(true)
        try {
            IntelligenceMemory.play(first)
            IntelligenceMemory.rate(second, 1)
            val original = IntelligenceMemory.snapshot.value
            assertEquals(first.title, original.tracks[first.videoId]?.title)

            assertTrue(IntelligenceMemory.editRememberedTrack(first.videoId, -1))
            val edited = IntelligenceMemory.snapshot.value
            assertEquals(-1, edited.tracks[first.videoId]?.rating)
            assertEquals(1, edited.tracks[first.videoId]?.plays)
            assertTrue(edited.resetEpoch > original.resetEpoch)

            assertTrue(IntelligenceMemory.editRememberedTrack(first.videoId, null))
            val remaining = IntelligenceMemory.snapshot.value
            assertNull(remaining.tracks[first.videoId])
            assertEquals(1, remaining.tracks[second.videoId]?.rating)
        } finally {
            IntelligenceMemory.editRememberedTrack(first.videoId, null)
            IntelligenceMemory.editRememberedTrack(second.videoId, null)
            AppSettings.setIntelligenceEnabled(enabled)
        }
    }

    @Test
    fun forgetSelectionCanBeUndoneButNotAfterAnotherEdit() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        IntelligenceMemory.init(context)
        val enabled = AppSettings.intelligenceEnabled.value
        val first = Song("studio-undo-a-${System.nanoTime()}", "First", "Artist", null)
        val second = Song("studio-undo-b-${System.nanoTime()}", "Second", "Artist", null)
        AppSettings.setIntelligenceEnabled(true)
        try {
            IntelligenceMemory.play(first)
            IntelligenceMemory.rate(second, 1)
            val initial = IntelligenceMemory.snapshot.value
            val keys = setOf(first.videoId, second.videoId)
            val undo = requireNotNull(IntelligenceMemory.editSelection(keys, null, initial.revision))
            assertTrue(keys.none { it in IntelligenceMemory.snapshot.value.tracks })
            assertTrue(IntelligenceMemory.undoSelection(undo))
            assertEquals(initial.tracks[first.videoId], IntelligenceMemory.snapshot.value.tracks[first.videoId])
            assertEquals(initial.tracks[second.videoId], IntelligenceMemory.snapshot.value.tracks[second.videoId])
            val stale = requireNotNull(IntelligenceMemory.editSelection(keys, null, IntelligenceMemory.snapshot.value.revision))
            IntelligenceMemory.rate(first, -1)
            assertFalse(IntelligenceMemory.undoSelection(stale))
            assertEquals(-1, IntelligenceMemory.snapshot.value.tracks[first.videoId]?.rating)
            assertNull(IntelligenceMemory.snapshot.value.tracks[second.videoId])
        } finally {
            IntelligenceMemory.editRememberedTrack(first.videoId, null)
            IntelligenceMemory.editRememberedTrack(second.videoId, null)
            AppSettings.setIntelligenceEnabled(enabled)
        }
    }

    @Test
    fun showsLocalMusicInsideLibraryWithoutSecondSearch() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val oldOnboarding = AppSettings.onboardingComplete.value
        val oldPresence = AppSettings.shareLivePresence.value
        instrumentation.runOnMainSync {
            AppSettings.onboardingComplete.value = true
            AppSettings.shareLivePresence.value = false
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var libraryLabel: String
                lateinit var localMusicLabel: String
                scenario.onActivity { activity ->
                    libraryLabel = activity.getString(R.string.library)
                    localMusicLabel = activity.getString(R.string.local_music)
                    laterLabel = activity.getString(R.string.later)
                }
                click(libraryLabel)
                val automation = instrumentation.uiAutomation
                val deadline = SystemClock.uptimeMillis() + 15_000L
                do {
                    val root = automation.rootInActiveWindow
                    if (hasHeading(root, localMusicLabel)) {
                        assertFalse(findEditable(root) != null)
                        return@use
                    }
                    scrollForward(root)
                    SystemClock.sleep(250L)
                } while (SystemClock.uptimeMillis() < deadline)
                throw AssertionError("No '$localMusicLabel' heading inside the Library tab")
            }
        } finally {
            instrumentation.runOnMainSync {
                AppSettings.onboardingComplete.value = oldOnboarding
                AppSettings.shareLivePresence.value = oldPresence
            }
        }
    }

    private fun hasHeading(node: AccessibilityNodeInfo?, label: String): Boolean {
        if (node == null || !node.isVisibleToUser) return false
        return (node.isHeading && node.text?.toString() == label) ||
            (0 until node.childCount).any { hasHeading(node.getChild(it), label) }
    }

    private fun scrollForward(node: AccessibilityNodeInfo?): Boolean {
        if (node == null || !node.isVisibleToUser) return false
        val scroll = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD
        if (node.actionList.contains(scroll) && node.performAction(scroll.id)) return true
        return (0 until node.childCount).any { scrollForward(node.getChild(it)) }
    }

    private fun assertBundledArtifact() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val audit = runBlocking { IntelligenceModelAudit.inspect(context) }
        assertTrue(audit.assetValid)
        assertFalse(audit.runtimeVersion.isNullOrBlank())
        val assets = context.assets
        val hash = MessageDigest.getInstance("SHA-256")
        var total = 0L
        assets.open(BundledIntelligenceModel.ASSET_PATH).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                hash.update(buffer, 0, count)
            }
        }
        assertEquals(BundledIntelligenceModel.SIZE_BYTES, total)
        assertEquals(BundledIntelligenceModel.SHA_256, hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) })
        assertEquals(
            setOf("CED-Mini-APACHE-2.0.txt", "CED-Mini-NOTICE.txt", "ced-mini-fp32-v1.onnx"),
            assets.list("aurelis_models").orEmpty().toSet(),
        )
    }

    private fun clickScrolling(label: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 15_000L
        do {
            val root = automation.rootInActiveWindow
            if (findClickable(root, label)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return
            swipeStudioContent(automation, root)
            SystemClock.sleep(200)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("No visible, clickable control labelled '$label' after scrolling")
    }

    private fun awaitTextScrolling(label: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 15_000L
        do {
            val root = automation.rootInActiveWindow
            if (hasText(root, label)) return
            swipeStudioContent(automation, root)
            SystemClock.sleep(200)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("No visible text labelled '$label' after scrolling")
    }

    private fun swipeStudioContent(automation: UiAutomation, root: AccessibilityNodeInfo?) {
        if (root == null) return
        val screen = Rect().also(root::getBoundsInScreen)
        if (screen.isEmpty) return
        // Accessibility scroll targets the content rather than the floating footer.
        // In landscape the old screen-relative swipe started on the navigation bar.
        if (scrollForward(root)) return
        val bounds = findVerticalScrollBounds(root) ?: screen
        if (bounds.height() < 30) return
        val from = bounds.top + (bounds.height() * 0.58).toInt()
        val to = bounds.top + (bounds.height() * 0.22).toInt()
        val x = bounds.centerX()
        val gesture = automation.executeShellCommand("input swipe $x $from $x $to 280")
        ParcelFileDescriptor.AutoCloseInputStream(gesture).use { it.readBytes() }
    }

    private fun findVerticalScrollBounds(node: AccessibilityNodeInfo?): Rect? {
        if (node == null || !node.isVisibleToUser) return null
        val actions = node.actionList
        if (node.isScrollable && (actions.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD) ||
                actions.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD))) {
            val bounds = Rect().also(node::getBoundsInScreen)
            if (!bounds.isEmpty) return bounds
        }
        for (i in 0 until node.childCount) {
            findVerticalScrollBounds(node.getChild(i))?.let { return it }
        }
        return null
    }

    private fun awaitHeading(label: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 10_000L
        do {
            if (hasHeading(automation.rootInActiveWindow, label)) return
            SystemClock.sleep(150)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("No screen heading labelled '$label'")
    }

    private fun awaitText(label: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 15_000L
        do {
            if (hasText(automation.rootInActiveWindow, label)) return
            SystemClock.sleep(150)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("No visible text labelled '$label'")
    }

    private fun hasText(node: AccessibilityNodeInfo?, label: String): Boolean {
        if (node == null || !node.isVisibleToUser) return false
        return node.text?.toString() == label || node.contentDescription?.toString() == label ||
            (0 until node.childCount).any { hasText(node.getChild(it), label) }
    }

    private fun enterSearch(query: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 7_000L
        do {
            val input = findEditable(automation.rootInActiveWindow)
            if (input != null && input.performAction(
                    AccessibilityNodeInfo.ACTION_SET_TEXT,
                    Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query) },
                )
            ) return
            SystemClock.sleep(150)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("No editable Settings search labelled '$searchLabel'")
    }

    private fun findEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null || !node.isVisibleToUser) return null
        if (node.isEditable) return node
        for (index in 0 until node.childCount) {
            findEditable(node.getChild(index))?.let { return it }
        }
        return null
    }

    private lateinit var modelLabel: String
    private lateinit var rankingPending: String
    private lateinit var downloadLabel: String
    private lateinit var searchLabel: String
    private lateinit var backLabel: String
    private lateinit var avatarLabel: String
    private lateinit var closeLabel: String
    private lateinit var laterLabel: String

    private fun click(label: String) {
        await(label, click = true)
    }

    private fun await(label: String, click: Boolean = false) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 15_000L
        do {
            val root = automation.rootInActiveWindow
            // The optional update prompt can appear on a clean launch outside CI.
            if (findClickable(root, laterLabel)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) != true) {
                val target = findClickable(root, label)
                if (target != null &&
                    (!click || target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                ) return
            }
            SystemClock.sleep(150)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("No visible, clickable control labelled '$label'")
    }

    private fun findClickable(node: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
        if (node == null || !node.isVisibleToUser) return null
        if (node.contentDescription?.toString() == label || node.text?.toString() == label) {
            var target: AccessibilityNodeInfo? = node
            while (target != null && !target.isClickable) target = target.parent
            if (target?.isEnabled == true) return target
        }
        for (index in 0 until node.childCount) {
            findClickable(node.getChild(index), label)?.let { return it }
        }
        return null
    }
}
