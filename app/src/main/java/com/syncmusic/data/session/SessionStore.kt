package com.syncmusic.data.session

import android.content.SharedPreferences
import com.syncmusic.domain.model.PendingPkceAuth
import com.syncmusic.domain.model.SpotifyTokens
import com.syncmusic.domain.model.SpotifyWebStatus
import com.syncmusic.domain.model.YouTubeMusicSession
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface SessionStore {
    var spotifyWebStatus: SpotifyWebStatus
    fun getSpotifyTokens(): SpotifyTokens?
    fun saveSpotifyTokens(tokens: SpotifyTokens)
    fun clearSpotifyTokens()

    fun getPendingPkceAuth(): PendingPkceAuth?
    fun savePendingPkceAuth(pending: PendingPkceAuth)
    fun clearPendingPkceAuth()

    fun getYouTubeMusicSession(): YouTubeMusicSession?
    fun saveYouTubeMusicSession(session: YouTubeMusicSession)
    fun clearYouTubeMusicSession()
}

class SharedPrefsSessionStore(
    private val prefs: SharedPreferences,
    private val cipher: SessionCipher = NoOpSessionCipher,
    private val json: Json = Json { ignoreUnknownKeys = true }
) : SessionStore {

    override var spotifyWebStatus: SpotifyWebStatus
        get() {
            val stored = prefs.getString(KEY_SPOTIFY_WEB_STATUS, null)
            return SpotifyWebStatus.entries.find { it.name == stored } ?: SpotifyWebStatus.NONE
        }
        set(value) {
            prefs.edit().putString(KEY_SPOTIFY_WEB_STATUS, value.name).apply()
        }

    override fun getSpotifyTokens(): SpotifyTokens? {
        val raw = readDecrypted(KEY_SPOTIFY_TOKENS) ?: return null
        return runCatching { json.decodeFromString<SpotifyTokens>(raw) }.getOrNull()
    }

    override fun saveSpotifyTokens(tokens: SpotifyTokens) {
        writeEncrypted(KEY_SPOTIFY_TOKENS, json.encodeToString(tokens))
    }

    override fun clearSpotifyTokens() {
        prefs.edit().remove(KEY_SPOTIFY_TOKENS).apply()
    }

    override fun getPendingPkceAuth(): PendingPkceAuth? {
        val raw = readDecrypted(KEY_PENDING_PKCE) ?: return null
        return runCatching { json.decodeFromString<PendingPkceAuth>(raw) }.getOrNull()
    }

    override fun savePendingPkceAuth(pending: PendingPkceAuth) {
        writeEncrypted(KEY_PENDING_PKCE, json.encodeToString(pending))
    }

    override fun clearPendingPkceAuth() {
        prefs.edit().remove(KEY_PENDING_PKCE).apply()
    }

    override fun getYouTubeMusicSession(): YouTubeMusicSession? {
        val raw = readDecrypted(KEY_YTM_SESSION) ?: return null
        return runCatching { json.decodeFromString<YouTubeMusicSession>(raw) }.getOrNull()
    }

    override fun saveYouTubeMusicSession(session: YouTubeMusicSession) {
        writeEncrypted(KEY_YTM_SESSION, json.encodeToString(session))
    }

    override fun clearYouTubeMusicSession() {
        prefs.edit().remove(KEY_YTM_SESSION).apply()
    }

    private fun writeEncrypted(key: String, plaintext: String) {
        val encoded = cipher.encrypt(plaintext)
        prefs.edit().putString(key, encoded).apply()
    }

    private fun readDecrypted(key: String): String? {
        val stored = prefs.getString(key, null) ?: return null
        return cipher.decrypt(stored)
    }

    companion object {
        private const val KEY_SPOTIFY_TOKENS = "spotify_tokens"
        private const val KEY_SPOTIFY_WEB_STATUS = "spotify_web_status"
        private const val KEY_PENDING_PKCE = "spotify_pending_pkce"
        private const val KEY_YTM_SESSION = "ytm_session"
    }
}

class InMemorySessionStore : SessionStore {
    override var spotifyWebStatus = SpotifyWebStatus.NONE
    private var spotifyTokens: SpotifyTokens? = null
    private var pendingPkce: PendingPkceAuth? = null
    private var ytmSession: YouTubeMusicSession? = null

    override fun getSpotifyTokens(): SpotifyTokens? = spotifyTokens
    override fun saveSpotifyTokens(tokens: SpotifyTokens) {
        spotifyTokens = tokens
    }

    override fun clearSpotifyTokens() {
        spotifyTokens = null
    }

    override fun getPendingPkceAuth(): PendingPkceAuth? = pendingPkce
    override fun savePendingPkceAuth(pending: PendingPkceAuth) {
        pendingPkce = pending
    }

    override fun clearPendingPkceAuth() {
        pendingPkce = null
    }

    override fun getYouTubeMusicSession(): YouTubeMusicSession? = ytmSession
    override fun saveYouTubeMusicSession(session: YouTubeMusicSession) {
        ytmSession = session
    }

    override fun clearYouTubeMusicSession() {
        ytmSession = null
    }
}
