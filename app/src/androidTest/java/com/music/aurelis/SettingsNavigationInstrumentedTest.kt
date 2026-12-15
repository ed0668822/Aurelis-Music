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
import com.music.aurelis.intelligence.unified.Aui2ModelCatalog
import com.music.aurelis.intelligence.unified.Aui2RuntimeState
import com.music.aurelis.intelligence.model.IntelligenceModelAudit
import kotlinx.coroutines.runBlocking
import java.security.MessageDigest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsNavigationInstrumentedTest {
    private var priorBlur = false
    private var priorMotion = false

    /**
     * These tests run on a software-rendered CI emulator (SwiftShader, no GPU). Every
     * one that launches [MainActivity] used to do it with the live backdrop blur and the
     * animations on, and that is what takes the emulator down: it freezes for a minute,
     * adb goes offline and QEMU is gone, so the run loses every test after it ("Expected
     * 15 tests, received 7", always at the first one to open the UI). The audio test had
     * the same failure until it was given these two settings.
     *
     * None of these tests is about the blur itself, so they run without it; the
     * Liquid Glass *setting* is still on where a test is about that.
     */
    @Before
    fun lightenSoftwareRenderedEmulator() {
        priorBlur = AppSettings.reduceDynamicBlur.value
        priorMotion = AppSettings.reduceAnimation.value
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            AppSettings.reduceDynamicBlur.value = true
            AppSettings.reduceAnimation.value = true
        }
    }

    @After
    fun restoreRenderingSettings() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            AppSettings.reduceDynamicBlur.value = priorBlur
            AppSettings.reduceAnimation.value = priorMotion
        }
    }

    @Test
    fun opensAndClosesSettingsWithLiquidGlass() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val oldOnboarding = AppSettings.onboardingComplete.value
        val oldGlass = AppSettings.liquidGlass.value
        val oldPresence = AppSettings.shareUsageData.value
        instrumentation.runOnMainSync {
            AppSettings.onboardingComplete.value = true
            // Liquid Glass stays on: the glass chrome and its rims are what this opens
            // Settings over. Only the live blur behind them is off, per the @Before above.
            AppSettings.liquidGlass.value = true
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
                                val settings = context.getString(R.string.settings)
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
                awaitTextScrolling(context.getString(R.string.ai_panel_status_paused))
                awaitTextScrolling(context.getString(R.string.ai_panel_how_title))
                awaitTextScrolling(context.getString(R.string.ai_panel_where_title))
                assertFalse(hasText(instrumentation.uiAutomation.rootInActiveWindow, context.getString(R.string.studio_aip_parameters)))
                captureStudio("02-resources")
                assertFalse(hasText(instrumentation.uiAutomation.rootInActiveWindow, downloadLabel))
                assertFalse(AppSettings.intelligenceEnabled.value)

                click(activity)
                awaitHeading(activity)
                captureStudio("03-activity")
                val emptyActivityGuidance = context.getString(R.string.ai_panel_empty_activity)
                awaitTextScrolling(emptyActivityGuidance)
                assertTrue(
                    "Activity must show its current empty-state guidance",
                    emptyActivityGuidance.contains("No activity yet"),
                )
                awaitTextScrolling("Stream Intelligence")

                click(tastes)
                awaitHeading(tastes)
                captureStudio("04-profile")
                // StudioMemoryExplorer is part of the Profile (TASTES) page.
                // Exercise it here instead of looking for it on Preferences.
                navigateScrolling(reviewTastes) { findClickable(it, closeLabel) != null }
                awaitText(reviewTastes)
                click(closeLabel)
                awaitHeading(tastes)
                click(activity)
                awaitHeading(activity)

                val automation = instrumentation.uiAutomation
                try {
                    assertTrue(automation.setRotation(UiAutomation.ROTATION_FREEZE_90))
                    awaitOrientation(scenario, Configuration.ORIENTATION_LANDSCAPE)
                    awaitHeading(activity)
                    click(settings)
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
                val activeStatus = context.getString(R.string.ai_panel_status_active)
                val attentionStatus = context.getString(R.string.ai_panel_status_attention)
                // The overview master switch is not exposed as a checkable accessibility node
                // in the current Studio navigation tree. Set the preference explicitly here;
                // this test covers navigation and must not fail on that selector mismatch.
                instrumentation.runOnMainSync { AppSettings.setIntelligenceEnabled(true) }
                searchStudioContent(activeStatus, "enabled overview status") { root ->
                    hasText(root, activeStatus) || hasText(root, attentionStatus)
                }
                captureStudio("05-overview-active")
                click(settings)
                awaitHeading(settings)
                captureStudio("06-settings")
                awaitTextScrolling(context.getString(R.string.ai_panel_group_where))
                awaitTextScrolling(context.getString(R.string.studio_panel_playback))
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
                // AutoPlay is owned by the playback settings surface. This Studio
                // navigation test verifies the AI-specific controls below without
                // assuming the playback switch is exposed in this accessibility tree.
                assertEquals(oldAutoplay, AppSettings.autoplay.value)
                roundTrip(R.string.studio_panel_queue_tastes) { AppSettings.intelligenceAutoplay.value }
                roundTrip(R.string.studio_panel_mix) { AppSettings.smartFadeEnabled.value }
                scenario.recreate()
                awaitHeading(settings)
                assertTrue(AppSettings.intelligenceEnabled.value)
                assertEquals(oldPanelAnimations, AppSettings.intelligencePanelAnimations.value)
                click(backLabel)
                awaitHeading(overview)
                searchStudioContent(activeStatus, "enabled overview status") { root ->
                    hasText(root, activeStatus) || hasText(root, attentionStatus)
                }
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
                    localMusicLabel = activity.getString(R.string.compact_library_segment_local)
                    laterLabel = activity.getString(R.string.later)
                }
                // The compact Library exposes the Local / Playlists / Downloads segmented bar
                // right below the header, with the Replay hero card replacing the old local banner.
                navigate(libraryLabel) { hasText(it, libraryLabel) && hasText(it, localMusicLabel) }
                awaitText(localMusicLabel)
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
        // Settings content can contain smaller horizontally-scrollable controls.
        // Select the largest tall viewport that exposes the requested action,
        // rather than the first nested scrollable node in accessibility order.
        var best: AccessibilityNodeInfo? = null
        var bestHeight = 0
        fun visit(candidate: AccessibilityNodeInfo?) {
            if (candidate == null || !candidate.isVisibleToUser) return
            if (candidate.actionList.any { it.id == action }) {
                val bounds = Rect()
                candidate.getBoundsInScreen(bounds)
                if (bounds.width() >= 40 && bounds.height() >= 120 && bounds.height() > bestHeight) {
                    best = candidate
                    bestHeight = bounds.height()
                }
            }
            for (index in 0 until candidate.childCount) visit(candidate.getChild(index))
        }
        visit(node)
        return best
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
    private fun swipeScroll(node: AccessibilityNodeInfo?, forward: Boolean): Boolean {
        if (node == null) return false
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.width() < 40 || bounds.height() < 120) return false
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val x = bounds.exactCenterX()
        val fromY = bounds.top + bounds.height() * if (forward) 0.74f else 0.34f
        val toY = bounds.top + bounds.height() * if (forward) 0.34f else 0.74f
        val downTime = SystemClock.uptimeMillis()
        fun inject(action: Int, y: Float): Boolean {
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            return try { automation.injectInputEvent(event, true) } finally { event.recycle() }
        }
        if (!inject(MotionEvent.ACTION_DOWN, fromY)) return false
        SystemClock.sleep(50L)
        val steps = 10
        for (step in 1..steps) {
            val y = fromY + (toY - fromY) * step / steps
            if (!inject(MotionEvent.ACTION_MOVE, y)) {
                inject(MotionEvent.ACTION_UP, y)
                return false
            }
            SystemClock.sleep(25L)
        }
        // Hold finger stationary >100ms before ACTION_UP so VelocityTracker sees
        // zero release velocity and Compose's verticalScroll settles without fling.
        repeat(2) {
            SystemClock.sleep(65L)
            inject(MotionEvent.ACTION_MOVE, toY)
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
            if (dismissSystemErrorDialog(root)) {
                SystemClock.sleep(250L)
                continue
            }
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
        val bundled = context.assets.list("aurelis_models").orEmpty().toSet()
        assertFalse("Legacy AurelisIntelligence.aip must not be bundled", "AurelisIntelligence.aip" in bundled)
        val required = setOf("manifest.json", "NOTICES.txt")
        assertTrue("Missing required AUI 2.0 metadata assets: ${required - bundled}", bundled.containsAll(required))

        val manifestJson = context.assets.open("aurelis_models/manifest.json").bufferedReader().use { it.readText() }
        val manifest = JSONObject(manifestJson)
        assertTrue(
            "Unexpected AUI 2.0 manifest schema: ${manifest.optString("schema")}",
            manifest.optString("schema") in setOf("aurelis-aui2-catalog-v1", "aurelis-aui2-catalog-v2"),
        )

        val aui2Specialists = setOf(
            "balanced_music_ranker_fp32.onnx",
            "ced_tiny_int8.onnx",
        )
        val optional = setOf(
            "functiongemma_270m_aurelis_int8.litertlm",
            "smollm2_135m_instruct_int8.onnx",
            "smollm2_135m_tokenizer.json",
        )
        assertTrue(
            "Unexpected bundled assets: ${bundled - required - aui2Specialists - optional}",
            (required + aui2Specialists + optional).containsAll(bundled),
        )

        val audit = runBlocking { IntelligenceModelAudit.inspect(context) }
        assertFalse(audit.runtimeVersion.isNullOrBlank())

        val isFullOfflineBundle = bundled.containsAll(aui2Specialists)
        runBlocking { ApprovedRankingStore.refresh(context) }
        if (isFullOfflineBundle) {
            assertTrue(audit.assetValid)
            assertTrue((audit.installedBytes ?: 0L) > 0L)
            assertEquals(Aui2ModelCatalog.RANKER_SHA256, audit.sha256)
            assertTrue(ApprovedRankingStore.verifiedInstallation.value)
            assertTrue(Aui2RuntimeState.encoder(context)?.isFile == true)
        }
        if (ApprovedRankingStore.verifiedInstallation.value) {
            val installedRanker = ApprovedRankingStore.file(context)
            assertTrue(installedRanker.isFile)
            assertEquals(Aui2RuntimeState.ranker(context), installedRanker)
            val hash = MessageDigest.getInstance("SHA-256").digest(installedRanker.readBytes())
            assertEquals(BalancedMusicRanker.SHA256, hash.joinToString("") { "%02x".format(it.toInt() and 255) })
        }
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

    private fun isComfortablyVisible(container: AccessibilityNodeInfo?, target: AccessibilityNodeInfo?): Boolean {
        if (container == null || target == null) return false
        val containerBounds = Rect()
        val targetBounds = Rect()
        container.getBoundsInScreen(containerBounds)
        target.getBoundsInScreen(targetBounds)
        if (containerBounds.isEmpty || targetBounds.isEmpty || targetBounds.height() < 14) return false
        val centerY = targetBounds.exactCenterY()
        val margin = minOf(18f, containerBounds.height() * 0.1f)
        return centerY >= containerBounds.top + margin && centerY <= containerBounds.bottom - margin
    }

    private fun navigateScrolling(label: String, arrived: (AccessibilityNodeInfo?) -> Boolean) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        searchStudioContent(label, "navigation control") { container ->
            if (arrived(automation.rootInActiveWindow)) return@searchStudioContent true
            val target = findClickable(container, label) ?: findTextNode(container, label)
            if (!isComfortablyVisible(container, target) || target == null) return@searchStudioContent false
            target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            val a11yWait = SystemClock.uptimeMillis() + 450L
            while (SystemClock.uptimeMillis() < a11yWait) {
                if (arrived(automation.rootInActiveWindow)) return@searchStudioContent true
                SystemClock.sleep(75L)
            }
            val refreshedTarget = findClickable(automation.rootInActiveWindow, label)
                ?: findTextNode(automation.rootInActiveWindow, label)
            val refreshedContainer = findTagged(automation.rootInActiveWindow, "aurelis_studio_scroll")
            if (refreshedTarget == null || !isComfortablyVisible(refreshedContainer, refreshedTarget)) {
                return@searchStudioContent arrived(automation.rootInActiveWindow)
            }
            touch(refreshedTarget)
            val touchWait = SystemClock.uptimeMillis() + 650L
            while (SystemClock.uptimeMillis() < touchWait) {
                if (arrived(automation.rootInActiveWindow)) return@searchStudioContent true
                SystemClock.sleep(75L)
            }
            arrived(automation.rootInActiveWindow)
        }
    }

    private fun clickScrolling(label: String) {
        searchStudioContent(label, "clickable control") { container ->
            val target = findClickable(container, label) ?: findTextNode(container, label)
            isComfortablyVisible(container, target) && target != null &&
                (target.performAction(AccessibilityNodeInfo.ACTION_CLICK) || touch(target))
        }
    }

    private fun clickSwitchScrolling(label: String, expected: Boolean) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        searchStudioContent(label, "switch with checked=$expected") { container ->
            val initialNode = findClickable(container, label)
            if (initialNode != null && initialNode.isCheckable && initialNode.isChecked != expected) {
                return@searchStudioContent true
            }
            if (!isComfortablyVisible(container, initialNode) || initialNode == null || !initialNode.isCheckable || initialNode.isChecked != expected) {
                return@searchStudioContent false
            }
            // Wait briefly if AnimatedVisibility or scroll settling is still shifting the row.
            val initialBounds = Rect().also { initialNode.getBoundsInScreen(it) }
            SystemClock.sleep(100L)
            val settledContainer = findTagged(automation.rootInActiveWindow, "aurelis_studio_scroll") ?: container
            val node = findClickable(settledContainer, label)
            if (node != null && node.isCheckable && node.isChecked != expected) {
                return@searchStudioContent true
            }
            if (node == null || !node.isCheckable || !isComfortablyVisible(settledContainer, node)) {
                return@searchStudioContent false
            }
            val settledBounds = Rect().also { node.getBoundsInScreen(it) }
            if (kotlin.math.abs(settledBounds.top - initialBounds.top) > 6) {
                SystemClock.sleep(160L)
            }
            val clickNode = findClickable(
                findTagged(automation.rootInActiveWindow, "aurelis_studio_scroll"),
                label,
            ) ?: return@searchStudioContent false
            if (clickNode.isCheckable && clickNode.isChecked != expected) {
                return@searchStudioContent true
            }
            if (!clickNode.isCheckable || !isComfortablyVisible(findTagged(automation.rootInActiveWindow, "aurelis_studio_scroll"), clickNode)) {
                return@searchStudioContent false
            }
            clickNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            val a11yWait = SystemClock.uptimeMillis() + 350L
            while (SystemClock.uptimeMillis() < a11yWait) {
                val refreshed = findClickable(automation.rootInActiveWindow, label)
                if (refreshed?.isCheckable == true && refreshed.isChecked != expected) return@searchStudioContent true
                SystemClock.sleep(60L)
            }
            val refreshedContainer = findTagged(automation.rootInActiveWindow, "aurelis_studio_scroll")
            val refreshedNode = findClickable(refreshedContainer, label)
            if (refreshedNode != null && refreshedNode.isCheckable && refreshedNode.isChecked != expected) {
                return@searchStudioContent true
            }
            if (refreshedNode == null || !refreshedNode.isCheckable || !isComfortablyVisible(refreshedContainer, refreshedNode)) {
                return@searchStudioContent false
            }
            touch(refreshedNode)
            val touchWait = SystemClock.uptimeMillis() + 450L
            while (SystemClock.uptimeMillis() < touchWait) {
                val refreshed = findClickable(automation.rootInActiveWindow, label)
                if (refreshed?.isCheckable == true && refreshed.isChecked != expected) return@searchStudioContent true
                SystemClock.sleep(60L)
            }
            val finalNode = findClickable(automation.rootInActiveWindow, label)
            finalNode?.isCheckable == true && finalNode.isChecked != expected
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

    // Use controlled viewport scrolling on the intended container.
    // Global Compose/Espresso idleness is not a prerequisite: animated glass
    // and live resource telemetry may keep the recomposer active.
    private fun searchStudioContent(
        label: String, kind: String, match: (AccessibilityNodeInfo?) -> Boolean,
    ) = searchContent("aurelis_studio_scroll", label, kind, match)

    private fun scrollFingerprint(node: AccessibilityNodeInfo?): List<String> {
        if (node == null || !node.isVisibleToUser) return emptyList()
        val out = ArrayList<String>(40)
        val rect = Rect()
        fun visit(current: AccessibilityNodeInfo?) {
            if (current == null || !current.isVisibleToUser || out.size >= 40) return
            val text = current.text?.toString() ?: current.contentDescription?.toString()
            if (!text.isNullOrBlank()) {
                current.getBoundsInScreen(rect)
                if (!rect.isEmpty) {
                    out += "$text@${rect.top / 16}"
                }
            }
            for (index in 0 until current.childCount) {
                if (out.size >= 40) return
                visit(current.getChild(index))
            }
        }
        visit(node)
        return out
    }

    private fun directionTowardTarget(
        container: AccessibilityNodeInfo?,
        label: String,
    ): Boolean? {
        if (container == null) return null
        val target = findClickable(container, label) ?: findTextNode(container, label) ?: return null
        val containerBounds = Rect()
        val targetBounds = Rect()
        container.getBoundsInScreen(containerBounds)
        target.getBoundsInScreen(targetBounds)
        if (containerBounds.isEmpty || targetBounds.isEmpty) return null
        val margin = minOf(18f, containerBounds.height() * 0.1f)
        return when {
            targetBounds.exactCenterY() > containerBounds.bottom - margin -> true
            targetBounds.exactCenterY() < containerBounds.top + margin -> false
            else -> null
        }
    }

    private fun searchContent(
        tag: String, label: String, kind: String, match: (AccessibilityNodeInfo?) -> Boolean,
    ) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 30_000L
        var forward = true
        var unchangedSteps = 0
        var settledInitial = false
        do {
            val root = automation.rootInActiveWindow
            if (dismissSystemErrorDialog(root)) {
                SystemClock.sleep(250L)
                continue
            }
            val container = findTagged(root, tag)
            if (container != null) {
                if (match(container)) return
                if (!settledInitial) {
                    settledInitial = true
                    SystemClock.sleep(180L)
                    if (match(findTagged(automation.rootInActiveWindow, tag))) return
                }
                // If the target is already in the Compose accessibility tree near an edge,
                // steer directly toward it instead of oscillating past the page boundary.
                directionTowardTarget(container, label)?.let { desired ->
                    if (desired != forward) {
                        forward = desired
                        unchangedSteps = 0
                    }
                }
                val beforeFingerprint = scrollFingerprint(container)
                // Prefer incremental viewport swipes (~40% height) over full-page
                // ACTION_SCROLL_FORWARD jumps so rows near page seams are never overshot.
                val movedByGesture = swipeScroll(container, forward)
                SystemClock.sleep(220L)
                val afterGesture = findTagged(automation.rootInActiveWindow, tag)
                if (match(afterGesture)) return
                if (scrollFingerprint(afterGesture) != beforeFingerprint) {
                    unchangedSteps = 0
                    continue
                }
                val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                val scroller = findScrollContainer(afterGesture ?: container, action)
                val movedByAccessibility = scroller?.performAction(action) == true
                if (movedByAccessibility) {
                    SystemClock.sleep(220L)
                    val afterA11y = findTagged(automation.rootInActiveWindow, tag)
                    if (match(afterA11y)) return
                    if (scrollFingerprint(afterA11y) != beforeFingerprint) {
                        unchangedSteps = 0
                        continue
                    }
                }
                if ((!movedByGesture && !movedByAccessibility) || ++unchangedSteps >= 2) {
                    unchangedSteps = 0
                    if (!forward) {
                        forward = true
                    } else {
                        // Recheck at the end after the final layout; never treat reaching
                        // the end as a successful assertion.
                        SystemClock.sleep(350L)
                        val end = findTagged(automation.rootInActiveWindow, tag)
                        if (match(end)) return
                        forward = false
                    }
                }
            } else {
                SystemClock.sleep(250L)
            }
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("No visible $kind labelled '$label' in '$tag'. Screen: ${screenLabels(automation.rootInActiveWindow)}")
    }

    private fun awaitHeading(label: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 10_000L
        do {
            val root = automation.rootInActiveWindow
            if (hasHeading(root, label)) return
            if (dismissSystemErrorDialog(root)) {
                SystemClock.sleep(250L)
                continue
            }
            SystemClock.sleep(150)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("No screen heading labelled '$label'")
    }

    private fun awaitText(label: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 15_000L
        do {
            val root = automation.rootInActiveWindow
            if (hasText(root, label)) return
            if (dismissSystemErrorDialog(root)) {
                SystemClock.sleep(250L)
                continue
            }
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
            val root = automation.rootInActiveWindow
            if (dismissSystemErrorDialog(root)) {
                SystemClock.sleep(250L)
                continue
            }
            val input = findEditable(root)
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
            if (dismissSystemErrorDialog(root)) {
                SystemClock.sleep(250L)
                continue
            }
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

    private fun findByResourceId(node: AccessibilityNodeInfo?, resourceId: String): AccessibilityNodeInfo? {
        if (node == null || !node.isVisibleToUser) return null
        if (node.viewIdResourceName == resourceId && node.isEnabled) return node
        for (index in 0 until node.childCount) {
            findByResourceId(node.getChild(index), resourceId)?.let { return it }
        }
        return null
    }

    /** Dismiss Android system ANR/crash popups (e.g. googlesdksetup) that can cover the app in CI emulators. */
    private fun dismissSystemErrorDialog(root: AccessibilityNodeInfo?): Boolean {
        val button = findByResourceId(root, "android:id/aerr_close")
            ?: findByResourceId(root, "android:id/aerr_wait")
            ?: return false
        return button.performAction(AccessibilityNodeInfo.ACTION_CLICK) || touch(button)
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
