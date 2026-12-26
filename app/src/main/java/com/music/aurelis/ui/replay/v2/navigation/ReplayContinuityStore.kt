// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.navigation

import android.content.Context
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import com.music.aurelis.ui.replay.v2.story.SceneSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Persisted semantic pointer for one period; never updated per frame. */
@Serializable
data class ReplayContinuityPointer(
    val periodKey: String,
    val sceneId: String,
    val elapsedMs: Long,
    val snapshotSignature: String,
    val paused: Boolean,
)

/** Bounded collection of per-period continuity pointers. */
@Serializable
data class ReplayContinuityBundle(
    val version: Int = CURRENT_VERSION,
    val lastPeriod: String? = null,
    val pointers: Map<String, ReplayContinuityPointer> = emptyMap(),
) {
    fun withPointer(
        pointer: ReplayContinuityPointer,
        lastPeriodName: String = pointer.periodKey,
        maxEntries: Int = MAX_POINTERS,
    ): ReplayContinuityBundle {
        val updated = LinkedHashMap<String, ReplayContinuityPointer>(pointers.size + 1)
        pointers.forEach { (key, value) ->
            if (key != pointer.periodKey) {
                updated[key] = value
            }
        }
        updated[pointer.periodKey] = pointer
        while (updated.size > maxEntries.coerceAtLeast(1)) {
            val eldestKey = updated.keys.firstOrNull() ?: break
            updated.remove(eldestKey)
        }
        return copy(
            version = CURRENT_VERSION,
            lastPeriod = lastPeriodName,
            pointers = updated.toMap(),
        )
    }

    companion object {
        const val CURRENT_VERSION: Int = 1
        const val MAX_POINTERS: Int = 16

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun encode(bundle: ReplayContinuityBundle): String =
            json.encodeToString(serializer(), bundle)

        fun decodeOrEmpty(raw: String?): ReplayContinuityBundle {
            if (raw.isNullOrBlank()) return ReplayContinuityBundle()
            return runCatching {
                json.decodeFromString(serializer(), raw)
            }.getOrNull()?.let { parsed ->
                val bounded = if (parsed.pointers.size > MAX_POINTERS) {
                    parsed.pointers.entries.toList().takeLast(MAX_POINTERS).associate { it.toPair() }
                } else {
                    parsed.pointers.toMap()
                }
                parsed.copy(pointers = bounded)
            } ?: ReplayContinuityBundle()
        }
    }
}

interface ReplayContinuityStore {
    fun read(): ReplayContinuityBundle
    fun write(bundle: ReplayContinuityBundle)
    fun clear()
}

class InMemoryReplayContinuityStore(
    initial: ReplayContinuityBundle = ReplayContinuityBundle(),
) : ReplayContinuityStore {
    private val lock = Any()
    private var current: ReplayContinuityBundle = initial

    override fun read(): ReplayContinuityBundle = synchronized(lock) { current }

    override fun write(bundle: ReplayContinuityBundle) {
        synchronized(lock) {
            current = bundle
        }
    }

    override fun clear() {
        synchronized(lock) {
            current = ReplayContinuityBundle()
        }
    }
}

class SharedPrefsReplayContinuityStore(context: Context) : ReplayContinuityStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun read(): ReplayContinuityBundle {
        val raw = runCatching { prefs.getString(KEY_BUNDLE, null) }.getOrNull()
        return ReplayContinuityBundle.decodeOrEmpty(raw)
    }

    override fun write(bundle: ReplayContinuityBundle) {
        val encoded = ReplayContinuityBundle.encode(bundle)
        prefs.edit().putString(KEY_BUNDLE, encoded).apply()
    }

    override fun clear() {
        prefs.edit().remove(KEY_BUNDLE).apply()
    }

    companion object {
        internal const val PREFS_NAME = "aurelis_replay_v2_continuity"
        private const val KEY_BUNDLE = "bundle_v1"
    }
}

data class RestoredScenePosition(
    val sceneId: String,
    val elapsedMs: Long,
    val paused: Boolean,
    val wasRemapped: Boolean,
)

/**
 * Pure continuity restoration: matches by stable [SceneSpec.id] and clamps elapsedMs; if that
 * scene disappeared, selects the next valid scene in editorial order or falls back to the first.
 */
fun resolveRestoredScene(
    pointer: ReplayContinuityPointer?,
    scenes: List<SceneSpec>,
    currentSignature: String,
): RestoredScenePosition? {
    if (scenes.isEmpty()) return null
    if (pointer == null) {
        return RestoredScenePosition(
            sceneId = scenes.first().id,
            elapsedMs = 0L,
            paused = false,
            wasRemapped = false,
        )
    }

    val matched = scenes.firstOrNull { it.id == pointer.sceneId }
    if (matched != null) {
        return RestoredScenePosition(
            sceneId = matched.id,
            elapsedMs = pointer.elapsedMs.coerceIn(0L, matched.durationMs),
            paused = pointer.paused,
            wasRemapped = pointer.snapshotSignature != currentSignature,
        )
    }

    val disappearedKind = ReplaySceneKind.fromStableId(pointer.sceneId)
    val nextValid = if (disappearedKind != null) {
        scenes.firstOrNull { it.kind.ordinal > disappearedKind.ordinal }
    } else {
        null
    } ?: scenes.first()

    return RestoredScenePosition(
        sceneId = nextValid.id,
        elapsedMs = 0L,
        paused = pointer.paused,
        wasRemapped = true,
    )
}
