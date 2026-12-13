// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.intelligence.unified.Aui2RouteRequest
import com.music.aurelis.intelligence.unified.Aui2ToolCall
import com.music.aurelis.intelligence.unified.Aui2ToolName
import com.music.aurelis.intelligence.unified.AurelisIntelligenceRouter
import com.music.aurelis.intelligence.unified.LightweightIntelligenceEngine
import com.music.aurelis.intelligence.unified.SearchScope
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

internal enum class SearchIntent {
    SONG_TITLE,
    ARTIST,
    ALBUM,
    PLAYLIST,
    SONG_BY_ARTIST,
    MOOD_ACTIVITY,
    LOCAL_LIBRARY,
}

internal data class SearchIntentResult(
    val intent: SearchIntent,
    val cleanedQuery: String,
    val songQuery: String? = null,
    val artistQuery: String? = null,
    val matchedAcousticTags: Set<String> = emptySet(),
    val localOnly: Boolean = false,
    val confidence: Float = 0.5f,
)

/**
 * Fast (<1ms) bilingual ES/EN search intent classifier with 98-tag acoustic lexicon
 * and optional bounded enrichment via [AurelisIntelligenceRouter] (<= 800ms).
 */
internal object SearchIntentClassifier {

    const val ROUTER_ENRICHMENT_TIMEOUT_MS = 800L

    private val NON_ALNUM = Regex("[^a-z0-9]+")

    /** 98-tag acoustic vocabulary aligned 1:1 with ApprovedAcousticModel. */
    val ACOUSTIC_TAG_VOCABULARY: List<String> = listOf(
        "Pop", "Rock", "Electronic", "Hip Hop", "R&B", "Indie", "Alternative", "Metal", "Jazz", "Classical",
        "Soul", "Funk", "Reggae", "Latin", "Reggaeton", "Salsa", "Bachata", "Cumbia", "Bossa Nova", "Flamenco",
        "House", "Techno", "Trance", "Drum & Bass", "Dubstep", "Lo-Fi", "Synthwave", "Ambient", "Chillout", "Downtempo",
        "Folk", "Country", "Blues", "Acoustic", "Singer-Songwriter", "Punk", "Grunge", "Shoegaze", "Post-Rock", "Progressive",
        "K-Pop", "J-Pop", "Afrobeats", "Dancehall", "Trap", "Drill", "Boom Bap", "Neo-Soul", "Disco", "New Wave",
        "Soundtrack", "Orchestral", "Cinematic", "Instrumental", "Piano", "Guitar", "Strings", "Brass", "Synthesizer", "Percussion",
        "Energetic", "Chill", "Melancholic", "Happy", "Romantic", "Dark", "Uplifting", "Dreamy", "Aggressive", "Peaceful",
        "Workout", "Focus", "Party", "Sleep", "Late Night", "Driving", "Summer", "Nostalgic", "Epic", "Groovy",
        "Fast Tempo", "Mid Tempo", "Slow Tempo", "Vocal", "Female Vocal", "Male Vocal", "Choir", "Live", "Remix", "Unplugged",
        "Warm", "Bright", "Bass Heavy", "Atmospheric", "Minimal", "Experimental", "Psychedelic", "Dance",
    )

    private val NORMALIZED_TAG_MAP: Map<String, String> = ACOUSTIC_TAG_VOCABULARY.associateBy {
        LightweightIntelligenceEngine.normalize(it).replace(NON_ALNUM, " ").trim()
    }

    private val MOOD_SYNONYMS: Map<String, Set<String>> = mapOf(
        "estudiar" to setOf("Focus", "Lo-Fi", "Ambient", "Instrumental", "Peaceful"),
        "estudio" to setOf("Focus", "Lo-Fi", "Ambient", "Instrumental"),
        "study" to setOf("Focus", "Lo-Fi", "Ambient", "Instrumental", "Peaceful"),
        "concentrar" to setOf("Focus", "Minimal", "Instrumental", "Ambient"),
        "concentracion" to setOf("Focus", "Minimal", "Instrumental"),
        "tranquila" to setOf("Chill", "Chillout", "Peaceful", "Downtempo", "Acoustic"),
        "tranquilo" to setOf("Chill", "Chillout", "Peaceful", "Downtempo"),
        "relajar" to setOf("Chill", "Chillout", "Peaceful", "Ambient"),
        "relajante" to setOf("Chill", "Chillout", "Peaceful", "Ambient"),
        "relax" to setOf("Chill", "Chillout", "Peaceful", "Ambient"),
        "calma" to setOf("Peaceful", "Chill", "Ambient", "Slow Tempo"),
        "calm" to setOf("Peaceful", "Chill", "Ambient", "Slow Tempo"),
        "entrenar" to setOf("Workout", "Energetic", "Fast Tempo", "Bass Heavy"),
        "gym" to setOf("Workout", "Energetic", "Fast Tempo", "Bass Heavy"),
        "gimnasio" to setOf("Workout", "Energetic", "Fast Tempo"),
        "correr" to setOf("Workout", "Energetic", "Fast Tempo", "Uplifting"),
        "running" to setOf("Workout", "Energetic", "Fast Tempo"),
        "dormir" to setOf("Sleep", "Peaceful", "Ambient", "Slow Tempo"),
        "sueno" to setOf("Sleep", "Peaceful", "Ambient", "Slow Tempo"),
        "fiesta" to setOf("Party", "Dance", "Energetic", "Groovy"),
        "bailar" to setOf("Dance", "Party", "Groovy", "Funk", "Disco"),
        "manejar" to setOf("Driving", "Synthwave", "Mid Tempo"),
        "conducir" to setOf("Driving", "Synthwave", "Mid Tempo"),
        "triste" to setOf("Melancholic", "Slow Tempo", "Acoustic", "Piano"),
        "sad" to setOf("Melancholic", "Slow Tempo", "Acoustic", "Piano"),
        "feliz" to setOf("Happy", "Uplifting", "Bright", "Summer"),
        "alegre" to setOf("Happy", "Uplifting", "Bright"),
        "romantica" to setOf("Romantic", "Warm", "Acoustic", "Slow Tempo"),
        "romantico" to setOf("Romantic", "Warm", "Acoustic"),
        "noche" to setOf("Late Night", "Dark", "Atmospheric", "Downtempo"),
        "madrugada" to setOf("Late Night", "Ambient", "Dreamy"),
        "lofi" to setOf("Lo-Fi", "Chill", "Focus"),
        "acustica" to setOf("Acoustic", "Unplugged", "Guitar"),
        "acustico" to setOf("Acoustic", "Unplugged", "Guitar"),
        "energia" to setOf("Energetic", "Uplifting", "Fast Tempo"),
        "energica" to setOf("Energetic", "Uplifting", "Fast Tempo"),
        "epica" to setOf("Epic", "Cinematic", "Orchestral"),
        "epico" to setOf("Epic", "Cinematic", "Orchestral"),
        "nostalgia" to setOf("Nostalgic", "Warm", "Dreamy"),
        "verano" to setOf("Summer", "Happy", "Bright"),
        "oscura" to setOf("Dark", "Atmospheric", "Aggressive"),
        "oscuro" to setOf("Dark", "Atmospheric", "Aggressive"),
    )

    private val LOCAL_HINTS = Regex("\\b(en mi biblioteca|mi biblioteca|biblioteca local|local|offline|descargas|en mi telefono|in my library|my library|downloaded)\\b", RegexOption.IGNORE_CASE)
    private val ARTIST_PREFIX = Regex("^(artista|artist|cantante|banda|band|grupo)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val ALBUM_PREFIX = Regex("^(album|álbum|disco|lp|ep)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val PLAYLIST_PREFIX = Regex("^(playlist|lista|mix)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val SONG_BY_ARTIST_PREFIX = Regex("^(?:cancion|canción|tema|song|track)\\s+(.+?)\\s+(?:de|by)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val GENERIC_BY_PATTERN = Regex("^(.+?)\\s+(?:by|de)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val DASH_SPLIT_PATTERN = Regex("^(.+?)\\s+[-–—]\\s+(.+)$")
    private val LEADING_FILLER = Regex("^(?:busca|buscar|pon|ponme|reproduce|play|find|search|musica|música|music|songs?|canciones)\\s+", RegexOption.IGNORE_CASE)
    private val NATURAL_MOOD_TRIGGERS = setOf("musica", "music", "canciones", "songs", "para", "for", "mood", "vibe", "ambiente")

    fun tagNameForIndex(index: Int): String? = ACOUSTIC_TAG_VOCABULARY.getOrNull(index)

    fun classify(
        rawQuery: String,
        knownArtists: Set<String> = emptySet(),
        forceLocal: Boolean = false,
    ): SearchIntentResult {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) {
            return SearchIntentResult(
                intent = if (forceLocal) SearchIntent.LOCAL_LIBRARY else SearchIntent.SONG_TITLE,
                cleanedQuery = "",
                localOnly = forceLocal,
                confidence = 0f,
            )
        }

        val normalizedFull = LightweightIntelligenceEngine.normalize(trimmed)
        val hasLocalCue = forceLocal || LOCAL_HINTS.containsMatchIn(normalizedFull)
        val withoutLocal = LOCAL_HINTS.replace(trimmed, " ").replace(Regex("\\s+"), " ").trim()
        val working = withoutLocal.ifEmpty { trimmed }
        val normalizedWorking = LightweightIntelligenceEngine.normalize(working)

        // 1. Explicit entity prefixes ("artista ...", "álbum ...", "playlist ...")
        ARTIST_PREFIX.matchEntire(working)?.let { m ->
            val target = m.groupValues[2].trim()
            return SearchIntentResult(
                intent = SearchIntent.ARTIST,
                cleanedQuery = target,
                artistQuery = target,
                localOnly = hasLocalCue,
                confidence = 0.95f,
            )
        }
        ALBUM_PREFIX.matchEntire(working)?.let { m ->
            val target = m.groupValues[2].trim()
            return SearchIntentResult(
                intent = SearchIntent.ALBUM,
                cleanedQuery = target,
                localOnly = hasLocalCue,
                confidence = 0.95f,
            )
        }
        PLAYLIST_PREFIX.matchEntire(working)?.let { m ->
            val target = m.groupValues[2].trim()
            return SearchIntentResult(
                intent = SearchIntent.PLAYLIST,
                cleanedQuery = target,
                localOnly = hasLocalCue,
                confidence = 0.92f,
            )
        }

        // 2. Explicit "canción X de Y" / "song X by Y"
        SONG_BY_ARTIST_PREFIX.matchEntire(working)?.let { m ->
            val songPart = m.groupValues[1].trim()
            val artistPart = m.groupValues[2].trim()
            return SearchIntentResult(
                intent = SearchIntent.SONG_BY_ARTIST,
                cleanedQuery = "$songPart $artistPart".trim(),
                songQuery = songPart,
                artistQuery = artistPart,
                localOnly = hasLocalCue,
                confidence = 0.96f,
            )
        }

        // 3. Acoustic mood / activity intent
        val matchedTags = extractAcousticTags(normalizedWorking)
        val tokens = normalizedWorking.split(NON_ALNUM).filter { it.isNotEmpty() }
        val hasNaturalMoodFraming = tokens.any { it in NATURAL_MOOD_TRIGGERS }
        if (matchedTags.isNotEmpty() && (hasNaturalMoodFraming || tokens.size <= 3 && isPureMoodQuery(tokens))) {
            val cleaned = LEADING_FILLER.replace(working, "").trim().ifEmpty { working }
            return SearchIntentResult(
                intent = SearchIntent.MOOD_ACTIVITY,
                cleanedQuery = cleaned,
                matchedAcousticTags = matchedTags,
                localOnly = hasLocalCue,
                confidence = if (hasNaturalMoodFraming) 0.92f else 0.80f,
            )
        }

        // 4. Known artist exact or near-exact match (e.g. "Linkin Park", "Bad Bunny", "Soda Stereo")
        val normalizedKnownArtists = knownArtists.mapNotNull {
            val k = LightweightIntelligenceEngine.normalize(it).replace(NON_ALNUM, " ").trim()
            k.takeIf { s -> s.length >= 2 }
        }.toSet()
        val normalizedCompact = normalizedWorking.replace(NON_ALNUM, " ").trim()
        if (normalizedCompact.isNotEmpty() && normalizedKnownArtists.any { artistKey ->
                artistKey == normalizedCompact ||
                    (artistKey.length >= 5 && LightweightIntelligenceEngine.boundedLevenshtein(artistKey, normalizedCompact, 1) <= 1)
            }
        ) {
            return SearchIntentResult(
                intent = SearchIntent.ARTIST,
                cleanedQuery = working,
                artistQuery = working,
                matchedAcousticTags = matchedTags,
                localOnly = hasLocalCue,
                confidence = 0.88f,
            )
        }

        // 5. Generic "X by Y" / "X de Y" or "Artist - Song"
        GENERIC_BY_PATTERN.matchEntire(working)?.let { m ->
            val left = m.groupValues[1].trim()
            val right = m.groupValues[2].trim()
            val rightNorm = LightweightIntelligenceEngine.normalize(right).replace(NON_ALNUM, " ").trim()
            val leftTokens = left.split(Regex("\\s+"))
            // Avoid splitting Spanish song titles like "Canción de Amor" unless "by" was used or right is a known artist
            val isEnglishBy = Regex("\\bby\\b", RegexOption.IGNORE_CASE).containsMatchIn(working)
            if (isEnglishBy || rightNorm in normalizedKnownArtists || leftTokens.size >= 2) {
                return SearchIntentResult(
                    intent = SearchIntent.SONG_BY_ARTIST,
                    cleanedQuery = "$left $right",
                    songQuery = left,
                    artistQuery = right,
                    matchedAcousticTags = matchedTags,
                    localOnly = hasLocalCue,
                    confidence = if (isEnglishBy || rightNorm in normalizedKnownArtists) 0.90f else 0.72f,
                )
            }
        }
        DASH_SPLIT_PATTERN.matchEntire(working)?.let { m ->
            val left = m.groupValues[1].trim()
            val right = m.groupValues[2].trim()
            val leftNorm = LightweightIntelligenceEngine.normalize(left).replace(NON_ALNUM, " ").trim()
            val rightNorm = LightweightIntelligenceEngine.normalize(right).replace(NON_ALNUM, " ").trim()
            val (songPart, artistPart) = when {
                leftNorm in normalizedKnownArtists -> right to left
                rightNorm in normalizedKnownArtists -> left to right
                else -> right to left // standard "Artist - Title" convention
            }
            return SearchIntentResult(
                intent = SearchIntent.SONG_BY_ARTIST,
                cleanedQuery = "$songPart $artistPart",
                songQuery = songPart,
                artistQuery = artistPart,
                matchedAcousticTags = matchedTags,
                localOnly = hasLocalCue,
                confidence = 0.82f,
            )
        }

        if (hasLocalCue && matchedTags.isEmpty()) {
            return SearchIntentResult(
                intent = SearchIntent.LOCAL_LIBRARY,
                cleanedQuery = working,
                localOnly = true,
                confidence = 0.85f,
            )
        }

        return SearchIntentResult(
            intent = SearchIntent.SONG_TITLE,
            cleanedQuery = working,
            songQuery = working,
            matchedAcousticTags = matchedTags,
            localOnly = hasLocalCue,
            confidence = 0.60f,
        )
    }

    /**
     * Optional natural-language enrichment via [AurelisIntelligenceRouter] bounded to [timeoutMs].
     * Always falls back to the instant <1ms [classify] result if unavailable or timed out.
     */
    suspend fun enrichWithRouter(
        rawQuery: String,
        router: AurelisIntelligenceRouter?,
        knownArtists: Set<String> = emptySet(),
        forceLocal: Boolean = false,
        timeoutMs: Long = ROUTER_ENRICHMENT_TIMEOUT_MS,
    ): SearchIntentResult {
        val fast = classify(rawQuery, knownArtists, forceLocal)
        if (router == null || rawQuery.trim().split(Regex("\\s+")).size < 3 || fast.confidence >= 0.90f) {
            return fast
        }
        val decision = withTimeoutOrNull(timeoutMs) {
            router.route(
                Aui2RouteRequest(
                    userPrompt = rawQuery,
                    expectedToolHint = Aui2ToolName.MUSIC_SEARCH,
                ),
            )
        } ?: return fast

        val call = decision.call as? Aui2ToolCall.MusicSearch ?: return fast
        val routedIntent = when (call.scope) {
            SearchScope.ARTISTS -> SearchIntent.ARTIST
            SearchScope.ALBUMS -> SearchIntent.ALBUM
            SearchScope.PLAYLISTS -> SearchIntent.PLAYLIST
            SearchScope.LOCAL -> SearchIntent.LOCAL_LIBRARY
            SearchScope.SONGS -> if (fast.intent == SearchIntent.SONG_BY_ARTIST) SearchIntent.SONG_BY_ARTIST else SearchIntent.SONG_TITLE
            SearchScope.ALL -> fast.intent
        }
        return fast.copy(
            intent = routedIntent,
            cleanedQuery = call.query.ifBlank { fast.cleanedQuery },
            localOnly = fast.localOnly || call.scope == SearchScope.LOCAL,
            confidence = maxOf(fast.confidence, 0.85f),
        )
    }

    fun extractAcousticTags(normalizedQuery: String): Set<String> {
        if (normalizedQuery.isBlank()) return emptySet()
        val result = LinkedHashSet<String>()
        val clean = normalizedQuery.replace(NON_ALNUM, " ").trim()
        val tokens = clean.split(' ').filter { it.isNotEmpty() }

        for ((normTag, canonical) in NORMALIZED_TAG_MAP) {
            if (normTag.contains(' ')) {
                if (clean.contains(normTag)) result += canonical
            } else if (tokens.any { it == normTag || (normTag.length >= 5 && LightweightIntelligenceEngine.boundedLevenshtein(it, normTag, 1) <= 1) }) {
                result += canonical
            }
        }
        for (token in tokens) {
            MOOD_SYNONYMS[token]?.let { result.addAll(it) }
        }
        return result
    }

    private fun isPureMoodQuery(tokens: List<String>): Boolean {
        val stopWords = setOf("de", "para", "con", "sin", "un", "una", "la", "el", "the", "for", "with", "to", "a", "y", "and")
        val meaningful = tokens.filterNot { it in stopWords }
        if (meaningful.isEmpty()) return false
        val matchedCount = meaningful.count { tok ->
            tok in MOOD_SYNONYMS || tok in NORMALIZED_TAG_MAP
        }
        return matchedCount == meaningful.size
    }
}
