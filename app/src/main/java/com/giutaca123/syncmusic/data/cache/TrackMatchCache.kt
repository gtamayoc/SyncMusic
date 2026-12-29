package com.giutaca123.syncmusic.data.cache

import android.content.SharedPreferences
import com.giutaca123.syncmusic.domain.model.MusicProvider
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface TrackMatchCache {
    fun get(destination: MusicProvider, keys: List<String>): String?
    fun put(destination: MusicProvider, keys: List<String>, destinationTrackId: String)

    companion object {
        const val DEFAULT_MAX_ENTRIES = 2_000
    }
}

class InMemoryTrackMatchCache(
    private val maxEntries: Int = TrackMatchCache.DEFAULT_MAX_ENTRIES
) : TrackMatchCache {
    private val lock = Any()
    private val entries = LinkedHashMap<String, String>(64, 0.75f, true)

    override fun get(destination: MusicProvider, keys: List<String>): String? {
        synchronized(lock) {
            for (key in keys) {
                val value = entries[scopedKey(destination, key)]
                if (!value.isNullOrBlank()) return value
            }
            return null
        }
    }

    override fun put(destination: MusicProvider, keys: List<String>, destinationTrackId: String) {
        val cleanId = destinationTrackId.trim()
        if (cleanId.isEmpty() || keys.isEmpty()) return
        synchronized(lock) {
            for (key in keys) {
                val cleanKey = key.trim()
                if (cleanKey.isNotEmpty()) {
                    entries[scopedKey(destination, cleanKey)] = cleanId
                }
            }
            trimToMaxEntries(entries, maxEntries)
        }
    }
}

class SharedPrefsTrackMatchCache(
    private val prefs: SharedPreferences,
    private val maxEntries: Int = TrackMatchCache.DEFAULT_MAX_ENTRIES,
    private val json: Json = Json { ignoreUnknownKeys = true }
) : TrackMatchCache {
    private val lock = Any()
    private val entries: LinkedHashMap<String, String> = LinkedHashMap(128, 0.75f, true)

    init {
        val raw = prefs.getString(KEY_ENTRIES, null)
        if (!raw.isNullOrBlank()) {
            val loaded = runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrNull()
            if (loaded != null) {
                loaded.forEach { (key, value) ->
                    if (key.isNotBlank() && value.isNotBlank()) {
                        entries[key] = value
                    }
                }
                trimToMaxEntries(entries, maxEntries)
            }
        }
    }

    override fun get(destination: MusicProvider, keys: List<String>): String? {
        synchronized(lock) {
            for (key in keys) {
                val value = entries[scopedKey(destination, key)]
                if (!value.isNullOrBlank()) return value
            }
            return null
        }
    }

    override fun put(destination: MusicProvider, keys: List<String>, destinationTrackId: String) {
        val cleanId = destinationTrackId.trim()
        if (cleanId.isEmpty() || keys.isEmpty()) return
        val encoded = synchronized(lock) {
            var changed = false
            for (key in keys) {
                val cleanKey = key.trim()
                if (cleanKey.isNotEmpty()) {
                    val scoped = scopedKey(destination, cleanKey)
                    if (entries[scoped] != cleanId) {
                        entries[scoped] = cleanId
                        changed = true
                    }
                }
            }
            if (!changed) return
            trimToMaxEntries(entries, maxEntries)
            json.encodeToString(entries.toMap())
        }
        prefs.edit().putString(KEY_ENTRIES, encoded).apply()
    }

    companion object {
        private const val KEY_ENTRIES = "track_match_cache_entries"
    }
}

private fun scopedKey(destination: MusicProvider, key: String): String = "${destination.name}|$key"

private fun trimToMaxEntries(map: LinkedHashMap<String, String>, maxEntries: Int) {
    val limit = maxEntries.coerceAtLeast(1)
    val iterator = map.entries.iterator()
    while (map.size > limit && iterator.hasNext()) {
        iterator.next()
        iterator.remove()
    }
}
