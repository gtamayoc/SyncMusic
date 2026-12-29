package com.giutaca123.syncmusic.ui

import android.content.Intent
import com.giutaca123.syncmusic.data.session.InMemorySessionStore
import com.giutaca123.syncmusic.data.spotify.SpotifyAuthProvider
import com.giutaca123.syncmusic.data.ytmusic.YouTubeAccountVerifier
import com.giutaca123.syncmusic.data.ytmusic.YouTubeAuthProvider
import com.giutaca123.syncmusic.data.ytmusic.YouTubeAuthRequestResult
import com.giutaca123.syncmusic.data.ytmusic.YouTubeChannelInfo
import com.giutaca123.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_ID
import com.giutaca123.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_NAME
import com.giutaca123.syncmusic.domain.model.MusicProvider
import com.giutaca123.syncmusic.domain.model.PlaylistSummary
import com.giutaca123.syncmusic.domain.model.PlaylistTransferMode
import com.giutaca123.syncmusic.domain.model.SpotifyTokens
import com.giutaca123.syncmusic.domain.model.TrackInfo
import com.giutaca123.syncmusic.domain.model.TransferDirection
import com.giutaca123.syncmusic.domain.model.YouTubeAuthSession
import com.giutaca123.syncmusic.domain.repository.MusicServiceClient
import com.giutaca123.syncmusic.domain.transfer.PlaylistTransferService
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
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
        playlists: List<PlaylistSummary>,
        private val tracks: List<TrackInfo> = emptyList(),
        private val tracksByPlaylist: Map<String, List<TrackInfo>> = emptyMap(),
        private val failDeleteIds: Set<String> = emptySet()
    ) : MusicServiceClient {
        val currentPlaylists = playlists.toMutableList()
        val deletedIds = mutableListOf<String>()
        val createdPlaylists = mutableListOf<Triple<String, String, List<String>>>()
        val addedTracks = mutableListOf<Pair<String, List<String>>>()

        override suspend fun listPlaylists(): List<PlaylistSummary> = currentPlaylists.toList()
        override suspend fun getPlaylistTracks(playlistId: String): List<TrackInfo> =
            tracksByPlaylist[playlistId] ?: tracks
        override suspend fun searchCandidates(track: TrackInfo): List<TrackInfo> = listOf(track.copy(id = "dest-${track.id}"))
        override suspend fun createPlaylistWithTracks(name: String, description: String, trackIds: List<String>): String {
            createdPlaylists += Triple(name, description, trackIds)
            return "new-id-${createdPlaylists.size}"
        }
        override suspend fun addTracksToPlaylist(playlistId: String, trackIds: List<String>) {
            addedTracks += playlistId to trackIds
        }
        override suspend fun deletePlaylist(playlistId: String) {
            if (playlistId in failDeleteIds) throw IOException("No se pudo borrar $playlistId")
            deletedIds += playlistId
            currentPlaylists.removeAll { it.id == playlistId }
        }
    }

    private class StubSpotifyAuth(
        override val isClientConfigured: Boolean,
        private val authorizationUrl: String = "https://accounts.spotify.com/authorize",
        private val onHandleRedirect: (String) -> Result<SpotifyTokens> = {
            Result.failure(UnsupportedOperationException())
        }
    ) : SpotifyAuthProvider {
        val handledRedirects = mutableListOf<String>()
        var disconnected = false

        override fun buildAuthorizationUrl(): String = authorizationUrl
        override suspend fun handleRedirectUrl(redirectUrl: String): Result<SpotifyTokens> {
            handledRedirects += redirectUrl
            return onHandleRedirect(redirectUrl)
        }

        override suspend fun getValidTokens(forceRefresh: Boolean): SpotifyTokens =
            throw UnsupportedOperationException()

        override fun disconnect() {
            disconnected = true
        }
    }

    private class StubYouTubeAuth(
        private val store: InMemorySessionStore,
        private val result: YouTubeAuthRequestResult = YouTubeAuthRequestResult.Authorized("yt-tok")
    ) : YouTubeAuthProvider {
        var disconnected = false

        override suspend fun requestAuthorization(): YouTubeAuthRequestResult = result
        override fun extractAccessTokenFromIntent(data: Intent?): String? = "yt-tok"
        override suspend fun saveAuthorizedSession(
            accessToken: String,
            displayName: String,
            channelId: String?
        ): YouTubeAuthSession {
            val session = YouTubeAuthSession(accessToken, Long.MAX_VALUE, displayName, channelId)
            store.saveYouTubeAuthSession(session)
            return session
        }

        override suspend fun getValidAccessToken(forceRefresh: Boolean): String = "yt-tok"
        override suspend fun disconnect() {
            disconnected = true
            store.clearYouTubeAuthSession()
        }
    }

    private val verifier = object : YouTubeAccountVerifier {
        override suspend fun fetchAccountInfo(accessToken: String): YouTubeChannelInfo =
            YouTubeChannelInfo(id = "UC1", title = "Mi Canal YT")
    }

    @Test
    fun `startSpotifyLogin returns error when SPOTIFY_CLIENT_ID is blank`() = runTest(testDispatcher) {
        val store = InMemorySessionStore()
        val spotify = StubClient(MusicProvider.SPOTIFY, emptyList())
        val ytm = StubClient(MusicProvider.YOUTUBE_MUSIC, emptyList())
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = StubSpotifyAuth(isClientConfigured = false),
            spotifyClient = spotify,
            ytMusicAuth = StubYouTubeAuth(store),
            ytMusicClient = ytm,
            ytMusicVerifier = verifier,
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = testDispatcher
        )

        val url = vm.startSpotifyLogin()
        assertNull(url)
        assertTrue(vm.uiState.value.errorMessage.orEmpty().contains("SPOTIFY_CLIENT_ID"))
    }

    @Test
    fun `YouTube direct authorization verifies channel saves session and loads playlists on YTM source`() = runTest(testDispatcher) {
        val store = InMemorySessionStore()
        val ytAuth = StubYouTubeAuth(store)
        val spotify = StubClient(MusicProvider.SPOTIFY, emptyList())
        val ytm = StubClient(
            MusicProvider.YOUTUBE_MUSIC,
            listOf(PlaylistSummary("yt-p1", "YT Mix"))
        )
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = StubSpotifyAuth(isClientConfigured = true),
            spotifyClient = spotify,
            ytMusicAuth = ytAuth,
            ytMusicClient = ytm,
            ytMusicVerifier = verifier,
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = testDispatcher
        )

        vm.setDirection(TransferDirection.YTM_TO_SPOTIFY)
        vm.startYtMusicLogin { error("Unexpected resolution") }
        advanceUntilIdle()

        assertEquals("Mi Canal YT", vm.uiState.value.ytMusicAccountName)
        assertEquals(listOf("yt-p1"), vm.uiState.value.playlists.map { it.id })

        vm.disconnectYtMusic()
        advanceUntilIdle()
        assertTrue(ytAuth.disconnected)
        assertNull(vm.uiState.value.ytMusicAccountName)
        assertTrue(vm.uiState.value.playlists.isEmpty())
    }

    @Test
    fun `deleteSelectedPlaylists ignores Liked Songs handles partial failures and removes deleted items`() = runTest(testDispatcher) {
        val store = InMemorySessionStore().apply {
            saveSpotifyTokens(SpotifyTokens("tok", "ref", Long.MAX_VALUE, "u1", "Spotify User"))
        }
        val spotify = StubClient(
            MusicProvider.SPOTIFY,
            listOf(
                PlaylistSummary(LIKED_SONGS_PLAYLIST_ID, LIKED_SONGS_PLAYLIST_NAME, isLikedSongs = true),
                PlaylistSummary("pl-1", "Borrar OK"),
                PlaylistSummary("pl-2", "Borrar Falla")
            ),
            failDeleteIds = setOf("pl-2")
        )
        val ytm = StubClient(MusicProvider.YOUTUBE_MUSIC, emptyList())
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = StubSpotifyAuth(isClientConfigured = true),
            spotifyClient = spotify,
            ytMusicAuth = StubYouTubeAuth(store),
            ytMusicClient = ytm,
            ytMusicVerifier = verifier,
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        vm.selectAllPlaylists()
        assertTrue(vm.uiState.value.canDeleteSelected)
        assertEquals(listOf("pl-1", "pl-2"), vm.uiState.value.deletableSelectedPlaylists.map { it.id })

        vm.deleteSelectedPlaylists()
        advanceUntilIdle()

        assertEquals(listOf("pl-1"), spotify.deletedIds)
        assertFalse(vm.uiState.value.isDeletingPlaylists)
        assertEquals(listOf(LIKED_SONGS_PLAYLIST_ID, "pl-2"), vm.uiState.value.playlists.map { it.id })
        assertTrue(vm.uiState.value.errorMessage.orEmpty().contains("1 de 2"))
    }

    @Test
    fun `switch direction clears previous selection and executes end to end transfer`() = runTest(testDispatcher) {
        val store = InMemorySessionStore().apply {
            saveSpotifyTokens(SpotifyTokens("tok", "ref", Long.MAX_VALUE, "u1", "Spotify User"))
            saveYouTubeAuthSession(YouTubeAuthSession("yt", Long.MAX_VALUE, "YT User"))
        }
        val spotify = StubClient(
            MusicProvider.SPOTIFY,
            listOf(PlaylistSummary("sp-1", "Rock"), PlaylistSummary("sp-2", "Pop")),
            listOf(TrackInfo("t1", "Song", listOf("Artist")))
        )
        val ytm = StubClient(
            MusicProvider.YOUTUBE_MUSIC,
            listOf(PlaylistSummary("yt-1", "Chill")),
            listOf(TrackInfo("t2", "Track", listOf("Singer")))
        )
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = StubSpotifyAuth(isClientConfigured = true),
            spotifyClient = spotify,
            ytMusicAuth = StubYouTubeAuth(store),
            ytMusicClient = ytm,
            ytMusicVerifier = verifier,
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        assertEquals(2, vm.uiState.value.playlists.size)
        vm.togglePlaylistSelection("sp-1")
        vm.startTransfer()
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.transferReport)
        assertEquals(1, vm.uiState.value.transferReport?.totalMatchedTracks)

        vm.setDirection(TransferDirection.YTM_TO_SPOTIFY)
        advanceUntilIdle()
        assertEquals(listOf("yt-1"), vm.uiState.value.playlists.map { it.id })
        assertTrue(vm.uiState.value.selectedPlaylistIds.isEmpty())
    }

    @Test
    fun `loopback OAuth login receives local callback and connects Spotify`() = runTest(testDispatcher) {
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val callback = "http://127.0.0.1:$port/callback"
        val authUrl = "https://accounts.spotify.com/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("redirect_uri", callback)
            .addQueryParameter("state", "expected-state")
            .build()
            .toString()
        val store = InMemorySessionStore()
        val auth = StubSpotifyAuth(
            isClientConfigured = true,
            authorizationUrl = authUrl,
            onHandleRedirect = {
                Result.success(SpotifyTokens("acc", "ref", Long.MAX_VALUE, "u1", "OAuth User"))
            }
        )
        val spotify = StubClient(MusicProvider.SPOTIFY, listOf(PlaylistSummary("sp-1", "Rock")))
        val ytm = StubClient(MusicProvider.YOUTUBE_MUSIC, emptyList())
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = auth,
            spotifyClient = spotify,
            ytMusicAuth = StubYouTubeAuth(store),
            ytMusicClient = ytm,
            ytMusicVerifier = verifier,
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = Dispatchers.IO
        )

        assertEquals(authUrl, vm.startSpotifyLogin())
        val response = runBlocking(Dispatchers.IO) {
            Socket("127.0.0.1", port).use { socket ->
                socket.soTimeout = 5_000
                val out = socket.getOutputStream()
                out.write(
                    (
                        "GET /callback?code=code-1&state=expected-state HTTP/1.1\r\n" +
                            "Host: 127.0.0.1:$port\r\n" +
                            "Connection: close\r\n\r\n"
                        ).toByteArray(Charsets.US_ASCII)
                )
                out.flush()
                socket.getInputStream().bufferedReader(Charsets.US_ASCII).readText()
            }
        }
        assertTrue(response.contains("syncmusic://spotify-callback"))
        runBlocking {
            withTimeout(5_000L) {
                while (vm.uiState.value.spotifyAccountName == null) {
                    delay(20)
                }
            }
        }
        assertEquals(listOf("$callback?code=code-1&state=expected-state"), auth.handledRedirects)
        assertEquals("OAuth User", vm.uiState.value.spotifyAccountName)
    }

    @Test
    fun `disconnecting Spotify closes an active loopback listener`() = runTest(testDispatcher) {
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val authUrl = "https://accounts.spotify.com/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("redirect_uri", "http://127.0.0.1:$port/callback")
            .addQueryParameter("state", "expected-state")
            .build()
            .toString()
        val store = InMemorySessionStore()
        val auth = StubSpotifyAuth(isClientConfigured = true, authorizationUrl = authUrl)
        val spotify = StubClient(MusicProvider.SPOTIFY, emptyList())
        val ytm = StubClient(MusicProvider.YOUTUBE_MUSIC, emptyList())
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = auth,
            spotifyClient = spotify,
            ytMusicAuth = StubYouTubeAuth(store),
            ytMusicClient = ytm,
            ytMusicVerifier = verifier,
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = Dispatchers.IO
        )

        assertEquals(authUrl, vm.startSpotifyLogin())
        vm.disconnectSpotify()
        advanceUntilIdle()
        assertTrue(auth.disconnected)
        withTimeout(1_000L) {
            ServerSocket(port, 1, InetAddress.getByName("127.0.0.1")).use { }
        }
    }

    @Test
    fun `loopback OAuth waits for app foreground before exchanging authorization code`() = runTest(testDispatcher) {
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val callback = "http://127.0.0.1:$port/callback"
        val authUrl = "https://accounts.spotify.com/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("redirect_uri", callback)
            .addQueryParameter("state", "expected-state")
            .build()
            .toString()
        val store = InMemorySessionStore()
        val auth = StubSpotifyAuth(
            isClientConfigured = true,
            authorizationUrl = authUrl,
            onHandleRedirect = {
                Result.success(SpotifyTokens("acc-fg", "ref-fg", Long.MAX_VALUE, "u-fg", "FG User"))
            }
        )
        val spotify = StubClient(MusicProvider.SPOTIFY, listOf(PlaylistSummary("sp-1", "Rock")))
        val ytm = StubClient(MusicProvider.YOUTUBE_MUSIC, emptyList())
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = auth,
            spotifyClient = spotify,
            ytMusicAuth = StubYouTubeAuth(store),
            ytMusicClient = ytm,
            ytMusicVerifier = verifier,
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = Dispatchers.IO
        )

        vm.onForegroundChanged(false)
        assertEquals(authUrl, vm.startSpotifyLogin())
        runBlocking(Dispatchers.IO) {
            Socket("127.0.0.1", port).use { socket ->
                socket.soTimeout = 5_000
                val out = socket.getOutputStream()
                out.write(
                    (
                        "GET /callback?code=code-fg&state=expected-state HTTP/1.1\r\n" +
                            "Host: 127.0.0.1:$port\r\n" +
                            "Connection: close\r\n\r\n"
                        ).toByteArray(Charsets.US_ASCII)
                )
                out.flush()
                socket.getInputStream().bufferedReader(Charsets.US_ASCII).readText()
            }
        }
        // Give the loopback coroutine a brief moment: while still in background, exchange must NOT have started.
        runBlocking { delay(250) }
        assertTrue("Expected redirect exchange to wait for foreground", auth.handledRedirects.isEmpty())

        vm.onForegroundChanged(true)
        runBlocking {
            withTimeout(5_000L) {
                while (vm.uiState.value.spotifyAccountName == null) {
                    delay(20)
                }
            }
        }
        assertEquals(listOf("$callback?code=code-fg&state=expected-state"), auth.handledRedirects)
        assertEquals("FG User", vm.uiState.value.spotifyAccountName)
    }

    @Test
    fun `startTransfer detects duplicate name ignoring case and whitespace and resolves UpdateExisting`() = runTest(testDispatcher) {
        val store = InMemorySessionStore().apply {
            saveSpotifyTokens(SpotifyTokens("tok", "ref", Long.MAX_VALUE, "u1", "Spotify User"))
            saveYouTubeAuthSession(YouTubeAuthSession("yt", Long.MAX_VALUE, "YT User"))
        }
        val t1 = TrackInfo("t1", "Song One", listOf("Artist"))
        val t2 = TrackInfo("t2", "Song Two", listOf("Artist"))
        val spotify = StubClient(
            MusicProvider.SPOTIFY,
            listOf(PlaylistSummary("sp-salir", "Salir 2.0", trackCount = 2)),
            tracksByPlaylist = mapOf("sp-salir" to listOf(t1, t2))
        )
        val ytm = StubClient(
            MusicProvider.YOUTUBE_MUSIC,
            listOf(
                PlaylistSummary("yt-old", "  salir   2.0 ", trackCount = 1),
                PlaylistSummary("yt-big", "SALIR 2.0", trackCount = 12)
            ),
            tracksByPlaylist = mapOf("yt-big" to listOf(TrackInfo("dest-t1", "Song One", listOf("Artist"))))
        )
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = StubSpotifyAuth(isClientConfigured = true),
            spotifyClient = spotify,
            ytMusicAuth = StubYouTubeAuth(store),
            ytMusicClient = ytm,
            ytMusicVerifier = verifier,
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        vm.togglePlaylistSelection("sp-salir")
        vm.startTransfer()
        advanceUntilIdle()

        val pending = vm.uiState.value.pendingConflicts
        assertNotNull(pending)
        assertEquals(1, pending!!.conflicts.size)
        assertEquals("yt-big", pending.currentConflict.primaryExistingPlaylist.id)
        assertEquals(listOf("yt-big", "yt-old"), pending.currentConflict.existingPlaylists.map { it.id })
        assertEquals(2, pending.currentConflict.duplicateCount)
        assertNull(vm.uiState.value.transferReport)

        vm.resolveCurrentPlaylistConflict(
            PlaylistTransferMode.UpdateExisting(
                targetPlaylistId = "yt-big",
                targetPlaylistName = "SALIR 2.0"
            )
        )
        advanceUntilIdle()

        assertNull(vm.uiState.value.pendingConflicts)
        assertTrue(ytm.createdPlaylists.isEmpty())
        assertEquals(listOf("yt-big" to listOf("dest-t2")), ytm.addedTracks)
        val outcome = vm.uiState.value.transferReport!!.outcomes.single()
        assertTrue(outcome.wasUpdated)
        assertEquals(1, outcome.addedCount)
        assertEquals(1, outcome.alreadyPresentCount)
    }

    @Test
    fun `resolveCurrentPlaylistConflict supports CreateNew CreateWithName multiple conflicts and cancel`() = runTest(testDispatcher) {
        val store = InMemorySessionStore().apply {
            saveSpotifyTokens(SpotifyTokens("tok", "ref", Long.MAX_VALUE, "u1", "Spotify User"))
            saveYouTubeAuthSession(YouTubeAuthSession("yt", Long.MAX_VALUE, "YT User"))
        }
        val spotify = StubClient(
            MusicProvider.SPOTIFY,
            listOf(
                PlaylistSummary("sp-1", "Mix A"),
                PlaylistSummary("sp-2", "Mix B")
            ),
            tracks = listOf(TrackInfo("t1", "Song", listOf("Artist")))
        )
        val ytm = StubClient(
            MusicProvider.YOUTUBE_MUSIC,
            listOf(
                PlaylistSummary("yt-1", "Mix A"),
                PlaylistSummary("yt-2", "Mix B")
            )
        )
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = StubSpotifyAuth(isClientConfigured = true),
            spotifyClient = spotify,
            ytMusicAuth = StubYouTubeAuth(store),
            ytMusicClient = ytm,
            ytMusicVerifier = verifier,
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        vm.selectAllPlaylists()
        vm.startTransfer()
        advanceUntilIdle()

        // Cancel clears pendingConflicts without transferring
        assertNotNull(vm.uiState.value.pendingConflicts)
        vm.cancelConflictResolution()
        assertNull(vm.uiState.value.pendingConflicts)
        assertTrue(ytm.createdPlaylists.isEmpty())

        // Start again and resolve both sequentially
        vm.startTransfer()
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.pendingConflicts!!.currentIndex)
        vm.resolveCurrentPlaylistConflict(PlaylistTransferMode.CreateNew)
        assertEquals(1, vm.uiState.value.pendingConflicts!!.currentIndex)
        vm.resolveCurrentPlaylistConflict(PlaylistTransferMode.CreateWithName("Mix B (2)"))
        advanceUntilIdle()

        assertNull(vm.uiState.value.pendingConflicts)
        assertEquals(listOf("Mix A", "Mix B (2)"), ytm.createdPlaylists.map { it.first })
        assertNotNull(vm.uiState.value.transferReport)
    }

    @Test
    fun `startTransfer ignores virtual Liked Songs playlist on destination for conflict detection`() = runTest(testDispatcher) {
        val store = InMemorySessionStore().apply {
            saveSpotifyTokens(SpotifyTokens("tok", "ref", Long.MAX_VALUE, "u1", "Spotify User"))
            saveYouTubeAuthSession(YouTubeAuthSession("yt", Long.MAX_VALUE, "YT User"))
        }
        val spotify = StubClient(
            MusicProvider.SPOTIFY,
            listOf(PlaylistSummary(LIKED_SONGS_PLAYLIST_ID, LIKED_SONGS_PLAYLIST_NAME, isLikedSongs = true)),
            tracks = listOf(TrackInfo("t1", "Song", listOf("Artist")))
        )
        val ytm = StubClient(
            MusicProvider.YOUTUBE_MUSIC,
            listOf(PlaylistSummary(LIKED_SONGS_PLAYLIST_ID, LIKED_SONGS_PLAYLIST_NAME, isLikedSongs = true))
        )
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = StubSpotifyAuth(isClientConfigured = true),
            spotifyClient = spotify,
            ytMusicAuth = StubYouTubeAuth(store),
            ytMusicClient = ytm,
            ytMusicVerifier = verifier,
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        vm.togglePlaylistSelection(LIKED_SONGS_PLAYLIST_ID)
        vm.startTransfer()
        advanceUntilIdle()

        assertNull(vm.uiState.value.pendingConflicts)
        assertEquals(listOf(LIKED_SONGS_PLAYLIST_NAME), ytm.createdPlaylists.map { it.first })
        assertNotNull(vm.uiState.value.transferReport)
    }

    @Test
    fun `suggestAlternativePlaylistName skips existing numbered suffixes`() {
        val existing = setOf("salir 2.0", "salir 2.0 (2)")
        assertEquals("Salir 2.0 (3)", suggestAlternativePlaylistName("Salir 2.0", existing))
    }

    @Test
    fun `deleteConflictPlaylists deletes 2 of 3 duplicates leaving 1 then updates the remaining one`() = runTest(testDispatcher) {
        val store = InMemorySessionStore().apply {
            saveSpotifyTokens(SpotifyTokens("tok", "ref", Long.MAX_VALUE, "u1", "Spotify User"))
            saveYouTubeAuthSession(YouTubeAuthSession("yt", Long.MAX_VALUE, "YT User"))
        }
        val t1 = TrackInfo("t1", "Song One", listOf("Artist"))
        val t2 = TrackInfo("t2", "Song Two", listOf("Artist"))
        val spotify = StubClient(
            MusicProvider.SPOTIFY,
            listOf(PlaylistSummary("sp-salir", "Salir 2.0", trackCount = 2)),
            tracksByPlaylist = mapOf("sp-salir" to listOf(t1, t2))
        )
        val ytm = StubClient(
            MusicProvider.YOUTUBE_MUSIC,
            listOf(
                PlaylistSummary("yt-0", "Salir 2.0", trackCount = 0),
                PlaylistSummary("yt-12", "Salir 2.0", trackCount = 12),
                PlaylistSummary("yt-5", "Salir 2.0", trackCount = 5)
            ),
            tracksByPlaylist = mapOf("yt-12" to listOf(TrackInfo("dest-t1", "Song One", listOf("Artist"))))
        )
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = StubSpotifyAuth(isClientConfigured = true),
            spotifyClient = spotify,
            ytMusicAuth = StubYouTubeAuth(store),
            ytMusicClient = ytm,
            ytMusicVerifier = verifier,
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        vm.togglePlaylistSelection("sp-salir")
        vm.startTransfer()
        advanceUntilIdle()

        val initial = vm.uiState.value.pendingConflicts!!
        assertEquals(listOf("yt-12", "yt-5", "yt-0"), initial.currentConflict.existingPlaylists.map { it.id })

        vm.deleteConflictPlaylists(setOf("yt-5", "yt-0"))
        advanceUntilIdle()

        assertEquals(listOf("yt-5", "yt-0"), ytm.deletedIds)
        val afterDelete = vm.uiState.value.pendingConflicts!!
        assertFalse(afterDelete.isDeleting)
        assertEquals(listOf("yt-12"), afterDelete.currentConflict.existingPlaylists.map { it.id })
        assertNotNull(afterDelete.feedbackMessage)
        assertNull(afterDelete.errorMessage)

        vm.resolveCurrentPlaylistConflict(
            PlaylistTransferMode.UpdateExisting("yt-12", "Salir 2.0")
        )
        advanceUntilIdle()

        assertNull(vm.uiState.value.pendingConflicts)
        assertTrue(ytm.createdPlaylists.isEmpty())
        assertEquals(listOf("yt-12" to listOf("dest-t2")), ytm.addedTracks)
        assertTrue(vm.uiState.value.transferReport!!.outcomes.single().wasUpdated)
    }

    @Test
    fun `deleteConflictPlaylists deleting all duplicates creates fresh playlist immediately`() = runTest(testDispatcher) {
        val store = InMemorySessionStore().apply {
            saveSpotifyTokens(SpotifyTokens("tok", "ref", Long.MAX_VALUE, "u1", "Spotify User"))
            saveYouTubeAuthSession(YouTubeAuthSession("yt", Long.MAX_VALUE, "YT User"))
        }
        val spotify = StubClient(
            MusicProvider.SPOTIFY,
            listOf(PlaylistSummary("sp-salir", "Salir 2.0", trackCount = 1)),
            tracks = listOf(TrackInfo("t1", "Song One", listOf("Artist")))
        )
        val ytm = StubClient(
            MusicProvider.YOUTUBE_MUSIC,
            listOf(
                PlaylistSummary("yt-1", "Salir 2.0", trackCount = 3),
                PlaylistSummary("yt-2", "Salir 2.0", trackCount = 1)
            )
        )
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = StubSpotifyAuth(isClientConfigured = true),
            spotifyClient = spotify,
            ytMusicAuth = StubYouTubeAuth(store),
            ytMusicClient = ytm,
            ytMusicVerifier = verifier,
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        vm.togglePlaylistSelection("sp-salir")
        vm.startTransfer()
        advanceUntilIdle()

        vm.deleteConflictPlaylists(setOf("yt-1", "yt-2"))
        advanceUntilIdle()

        assertEquals(listOf("yt-1", "yt-2"), ytm.deletedIds)
        assertNull(vm.uiState.value.pendingConflicts)
        assertEquals(listOf("Salir 2.0"), ytm.createdPlaylists.map { it.first })
        assertNotNull(vm.uiState.value.transferReport)
    }

    @Test
    fun `deleteConflictPlaylists deleting all on first conflict advances to second conflict cleanly`() = runTest(testDispatcher) {
        val store = InMemorySessionStore().apply {
            saveSpotifyTokens(SpotifyTokens("tok", "ref", Long.MAX_VALUE, "u1", "Spotify User"))
            saveYouTubeAuthSession(YouTubeAuthSession("yt", Long.MAX_VALUE, "YT User"))
        }
        val spotify = StubClient(
            MusicProvider.SPOTIFY,
            listOf(
                PlaylistSummary("sp-1", "Mix A"),
                PlaylistSummary("sp-2", "Mix B")
            ),
            tracks = listOf(TrackInfo("t1", "Song", listOf("Artist")))
        )
        val ytm = StubClient(
            MusicProvider.YOUTUBE_MUSIC,
            listOf(
                PlaylistSummary("yt-a", "Mix A", trackCount = 4),
                PlaylistSummary("yt-b", "Mix B", trackCount = 6)
            )
        )
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = StubSpotifyAuth(isClientConfigured = true),
            spotifyClient = spotify,
            ytMusicAuth = StubYouTubeAuth(store),
            ytMusicClient = ytm,
            ytMusicVerifier = verifier,
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        vm.selectAllPlaylists()
        vm.startTransfer()
        advanceUntilIdle()

        vm.deleteConflictPlaylists(setOf("yt-a"))
        advanceUntilIdle()

        val nextPending = vm.uiState.value.pendingConflicts!!
        assertEquals(0, nextPending.currentIndex)
        assertEquals("sp-2", nextPending.currentConflict.sourcePlaylist.id)
        assertEquals(PlaylistTransferMode.CreateNew, nextPending.resolvedModes["sp-1"])
        assertNotNull(nextPending.feedbackMessage)

        vm.resolveCurrentPlaylistConflict(PlaylistTransferMode.UpdateExisting("yt-b", "Mix B"))
        advanceUntilIdle()

        assertNull(vm.uiState.value.pendingConflicts)
        assertEquals(listOf("Mix A"), ytm.createdPlaylists.map { it.first })
        assertEquals(listOf("yt-b" to listOf("dest-t1")), ytm.addedTracks)
        assertNotNull(vm.uiState.value.transferReport)
    }

    @Test
    fun `deleteConflictPlaylists keeps failed playlist and reports error on partial failure`() = runTest(testDispatcher) {
        val store = InMemorySessionStore().apply {
            saveSpotifyTokens(SpotifyTokens("tok", "ref", Long.MAX_VALUE, "u1", "Spotify User"))
            saveYouTubeAuthSession(YouTubeAuthSession("yt", Long.MAX_VALUE, "YT User"))
        }
        val spotify = StubClient(
            MusicProvider.SPOTIFY,
            listOf(PlaylistSummary("sp-salir", "Salir 2.0"))
        )
        val ytm = StubClient(
            MusicProvider.YOUTUBE_MUSIC,
            listOf(
                PlaylistSummary("yt-ok", "Salir 2.0", trackCount = 5),
                PlaylistSummary("yt-fail", "Salir 2.0", trackCount = 2)
            ),
            failDeleteIds = setOf("yt-fail")
        )
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = StubSpotifyAuth(isClientConfigured = true),
            spotifyClient = spotify,
            ytMusicAuth = StubYouTubeAuth(store),
            ytMusicClient = ytm,
            ytMusicVerifier = verifier,
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        vm.togglePlaylistSelection("sp-salir")
        vm.startTransfer()
        advanceUntilIdle()

        vm.deleteConflictPlaylists(setOf("yt-ok", "yt-fail"))
        advanceUntilIdle()

        assertEquals(listOf("yt-ok"), ytm.deletedIds)
        val pending = vm.uiState.value.pendingConflicts!!
        assertEquals(listOf("yt-fail"), pending.currentConflict.existingPlaylists.map { it.id })
        assertTrue(pending.errorMessage.orEmpty().contains("1 de 2"))
        assertNull(vm.uiState.value.transferReport)
    }

    @Test
    fun `resolveCurrentPlaylistConflict updates explicitly chosen non-primary duplicate`() = runTest(testDispatcher) {
        val store = InMemorySessionStore().apply {
            saveSpotifyTokens(SpotifyTokens("tok", "ref", Long.MAX_VALUE, "u1", "Spotify User"))
            saveYouTubeAuthSession(YouTubeAuthSession("yt", Long.MAX_VALUE, "YT User"))
        }
        val spotify = StubClient(
            MusicProvider.SPOTIFY,
            listOf(PlaylistSummary("sp-salir", "Salir 2.0")),
            tracks = listOf(TrackInfo("t1", "Song One", listOf("Artist")))
        )
        val ytm = StubClient(
            MusicProvider.YOUTUBE_MUSIC,
            listOf(
                PlaylistSummary("yt-big", "Salir 2.0", trackCount = 10),
                PlaylistSummary("yt-small", "Salir 2.0", trackCount = 2)
            )
        )
        val vm = MainViewModel(
            sessionStore = store,
            spotifyAuth = StubSpotifyAuth(isClientConfigured = true),
            spotifyClient = spotify,
            ytMusicAuth = StubYouTubeAuth(store),
            ytMusicClient = ytm,
            ytMusicVerifier = verifier,
            transferService = PlaylistTransferService(spotify, ytm),
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        vm.togglePlaylistSelection("sp-salir")
        vm.startTransfer()
        advanceUntilIdle()

        vm.resolveCurrentPlaylistConflict(PlaylistTransferMode.UpdateExisting("yt-small", "Salir 2.0"))
        advanceUntilIdle()

        assertTrue(ytm.createdPlaylists.isEmpty())
        assertEquals(listOf("yt-small" to listOf("dest-t1")), ytm.addedTracks)
        assertEquals("yt-small", vm.uiState.value.transferReport!!.outcomes.single().destinationPlaylistId)
    }
}
