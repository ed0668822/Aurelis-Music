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
import com.music.aurelis.intelligence.model.ApprovedRankingStore
import com.music.aurelis.intelligence.model.BalancedMusicRanker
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
                    rankingInstalled = activity.getString(R.string.studio_home_ranking_installed)
                    downloadLabel = activity.getString(R.string.download_now)
                    backLabel = activity.getString(R.string.back)
                }
                assertBundledArtifact()
                click(avatarLabel)
                await(closeLabel)
                // Use the same Settings search and bundled model card as the user.
                enterSearch("onnx")
                click(modelLabel)
                val context = instrumentation.targetContext
                awaitHeading(context.getString(R.string.studio_home_title))
                awaitTextScrolling(rankingInstalled)
                clickScrolling(context.getString(R.string.studio_home_view_model))
                awaitHeading(context.getString(R.string.intelligence_v2_model))
                click(backLabel)
                awaitHeading(context.getString(R.string.studio_home_title))
                assertFalse(hasText(InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow, downloadLabel))
                assertFalse(AppSettings.intelligenceEnabled.value)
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
                    awaitOrientation(scenario, Configuration.ORIENTATION_LANDSCAPE)
                    click(context.getString(R.string.intelligence_v2_profile))
                    awaitText(context.getString(R.string.intelligence_profile_title))
                    click(context.getString(R.string.intelligence_v2_model))
                    awaitHeading(context.getString(R.string.intelligence_v2_model))
                    clickScrolling(context.getString(R.string.intelligence_autoplay_title))
                    awaitHeading(context.getString(R.string.intelligence_autoplay_title))
                } finally {
                    // Unfreezing alone does not guarantee portrait on an emulator.
                    // Wait for the new configuration before touching another row.
                    try {
                        assertTrue(automation.setRotation(UiAutomation.ROTATION_FREEZE_0))
                        awaitOrientation(scenario, Configuration.ORIENTATION_PORTRAIT)
                    } finally {
                        automation.setRotation(UiAutomation.ROTATION_UNFREEZE)
                    }
                }
                awaitHeading(context.getString(R.string.intelligence_autoplay_title))
                click(backLabel)
                awaitHeading(context.getString(R.string.intelligence_v2_model))
                clickScrolling(context.getString(R.string.smart_mix_title))
                awaitHeading(context.getString(R.string.smart_mix_title))
                awaitTextScrolling(context.getString(R.string.intelligence_dashboard_automix))
                click(backLabel)
                awaitHeading(context.getString(R.string.intelligence_v2_model))
                awaitTextScrolling(context.getString(R.string.intelligence_dashboard_model_name))
                clickScrolling(context.getString(R.string.intelligence_studio_engine_status))
                awaitHeading(context.getString(R.string.intelligence_dashboard_diagnostics))
                awaitTextScrolling(context.getString(R.string.intelligence_dashboard_model_name))
                click(backLabel)
                awaitHeading(context.getString(R.string.intelligence_v2_model))
                awaitTextScrolling(context.getString(R.string.intelligence_dashboard_model_name))
                val resources = context.getString(R.string.studio_resources)
                val technical = context.getString(R.string.studio_model_technical)
                val model = context.getString(R.string.intelligence_v2_model)
                val slots = context.getString(R.string.studio_reserved_slots)
                val parameters = context.getString(R.string.studio_model_parameters)
                repeat(2) {
                    clickScrolling(resources)
                    awaitHeading(resources)
                    awaitTextScrolling(slots)
                    click(backLabel)
                    awaitHeading(model)
                    clickScrolling(technical)
                    awaitHeading(technical)
                    awaitTextScrolling(parameters)
                    click(backLabel)
                    awaitHeading(model)
                }
                clickScrolling(context.getString(R.string.intelligence_privacy))
                awaitHeading(context.getString(R.string.intelligence_privacy))
                awaitTextScrolling(context.getString(R.string.intelligence_online))
                assertFalse(AppSettings.intelligenceEnabled.value)
                click(backLabel)
                click(context.getString(R.string.home))
                awaitTextScrolling(rankingInstalled)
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
        val ranking = assets.open(ApprovedRankingStore.ASSET_PATH).use { it.readBytes() }
        assertTrue(ranking.size.toLong() in 1..ApprovedRankingStore.MAX_BYTES)
        assertEquals(BalancedMusicRanker.SHA256,
            MessageDigest.getInstance("SHA-256").digest(ranking).joinToString("") { "%02x".format(it.toInt() and 255) })
        runBlocking { ApprovedRankingStore.refresh(context) }
        assertTrue(ApprovedRankingStore.verifiedInstallation.value)
        assertEquals(
            setOf("CED-Mini-APACHE-2.0.txt", "CED-Mini-NOTICE.txt", "ced-mini-fp32-v1.onnx", "ranking-fp32-v1.onnx"),
            assets.list("aurelis_models").orEmpty().toSet(),
        )
    }

    private fun awaitOrientation(scenario: ActivityScenario<MainActivity>, expected: Int) {
        val deadline = SystemClock.uptimeMillis() + 10_000L
        var orientation = Configuration.ORIENTATION_UNDEFINED
        do {
            scenario.onActivity { orientation = it.resources.configuration.orientation }
            if (orientation == expected) return
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        assertEquals("Activity did not reach requested orientation", expected, orientation)
    }

    private fun clickScrolling(label: String) {
        searchStudioContent(label, "clickable control") { root ->
            findClickable(root, label)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }

    private fun awaitTextScrolling(label: String) {
        searchStudioContent(label, "text") { root -> hasText(root, label) }
    }

    // A page may restore its scroll position when returning from a child or
    // rotating. Search both ways, never assume that the desired row is below.
    private fun searchStudioContent(
        label: String, kind: String, match: (AccessibilityNodeInfo?) -> Boolean,
    ) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 30_000L
        // Check the current viewport before moving, then rewind and scan down.
        if (match(automation.rootInActiveWindow)) return
        for (forward in listOf(false, true)) {
            val steps = if (forward) 45 else 20
            for (step in 0 until steps) {
                if (SystemClock.uptimeMillis() >= deadline) {
                    throw AssertionError("No visible $kind labelled '$label'. Screen: ${visibleLabels(automation.rootInActiveWindow)}")
                }
                val root = automation.rootInActiveWindow
                if (match(root)) return
                val moved = scrollStudioContent(automation, root, forward, preferGesture = step % 2 == 1)
                SystemClock.sleep(240)
                if (match(automation.rootInActiveWindow)) return
                if (!moved && step >= 2) break
            }
        }
        throw AssertionError("No visible $kind labelled '$label'. Screen: ${visibleLabels(automation.rootInActiveWindow)}")
    }

    private fun visibleLabels(root: AccessibilityNodeInfo?): List<String> {
        if (root == null || !root.isVisibleToUser) return emptyList()
        return (listOfNotNull(root.text?.toString(), root.contentDescription?.toString()) +
            (0 until root.childCount).flatMap { visibleLabels(root.getChild(it)) }).distinct()
    }

    private fun scrollStudioContent(
        automation: UiAutomation, root: AccessibilityNodeInfo?, forward: Boolean, preferGesture: Boolean,
    ): Boolean {
        if (root == null) return false
        val node = findStudioScrollNode(root)
        val action = if (forward) AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD
            else AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD
        // A nested Compose node can accept an accessibility scroll while a
        // page is settling without advancing the visible document. Also try
        // the same swipe a listener can use on the scroll viewport.
        if (!preferGesture && node?.actionList?.contains(action) == true && node.performAction(action.id)) return true
        val bounds = Rect().also((node ?: root)::getBoundsInScreen)
        if (bounds.height() < 30) return false
        val lower = bounds.top + (bounds.height() * 0.58).toInt()
        val upper = bounds.top + (bounds.height() * 0.22).toInt()
        val x = bounds.centerX()
        val from = if (forward) lower else upper
        val to = if (forward) upper else lower
        val gesture = automation.executeShellCommand("input swipe $x $from $x $to 280")
        ParcelFileDescriptor.AutoCloseInputStream(gesture).use { it.readBytes() }
        return true
    }

    private fun findStudioScrollNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null || !node.isVisibleToUser) return null
        val actions = node.actionList
        val bounds = Rect().also(node::getBoundsInScreen)
        var best = node.takeIf {
            !bounds.isEmpty && it.isScrollable &&
                it.className?.toString() != "android.widget.HorizontalScrollView" &&
                (actions.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD) ||
                    actions.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD))
        }
        fun area(candidate: AccessibilityNodeInfo?): Long {
            if (candidate == null) return 0L
            val rect = Rect().also(candidate::getBoundsInScreen)
            return rect.width().toLong() * rect.height()
        }
        for (i in 0 until node.childCount) {
            val candidate = findStudioScrollNode(node.getChild(i))
            if (area(candidate) > area(best)) best = candidate
        }
        return best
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
    private lateinit var rankingInstalled: String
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
        // Compose may merge a row's title and subtitle into one accessible node.
        val text = node.text?.toString()
        val description = node.contentDescription?.toString()
        if (description == label || text == label ||
            (node.isClickable && text?.lineSequence()?.firstOrNull() == label)) {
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
