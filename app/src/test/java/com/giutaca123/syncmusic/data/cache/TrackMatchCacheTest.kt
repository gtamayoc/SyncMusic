package com.giutaca123.syncmusic.data.cache

import android.content.SharedPreferences
import com.giutaca123.syncmusic.domain.model.MusicProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackMatchCacheTest {

    @Test
    fun `SharedPrefsTrackMatchCache persists across instances separates providers and falls back by key`() {
        val prefs = FakeSharedPreferences()
        val cache1 = SharedPrefsTrackMatchCache(prefs = prefs, maxEntries = 10)

        cache1.put(
            destination = MusicProvider.YOUTUBE_MUSIC,
            keys = listOf("isrc:us123", "ta:yellow::coldplay"),
            destinationTrackId = "yt-yellow"
        )
        cache1.put(
            destination = MusicProvider.SPOTIFY,
            keys = listOf("isrc:us123"),
            destinationTrackId = "sp-yellow"
        )

        val cache2 = SharedPrefsTrackMatchCache(prefs = prefs, maxEntries = 10)
        assertEquals("yt-yellow", cache2.get(MusicProvider.YOUTUBE_MUSIC, listOf("ta:yellow::coldplay")))
        assertEquals("yt-yellow", cache2.get(MusicProvider.YOUTUBE_MUSIC, listOf("isrc:missing", "ta:yellow::coldplay")))
        assertEquals("sp-yellow", cache2.get(MusicProvider.SPOTIFY, listOf("isrc:us123")))
        assertNull(cache2.get(MusicProvider.SPOTIFY, listOf("ta:yellow::coldplay")))
    }

    @Test
    fun `SharedPrefsTrackMatchCache enforces LRU maxEntries limit`() {
        val prefs = FakeSharedPreferences()
        val cache = SharedPrefsTrackMatchCache(prefs = prefs, maxEntries = 2)

        cache.put(MusicProvider.YOUTUBE_MUSIC, listOf("k1"), "v1")
        cache.put(MusicProvider.YOUTUBE_MUSIC, listOf("k2"), "v2")
        // Touch k1 so k2 becomes oldest
        assertEquals("v1", cache.get(MusicProvider.YOUTUBE_MUSIC, listOf("k1")))
        cache.put(MusicProvider.YOUTUBE_MUSIC, listOf("k3"), "v3")

        assertEquals("v1", cache.get(MusicProvider.YOUTUBE_MUSIC, listOf("k1")))
        assertNull(cache.get(MusicProvider.YOUTUBE_MUSIC, listOf("k2")))
        assertEquals("v3", cache.get(MusicProvider.YOUTUBE_MUSIC, listOf("k3")))
    }

    private class FakeSharedPreferences : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = FakeEditor(data)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private class FakeEditor(
            private val target: MutableMap<String, Any?>
        ) : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = this
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = this
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = this
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = this
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = this
            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = null
            }

            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) target.clear()
                pending.forEach { (key, value) ->
                    if (value == null) target.remove(key) else target[key] = value
                }
            }
        }
    }
}
