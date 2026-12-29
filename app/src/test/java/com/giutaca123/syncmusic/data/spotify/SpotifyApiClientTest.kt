package com.giutaca123.syncmusic.data.spotify

import com.giutaca123.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_ID
import com.giutaca123.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_NAME
import com.giutaca123.syncmusic.domain.model.SpotifyTokens
import com.giutaca123.syncmusic.domain.model.TrackInfo
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SpotifyApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: SpotifyApiClient
    private val recordedDelays = mutableListOf<Long>()

    private val fakeAuth = object : SpotifyAuthProvider {
        override val isClientConfigured: Boolean = true
        override fun buildAuthorizationUrl(): String = "https://example.com"
        override suspend fun handleRedirectUrl(redirectUrl: String): Result<SpotifyTokens> =
            Result.failure(UnsupportedOperationException())

        override suspend fun getValidTokens(forceRefresh: Boolean): SpotifyTokens = SpotifyTokens(
            accessToken = "token-123",
            refreshToken = "ref-123",
            expiresAtEpochMs = Long.MAX_VALUE,
            userId = "user-42",
            displayName = "Tester"
        )

        override fun disconnect() = Unit
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        recordedDelays.clear()
        client = SpotifyApiClient(
            authProvider = fakeAuth,
            httpClient = OkHttpClient(),
            baseUrl = server.url("/v1").toString().trimEnd('/'),
            delayMs = { recordedDelays += it }
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `listPlaylists prepends Liked Songs and paginates playlists`() = runTest {
        server.enqueue(MockResponse().setBody("""{"total":18}"""))
        server.enqueue(
            MockResponse().setBody(
                """{"items":[{"id":"pl1","name":"Rock","owner":{"id":"user-42"},"items":{"total":10}},null],"next":"https://api.spotify.com/v1/me/playlists?offset=50"}"""
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """{"items":[{"id":"pl2","name":"Jazz","owner":{"id":"user-42"},"tracks":{"total":5}},{"id":"other","name":"Followed","owner":{"id":"somebody-else"}}],"next":null}"""
            )
        )

        val playlists = client.listPlaylists()
        assertEquals(3, playlists.size)
        assertEquals(LIKED_SONGS_PLAYLIST_ID, playlists[0].id)
        assertEquals(LIKED_SONGS_PLAYLIST_NAME, playlists[0].name)
        assertEquals(18, playlists[0].trackCount)
        assertTrue(playlists[0].isLikedSongs)
        assertEquals("pl1", playlists[1].id)
        assertEquals(10, playlists[1].trackCount)
        assertEquals("pl2", playlists[2].id)
        assertEquals(5, playlists[2].trackCount)
    }

    @Test
    fun `regular playlists use items and read tracks with either supported response field`() = runTest {
        server.enqueue(MockResponse().setBody("""
            {"items":[
              {"item":{"id":"new","name":"New track","type":"track"}},
              {"track":{"id":"old","name":"Old track","type":"track"}},
              {"item":{"id":"episode","name":"Podcast","type":"episode"}},
              {"is_local":true,"item":{"id":"local","name":"Local song"}},
              {"item":null}
            ],"next":null}
        """.trimIndent()))
        val tracks = client.getPlaylistTracks("my-list")
        assertEquals("/v1/playlists/my-list/items?limit=100&offset=0", server.takeRequest().path)
        assertEquals(listOf("new", "old"), tracks.map { it.id })
    }

    @Test
    fun `getPlaylistTracks reads Liked Songs and skips local items`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "items": [
                    {
                      "track": {
                        "id": "t1",
                        "name": "Canción Uno",
                        "type": "track",
                        "is_local": false,
                        "artists": [{"name": "Artista A"}],
                        "album": {"name": "Álbum X"},
                        "duration_ms": 200000,
                        "external_ids": {"isrc": "US12345"}
                      }
                    },
                    {
                      "track": {
                        "id": "local1",
                        "name": "Local File",
                        "type": "track",
                        "is_local": true,
                        "artists": [{"name": "Local"}]
                      }
                    }
                  ],
                  "next": null
                }
                """.trimIndent()
            )
        )

        val tracks = client.getPlaylistTracks(LIKED_SONGS_PLAYLIST_ID)
        assertEquals(1, tracks.size)
        assertEquals("t1", tracks[0].id)
        assertEquals("US12345", tracks[0].isrc)
        assertEquals("/v1/me/tracks?limit=50&offset=0", server.takeRequest().path)
    }

    @Test
    fun `searchCandidates uses ISRC first and falls back to free text`() = runTest {
        server.enqueue(MockResponse().setBody("""{"tracks":{"items":[]}}"""))
        server.enqueue(MockResponse().setBody("""{"tracks":{"items":[]}}"""))
        server.enqueue(
            MockResponse().setBody(
                """{"tracks":{"items":[{"id":"found1","name":"Song","artists":[{"name":"Artist"}],"duration_ms":180000}]}}"""
            )
        )

        val candidates = client.searchCandidates(
            TrackInfo(id = "s1", title = "Song", artists = listOf("Artist"), isrc = "ISRC99")
        )
        assertEquals(1, candidates.size)
        assertEquals("found1", candidates[0].id)
        assertTrue(server.takeRequest().path!!.contains("isrc%3AISRC99"))
        assertTrue(server.takeRequest().path!!.contains("track%3Asong"))
        assertTrue(server.takeRequest().path!!.contains("q=song%20artist"))
    }

    @Test
    fun `searchCandidates cleans Topic VEVO suffixes and composite YouTube titles`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"tracks":{"items":[{"id":"sp-ml","name":"Música Ligera","artists":[{"name":"Soda Stereo"}],"duration_ms":212000}]}}"""
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """{"tracks":{"items":[{"id":"sp-bl","name":"Blinding Lights","artists":[{"name":"The Weeknd"}],"duration_ms":200000}]}}"""
            )
        )

        client.searchCandidates(
            TrackInfo(id = "yt1", title = "Soda Stereo - Musica Ligera (Official Video)", artists = listOf("Soda Stereo - Topic"))
        )
        client.searchCandidates(
            TrackInfo(id = "yt2", title = "The Weeknd - Blinding Lights (Official Video)", artists = listOf("TheWeekndVEVO"))
        )

        val firstPath = server.takeRequest().path!!
        assertTrue("Expected cleaned Soda Stereo query, got: $firstPath", firstPath.contains("track%3Amusica%20ligera%20artist%3Asoda%20stereo"))
        val secondPath = server.takeRequest().path!!
        assertTrue("Expected cleaned TheWeeknd query, got: $secondPath", secondPath.contains("track%3Athe%20weeknd%20blinding%20lights%20artist%3Atheweeknd"))
    }

    @Test
    fun `createPlaylistWithTracks batches tracks by 100 and retries 429`() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":"new-pl-1"}"""))
        server.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", "2"))
        server.enqueue(MockResponse().setBody("""{"snapshot_id":"snap1"}"""))
        server.enqueue(MockResponse().setBody("""{"snapshot_id":"snap2"}"""))

        val ids = (1..120).map { "trk$it" }
        val createdId = client.createPlaylistWithTracks("My List", "Desc", ids)
        assertEquals("new-pl-1", createdId)
        assertEquals(listOf(2000L), recordedDelays)

        val createReq = server.takeRequest()
        assertEquals("/v1/me/playlists", createReq.path)
        assertTrue(createReq.body.readUtf8().contains("\"public\":false"))

        val batch1FirstAttempt = server.takeRequest()
        assertEquals("/v1/playlists/new-pl-1/items", batch1FirstAttempt.path)
        assertTrue(batch1FirstAttempt.body.readUtf8().contains("spotify:track:trk100"))

        server.takeRequest()

        val batch2 = server.takeRequest()
        val batch2Body = batch2.body.readUtf8()
        assertTrue(batch2Body.contains("spotify:track:trk101"))
        assertTrue(batch2Body.contains("spotify:track:trk120"))
    }

    @Test
    fun `addTracksToPlaylist batches by 100 formats URIs skips empty and rejects Liked Songs`() = runTest {
        client.addTracksToPlaylist("pl-empty", listOf(" ", ""))
        assertEquals(0, server.requestCount)

        server.enqueue(MockResponse().setBody("""{"snapshot_id":"snap1"}"""))
        server.enqueue(MockResponse().setBody("""{"snapshot_id":"snap2"}"""))

        val ids = (1..105).map { if (it == 1) "spotify:track:trk1" else "trk$it" }
        client.addTracksToPlaylist("pl-upd", ids)

        val req1 = server.takeRequest()
        assertEquals("POST", req1.method)
        assertEquals("/v1/playlists/pl-upd/items", req1.path)
        val body1 = req1.body.readUtf8()
        assertTrue(body1.contains("\"spotify:track:trk1\""))
        assertTrue(body1.contains("\"spotify:track:trk100\""))

        val req2 = server.takeRequest()
        assertEquals("POST", req2.method)
        assertEquals("/v1/playlists/pl-upd/items", req2.path)
        val body2 = req2.body.readUtf8()
        assertTrue(body2.contains("\"spotify:track:trk101\""))
        assertTrue(body2.contains("\"spotify:track:trk105\""))

        val failed = runCatching { client.addTracksToPlaylist(LIKED_SONGS_PLAYLIST_ID, listOf("trk1")) }.exceptionOrNull()
        assertTrue(failed is IllegalArgumentException)
    }

    @Test
    fun `listPlaylists reconciles stale zero trackCount after createPlaylistWithTracks and prefers non-zero total`() = runTest {
        // createPlaylistWithTracks requests
        server.enqueue(MockResponse().setBody("""{"id":"pl-new"}"""))
        server.enqueue(MockResponse().setBody("""{"snapshot_id":"snap-1"}"""))
        client.createPlaylistWithTracks("Nueva Mix", "Desc", listOf("t1", "t2"))
        server.takeRequest() // POST /me/playlists
        server.takeRequest() // POST /playlists/pl-new/items

        // listPlaylists requests: stale items.total = 0 for pl-new, and items.total=0 vs tracks.total=7 for pl-legacy
        server.enqueue(MockResponse().setBody("""{"total":5}"""))
        server.enqueue(
            MockResponse().setBody(
                """{"items":[
                    {"id":"pl-new","name":"Nueva Mix","owner":{"id":"user-42"},"items":{"total":0}},
                    {"id":"pl-legacy","name":"Legacy Mix","owner":{"id":"user-42"},"items":{"total":0},"tracks":{"total":7}}
                ],"next":null}"""
            )
        )
        server.enqueue(MockResponse().setBody("""{"total":2}"""))

        val playlists = client.listPlaylists()
        val plNew = playlists.first { it.id == "pl-new" }
        val plLegacy = playlists.first { it.id == "pl-legacy" }
        assertEquals(2, plNew.trackCount)
        assertEquals(7, plLegacy.trackCount)

        server.takeRequest() // GET /me/tracks?limit=1
        val mePlaylistsReq = server.takeRequest()
        assertEquals("no-cache", mePlaylistsReq.getHeader("Cache-Control"))
        val reconcileReq = server.takeRequest()
        assertEquals("/v1/playlists/pl-new/items?limit=1", reconcileReq.path)
    }

    @Test
    fun `deletePlaylist uses DELETE me library with fallback to followers and rejects Liked Songs`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200))
        client.deletePlaylist("pl-delete-1")
        val req = server.takeRequest()
        assertEquals("DELETE", req.method)
        assertEquals("/v1/me/library?uris=spotify%3Aplaylist%3Apl-delete-1", req.path)

        server.enqueue(MockResponse().setResponseCode(502))
        server.enqueue(MockResponse().setResponseCode(204))
        client.deletePlaylist("pl-delete-2")
        val primaryAttempt = server.takeRequest()
        assertEquals("DELETE", primaryAttempt.method)
        assertEquals("/v1/me/library?uris=spotify%3Aplaylist%3Apl-delete-2", primaryAttempt.path)
        val fallbackAttempt = server.takeRequest()
        assertEquals("DELETE", fallbackAttempt.method)
        assertEquals("/v1/playlists/pl-delete-2/followers", fallbackAttempt.path)

        val failed = runCatching { client.deletePlaylist(LIKED_SONGS_PLAYLIST_ID) }.exceptionOrNull()
        assertTrue(failed is IllegalArgumentException)
    }

    @Test
    fun `deletePlaylist surfaces reconnect hint on 403 insufficient client scope`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setBody("""{"error":{"status":403,"message":"Insufficient client scope"}}""")
        )
        val ex = runCatching { client.deletePlaylist("pl-forbidden") }.exceptionOrNull()
        assertTrue("Expected non-null exception", ex != null)
        val msg = ex?.message.orEmpty()
        assertTrue("Expected permisos hint, got: $msg", msg.contains("permisos", ignoreCase = true))
        assertTrue("Expected reconnect hint, got: $msg", msg.contains("Desconecta y vuelve a conectar Spotify"))
    }
}
