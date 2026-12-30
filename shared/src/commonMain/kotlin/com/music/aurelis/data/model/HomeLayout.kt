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

    /** Keep existing positions, including rows currently absent from the feed. */
    fun withVisibility(key: String, visible: Boolean): HomeLayout =
        copy(sections = sections.map { if (it.key == key) it.copy(visible = visible) else it })

    /** Older versions used TOP_PICKS for what is now the mixes row. */
    fun normalized(): HomeLayout {
        val hasMixes = sections.any { it.key == MIXES_REPLAY }
        return copy(sections = sections.mapNotNull {
            when {
                it.key != TOP_PICKS -> it
                hasMixes -> null
                else -> it.copy(key = MIXES_REPLAY)
            }
        }.distinctBy { it.key })
    }

    companion object {
        val Default = HomeLayout()

        /** Speed Dial shortcuts. */
        const val SPEED_DIAL = "speed_dial"

        /** For You mixes. Keep the original ID now that Replay lives in the header. */
        const val MIXES_REPLAY = "mixes_replay"

        /** Quick Picks / Top Songs (routed by Aurelis IA or deterministic standard algorithm). */
        const val QUICK_PICKS = "quick_picks"

        /** Home's Top Picks for You row. */
        const val TOP_PICKS = "top_picks"

        /** Find Your Mood, the lead row of moods. */
        const val FIND_YOUR_MOOD = "find_your_mood"

        /** The dedicated Recently played shelf, which has its own switch too. */
        const val RECENTS = "recents"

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
    return saved + natural.distinctBy { it.key }.filter { it.key !in savedKeys }
}
