// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis

import android.app.UiAutomation
import android.content.res.Configuration
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.graphics.Rect
import android.view.MotionEvent
import android.view.InputDevice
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
                    navigate(avatarLabel) { findClickable(it, closeLabel) != null }
                    navigate(closeLabel) { findClickable(it, avatarLabel) != null }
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
                navigate(avatarLabel) { findClickable(it, closeLabel) != null }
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
                    // StudioMemoryExplorer is hosted by the Settings/Preferences
                    // page, not by the Profile (TASTES) destination.
                    click(settings)
                    awaitHeading(settings)
                    clickScrolling(reviewTastes)
                    awaitText(reviewTastes)
                    click(closeLabel)
                    awaitHeading(settings)
                } finally {
                    try {
                        assertTrue(automation.setRotation(UiAutomation.ROTATION_FREEZE_0))
                        awaitOrientation(scenario, Configuration.ORIENTATION_PORTRAIT)
                    } finally {
                        automation.setRotation(UiAutomation.ROTATION_UNFREEZE)
                    }
                }
                awaitHeading(settings)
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

                    awaitSwitchValue(context.getString(R.string.studio_panel_continue), true) { AppSettings.autoplay.value }
                }
                roundTrip(R.string.studio_panel_queue_tastes) { AppSettings.intelligenceAutoplay.value }
                roundTrip(R.string.studio_panel_mix) { AppSettings.smartFadeEnabled.value }
                if (AppSettings.autoplay.value != oldAutoplay) {
                    clickScrolling(context.getString(R.string.studio_panel_continue))

                    awaitSwitchValue(context.getString(R.string.studio_panel_continue), oldAutoplay) { AppSettings.autoplay.value }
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
                navigate(libraryLabel) { findTagged(it, "aurelis_library_list") != null }
                searchContent("aurelis_library_list", localMusicLabel, "heading") { root ->
                    hasHeading(root, localMusicLabel)
                }
                val root = instrumentation.uiAutomation.rootInActiveWindow
                assertFalse("Library must not contain a second search field", findEditable(root) != null)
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

    private fun findTagged(node: AccessibilityNodeInfo?, tag: String): AccessibilityNodeInfo? {
        if (node == null || !node.isVisibleToUser) return null
        val id = node.viewIdResourceName
        if (node.contentDescription?.toString() == tag || id == tag || id?.endsWith("/$tag") == true) return node
        for (index in 0 until node.childCount) {
            findTagged(node.getChild(index), tag)?.let { return it }
        }
        return null
    }

    private fun findTextNode(node: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
        if (node == null || !node.isVisibleToUser || node.isEditable) return null
        if (node.text?.toString() == label || node.contentDescription?.toString() == label) return node
        for (index in 0 until node.childCount) {
            findTextNode(node.getChild(index), label)?.let { return it }
        }
        return null
    }

    private fun findScrollContainer(node: AccessibilityNodeInfo?, action: Int): AccessibilityNodeInfo? {
        if (node == null || !node.isVisibleToUser) return null
        if (node.actionList.any { it.id == action }) return node
        for (index in 0 until node.childCount) {
            findScrollContainer(node.getChild(index), action)?.let { return it }
        }
        return null
    }

    private fun touch(node: AccessibilityNodeInfo): Boolean {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.isEmpty) return false
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val down = SystemClock.uptimeMillis()
        fun inject(action: Int): Boolean {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                bounds.exactCenterX(), bounds.exactCenterY(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            return try { automation.injectInputEvent(event, true) } finally { event.recycle() }
        }
        return inject(MotionEvent.ACTION_DOWN) && inject(MotionEvent.ACTION_UP)
    }

    // Compose's verticalScroll does not expose reliable accessibility scroll
    // actions on every emulator/API combination. Fall back to a real swipe on
    // the tagged content viewport so off-screen controls remain testable.
    private fun swipeScroll(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.width() < 40 || bounds.height() < 120) return false
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val x = bounds.exactCenterX()
        val fromY = bounds.top + bounds.height() * 0.82f
        val toY = bounds.top + bounds.height() * 0.28f
        val downTime = SystemClock.uptimeMillis()
        fun inject(action: Int, y: Float): Boolean {
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            return try { automation.injectInputEvent(event, true) } finally { event.recycle() }
        }
        if (!inject(MotionEvent.ACTION_DOWN, fromY)) return false
        SystemClock.sleep(60L)
        val steps = 6
        for (step in 1..steps) {
            val y = fromY + (toY - fromY) * step / steps
            if (!inject(MotionEvent.ACTION_MOVE, y)) {
                inject(MotionEvent.ACTION_UP, y)
                return false
            }
            SystemClock.sleep(25L)
        }
        return inject(MotionEvent.ACTION_UP, toY)
    }

    /** Retry only until the actual destination is visible, not until an action reports success. */
    private fun navigate(label: String, arrived: (AccessibilityNodeInfo?) -> Boolean) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 20_000L
        var lastTap = 0L
        do {
            val root = automation.rootInActiveWindow
            if (arrived(root)) return
            val later = findClickable(root, laterLabel)
            if (later != null) later.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            else if (SystemClock.uptimeMillis() - lastTap >= 1_200L) {
                findClickable(root, label)?.let { node ->
                    if (!touch(node)) node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    lastTap = SystemClock.uptimeMillis()
                }
            }
            SystemClock.sleep(150L)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("Navigation from '$label' did not reach the destination. Screen: ${screenLabels(automation.rootInActiveWindow)}")
    }

    private fun screenLabels(node: AccessibilityNodeInfo?): List<String> {
        if (node == null || !node.isVisibleToUser) return emptyList()
        return (listOfNotNull(node.text?.toString(), node.contentDescription?.toString(), node.viewIdResourceName) +
            (0 until node.childCount).flatMap { screenLabels(node.getChild(it)) }).distinct().take(80)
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

        SystemClock.sleep(350)
        val directory = automation.executeShellCommand("mkdir -p /data/local/tmp/aurelis-studio")
        ParcelFileDescriptor.AutoCloseInputStream(directory).use { it.readBytes() }
        val command = automation.executeShellCommand("screencap -p /data/local/tmp/aurelis-studio/$name.png")
        ParcelFileDescriptor.AutoCloseInputStream(command).use { it.readBytes() }
    }

    private fun clickScrolling(label: String) {
        searchStudioContent(label, "clickable control") { root ->
            val target = findClickable(root, label) ?: findTextNode(root, label)
            target != null && (target.performAction(AccessibilityNodeInfo.ACTION_CLICK) || touch(target))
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

    // Use the actual accessibility scroll action on the intended container.
    // Global Compose/Espresso idleness is not a prerequisite: animated glass
    // and live resource telemetry may keep the recomposer active.
    private fun searchStudioContent(
        label: String, kind: String, match: (AccessibilityNodeInfo?) -> Boolean,
    ) = searchContent("aurelis_studio_scroll", label, kind, match)

    private fun searchContent(
        tag: String, label: String, kind: String, match: (AccessibilityNodeInfo?) -> Boolean,
    ) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 25_000L
        var forward = false
        do {
            val root = automation.rootInActiveWindow
            val container = findTagged(root, tag)
            if (container != null) {
                if (match(container)) return
                val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                val scroller = findScrollContainer(container, action)
                val movedByAccessibility = scroller?.performAction(action) == true
                // Always supplement the semantic action with a viewport swipe:
                // some Compose versions report the action as handled without
                // moving the scroll position.
                val movedByGesture = swipeScroll(container)
                if (!movedByAccessibility && !movedByGesture) {
                    if (!forward) forward = true
                    else {
                        // Recheck at the end after the final layout; never treat reaching
                        // the end as a successful assertion.
                        SystemClock.sleep(350L)
                        val end = findTagged(automation.rootInActiveWindow, tag)
                        if (match(end)) return
                        forward = false
                    }
                }
            }
            SystemClock.sleep(300L)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("No visible $kind labelled '$label' in '$tag'. Screen: ${screenLabels(automation.rootInActiveWindow)}")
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
                    (!click || target.performAction(AccessibilityNodeInfo.ACTION_CLICK) || touch(target))
                ) return
                if (click) {
                    val renderedLabel = findTextNode(root, label)
                    if (renderedLabel != null && touch(renderedLabel)) return
                }
            }
            SystemClock.sleep(150)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("No visible, clickable control labelled '$label'. Screen: ${screenLabels(automation.rootInActiveWindow)}")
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
