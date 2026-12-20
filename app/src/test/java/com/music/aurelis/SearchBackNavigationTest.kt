// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.ui.navigation.AppNavigator
import com.music.aurelis.ui.navigation.AppRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SearchBackNavigationTest {
    private val releases = mutableListOf<String>()
    private lateinit var navigator: AppNavigator

    @Before
    fun setUp() {
        navigator = AppNavigator(
            detailDepth = { releases.size },
            popDetail = {
                if (releases.isEmpty()) {
                    false
                } else {
                    releases.removeAt(releases.lastIndex)
                    navigator.onDetailStackShrunk(releases.size)
                    true
                }
            },
            clearDetails = {
                releases.clear()
                navigator.onDetailStackShrunk(0)
            },
        )
    }

    @Test
    fun backClearsActiveSearchBeforeLeavingSearchTab() {
        navigator.selectedTab.intValue = TAB_SEARCH
        var hasActiveSearch = true
        var clearCalls = 0

        val firstHandled = navigator.handleBack(
            searchTabIndex = TAB_SEARCH,
            hasActiveSearch = hasActiveSearch,
            closeMoodGenre = { false },
            clearSearch = {
                clearCalls++
                hasActiveSearch = false
            },
        )

        assertTrue(firstHandled)
        assertEquals(1, clearCalls)
        assertEquals(TAB_SEARCH, navigator.selectedTab.intValue)

        val secondHandled = navigator.handleBack(
            searchTabIndex = TAB_SEARCH,
            hasActiveSearch = hasActiveSearch,
            closeMoodGenre = { false },
            clearSearch = { clearCalls++ },
        )

        assertTrue(secondHandled)
        assertEquals(1, clearCalls)
        assertEquals(TAB_HOME, navigator.selectedTab.intValue)
    }

    @Test
    fun backPopsRouteOverSearchWithoutClearingQuery() {
        navigator.selectedTab.intValue = TAB_SEARCH
        navigator.push(AppRoute.Settings)
        var clearCalls = 0

        val handled = navigator.handleBack(
            searchTabIndex = TAB_SEARCH,
            hasActiveSearch = true,
            closeMoodGenre = { false },
            clearSearch = { clearCalls++ },
        )

        assertTrue(handled)
        assertEquals(0, clearCalls)
        assertTrue(navigator.entries.isEmpty())
        assertEquals(TAB_SEARCH, navigator.selectedTab.intValue)
    }

    @Test
    fun backPopsDetailOverSearchWithoutClearingQuery() {
        navigator.selectedTab.intValue = TAB_SEARCH
        releases += "album:123"
        var clearCalls = 0

        val handled = navigator.handleBack(
            searchTabIndex = TAB_SEARCH,
            hasActiveSearch = true,
            closeMoodGenre = { false },
            clearSearch = { clearCalls++ },
        )

        assertTrue(handled)
        assertEquals(0, clearCalls)
        assertTrue(releases.isEmpty())
        assertEquals(TAB_SEARCH, navigator.selectedTab.intValue)
    }

    @Test
    fun backClosesMoodGenreBeforeClearingSearchOrSwitchingTab() {
        navigator.selectedTab.intValue = TAB_SEARCH
        var moodClosed = false
        var clearCalls = 0

        val handled = navigator.handleBack(
            searchTabIndex = TAB_SEARCH,
            hasActiveSearch = true,
            closeMoodGenre = {
                moodClosed = true
                true
            },
            clearSearch = { clearCalls++ },
        )

        assertTrue(handled)
        assertTrue(moodClosed)
        assertEquals(0, clearCalls)
        assertEquals(TAB_SEARCH, navigator.selectedTab.intValue)
    }

    @Test
    fun backOnHomeWithNothingOpenReturnsFalse() {
        navigator.selectedTab.intValue = TAB_HOME

        val handled = navigator.handleBack(
            searchTabIndex = TAB_SEARCH,
            hasActiveSearch = false,
            closeMoodGenre = { false },
            clearSearch = {},
        )

        assertFalse(handled)
        assertEquals(TAB_HOME, navigator.selectedTab.intValue)
    }
}
