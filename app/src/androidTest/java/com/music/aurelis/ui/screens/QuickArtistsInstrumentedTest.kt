// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.ui.screens

import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.music.aurelis.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class QuickArtistsInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun quickArtistPassesTheExactName() {
        var selected = ""
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(ComposeView(activity).apply {
                setContent { QuickArtistRow(QuickArtists(listOf("Ámbar"), false)) { selected = it } }
            })
        }
        compose.onNodeWithTag("search_quick_artists").assertIsDisplayed()
        compose.onNodeWithText("Ámbar").performClick()
        compose.runOnIdle { assertEquals("Ámbar", selected) }
    }
}
