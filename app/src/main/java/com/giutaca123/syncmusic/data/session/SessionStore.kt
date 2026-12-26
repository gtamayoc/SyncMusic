package com.giutaca123.syncmusic.data.session

import android.content.SharedPreferences
import com.giutaca123.syncmusic.domain.model.PendingPkceAuth
import com.giutaca123.syncmusic.domain.model.SpotifyTokens
import com.giutaca123.syncmusic.domain.model.YouTubeAuthSession
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface SessionStore {
    fun getSpotifyTokens(): SpotifyTokens?
    fun saveSpotifyTokens(tokens: SpotifyTokens)
    fun clearSpotifyTokens()

    fun getPendingPkceAuth(): PendingPkceAuth?
    fun savePendingPkceAuth(pending: PendingPkceAuth)
    fun clearPendingPkceAuth()

    fun getYouTubeAuthSession(): YouTubeAuthSession?
    fun saveYouTubeAuthSession(session: YouTubeAuthSession)
    fun clearYouTubeAuthSession()
}

class SharedPrefsSessionStore(
    private val prefs: SharedPreferences,
    private val cipher: SessionCipher = NoOpSessionCipher,
    private val json: Json = Json { ignoreUnknownKeys = true }
) : SessionStore {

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

    override fun getYouTubeAuthSession(): YouTubeAuthSession? {
        val raw = readDecrypted(KEY_YTM_AUTH_SESSION) ?: return null
        return runCatching { json.decodeFromString<YouTubeAuthSession>(raw) }.getOrNull()
    }

    override fun saveYouTubeAuthSession(session: YouTubeAuthSession) {
        writeEncrypted(KEY_YTM_AUTH_SESSION, json.encodeToString(session))
    }

    override fun clearYouTubeAuthSession() {
        prefs.edit().remove(KEY_YTM_AUTH_SESSION).apply()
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
        private const val KEY_PENDING_PKCE = "spotify_pending_pkce"
        private const val KEY_YTM_AUTH_SESSION = "ytm_auth_session"
    }
}

class InMemorySessionStore : SessionStore {
    private var spotifyTokens: SpotifyTokens? = null
    private var pendingPkce: PendingPkceAuth? = null
    private var ytmAuthSession: YouTubeAuthSession? = null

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

    override fun getYouTubeAuthSession(): YouTubeAuthSession? = ytmAuthSession
    override fun saveYouTubeAuthSession(session: YouTubeAuthSession) {
        ytmAuthSession = session
    }

    override fun clearYouTubeAuthSession() {
        ytmAuthSession = null
    }
}
