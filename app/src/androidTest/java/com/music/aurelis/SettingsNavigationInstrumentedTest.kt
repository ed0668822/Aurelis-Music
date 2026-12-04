// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis

import android.app.UiAutomation
import android.content.Context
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
import com.music.aurelis.fusion.AndroidFusionCore
import com.music.aurelis.intelligence.model.IntelligenceModelAudit
import com.music.aurelis.streamintelligence.StreamIntelligenceBoundary
import com.music.aurelis.streamintelligence.android.AsiDiagnostics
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
        val oldPresence = AppSettings.shareUsageData.value
        instrumentation.runOnMainSync {
            AppSettings.onboardingComplete.value = true
            AppSettings.liquidGlass.value = true
            AppSettings.reduceDynamicBlur.value = false
            AppSettings.reduceAnimation.value = false
            AppSettings.shareUsageData.value = false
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
                AppSettings.shareUsageData.value = oldPresence
            }
        }
    }

    @Test
    fun opensIntelligenceWithoutStartingDownload() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val oldOnboarding = AppSettings.onboardingComplete.value
        val oldPresence = AppSettings.shareUsageData.value
        val preferences = instrumentation.targetContext.getSharedPreferences(
            StreamIntelligenceBoundary.PREFERENCES_NAMESPACE, Context.MODE_PRIVATE,
        )
        val oldStreamSetting = preferences.getBoolean("diagnostics_enabled", false)
        instrumentation.runOnMainSync {
            AppSettings.onboardingComplete.value = true
            AppSettings.shareUsageData.value = false
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    avatarLabel = activity.getString(R.string.account_integrations)
                    closeLabel = activity.getString(R.string.close)
                    laterLabel = activity.getString(R.string.later)
                    searchLabel = activity.getString(R.string.settings_search_hint)
                    modelLabel = activity.getString(R.string.intelligence_title)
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
                awaitHeading(context.getString(R.string.studio_refine_overview))
                // Overview opens the model details and restores the original tab on Back.
                clickScrolling(context.getString(R.string.studio_home_model_status))
                awaitHeading(context.getString(R.string.studio_model_technical))
                click(backLabel)
                awaitHeading(context.getString(R.string.studio_refine_overview))
                assertFalse(hasText(InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow, downloadLabel))
                assertFalse(AppSettings.intelligenceEnabled.value)
                val coverage = context.getString(R.string.intelligence_v2_coverage)
                assertFalse(hasText(instrumentation.uiAutomation.rootInActiveWindow, coverage))
                click(context.getString(R.string.intelligence_memory_storage))
                awaitHeading(context.getString(R.string.intelligence_memory_storage))
                clickScrolling(context.getString(R.string.intelligence_v2_profile))
                awaitText(context.getString(R.string.intelligence_profile_title))
                val learning = context.getString(R.string.intelligence_studio_learning_signals)
                clickScrolling(learning)
                awaitHeading(learning)
                awaitTextScrolling(coverage)
                click(backLabel)
                awaitText(context.getString(R.string.intelligence_profile_title))
                val memory = context.getString(R.string.intelligence_memory_storage)
                click(backLabel)
                awaitHeading(memory)
                val exploreMemories = context.getString(R.string.studio_memory_explore)
                clickScrolling(exploreMemories)
                awaitText(context.getString(R.string.intelligence_no_data))
                click(closeLabel)
                awaitHeading(memory)
                click(context.getString(R.string.activity))
                awaitHeading(context.getString(R.string.activity))
                awaitTextScrolling(context.getString(R.string.studio_refine_recommendations))
                awaitTextScrolling(context.getString(R.string.lyrics_sources))
                click(context.getString(R.string.settings))
                awaitHeading(context.getString(R.string.studio_refine_control))
                clickScrolling(context.getString(R.string.intelligence_autoplay_title))
                awaitHeading(context.getString(R.string.intelligence_autoplay_title))
                awaitTextScrolling(context.getString(R.string.intelligence_dashboard_autoplay))
                val automation = instrumentation.uiAutomation
                try {
                    assertTrue(automation.setRotation(UiAutomation.ROTATION_FREEZE_90))
                    awaitOrientation(scenario, Configuration.ORIENTATION_LANDSCAPE)
                    click(context.getString(R.string.intelligence_memory_storage))
                    awaitHeading(context.getString(R.string.intelligence_memory_storage))
                    clickScrolling(context.getString(R.string.intelligence_v2_profile))
                    awaitText(context.getString(R.string.intelligence_profile_title))
                    click(context.getString(R.string.settings))
                    awaitHeading(context.getString(R.string.studio_refine_control))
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
                awaitHeading(context.getString(R.string.studio_refine_control))
                clickScrolling(context.getString(R.string.smart_mix_title))
                awaitHeading(context.getString(R.string.smart_mix_title))
                awaitTextScrolling(context.getString(R.string.intelligence_dashboard_automix))
                click(backLabel)
                awaitHeading(context.getString(R.string.studio_refine_control))
                clickScrolling(context.getString(R.string.intelligence_studio_engine_status))
                awaitHeading(context.getString(R.string.intelligence_dashboard_diagnostics))
                awaitTextScrolling(context.getString(R.string.intelligence_dashboard_model_name))
                click(backLabel)
                awaitHeading(context.getString(R.string.studio_refine_control))
                val resources = context.getString(R.string.studio_resources)
                val technical = context.getString(R.string.studio_model_technical)
                val model = context.getString(R.string.studio_refine_control)
                val slots = context.getString(R.string.studio_reserved_slots)
                val parameters = context.getString(R.string.studio_aip_parameters)
                repeat(2) {
                    clickScrolling(resources)
                    awaitHeading(resources)
                    awaitTextScrolling(slots)
                    click(backLabel)
                    awaitHeading(model)
                    clickScrolling(technical)
                    awaitHeading(technical)
                    awaitTextScrolling(parameters)
                    awaitTextScrolling(context.getString(R.string.studio_aip_bundle_integrity))
                    click(backLabel)
                    awaitHeading(model)
                }
                clickScrolling(context.getString(R.string.intelligence_privacy))
                awaitHeading(context.getString(R.string.intelligence_privacy))
                awaitTextScrolling(context.getString(R.string.intelligence_online))
                assertFalse(AppSettings.intelligenceEnabled.value)
                click(backLabel)
                awaitHeading(model)
                clickScrolling(context.getString(R.string.asi_diagnostics_mode))
                instrumentation.waitForIdleSync()
                assertEquals(!oldStreamSetting, preferences.getBoolean("diagnostics_enabled", false))
                scenario.recreate()
                awaitHeading(model)
                assertEquals(!oldStreamSetting, AsiDiagnostics.state.value.enabled)
                click(context.getString(R.string.studio_refine_overview))
                awaitHeading(context.getString(R.string.studio_refine_overview))
                awaitTextScrolling(context.getString(R.string.studio_home_model_status))
                click(backLabel)
                await(closeLabel)
            }
        } finally {
            instrumentation.runOnMainSync {
                AppSettings.onboardingComplete.value = oldOnboarding
                AppSettings.shareUsageData.value = oldPresence
                AsiDiagnostics.setEnabled(oldStreamSetting)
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
        val oldPresence = AppSettings.shareUsageData.value
        instrumentation.runOnMainSync {
            AppSettings.onboardingComplete.value = true
            AppSettings.shareUsageData.value = false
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
                AppSettings.shareUsageData.value = oldPresence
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
        assertEquals(AndroidFusionCore.ARCHIVE_BYTES, audit.installedBytes)
        assertEquals(AndroidFusionCore.SHA256, audit.sha256)
        runBlocking { ApprovedRankingStore.refresh(context) }
        assertTrue(ApprovedRankingStore.verifiedInstallation.value)
        val installedRanker = ApprovedRankingStore.file(context)
        assertTrue(installedRanker.isFile)
        assertEquals(AndroidFusionCore.ranker(), installedRanker)
        val hash = MessageDigest.getInstance("SHA-256").digest(installedRanker.readBytes())
        assertEquals(BalancedMusicRanker.SHA256, hash.joinToString("") { "%02x".format(it.toInt() and 255) })
        assertTrue(AndroidFusionCore.encoder()?.isFile == true)
        assertEquals(setOf("AurelisIntelligence.aip", "manifest.json"),
            context.assets.list("aurelis_models").orEmpty().toSet())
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

    // Use the destination's own scroll viewport, not an arbitrary nested
    // slider, the bottom navigation, or the underlying main application.
    private fun searchStudioContent(
        label: String, kind: String, match: (AccessibilityNodeInfo?) -> Boolean,
    ) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 35_000L
        // Wait for the new destination to expose its actual content before scrolling.
        while (SystemClock.uptimeMillis() < deadline) {
            val viewport = findStudioScrollNode(automation.rootInActiveWindow)
            if (viewport != null) {
                if (match(viewport)) return
                break
            }
            SystemClock.sleep(100)
        }
        // First rewind to the top, then scan in reading order. Stop at the
        // real boundary instead of exhausting the timeout on no-op swipes.
        for (forward in listOf(false, true)) {
            var unchanged = 0
            for (step in 0 until 24) {
                if (SystemClock.uptimeMillis() >= deadline) break
                val viewport = findStudioScrollNode(automation.rootInActiveWindow)
                if (viewport == null) {
                    SystemClock.sleep(100)
                    continue
                }
                if (match(viewport)) return
                val before = visibleLabels(viewport)
                if (!scrollStudioContent(automation, viewport, forward, preferGesture = step % 2 == 1)) break
                SystemClock.sleep(400)
                val after = findStudioScrollNode(automation.rootInActiveWindow)
                if (match(after)) return
                unchanged = if (before == visibleLabels(after)) unchanged + 1 else 0
                if (unchanged >= 3) break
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
        automation: UiAutomation, viewport: AccessibilityNodeInfo, forward: Boolean, preferGesture: Boolean,
    ): Boolean {
        val action = if (forward) AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD
            else AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD
        if (!preferGesture && viewport.actionList.contains(action) && viewport.performAction(action.id)) return true
        val bounds = Rect().also(viewport::getBoundsInScreen)
        if (bounds.height() < 60 || bounds.width() < 40) return false
        // Keep gestures above the glass footer and away from horizontal sliders.
        val lower = bounds.top + (bounds.height() * 0.65).toInt()
        val upper = bounds.top + (bounds.height() * 0.18).toInt()
        val x = bounds.left + (bounds.width() * 0.12).toInt()
        val from = if (forward) lower else upper
        val to = if (forward) upper else lower
        val gesture = automation.executeShellCommand("input swipe $x $from $x $to 250")
        ParcelFileDescriptor.AutoCloseInputStream(gesture).use { it.readBytes() }
        return true
    }

    private fun findStudioScrollNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null || !node.isVisibleToUser) return null
        if (node.viewIdResourceName == "aurelis_studio_scroll") return node
        for (i in 0 until node.childCount) {
            findStudioScrollNode(node.getChild(i))?.let { return it }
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
        // Compose accessibility may merge several text descendants into a single node.
        return node.text?.toString()?.lineSequence()?.any { it == label } == true || node.contentDescription?.toString() == label ||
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
