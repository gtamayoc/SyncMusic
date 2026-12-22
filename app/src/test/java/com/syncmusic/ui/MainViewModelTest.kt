package com.syncmusic.ui

import com.syncmusic.data.session.InMemorySessionStore
import com.syncmusic.data.spotify.SpotifyAuthProvider
import com.syncmusic.data.spotify.SpotifyProfileException
import com.syncmusic.data.ytmusic.YouTubeMusicAccountVerifier
import com.syncmusic.domain.model.MusicProvider
import com.syncmusic.domain.model.PlaylistSummary
import com.syncmusic.domain.model.SpotifyTokens
import com.syncmusic.domain.model.SpotifyWebStatus
import com.syncmusic.domain.model.TrackInfo
import com.syncmusic.domain.model.TransferDirection
import com.syncmusic.domain.model.YouTubeMusicSession
import com.syncmusic.domain.repository.MusicServiceClient
import com.syncmusic.domain.transfer.PlaylistTransferService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class StubClient(
        override val provider: MusicProvider,
        private val playlists: List<PlaylistSummary>,
        private val tracks: List<TrackInfo> = emptyList()
    ) : MusicServiceClient {
        override suspend fun listPlaylists(): List<PlaylistSummary> = playlists
        override suspend fun getPlaylistTracks(playlistId: String): List<TrackInfo> = tracks
        override suspend fun searchCandidates(track: TrackInfo): List<TrackInfo> = listOf(track.copy(id = "dest-${track.id}"))
        override suspend fun createPlaylistWithTracks(name: String, description: String, trackIds: List<String>): String = "new-id"
    }

    private class StubSpotifyAuth(
        override val isClientConfigured: Boolean,
        var failNextCheck: Boolean = false,
        val denial: Int? = null,
        private val authorizationUrl: String = "https://accounts.spotify.com/authorize",
        private val onHandleRedirect: (String) -> Result<SpotifyTokens> = {
            Result.failure(UnsupportedOperationException())
        }
    ) : SpotifyAuthProvider {
        var checks = 0
        var handledRedirects = mutableListOf<String>()
        override fun buildAuthorizationUrl(): String = authorizationUrl
        override suspend fun handleRedirectUrl(redirectUrl: String): Result<SpotifyTokens> {
            handledRedirects += redirectUrl
            return onHandleRedirect(redirectUrl)
        }

        override suspend fun authenticateWithWebAccessToken(
            accessToken: String,
            expiresAtEpochMs: Long?,
            clientToken: String?
        ): Result<SpotifyTokens> {
            checks++
            if (denial != null) return Result.failure(SpotifyProfileException(denial))
            if (failNextCheck) {
                failNextCheck = false
                return Result.failure(java.io.IOException("temporary failure"))
            }
            if (accessToken != "valid-web-token") return Result.failure(SpotifyProfileException(401))
            return Result.success(
                SpotifyTokens(
                    accessToken = accessToken,
                    refreshToken = null,
                    expiresAtEpochMs = Long.MAX_VALUE,
                    userId = "web-u1",
                    displayName = "Spotify Web User",
                    clientToken = clientToken,
                    isWebSession = true
                )
            )
        }

        override suspend fun getValidTokens(forceRefresh: Boolean): SpotifyTokens =
            throw UnsupportedOperationException()

        override fun disconnect() = Unit
    }

    @Test
    fun `confirmed browser login is visible even when Spotify temporarily refuses profile access`() = runTest(testDispatcher) {
        val auth = StubSpotifyAuth(isClientConfigured = false, denial = 429)
        val store = InMemorySessionStore()
        val vm = webLoginViewModel(auth, store)
        vm.startSpotifyLogin()
        vm.onSpotifyPlayerSignedIn("web-token", "client-token")
        advanceUntilIdle()
        val state = vm.uiState.value
        assertTrue(state.hasSpotifyWebSession)
        assertEquals(SpotifyWebStatus.SIGNED_IN, state.spotifyWebStatus)
        assertEquals(false, state.showSpotifyLoginWebView)
        assertEquals(false, state.isVerifyingSpotify)
        assertEquals(false, state.isSourceConnected)
        assertEquals(false, state.canStartTransfer)
        assertNull(store.getSpotifyTokens())
        assertTrue(state.errorMessage.orEmpty().contains("más tarde"))
        assertEquals(1, auth.checks)
        vm.disconnectSpotify()
        assertEquals(false, vm.uiState.value.hasSpotifyWebSession)
        assertNull(vm.uiState.value.errorMessage)
    }

    @Test
    fun `player session with no API token closes the login without claiming playlist access`() = runTest(testDispatcher) {
        val auth = StubSpotifyAuth(isClientConfigured = false)
        val vm = webLoginViewModel(auth)
        vm.startSpotifyLogin()
        vm.onSpotifyPlayerSignedIn(null, null)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.hasSpotifyWebSession)
        assertEquals(false, vm.uiState.value.showSpotifyLoginWebView)
        assertEquals(false, vm.uiState.value.isSpotifyConnected)
        assertEquals(0, auth.checks)
        vm.startSpotifyLogin()
        vm.onSpotifyPlayerSignedIn("valid-web-token", "client-token")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isSpotifyConnected)
        assertEquals(1, vm.uiState.value.playlists.size)
        assertNull(vm.uiState.value.errorMessage)
    }

    private fun webLoginViewModel(
        auth: SpotifyAuthProvider,
        store: InMemorySessionStore = InMemorySessionStore(),
        hasCookie: Boolean = false
    ): MainViewModel {
        val spotify = StubClient(MusicProvider.SPOTIFY, listOf(PlaylistSummary("sp-web-1", "Web Rock", 3)))
        val ytm = StubClient(MusicProvider.YOUTUBE_MUSIC, emptyList())
        return MainViewModel(
            sessionStore = store,
            spotifyAuth = auth,
            spotifyClient = spotify,
            ytMusicClient = ytm,
            ytMusicVerifier = object : YouTubeMusicAccountVerifier {
                override suspend fun fetchAccountName(cookie: String, authUser: String): String = "YTM"
            },
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = testDispatcher,
            hasSpotifyWebCookie = hasCookie
        )
    }

    @Test
    fun `web login can retry the same session after a temporary error without duplicating requests`() = runTest(testDispatcher) {
        val auth = StubSpotifyAuth(isClientConfigured = false, failNextCheck = true)
        val vm = webLoginViewModel(auth)
        vm.startSpotifyLogin()
        repeat(5) { vm.onSpotifyPlayerSignedIn("valid-web-token", null) }
        advanceUntilIdle()
        assertEquals(1, auth.checks)
        assertEquals(false, vm.uiState.value.isSpotifyConnected)
        vm.startSpotifyLogin()
        vm.onSpotifyPlayerSignedIn("valid-web-token", null)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isSpotifyConnected)
        assertEquals(2, auth.checks)
    }

    @Test
    fun `closing web login ignores a pending check and late web callbacks`() = runTest(testDispatcher) {
        val auth = StubSpotifyAuth(isClientConfigured = false)
        val vm = webLoginViewModel(auth)
        vm.startSpotifyLogin()
        vm.onSpotifyPlayerSignedIn("valid-web-token", null)
        vm.dismissSpotifyLogin()
        vm.onSpotifyPlayerSignedIn("valid-web-token", "late-client")
        advanceUntilIdle()
        assertEquals(0, auth.checks)
        assertEquals(false, vm.uiState.value.isSpotifyConnected)
        assertEquals(false, vm.uiState.value.isVerifyingSpotify)
        assertTrue(vm.uiState.value.playlists.isEmpty())
    }

    @Test
    fun `startSpotifyLogin opens WebView when SPOTIFY_CLIENT_ID is blank and connects on valid token`() = runTest(testDispatcher) {
        val vm = webLoginViewModel(StubSpotifyAuth(isClientConfigured = false))
        val url = vm.startSpotifyLogin()
        assertNull(url)
        assertTrue(vm.uiState.value.showSpotifyLoginWebView)
        assertNull(vm.uiState.value.errorMessage)

        vm.onSpotifyPlayerSignedIn("anonymous-token", null)
        advanceUntilIdle()
        assertEquals(SpotifyWebStatus.COOKIE_DETECTED, vm.uiState.value.spotifyWebStatus)
        assertNull(vm.uiState.value.spotifyAccountName)

        vm.startSpotifyLogin()
        vm.onSpotifyPlayerSignedIn("valid-web-token", null)
        advanceUntilIdle()
        assertEquals("Spotify Web User", vm.uiState.value.spotifyAccountName)
        assertEquals(false, vm.uiState.value.showSpotifyLoginWebView)
        assertEquals("sp-web-1", vm.uiState.value.playlists.single().id)
    }

    @Test
    fun `web login is remembered only while the cookie exists and 403 never enables transfer`() = runTest(testDispatcher) {
        val store = InMemorySessionStore().apply {
            saveYouTubeMusicSession(YouTubeMusicSession("SAPISID=x", "0", "YTM User"))
        }
        val auth = StubSpotifyAuth(isClientConfigured = false, denial = 403)
        val vm = webLoginViewModel(auth, store, hasCookie = true)
        assertEquals(SpotifyWebStatus.COOKIE_DETECTED, vm.uiState.value.spotifyWebStatus)
        assertEquals(false, vm.uiState.value.isSpotifyConnected)
        vm.startSpotifyLogin()
        vm.onSpotifyPlayerSignedIn("web-token", "client-token")
        advanceUntilIdle()
        assertEquals(SpotifyWebStatus.ACCESS_DENIED, vm.uiState.value.spotifyWebStatus)
        assertEquals(false, vm.uiState.value.showSpotifyLoginWebView)
        assertNull(store.getSpotifyTokens())

        val reopened = webLoginViewModel(auth, store, hasCookie = true)
        assertEquals(SpotifyWebStatus.ACCESS_DENIED, reopened.uiState.value.spotifyWebStatus)
        assertTrue(reopened.uiState.value.isYtMusicConnected)
        assertEquals(false, reopened.uiState.value.copy(selectedPlaylistIds = setOf("1")).canStartTransfer)
        assertEquals(1, auth.checks)

        val noCookie = webLoginViewModel(auth, store)
        assertEquals(SpotifyWebStatus.NONE, noCookie.uiState.value.spotifyWebStatus)
        assertEquals(SpotifyWebStatus.NONE, store.spotifyWebStatus)
        assertTrue(noCookie.uiState.value.isYtMusicConnected)
    }

    @Test
    fun `expired player credentials do not pretend to give playlist access on restart`() = runTest(testDispatcher) {
        val store = InMemorySessionStore().apply {
            saveSpotifyTokens(SpotifyTokens("old", null, 1L, "old-id", "Old", isWebSession = true))
        }
        val vm = webLoginViewModel(StubSpotifyAuth(false), store, hasCookie = true)
        advanceUntilIdle()
        assertEquals(false, vm.uiState.value.isSpotifyConnected)
        assertTrue(vm.uiState.value.playlists.isEmpty())
        assertTrue(vm.uiState.value.hasSpotifyWebSession)
        assertNull(store.getSpotifyTokens())
    }

    @Test
    fun `configured OAuth keeps web cookie status visible without claiming profile access`() = runTest(testDispatcher) {
        val vm = webLoginViewModel(StubSpotifyAuth(true), hasCookie = true)
        assertEquals("https://accounts.spotify.com/authorize", vm.startSpotifyLogin())
        assertEquals(false, vm.uiState.value.showSpotifyLoginWebView)
        assertEquals(SpotifyWebStatus.COOKIE_DETECTED, vm.uiState.value.spotifyWebStatus)
        assertEquals(false, vm.uiState.value.isSpotifyConnected)
    }

    @Test
    fun `direction switch loads source playlists and executes transfer report`() = runTest(testDispatcher) {
        val store = InMemorySessionStore().apply {
            saveSpotifyTokens(SpotifyTokens("a", "r", Long.MAX_VALUE, "u1", "Spotify User"))
            saveYouTubeMusicSession(YouTubeMusicSession("SAPISID=x", "0", "YTM User"))
        }
        val spPlaylists = listOf(PlaylistSummary("sp-1", "Spotify Rock", 1))
        val ytmPlaylists = listOf(PlaylistSummary("yt-1", "YTM Chill", 1))
        val sampleTrack = TrackInfo("t1", "Song A", listOf("Artist A"), durationMs = 200_000L)

        val spotify = StubClient(MusicProvider.SPOTIFY, spPlaylists, listOf(sampleTrack))
        val ytm = StubClient(MusicProvider.YOUTUBE_MUSIC, ytmPlaylists, listOf(sampleTrack))
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = StubSpotifyAuth(isClientConfigured = true),
            spotifyClient = spotify,
            ytMusicClient = ytm,
            ytMusicVerifier = object : YouTubeMusicAccountVerifier {
                override suspend fun fetchAccountName(cookie: String, authUser: String): String = "YTM User"
            },
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = testDispatcher
        )

        advanceUntilIdle()
        assertEquals(spPlaylists, vm.uiState.value.playlists)

        vm.setDirection(TransferDirection.YTM_TO_SPOTIFY)
        advanceUntilIdle()
        assertEquals(ytmPlaylists, vm.uiState.value.playlists)

        vm.togglePlaylistSelection("yt-1")
        assertTrue(vm.uiState.value.canStartTransfer)

        vm.startTransfer()
        advanceUntilIdle()

        val report = vm.uiState.value.transferReport
        assertNotNull(report)
        assertEquals(TransferDirection.YTM_TO_SPOTIFY, report!!.direction)
        assertEquals(1, report.totalMatchedTracks)
        assertEquals(0, report.totalUnmatchedTracks)
    }

    @Test
    fun `loopback OAuth login receives local callback and connects Spotify`() = runBlocking {
        val loopback = InetAddress.getByName("127.0.0.1")
        val port = ServerSocket(0, 1, loopback).use { it.localPort }
        val redirectUri = "http://127.0.0.1:$port/callback"
        val authUrl = "https://accounts.spotify.com/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("redirect_uri", redirectUri)
            .addQueryParameter("state", "test-state")
            .build()
            .toString()

        val auth = StubSpotifyAuth(
            isClientConfigured = true,
            authorizationUrl = authUrl,
            onHandleRedirect = {
                Result.success(
                    SpotifyTokens(
                        accessToken = "access-1",
                        refreshToken = "refresh-1",
                        expiresAtEpochMs = Long.MAX_VALUE,
                        userId = "u-loopback",
                        displayName = "Loopback User"
                    )
                )
            }
        )
        val spotify = StubClient(MusicProvider.SPOTIFY, listOf(PlaylistSummary("sp-1", "Mix", 3)))
        val ytm = StubClient(MusicProvider.YOUTUBE_MUSIC, emptyList())
        val vm = MainViewModel(
            sessionStore = InMemorySessionStore(),
            spotifyAuth = auth,
            spotifyClient = spotify,
            ytMusicClient = ytm,
            ytMusicVerifier = object : YouTubeMusicAccountVerifier {
                override suspend fun fetchAccountName(cookie: String, authUser: String): String = "YTM"
            },
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = Dispatchers.IO
        )

        assertEquals(authUrl, vm.startSpotifyLogin())

        val httpResponse = Socket(loopback, port).use { client ->
            client.soTimeout = 3000
            client.getOutputStream().write(
                "GET /callback?code=ok&state=test-state HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n"
                    .toByteArray()
            )
            client.getInputStream().bufferedReader().readText()
        }
        assertTrue(httpResponse.contains("Location: syncmusic://spotify-callback"))

        withTimeout(5_000) {
            while (!vm.uiState.value.isSpotifyConnected) {
                delay(20)
            }
        }
        assertEquals("Loopback User", vm.uiState.value.spotifyAccountName)
        assertEquals(listOf("$redirectUri?code=ok&state=test-state"), auth.handledRedirects)
        vm.disconnectSpotify()
    }

    @Test
    fun `disconnecting Spotify closes an active loopback listener`() = runBlocking {
        val loopback = InetAddress.getByName("127.0.0.1")
        val port = ServerSocket(0, 1, loopback).use { it.localPort }
        val authUrl = "https://accounts.spotify.com/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("redirect_uri", "http://127.0.0.1:$port/callback")
            .addQueryParameter("state", "disconnect-state")
            .build()
            .toString()

        val spotify = StubClient(MusicProvider.SPOTIFY, emptyList())
        val ytm = StubClient(MusicProvider.YOUTUBE_MUSIC, emptyList())
        val vm = MainViewModel(
            sessionStore = InMemorySessionStore(),
            spotifyAuth = StubSpotifyAuth(isClientConfigured = true, authorizationUrl = authUrl),
            spotifyClient = spotify,
            ytMusicClient = ytm,
            ytMusicVerifier = object : YouTubeMusicAccountVerifier {
                override suspend fun fetchAccountName(cookie: String, authUser: String): String = "YTM"
            },
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = Dispatchers.IO
        )

        assertEquals(authUrl, vm.startSpotifyLogin())
        vm.disconnectSpotify()

        ServerSocket(port, 1, loopback).use { rebind ->
            assertEquals(port, rebind.localPort)
        }
    }
}
