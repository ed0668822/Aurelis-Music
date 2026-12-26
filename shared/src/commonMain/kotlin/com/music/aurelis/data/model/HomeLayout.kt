// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.model

import kotlinx.serialization.Serializable

/**
 * One row of Home as the listener arranged it: a stable [key] to match the row
 * the feed hands over, the [title] the editor calls it, and whether it is
 * [visible] on Home.
 */
@Serializable
data class HomeSectionPref(
    val key: String,
    val title: String,
    val visible: Boolean = true,
)

/**
 * The listener's own order and visibility for Home's rows, covering both standard
 * YouTube Music shelves and Aurelis IA blocks.
 */
@Serializable
data class HomeLayout(
    val sections: List<HomeSectionPref> = emptyList(),
) {
    val isDefault: Boolean get() = sections.isEmpty()

    fun isVisible(key: String): Boolean =
        sections.firstOrNull { it.key == key }?.visible ?: true

    companion object {
        val Default = HomeLayout()

        /** Speed Dial ("Listen again") 3x3 grid at the top of Home. */
        const val SPEED_DIAL = "speed_dial"

        /** Aurelis Hero Mixes & Replay carousel (includes Aurelis IA Mix, Replay, Chill, Energy). */
        const val MIXES_REPLAY = "mixes_replay"

        /** Quick Picks / Top Songs (routed by Aurelis IA or deterministic standard algorithm). */
        const val QUICK_PICKS = "quick_picks"

        /** Home's Top Picks for You row. */
        const val TOP_PICKS = "top_picks"

        /** Find Your Mood, the lead row of moods. */
        const val FIND_YOUR_MOOD = "find_your_mood"

        /** The dedicated Recently played shelf, which has its own switch too. */
        const val RECENTS = "recents"

        // Stable semantic keys for the editorial Android Home. Existing keys
        // remain readable and the serialized preference schema is unchanged.
        const val LISTEN_TOGETHER = "listen_together"
        const val TRENDING_SONGS = "trending_songs"
        const val RELATED_ARTISTS = "related_artists"
        const val NEW_RELEASES = "new_releases"
        const val DAILY_DISCOVERY = "daily_discovery"
        const val REPLAY = "replay"

        private const val SHELF_PREFIX = "shelf:"

        /** The key a YouTube shelf is known by: its title, case-folded. */
        fun shelfKey(title: String): String = SHELF_PREFIX + title.trim().lowercase()

        fun isShelfKey(key: String): Boolean = key.startsWith(SHELF_PREFIX)

        /**
         * The key for a shelf: [RECENTS] for the dedicated history row, so its
         * own switch and this editor agree, and [shelfKey] for the rest.
         */
        fun keyForShelf(title: String, recentTitle: String = "Recents"): String =
            if (title.trim().equals(recentTitle.trim(), ignoreCase = true)) RECENTS else shelfKey(title)
    }
}

/**
 * The order [natural] should be drawn in under this layout.
 */
fun HomeLayout.arrange(natural: List<HomeSectionPref>): List<HomeSectionPref> {
    val rows = natural.distinctBy { it.key }
    if (sections.isEmpty()) return rows.filter { it.visible }
    val byKey = rows.associateBy { it.key }
    val arranged = sections.distinctBy { it.key }.mapNotNull { saved ->
        byKey[saved.key]?.let { naturalPref -> naturalPref.copy(visible = saved.visible) }
    }
    val arrangedKeys = arranged.mapTo(HashSet()) { it.key }
    val unseen = rows.filter { it.key !in arrangedKeys && it.visible }
    return arranged.filter { it.visible } + unseen
}

/**
 * This layout merged with the [natural] rows the feed currently offers, for editing.
 */
fun HomeLayout.editableSections(natural: List<HomeSectionPref>): List<HomeSectionPref> {
    if (sections.isEmpty()) return natural.distinctBy { it.key }
    val byKey = natural.associateBy { it.key }
    val saved = sections.distinctBy { it.key }.map { pref ->
        byKey[pref.key]?.copy(visible = pref.visible) ?: pref
    }
    val savedKeys = saved.mapTo(HashSet()) { it.key }
    return saved + natural.filter { it.key !in savedKeys }
}

/**
 * Presentation-only migration for earlier Android Home preferences. The old
 * trending-by-artist row becomes the related-artist row (not the chart row).
 * A hidden combined Mixes/Replay row also keeps its split children hidden
 * until the listener explicitly enables them. No preference write on launch.
 */
fun HomeLayout.forEditorialSections(legacyTrendingTitle: String = ""): HomeLayout {
    if (isDefault) return this
    val aliases = listOf(
        "Trending by Top Artists", "Tendencias por Top Artistas", legacyTrendingTitle,
    ).filter { it.isNotBlank() }.map { HomeLayout.shelfKey(it) }.toSet()
    val existing = sections.map { it.key }.toSet()
    val migrated = sections.mapNotNull { pref ->
        if (pref.key !in aliases) pref
        else if (HomeLayout.RELATED_ARTISTS in existing) null
        else pref.copy(key = HomeLayout.RELATED_ARTISTS)
    }.distinctBy { it.key }.toMutableList()
    val legacyMix = migrated.firstOrNull { it.key == HomeLayout.MIXES_REPLAY }
    if (legacyMix?.visible == false) {
        for (key in listOf(HomeLayout.REPLAY, HomeLayout.FIND_YOUR_MOOD)) {
            if (migrated.none { it.key == key }) {
                migrated.add(HomeSectionPref(key, legacyMix.title, visible = false))
            }
        }
    }
    return HomeLayout(migrated)
}
