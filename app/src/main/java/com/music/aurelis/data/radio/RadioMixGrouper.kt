// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.radio

import com.music.aurelis.data.model.KeyedMix
import com.music.aurelis.data.model.ShelfItem
import java.util.Locale

/** One mood collection containing its supermix (if present) followed by numbered mixes. */
data class MoodMixGroup(
    val key: String,
    val name: String,
    val items: List<ShelfItem>,
)

/** Partitioned Radio mixes derived from the flat YouTube Music "Mixed for you" list. */
data class MixSections(
    val stations: List<ShelfItem>,
    val yours: List<ShelfItem>,
    val moods: List<MoodMixGroup>,
) {
    val isEmpty: Boolean get() = stations.isEmpty() && yours.isEmpty() && moods.isEmpty()
}

private val CANONICAL_STATIONS = listOf(
    "my supermix",
    "discover mix",
    "new release mix",
    "replay mix",
    "archive mix",
    "liked music",
)

private val SUPERMIX_PATTERN = Regex("""^(.+?)\s+supermix$""", RegexOption.IGNORE_CASE)
private val NUMBERED_MIX_PATTERN = Regex("""^(.+?)\s+mix\s*(\d+)$""", RegexOption.IGNORE_CASE)

/**
 * Classifies YouTube Music mixes using each entry's English title key so grouping stays
 * consistent across interface languages while displayed titles remain localized.
 */
fun groupMixes(mixes: List<KeyedMix>): MixSections {
    if (mixes.isEmpty()) {
        return MixSections(stations = emptyList(), yours = emptyList(), moods = emptyList())
    }

    val deduplicated = mixes.distinctBy { it.item.browseId ?: it.item.title }
    val stations = mutableListOf<Pair<Int, ShelfItem>>()
    val yours = mutableListOf<ShelfItem>()
    val moodBuckets = LinkedHashMap<String, Pair<String, MutableList<Pair<Int, ShelfItem>>>>()
    val englishTitleByItem = HashMap<ShelfItem, String>(deduplicated.size)

    fun recordMood(englishName: String, order: Int, item: ShelfItem) {
        val bucketKey = englishName.lowercase(Locale.ROOT)
        val bucket = moodBuckets.getOrPut(bucketKey) { englishName to mutableListOf() }
        bucket.second.add(order to item)
    }

    for (mix in deduplicated) {
        val englishKey = mix.englishTitle.trim()
        englishTitleByItem[mix.item] = englishKey
        val stationRank = CANONICAL_STATIONS.indexOf(englishKey.lowercase(Locale.ROOT))
        val supermixMatch = SUPERMIX_PATTERN.matchEntire(englishKey)
        val numberedMatch = NUMBERED_MIX_PATTERN.matchEntire(englishKey)

        when {
            stationRank >= 0 -> stations.add(stationRank to mix.item)
            supermixMatch != null -> recordMood(supermixMatch.groupValues[1], 0, mix.item)
            numberedMatch != null && !numberedMatch.groupValues[1].equals("My", ignoreCase = true) -> {
                val number = numberedMatch.groupValues[2].toIntOrNull() ?: Int.MAX_VALUE
                recordMood(numberedMatch.groupValues[1], number, mix.item)
            }
            else -> yours.add(mix.item)
        }
    }

    val moodGroups = moodBuckets.map { (key, entry) ->
        val (englishName, bucketItems) = entry
        val ordered = bucketItems.sortedBy { it.first }
        MoodMixGroup(
            key = key,
            name = resolveMoodHeading(englishName, ordered, englishTitleByItem),
            items = ordered.map { it.second },
        )
    }

    return MixSections(
        stations = stations.sortedBy { it.first }.map { it.second },
        yours = yours,
        moods = moodGroups,
    )
}

private fun resolveMoodHeading(
    englishName: String,
    orderedMembers: List<Pair<Int, ShelfItem>>,
    englishTitleByItem: Map<ShelfItem, String>,
): String {
    val allEnglish = orderedMembers.all { (_, item) ->
        item.title.trim() == englishTitleByItem[item]
    }
    if (allEnglish) return englishName

    val numberedTitles = orderedMembers
        .filter { (rank, _) -> rank > 0 }
        .map { (_, item) -> item.title.trim() }

    val candidate = when {
        numberedTitles.size >= 2 -> numberedTitles.reduce { acc, title ->
            acc.commonPrefixWith(title)
        }
        numberedTitles.size == 1 -> numberedTitles.single()
        else -> orderedMembers.firstOrNull()?.second?.title?.trim().orEmpty()
    }.trimEnd { !it.isLetter() }

    return candidate.takeIf { it.length >= 2 }
        ?: orderedMembers.firstOrNull()?.second?.title?.trim()
        ?: englishName
}
