package com.syncmusic

import android.content.Context
import android.webkit.CookieManager
import com.syncmusic.data.session.AndroidKeyStoreSessionCipher
import com.syncmusic.data.session.SessionStore
import com.syncmusic.data.session.SharedPrefsSessionStore
import com.syncmusic.data.spotify.SpotifyApiClient
import com.syncmusic.data.spotify.SpotifyAuthManager
import com.syncmusic.data.spotify.SpotifyWebTokenExtractor
import com.syncmusic.data.ytmusic.YouTubeMusicApiClient
import com.syncmusic.domain.transfer.PlaylistTransferService
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    val sessionStore: SessionStore = SharedPrefsSessionStore(
        prefs = context.getSharedPreferences("syncmusic_sessions", Context.MODE_PRIVATE),
        cipher = AndroidKeyStoreSessionCipher()
    )

    val spotifyAuthManager: SpotifyAuthManager = SpotifyAuthManager(
        clientId = BuildConfig.SPOTIFY_CLIENT_ID,
        redirectUri = BuildConfig.SPOTIFY_REDIRECT_URI,
        sessionStore = sessionStore,
        httpClient = httpClient
    )

    val spotifyApiClient: SpotifyApiClient = SpotifyApiClient(
        authProvider = spotifyAuthManager,
        httpClient = httpClient
    )

    val youTubeMusicApiClient: YouTubeMusicApiClient = YouTubeMusicApiClient(
        sessionStore = sessionStore,
        httpClient = httpClient
    )

    val transferService: PlaylistTransferService = PlaylistTransferService(
        spotifyClient = spotifyApiClient,
        youtubeMusicClient = youTubeMusicApiClient
    )

    fun hasSpotifyWebCookie(): Boolean = SpotifyWebTokenExtractor.hasSpDcCookie(
        CookieManager.getInstance().getCookie("https://open.spotify.com/")
    )

    fun clearSpotifyWebCookies() {
        clearCookiesForUrls(
            listOf(
                "https://open.spotify.com",
                "https://accounts.spotify.com",
                "https://spotify.com"
            )
        )
    }

    fun clearYtMusicWebCookies() {
        clearCookiesForUrls(
            listOf(
                "https://music.youtube.com",
                "https://youtube.com",
                "https://accounts.google.com"
            )
        )
    }

    private fun clearCookiesForUrls(urls: List<String>) {
        runCatching {
            val cookieManager = CookieManager.getInstance()
            urls.forEach { url ->
                val raw = cookieManager.getCookie(url) ?: return@forEach
                raw.split(";").forEach { part ->
                    val name = part.substringBefore("=").trim()
                    if (name.isNotEmpty()) {
                        cookieManager.setCookie(url, "$name=; Max-Age=0; Path=/")
                    }
                }
            }
            cookieManager.flush()
        }
    }
}
