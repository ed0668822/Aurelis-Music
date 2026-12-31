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
import com.music.aurelis.data.settings.AppFont
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.ThemeMode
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
        val oldFont = AppSettings.appFont.value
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
                    searchLabel = activity.getString(R.string.settings_search_hint)
                    backLabel = activity.getString(R.string.back)
                }
                val context = instrumentation.targetContext
                val lockTitle = context.getString(R.string.lock_screen)
                val playerTitle = context.getString(R.string.lock_screen_player)
                val fontsTitle = context.getString(R.string.settings_fonts)
                val settingsTitle = context.getString(R.string.settings)
                repeat(3) { cycle ->
                    navigate(avatarLabel) { findClickable(it, closeLabel) != null }
                    if (cycle == 0) {
                        // Lock Screen is a first-level destination, not an Appearance
                        // preference, and it remains discoverable through Settings search.
                        await(lockTitle)
                        captureStudio("settings-01-home")
                        navigate(lockTitle) { hasHeading(it, lockTitle) && hasText(it, playerTitle) }
                        captureStudio("settings-02-lock-screen")
                        navigate(backLabel) { hasHeading(it, settingsTitle) && findClickable(it, closeLabel) != null }
                        enterSearch(lockTitle)
                        // Select the actual result row, not a text node in the
                        // editable search field which displays the identical query.
                        clickTaggedDestination("settings_search_lock_screen")
                        awaitHeading(lockTitle)
                        awaitText(playerTitle)
                        navigate(backLabel) { hasHeading(it, settingsTitle) && findClickable(it, closeLabel) != null }
                        val sourcesTitle = context.getString(R.string.source)
                        enterSearch(sourcesTitle)
                        clickTaggedDestination("settings_search_sources")
                        awaitText(context.getString(R.string.sources_order_header))
                        captureStudio("settings-sources")
                        navigate(backLabel) { hasHeading(it, settingsTitle) && findTagged(it, "settings_search_sources") != null }
                        enterSearch(fontsTitle)
                        clickTaggedDestination("settings_search_fonts")
                        awaitHeading(fontsTitle)
                        awaitText(context.getString(R.string.font_default))
                        val targetFont = if (oldFont == AppFont.DEFAULT) AppFont.LEGACY else AppFont.DEFAULT
                        val targetLabel = context.getString(
                            if (targetFont == AppFont.DEFAULT) R.string.font_default else R.string.font_legacy,
                        )
                        click(targetLabel)
                        instrumentation.waitForIdleSync()
                        assertEquals(targetFont, AppSettings.appFont.value)
                        navigate(backLabel) { hasHeading(it, settingsTitle) && findTagged(it, "settings_search_fonts") != null }
                        clickTaggedDestination("settings_search_fonts")
                        awaitHeading(fontsTitle)
                        awaitText(targetLabel)
                        assertEquals(targetFont, AppSettings.appFont.value)
                        captureStudio("settings-03-fonts")
                        navigate(backLabel) { hasHeading(it, settingsTitle) && findClickable(it, closeLabel) != null }
                        enterSearch("")
                    }
                    navigate(closeLabel) { findClickable(it, avatarLabel) != null }
                }
                await(avatarLabel)
            }
        } finally {
            instrumentation.runOnMainSync {
                AppSettings.setAppFont(oldFont)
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
                val overview = context.getString(R.string.intelligence_title)
                val upcoming = context.getString(R.string.studio_panel_upcoming)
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
                // Minimalist Anthropic-style control panel groups AutoMix, AutoPlay,
                // Engines/Models (collapsed by default), and Features in a single page.
                awaitTextScrolling(context.getString(R.string.smart_mix_title))
                awaitTextScrolling(context.getString(R.string.ai_panel_general_autoplay_title))
                awaitTextScrolling(context.getString(R.string.ai_panel_paused_note))
                awaitTextScrolling(context.getString(R.string.studio_model_technical))
                assertFalse(hasText(instrumentation.uiAutomation.rootInActiveWindow, context.getString(R.string.studio_aip_parameters)))
                captureStudio("02-resources")
                assertFalse(hasText(instrumentation.uiAutomation.rootInActiveWindow, downloadLabel))
                assertFalse(AppSettings.intelligenceEnabled.value)

                val automation = instrumentation.uiAutomation
                try {
                    assertTrue(automation.setRotation(UiAutomation.ROTATION_FREEZE_90))
                    awaitOrientation(scenario, Configuration.ORIENTATION_LANDSCAPE)
                    awaitHeading(overview)
                } finally {
                    try {
                        assertTrue(automation.setRotation(UiAutomation.ROTATION_FREEZE_0))
                        awaitOrientation(scenario, Configuration.ORIENTATION_PORTRAIT)
                    } finally {
                        automation.setRotation(UiAutomation.ROTATION_UNFREEZE)
                    }
                }
                awaitHeading(overview)
                instrumentation.runOnMainSync { AppSettings.setIntelligenceEnabled(true) }
                assertTrue(AppSettings.intelligenceEnabled.value)
                captureStudio("05-overview-active")

                // Exercise actual control panel switches, not just their presence or labels.
                fun roundTrip(label: Int, current: () -> Boolean) {
                    val before = current()
                    pageToSwitch(context.getString(label))
                    clickSwitchScrolling(context.getString(label), before)
                    awaitSwitchValue(context.getString(label), !before, current)
                    pageToSwitch(context.getString(label))
                    clickSwitchScrolling(context.getString(label), !before)
                    awaitSwitchValue(context.getString(label), before, current)
                }
                roundTrip(R.string.smart_mix_title) { AppSettings.smartFadeEnabled.value }
                assertEquals(oldAutoplay, AppSettings.autoplay.value)
                if (oldAutoplay) {
                    roundTrip(R.string.studio_panel_queue_tastes) { AppSettings.intelligenceAutoplay.value }
                }
                roundTrip(R.string.studio_panel_home) { AppSettings.intelligenceHome.value }
                roundTrip(R.string.studio_panel_library) { AppSettings.intelligenceLibrary.value }
                roundTrip(R.string.studio_panel_online) { AppSettings.intelligenceOnlineDiscovery.value }
                scenario.recreate()
                awaitHeading(overview)
                assertTrue(AppSettings.intelligenceEnabled.value)
                assertEquals(oldPanelAnimations, AppSettings.intelligencePanelAnimations.value)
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

    // Separate the existing palette coverage so each theme starts from a fresh Activity.
    // This avoids retaining three navigation graphs and their rendered surfaces in one
    // software-rendered emulator scenario. No palette or screen is dropped.
    @Test
    fun navigatesCrimsonScreensInLightPalette() =
        navigateCrimsonPalette("light", ThemeMode.LIGHT, false)

    @Test
    fun navigatesCrimsonScreensInDarkPalette() =
        navigateCrimsonPalette("dark", ThemeMode.DARK, false)

    @Test
    fun navigatesCrimsonScreensInAmoledPalette() =
        navigateCrimsonPalette("amoled", ThemeMode.DARK, true)

    private fun navigateCrimsonPalette(palette: String, mode: ThemeMode, amoled: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val oldTheme = AppSettings.themeMode.value
        val oldAmoled = AppSettings.amoledPalette.value
        val oldOnboarding = AppSettings.onboardingComplete.value
        val oldPresence = AppSettings.shareUsageData.value
        try {
            // Set the theme before creating the Activity instead of switching its
            // entire composition while a navigation/screenshot sequence is active.
            instrumentation.runOnMainSync {
                AppSettings.onboardingComplete.value = true
                AppSettings.shareUsageData.value = false
                AppSettings.setThemeMode(mode)
                AppSettings.setAmoledPalette(amoled)
            }
            android.util.Log.i("AurelisCrimsonTest", "Starting palette: $palette")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity {
                    laterLabel = it.getString(R.string.later)
                    searchLabel = it.getString(R.string.search)
                }
                val context = instrumentation.targetContext
                for ((screen, resource) in listOf(
                    "home" to R.string.home,
                    "explore" to R.string.explore,
                    "radio" to R.string.radio,
                    "library" to R.string.library,
                    "search" to R.string.search,
                )) {
                    android.util.Log.i("AurelisCrimsonTest", "Navigating $palette/$screen")
                    val label = context.getString(resource)
                    val title = if (screen == "home") "Aurelis" else label
                    navigate(label) { hasHeading(it, title) }
                    captureStudio("crimson-$palette-$screen")
                    android.util.Log.i("AurelisCrimsonTest", "Captured $palette/$screen")
                }
                enterSearch("calma")
                enterSearch("Ámbar")
                enterSearch("")
                instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_ESCAPE").let { descriptor ->
                    ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                AppSettings.setThemeMode(oldTheme)
                AppSettings.setAmoledPalette(oldAmoled)
                AppSettings.onboardingComplete.value = oldOnboarding
                AppSettings.shareUsageData.value = oldPresence
            }
        }
        android.util.Log.i("AurelisCrimsonTest", "Completed palette: $palette")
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
                lateinit var playlistsLabel: String
                scenario.onActivity { activity ->
                    libraryLabel = activity.getString(R.string.library)
                    localMusicLabel = activity.getString(R.string.compact_library_local_music)
                    playlistsLabel = activity.getString(R.string.compact_library_playlists)
                    laterLabel = activity.getString(R.string.later)
                }
                // The seventh shortcut can be outside the horizontal viewport.
                val editLabel = instrumentation.targetContext.getString(R.string.compact_library_edit)
                navigate(libraryLabel) {
                    hasText(it, libraryLabel) && hasText(it, editLabel) && findClickable(it, playlistsLabel) != null
                }
                SystemClock.sleep(400L)
                val automation = instrumentation.uiAutomation
                val window = Rect()
                val anchor = Rect()
                val initial = requireNotNull(automation.rootInActiveWindow)
                initial.getBoundsInScreen(window)
                requireNotNull(findClickable(initial, playlistsLabel)).getBoundsInScreen(anchor)
                val rtl = instrumentation.targetContext.resources.configuration.layoutDirection ==
                    android.view.View.LAYOUT_DIRECTION_RTL
                val start = window.left + window.width() * (if (rtl) 20 else 80) / 100
                val end = window.left + window.width() * (if (rtl) 80 else 20) / 100
                val y = anchor.centerY()
                for (step in 0 until 6) {
                    if (findClickable(automation.rootInActiveWindow, localMusicLabel) != null) break
                    val swipe = automation.executeShellCommand("input touchscreen swipe $start $y $end $y 650")
                    ParcelFileDescriptor.AutoCloseInputStream(swipe).use { it.readBytes() }
                    SystemClock.sleep(350L)
                }
                awaitText(localMusicLabel)
                val root = instrumentation.uiAutomation.rootInActiveWindow
                check(findClickable(root, localMusicLabel) != null) { "Local music shortcut must be actionable" }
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
    private fun swipeScroll(
        node: AccessibilityNodeInfo?,
        forward: Boolean,
        edgeLane: Boolean = false,
        fraction: Float = 0.38f,
    ): Boolean {
        if (node == null) return false
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.width() < 40 || bounds.height() < 120) return false
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        // Use a safe edge lane on retries so centered interactive cards/charts
        // cannot stall vertical drags on slow software-rendered frames.
        val x = if (edgeLane) bounds.left + bounds.width() * 0.12f else bounds.exactCenterX()
        // Center the swipe inside the viewport with generous overlap so rows near
        // the top/bottom seam (e.g. when maxScroll <= 50% viewport) are never ping-ponged past.
        val span = fraction.coerceIn(0.18f, 0.50f)
        val topY = bounds.top + bounds.height() * (0.5f - span / 2f)
        val bottomY = bounds.top + bounds.height() * (0.5f + span / 2f)
        val fromY = if (forward) bottomY else topY
        val toY = if (forward) topY else bottomY
        val downTime = SystemClock.uptimeMillis()
        val pointerProperties = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_FINGER
            },
        )
        fun inject(action: Int, y: Float): Boolean {
            val pointerCoords = arrayOf(
                MotionEvent.PointerCoords().apply {
                    this.x = x
                    this.y = y
                    pressure = 1.0f
                    size = 1.0f
                },
            )
            val event = MotionEvent.obtain(
                downTime,
                SystemClock.uptimeMillis(),
                action,
                1,
                pointerProperties,
                pointerCoords,
                0,
                0,
                1f,
                1f,
                0,
                0,
                InputDevice.SOURCE_TOUCHSCREEN,
                0,
            )
            return try { automation.injectInputEvent(event, true) } finally { event.recycle() }
        }
        if (!inject(MotionEvent.ACTION_DOWN, fromY)) return false
        SystemClock.sleep(35L)
        val steps = 12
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
            SystemClock.sleep(55L)
            inject(MotionEvent.ACTION_MOVE, toY)
        }
        return inject(MotionEvent.ACTION_UP, toY)
    }

    private fun shellSwipeScroll(
        node: AccessibilityNodeInfo?,
        forward: Boolean,
        edgeLane: Boolean = false,
        fraction: Float = 0.30f,
    ): Boolean {
        if (node == null) return false
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.width() < 40 || bounds.height() < 120) return false
        val x = (if (edgeLane) bounds.left + bounds.width() * 0.12f else bounds.exactCenterX()).toInt()
        val span = fraction.coerceIn(0.18f, 0.45f)
        val topY = (bounds.top + bounds.height() * (0.5f - span / 2f)).toInt()
        val bottomY = (bounds.top + bounds.height() * (0.5f + span / 2f)).toInt()
        val fromY = if (forward) bottomY else topY
        val toY = if (forward) topY else bottomY
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        // Slow drag duration keeps release velocity low so Compose verticalScroll
        // does not fling past rows positioned near the viewport seam.
        val command = automation.executeShellCommand(
            "input touchscreen swipe $x $fromY $x $toY 650",
        )
        ParcelFileDescriptor.AutoCloseInputStream(command).use { it.readBytes() }
        return true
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

    // Walk the panel until the row is in view. Return to the top with accessibility actions, then
    // drag in short steps: a full-page scroll action can jump over a row and leave it clipped.
    private fun pageToSwitch(label: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun container() = findTagged(automation.rootInActiveWindow, "aurelis_studio_scroll")
        fun inView() = container().let { isComfortablyVisible(it, findClickable(it, label)) }
        fun page(action: Int): Boolean {
            val moved = findScrollContainer(container(), action)?.performAction(action) == true
            if (moved) SystemClock.sleep(300L)
            return moved
        }
        if (inView()) return
        for (step in 1..12) {
            if (!page(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) break
            if (inView()) return
        }
        var stalledSteps = 0
        for (step in 1..14) {
            if (inView()) return
            val current = container() ?: break
            val before = scrollFingerprint(current)
            swipeScroll(current, forward = true, edgeLane = stalledSteps > 0, fraction = 0.30f)
            SystemClock.sleep(220L)
            if (inView()) return
            val afterInject = container()
            if (scrollFingerprint(afterInject) != before) {
                stalledSteps = 0
                continue
            }
            shellSwipeScroll(afterInject ?: current, forward = true, edgeLane = stalledSteps > 0, fraction = 0.30f)
            SystemClock.sleep(260L)
            if (inView()) return
            if (scrollFingerprint(container()) != before) {
                stalledSteps = 0
            } else if (++stalledSteps >= 2) {
                break
            }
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
        val digits = Regex("\\d+")
        fun visit(current: AccessibilityNodeInfo?) {
            if (current == null || !current.isVisibleToUser || out.size >= 40) return
            val text = current.text?.toString() ?: current.contentDescription?.toString()
            if (!text.isNullOrBlank()) {
                current.getBoundsInScreen(rect)
                if (!rect.isEmpty) {
                    // Live telemetry counters (e.g. CPU % and RAM MB in V2Resources) update every
                    // second; normalize digits so ticking stats do not masquerade as scroll motion.
                    val stableText = digits.replace(text, "#")
                    out += "$stableText@${rect.top / 16}"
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

    private fun findNodeIncludingOffscreen(node: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
        if (node == null || node.isEditable) return null
        val text = node.text?.toString()
        val description = node.contentDescription?.toString()
        if (description == label || text == label ||
            (node.isClickable && text?.lineSequence()?.firstOrNull() == label)
        ) {
            var target: AccessibilityNodeInfo? = node
            while (target != null && !target.isClickable) target = target.parent
            return target ?: node
        }
        for (index in 0 until node.childCount) {
            findNodeIncludingOffscreen(node.getChild(index), label)?.let { return it }
        }
        return null
    }

    private fun describeTargetNode(container: AccessibilityNodeInfo?, label: String): String {
        val target = findNodeIncludingOffscreen(container, label) ?: return "absent"
        val containerBounds = Rect().also { container?.getBoundsInScreen(it) }
        val targetBounds = Rect().also { target.getBoundsInScreen(it) }
        return "visible=${target.isVisibleToUser}, enabled=${target.isEnabled}, " +
            "clickable=${target.isClickable}, checkable=${target.isCheckable}, checked=${target.isChecked}, " +
            "bounds=$targetBounds, container=$containerBounds"
    }

    private fun directionTowardTarget(
        container: AccessibilityNodeInfo?,
        label: String,
    ): Boolean? {
        if (container == null) return null
        val target = findClickable(container, label)
            ?: findTextNode(container, label)
            ?: findNodeIncludingOffscreen(container, label)
            ?: return null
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
        val deadline = SystemClock.uptimeMillis() + 45_000L
        var forward = true
        var unchangedSteps = 0
        var settledInitial = false
        var triedShowOnScreen = false
        do {
            val root = automation.rootInActiveWindow
            val container = findTagged(root, tag)
            if (container != null) {
                if (match(container)) return
                if (!settledInitial) {
                    settledInitial = true
                    SystemClock.sleep(180L)
                    if (match(findTagged(automation.rootInActiveWindow, tag))) return
                }
                val beforeFingerprint = scrollFingerprint(container)
                // Compose verticalScroll keeps off-screen children in the semantics tree.
                // Ask Compose's BringIntoViewRequester to scroll directly to the target first
                // so slow software-rendered swipes cannot overshoot a mid-page switch.
                if (!triedShowOnScreen) {
                    val offscreenTarget = findNodeIncludingOffscreen(container, label)
                    if (offscreenTarget != null) {
                        triedShowOnScreen = true
                        val shown = offscreenTarget.performAction(
                            AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id,
                        )
                        if (shown) {
                            SystemClock.sleep(260L)
                            val afterShow = findTagged(automation.rootInActiveWindow, tag)
                            if (match(afterShow)) return
                            if (scrollFingerprint(afterShow) != beforeFingerprint) {
                                unchangedSteps = 0
                                continue
                            }
                        }
                    }
                }
                // If the target is already in the Compose accessibility tree near an edge,
                // steer directly toward it with a small nudge so we never overshoot to the opposite edge.
                val desiredDirection = directionTowardTarget(container, label)
                if (desiredDirection != null && desiredDirection != forward) {
                    forward = desiredDirection
                    unchangedSteps = 0
                }
                val swipeFraction = if (desiredDirection != null) 0.20f else 0.38f
                val movedByGesture = swipeScroll(
                    container,
                    forward,
                    edgeLane = unchangedSteps > 0,
                    fraction = swipeFraction,
                )
                SystemClock.sleep(220L)
                val afterGesture = findTagged(automation.rootInActiveWindow, tag)
                if (match(afterGesture)) return
                if (scrollFingerprint(afterGesture) != beforeFingerprint) {
                    unchangedSteps = 0
                    continue
                }
                val movedByShell = shellSwipeScroll(
                    afterGesture ?: container,
                    forward,
                    edgeLane = unchangedSteps > 0,
                    fraction = swipeFraction,
                )
                if (movedByShell) {
                    SystemClock.sleep(260L)
                    val afterShell = findTagged(automation.rootInActiveWindow, tag)
                    if (match(afterShell)) return
                    if (scrollFingerprint(afterShell) != beforeFingerprint) {
                        unchangedSteps = 0
                        continue
                    }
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
                if ((!movedByGesture && !movedByShell && !movedByAccessibility) || ++unchangedSteps >= 2) {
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
        val finalRoot = automation.rootInActiveWindow
        val finalContainer = findTagged(finalRoot, tag)
        throw AssertionError(
            "No visible $kind labelled '$label' in '$tag'. " +
                "Target: ${describeTargetNode(finalContainer, label)}. " +
                "Screen: ${screenLabels(finalRoot)}",
        )
    }

    private fun clickTaggedDestination(tag: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 15_000L
        do {
            val node = findTagged(automation.rootInActiveWindow, tag)
            if (node != null && node.isEnabled && node.isClickable) {
                if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK) || touch(node)) return
            }
            SystemClock.sleep(150L)
        } while (SystemClock.uptimeMillis() < deadline)
        captureStudio("settings-search-failure")
        throw AssertionError("No clickable result '$tag'. Screen: ${screenLabels(automation.rootInActiveWindow)}")
    }

    private fun awaitHeading(label: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 10_000L
        do {
            if (hasHeading(automation.rootInActiveWindow, label)) return
            SystemClock.sleep(150)
        } while (SystemClock.uptimeMillis() < deadline)
        captureStudio("settings-heading-failure")
        throw AssertionError("No screen heading labelled '$label'. Screen: ${screenLabels(automation.rootInActiveWindow)}")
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
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settingsSearch = searchLabel == context.getString(R.string.settings_search_hint)
        val deadline = SystemClock.uptimeMillis() + 20_000L
        do {
            val root = automation.rootInActiveWindow
            val taggedInput = if (settingsSearch) findTagged(root, "aurelis_settings_search") else null
            val input = if (settingsSearch) {
                taggedInput?.let { findEditable(it) } ?: findEditable(root)
            } else findEditable(root)
            if (input != null) {
                if (input.performAction(
                        AccessibilityNodeInfo.ACTION_SET_TEXT,
                        Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query) },
                    )
                ) return
                // The focus is cleared when leaving a search result. Refocus the
                // real input, not a result row, and retry once it is editable.
                input.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            } else if (settingsSearch && hasHeading(root, context.getString(R.string.settings))) {
                // Returning from a result restores the Settings scroll position.
                // If the search input is outside the viewport, scroll to it as a
                // user would rather than mistaking a hidden field for a regression.
                val container = findTagged(root, "aurelis_settings_root_scroll") ?: root
                val moved = findScrollContainer(container, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                    ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) == true
                if (!moved && container != null) swipeScroll(container, forward = false, edgeLane = true, fraction = 0.45f)
            }
            SystemClock.sleep(200)
        } while (SystemClock.uptimeMillis() < deadline)
        captureStudio("settings-search-failure")
        throw AssertionError("No editable search labelled '$searchLabel'. Screen: ${screenLabels(automation.rootInActiveWindow)}")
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
