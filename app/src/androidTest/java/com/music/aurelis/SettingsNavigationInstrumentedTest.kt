// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis

import android.app.UiAutomation
import android.content.res.Configuration
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasClickAction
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
import kotlinx.coroutines.runBlocking
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsNavigationInstrumentedTest {
    @get:Rule
    val compose = createEmptyComposeRule()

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
        val oldIntelligence = AppSettings.intelligenceEnabled.value
        val oldHome = AppSettings.intelligenceHome.value
        val oldLibrary = AppSettings.intelligenceLibrary.value
        val oldOnline = AppSettings.intelligenceOnlineDiscovery.value
        val oldAutoplay = AppSettings.autoplay.value
        val oldQueueTastes = AppSettings.intelligenceAutoplay.value
        val oldMixing = AppSettings.smartFadeEnabled.value
        val oldPanelAnimations = AppSettings.intelligencePanelAnimations.value
        instrumentation.runOnMainSync {
            AppSettings.onboardingComplete.value = true
            AppSettings.shareUsageData.value = false
            AppSettings.setIntelligenceEnabled(false)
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
                val context = instrumentation.targetContext
                val overview = context.getString(R.string.studio_refine_overview)
                val activity = context.getString(R.string.activity)
                val tastes = context.getString(R.string.studio_panel_tastes)
                val reviewTastes = context.getString(R.string.studio_panel_review_tastes)
                val upcoming = context.getString(R.string.studio_panel_upcoming)
                val mixes = context.getString(R.string.studio_panel_mixes)
                val settings = context.getString(R.string.settings)
                val personalization = context.getString(R.string.intelligence_personalization)

                // Settings search opens the matching screen and preserves the query on Back.
                enterSearch(upcoming)
                click(upcoming)
                awaitHeading(upcoming)
                click(backLabel)
                await(upcoming)
                enterSearch(modelLabel)
                click(modelLabel)
                awaitHeading(overview)
                captureStudio("01-overview-paused")
                awaitTextScrolling(context.getString(R.string.studio_panel_paused))
                awaitTextScrolling("Fusion Core 2.0")
                awaitTextScrolling("Stream Intelligence")
                assertFalse(hasText(instrumentation.uiAutomation.rootInActiveWindow, context.getString(R.string.studio_aip_parameters)))
                captureStudio("02-resources")
                assertFalse(hasText(instrumentation.uiAutomation.rootInActiveWindow, downloadLabel))
                assertFalse(AppSettings.intelligenceEnabled.value)

                click(activity)
                awaitHeading(activity)
                captureStudio("03-activity")
                clickScrolling(context.getString(R.string.studio_panel_view_upcoming))
                awaitHeading(upcoming)
                awaitTextScrolling(context.getString(R.string.studio_panel_no_upcoming))
                click(backLabel)
                awaitHeading(activity)
                clickScrolling(context.getString(R.string.studio_panel_view_mixes))
                awaitHeading(mixes)
                awaitTextScrolling(context.getString(R.string.studio_panel_no_mixes))
                click(backLabel)
                awaitHeading(activity)
                awaitTextScrolling(context.getString(R.string.studio_panel_view_upcoming))
                assertFalse(hasHeading(instrumentation.uiAutomation.rootInActiveWindow, mixes))

                click(tastes)
                awaitHeading(tastes)
                captureStudio("04-profile")
                click(activity)
                awaitHeading(activity)

                val automation = instrumentation.uiAutomation
                try {
                    assertTrue(automation.setRotation(UiAutomation.ROTATION_FREEZE_90))
                    awaitOrientation(scenario, Configuration.ORIENTATION_LANDSCAPE)
                    awaitHeading(activity)
                    click(tastes)
                    awaitHeading(tastes)
                    clickScrolling(reviewTastes)
                    awaitText(reviewTastes)
                    click(closeLabel)
                    awaitHeading(tastes)
                } finally {
                    try {
                        assertTrue(automation.setRotation(UiAutomation.ROTATION_FREEZE_0))
                        awaitOrientation(scenario, Configuration.ORIENTATION_PORTRAIT)
                    } finally {
                        automation.setRotation(UiAutomation.ROTATION_UNFREEZE)
                    }
                }
                awaitHeading(tastes)
                click(overview)
                awaitHeading(overview)
                clickSwitchScrolling(personalization, false)
                awaitSwitchValue(personalization, true) { AppSettings.intelligenceEnabled.value }
                captureStudio("05-overview-active")
                click(settings)
                awaitHeading(settings)
                captureStudio("06-settings")
                awaitTextScrolling(context.getString(R.string.studio_v2_personalization))
                awaitTextScrolling(context.getString(R.string.studio_v2_privacy))
                awaitTextScrolling(context.getString(R.string.studio_v2_your_data))
                assertTrue(AppSettings.intelligenceEnabled.value)

                // Exercise actual Settings rows, not just their presence or labels.
                fun roundTrip(label: Int, current: () -> Boolean) {
                    val before = current()
                    clickSwitchScrolling(context.getString(label), before)
                    awaitSwitchValue(context.getString(label), !before, current)
                    clickSwitchScrolling(context.getString(label), !before)
                    awaitSwitchValue(context.getString(label), before, current)
                }
                roundTrip(R.string.studio_panel_home) { AppSettings.intelligenceHome.value }
                roundTrip(R.string.studio_panel_library) { AppSettings.intelligenceLibrary.value }
                roundTrip(R.string.studio_panel_online) { AppSettings.intelligenceOnlineDiscovery.value }
                roundTrip(R.string.studio_panel_continue) { AppSettings.autoplay.value }
                if (!AppSettings.autoplay.value) {
                    clickScrolling(context.getString(R.string.studio_panel_continue))
                    instrumentation.waitForIdleSync()
                    assertTrue(AppSettings.autoplay.value)
                }
                roundTrip(R.string.studio_panel_queue_tastes) { AppSettings.intelligenceAutoplay.value }
                roundTrip(R.string.studio_panel_mix) { AppSettings.smartFadeEnabled.value }
                if (AppSettings.autoplay.value != oldAutoplay) {
                    clickScrolling(context.getString(R.string.studio_panel_continue))
                    instrumentation.waitForIdleSync()
                    assertEquals(oldAutoplay, AppSettings.autoplay.value)
                }
                scenario.recreate()
                awaitHeading(settings)
                assertTrue(AppSettings.intelligenceEnabled.value)
                assertEquals(oldPanelAnimations, AppSettings.intelligencePanelAnimations.value)
                click(backLabel)
                awaitHeading(overview)
                awaitTextScrolling(context.getString(R.string.studio_panel_active))
                click(backLabel)
                await(closeLabel)
                enterSearch("ASI")
                val technical = context.getString(R.string.studio_model_technical)
                click(technical)
                awaitHeading(technical)
                awaitTextScrolling(context.getString(R.string.studio_aip_parameters))
                click(backLabel)
                await(technical)
            }
        } finally {
            instrumentation.runOnMainSync {
                AppSettings.onboardingComplete.value = oldOnboarding
                AppSettings.shareUsageData.value = oldPresence
                AppSettings.setIntelligenceHome(oldHome)
                AppSettings.setIntelligenceLibrary(oldLibrary)
                AppSettings.setIntelligenceOnlineDiscovery(oldOnline)
                AppSettings.setAutoplay(oldAutoplay)
                AppSettings.setIntelligenceAutoplay(oldQueueTastes)
                AppSettings.setSmartFadeEnabled(oldMixing)
                AppSettings.setIntelligencePanelAnimations(oldPanelAnimations)
                AppSettings.setIntelligenceEnabled(oldIntelligence)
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
                val list = compose.onNode(hasTestTag("aurelis_library_list"))
                compose.waitUntil(timeoutMillis = 15_000) {
                    compose.onAllNodes(hasTestTag("aurelis_library_list"))
                        .fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
                }
                list.performScrollToNode(hasText(localMusicLabel))
                compose.onNode(hasText(localMusicLabel) and hasAnyAncestor(hasTestTag("aurelis_library_list")), useUnmergedTree = true)
                    .assertIsDisplayed()
                // Keep the real accessibility-heading and no-second-search requirements.
                val automation = instrumentation.uiAutomation
                val deadline = SystemClock.uptimeMillis() + 5_000L
                do {
                    val root = automation.rootInActiveWindow
                    if (hasHeading(root, localMusicLabel)) {
                        assertFalse(findEditable(root) != null)
                        return@use
                    }
                    SystemClock.sleep(100L)
                } while (SystemClock.uptimeMillis() < deadline)
                throw AssertionError("No '$localMusicLabel' heading inside the Library tab after scrolling its own list")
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

    // Capture the real emulator UI, not the prototype. The shell-owned directory
    // remains available to the workflow even if Gradle removes the test APK.
    private fun captureStudio(name: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        SystemClock.sleep(350)
        val directory = automation.executeShellCommand("mkdir -p /data/local/tmp/aurelis-studio")
        ParcelFileDescriptor.AutoCloseInputStream(directory).use { it.readBytes() }
        val command = automation.executeShellCommand("screencap -p /data/local/tmp/aurelis-studio/$name.png")
        ParcelFileDescriptor.AutoCloseInputStream(command).use { it.readBytes() }
    }

    private fun clickScrolling(label: String) {
        searchStudioContent(label, "clickable control") { root ->
            findClickable(root, label)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }

    private fun clickSwitchScrolling(label: String, expected: Boolean) {
        searchStudioContent(label, "switch with checked=$expected") { root ->
            val node = findClickable(root, label)
            node != null && node.isCheckable && node.isChecked == expected &&
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
    }

    private fun awaitSwitchValue(label: String, expected: Boolean, current: () -> Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val deadline = SystemClock.uptimeMillis() + 5_000L
        do {
            instrumentation.waitForIdleSync()
            val node = findClickable(instrumentation.uiAutomation.rootInActiveWindow, label)
            if (current() == expected && node?.isCheckable == true && node.isChecked == expected) return
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        assertEquals(label, expected, current())
        throw AssertionError("Switch '$label' did not expose checked=$expected")
    }

    private fun awaitTextScrolling(label: String) {
        searchStudioContent(label, "text") { root -> hasText(root, label) }
    }

    // The Studio uses a composed, non-lazy Column. Locate its real semantics
    // node even when clipped, then request BringIntoView via Compose rather
    // than depending on shell swipes or accessibility viewport bounds.
    private fun searchStudioContent(
        label: String, kind: String, match: (AccessibilityNodeInfo?) -> Boolean,
    ) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val matcher = (hasText(label) or hasContentDescription(label)) and
            hasAnyAncestor(hasTestTag("aurelis_studio_scroll"))
        val targets = compose.onAllNodes(matcher, useUnmergedTree = true)
        compose.waitUntil(timeoutMillis = 10_000) {
            targets.fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        val target = targets[0]
        target.performScrollTo()
        target.assertIsDisplayed()
        val deadline = SystemClock.uptimeMillis() + 5_000L
        do {
            if (match(automation.rootInActiveWindow)) return
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("No visible $kind labelled '$label' after Compose scroll")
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
                // For the profile and navigation buttons, Compose exposes the actual
                // click action even while the platform accessibility tree is settling.
                // Check that the node is visible and use its real click semantics.
                val buttons = compose.onAllNodes(hasContentDescription(label) and hasClickAction())
                val count = buttons.fetchSemanticsNodes(atLeastOneRootRequired = false).size
                if (count == 1) {
                    val acted = runCatching {
                        buttons[0].assertIsDisplayed()
                        if (click) buttons[0].performClick()
                    }.isSuccess
                    if (acted) return
                }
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
        // A search field can expose the exact query as clickable text before the matching result.
        if (node == null || !node.isVisibleToUser || node.isEditable) return null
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
