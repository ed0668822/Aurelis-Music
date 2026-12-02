// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis

import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.music.aurelis.data.settings.AppSettings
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
                    modelLabel = activity.getString(R.string.intelligence_model_card_title)
                    downloadLabel = activity.getString(R.string.download_now)
                    backLabel = activity.getString(R.string.back)
                }
                assertIdleDownload()
                click(avatarLabel)
                await(closeLabel)
                // Use the same Settings search as the user. This is independent
                // of emulator height and never presses the actual download button.
                enterSearch("onnx")
                click(modelLabel)
                await(downloadLabel)
                assertIdleDownload()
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

    private fun assertIdleDownload() {
        org.junit.Assert.assertEquals(
            com.music.aurelis.intelligence.model.BetaDownloadStatus.Idle,
            com.music.aurelis.intelligence.model.BetaDownloadControls.status.value,
        )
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
