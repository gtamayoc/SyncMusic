package com.giutaca123.syncmusic

import android.content.Context
import com.giutaca123.syncmusic.data.cache.SharedPrefsTrackMatchCache
import com.giutaca123.syncmusic.data.cache.TrackMatchCache
import com.giutaca123.syncmusic.data.session.AndroidKeyStoreSessionCipher
import com.giutaca123.syncmusic.data.session.SessionStore
import com.giutaca123.syncmusic.data.session.SharedPrefsSessionStore
import com.giutaca123.syncmusic.data.spotify.SpotifyApiClient
import com.giutaca123.syncmusic.data.spotify.SpotifyAuthManager
import com.giutaca123.syncmusic.data.ytmusic.GoogleYouTubeAuthManager
import com.giutaca123.syncmusic.data.ytmusic.YouTubeMusicApiClient
import com.giutaca123.syncmusic.domain.transfer.PlaylistTransferService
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

    val youTubeAuthManager: GoogleYouTubeAuthManager = GoogleYouTubeAuthManager(
        context = context.applicationContext,
        sessionStore = sessionStore,
        httpClient = httpClient
    )

    val youTubeMusicApiClient: YouTubeMusicApiClient = YouTubeMusicApiClient(
        authProvider = youTubeAuthManager,
        httpClient = httpClient
    )

    val trackMatchCache: TrackMatchCache = SharedPrefsTrackMatchCache(
        prefs = context.getSharedPreferences("syncmusic_track_cache", Context.MODE_PRIVATE)
    )

    val transferService: PlaylistTransferService = PlaylistTransferService(
        spotifyClient = spotifyApiClient,
        youtubeMusicClient = youTubeMusicApiClient,
        trackMatchCache = trackMatchCache
    )
}
