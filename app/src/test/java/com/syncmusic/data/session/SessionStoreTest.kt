package com.syncmusic.data.session

import android.content.SharedPreferences
import com.syncmusic.domain.model.PendingPkceAuth
import com.syncmusic.domain.model.SpotifyTokens
import com.syncmusic.domain.model.YouTubeMusicSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SessionStoreTest {

    @Test
    fun `encrypts stored credentials and decrypts on read`() {
        val prefs = FakeSharedPreferences()
        val cipher = ReversingSessionCipher()
        val store = SharedPrefsSessionStore(prefs = prefs, cipher = cipher)

        val tokens = SpotifyTokens(
            accessToken = "secret-access-token",
            refreshToken = "secret-refresh-token",
            expiresAtEpochMs = 1_900_000_000_000L,
            userId = "user-1",
            displayName = "Demo User"
        )
        val pkce = PendingPkceAuth(state = "state-123", codeVerifier = "verifier-456")
        val ytm = YouTubeMusicSession(cookie = "SAPISID=abc; SID=xyz", displayName = "YT User")

        store.saveSpotifyTokens(tokens)
        store.savePendingPkceAuth(pkce)
        store.saveYouTubeMusicSession(ytm)

        // Raw SharedPreferences values must not contain plaintext secrets.
        val rawSpotify = prefs.getString("spotify_tokens", null)
        val rawPkce = prefs.getString("spotify_pending_pkce", null)
        val rawYtm = prefs.getString("ytm_session", null)
        assertNotNull(rawSpotify)
        assertNotNull(rawPkce)
        assertNotNull(rawYtm)
        assertFalse(rawSpotify!!.contains("secret-access-token"))
        assertFalse(rawPkce!!.contains("verifier-456"))
        assertFalse(rawYtm!!.contains("SAPISID=abc"))

        assertEquals(tokens, store.getSpotifyTokens())
        assertEquals(pkce, store.getPendingPkceAuth())
        assertEquals(ytm, store.getYouTubeMusicSession())
    }

    @Test
    fun `migrates legacy plaintext session and tolerates corrupt ciphertext`() {
        val prefs = FakeSharedPreferences()
        val cipher = ReversingSessionCipher()
        val store = SharedPrefsSessionStore(prefs = prefs, cipher = cipher)

        // Legacy unencrypted JSON stored before Keystore cipher was introduced.
        prefs.edit().putString(
            "ytm_session",
            """{"cookie":"SAPISID=legacy","authUser":"0","displayName":"Legacy"}"""
        ).apply()

        assertEquals(
            YouTubeMusicSession(cookie = "SAPISID=legacy", authUser = "0", displayName = "Legacy"),
            store.getYouTubeMusicSession()
        )

        // Corrupted encrypted payload returns null instead of throwing.
        prefs.edit().putString("spotify_tokens", "enc:corrupt").apply()
        assertNull(store.getSpotifyTokens())
    }

    private class ReversingSessionCipher : SessionCipher {
        override fun encrypt(plaintext: String): String = "enc:" + plaintext.reversed()

        override fun decrypt(payload: String): String? {
            if (!payload.startsWith("enc:")) return payload
            if (payload == "enc:corrupt") return null
            return payload.removePrefix("enc:").reversed()
        }
    }

    private class FakeSharedPreferences : SharedPreferences {
        private val data = linkedMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? =
            (data[key] as? String) ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = null
        override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (data[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = FakeEditor()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        private inner class FakeEditor : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private val removals = linkedSetOf<String>()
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
                if (key != null) removals.add(key)
            }
            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) data.clear()
                removals.forEach { data.remove(it) }
                pending.forEach { (k, v) ->
                    if (v == null) data.remove(k) else data[k] = v
                }
            }
        }
    }
}
