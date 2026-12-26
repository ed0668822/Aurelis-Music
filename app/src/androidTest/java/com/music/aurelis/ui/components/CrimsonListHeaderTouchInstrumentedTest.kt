// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.music.aurelis.MainActivity
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.ui.theme.AurelisTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CrimsonListHeaderTouchInstrumentedTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var priorBlur = false
    private var priorMotion = false
    private var priorOnboarding = false
    private var priorUsageData = false

    @Before
    fun lightenSoftwareRenderedEmulator() {
        priorBlur = AppSettings.reduceDynamicBlur.value
        priorMotion = AppSettings.reduceAnimation.value
        priorOnboarding = AppSettings.onboardingComplete.value
        priorUsageData = AppSettings.shareUsageData.value
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            AppSettings.reduceDynamicBlur.value = true
            AppSettings.reduceAnimation.value = true
            AppSettings.onboardingComplete.value = true
            AppSettings.shareUsageData.value = false
        }
    }

    @After
    fun restoreSettings() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            AppSettings.reduceDynamicBlur.value = priorBlur
            AppSettings.reduceAnimation.value = priorMotion
            AppSettings.onboardingComplete.value = priorOnboarding
            AppSettings.shareUsageData.value = priorUsageData
        }
    }

    @Test
    fun fixedHeaderBlocksHiddenContentTouchesWithoutBreakingScrollOrHeaderButtons() {
        lateinit var listState: LazyListState
        val clickedItems = mutableStateListOf<Int>()
        var headerButtonClicks = 0

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContentView(
                    ComposeView(activity).apply {
                        setContent {
                            AurelisTheme(darkTheme = true) {
                                listState = rememberLazyListState()
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("test_crimson_root"),
                                ) {
                                    CrimsonList(
                                        artwork = null,
                                        state = listState,
                                        contentPadding = PaddingValues(0.dp),
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .testTag("test_crimson_list"),
                                        header = {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(72.dp)
                                                    .testTag("test_crimson_header"),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "Header Title",
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .testTag("test_header_title"),
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .size(56.dp)
                                                        .testTag("test_header_button")
                                                        .clickable { headerButtonClicks++ },
                                                )
                                            }
                                        },
                                    ) {
                                        items(40, key = { it }) { index ->
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(72.dp)
                                                    .testTag("test_item_$index")
                                                    .clickable { clickedItems += index },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    },
                )
            }

            compose.waitUntil(10_000L) {
                compose.onAllNodesWithTag("test_crimson_header").fetchSemanticsNodes().isNotEmpty()
            }
            compose.waitForIdle()

            // Scroll down so items slide behind the fixed header.
            val rootBeforeScroll = compose.onNodeWithTag("test_crimson_root").fetchSemanticsNode().boundsInRoot
            compose.onNodeWithTag("test_crimson_root").performTouchInput {
                swipeUp(
                    startY = rootBeforeScroll.height * 0.80f,
                    endY = rootBeforeScroll.height * 0.20f,
                )
            }
            compose.waitForIdle()
            assertTrue(
                "Expected list to scroll before checking header hit-testing",
                listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0,
            )

            val rootBounds = compose.onNodeWithTag("test_crimson_root").fetchSemanticsNode().boundsInRoot
            val headerBounds = compose.onNodeWithTag("test_crimson_header").fetchSemanticsNode().boundsInRoot
            val titleBounds = compose.onNodeWithTag("test_header_title").fetchSemanticsNode().boundsInRoot
            val buttonBounds = compose.onNodeWithTag("test_header_button").fetchSemanticsNode().boundsInRoot

            val titleInRoot = Offset(
                x = titleBounds.center.x - rootBounds.left,
                y = titleBounds.center.y - rootBounds.top,
            )
            val buttonInRoot = Offset(
                x = buttonBounds.center.x - rootBounds.left,
                y = buttonBounds.center.y - rootBounds.top,
            )

            // Tapping hidden content behind the header title area must be blocked.
            compose.onNodeWithTag("test_crimson_root").performTouchInput { click(titleInRoot) }
            compose.waitForIdle()
            assertTrue("Hidden item under header title received tap: $clickedItems", clickedItems.isEmpty())

            // Tapping inside the status-bar inset band above the header row must also be blocked.
            val statusInsetHeight = headerBounds.top - rootBounds.top
            if (statusInsetHeight > 8f) {
                compose.onNodeWithTag("test_crimson_root").performTouchInput {
                    click(Offset(titleInRoot.x, statusInsetHeight * 0.5f))
                }
                compose.waitForIdle()
                assertTrue("Hidden item under status bar inset received tap: $clickedItems", clickedItems.isEmpty())
            }

            // Header button must continue receiving normal clicks.
            compose.onNodeWithTag("test_crimson_root").performTouchInput { click(buttonInRoot) }
            compose.waitForIdle()
            assertEquals("Header button should handle normal click", 1, headerButtonClicks)
            assertTrue("Hidden item received tap during header button click: $clickedItems", clickedItems.isEmpty())

            // Header button must continue receiving taps with tiny sub-slop movement.
            compose.onNodeWithTag("test_crimson_root").performTouchInput {
                down(buttonInRoot)
                advanceEventTime(16L)
                moveBy(Offset(1f, 1f))
                advanceEventTime(16L)
                up()
            }
            compose.waitForIdle()
            assertEquals("Header button should handle sub-slop jitter tap", 2, headerButtonClicks)
            assertTrue("Hidden item received tap during jitter tap: $clickedItems", clickedItems.isEmpty())

            // Vertical drag starting on the fixed header must scroll the list without clicking hidden items.
            val beforeHeaderDrag = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            val dragEndY = (rootBounds.height * 0.78f).coerceAtLeast(titleInRoot.y + 180f)
            compose.onNodeWithTag("test_crimson_root").performTouchInput {
                swipeDown(startY = titleInRoot.y, endY = dragEndY)
            }
            compose.waitForIdle()
            val afterHeaderDrag = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            assertTrue(
                "Expected drag starting on header to scroll back up (before=$beforeHeaderDrag, after=$afterHeaderDrag)",
                afterHeaderDrag.first < beforeHeaderDrag.first ||
                    (afterHeaderDrag.first == beforeHeaderDrag.first && afterHeaderDrag.second < beforeHeaderDrag.second),
            )
            assertTrue("Hidden item received tap during header drag: $clickedItems", clickedItems.isEmpty())

            // Visible content below the fixed header must still receive clicks.
            val visibleY = ((headerBounds.bottom - rootBounds.top) + headerBounds.height)
                .coerceAtMost(rootBounds.height - 24f)
            compose.onNodeWithTag("test_crimson_root").performTouchInput {
                click(Offset(rootBounds.width * 0.5f, visibleY))
            }
            compose.waitForIdle()
            assertTrue("Visible item below fixed header did not receive tap", clickedItems.isNotEmpty())
        }
    }
}
