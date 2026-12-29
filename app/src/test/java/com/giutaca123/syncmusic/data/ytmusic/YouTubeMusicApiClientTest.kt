package com.giutaca123.syncmusic.data.ytmusic

import android.content.Intent
import com.giutaca123.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_ID
import com.giutaca123.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_NAME
import com.giutaca123.syncmusic.domain.model.QuotaExceededException
import com.giutaca123.syncmusic.domain.model.TrackInfo
import com.giutaca123.syncmusic.domain.model.YouTubeAuthSession
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

class YouTubeMusicApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: YouTubeMusicApiClient
    private val recordedDelays = mutableListOf<Long>()
    private var forceRefreshCalls = 0
    private var currentToken = "yt-token-1"

    private val fakeAuth = object : YouTubeAuthProvider {
        override suspend fun requestAuthorization(): YouTubeAuthRequestResult =
            YouTubeAuthRequestResult.Authorized(currentToken)

        override fun extractAccessTokenFromIntent(data: Intent?): String? = currentToken

        override suspend fun saveAuthorizedSession(
            accessToken: String,
            displayName: String,
            channelId: String?
        ): YouTubeAuthSession = YouTubeAuthSession(accessToken, Long.MAX_VALUE, displayName, channelId)

        override suspend fun getValidAccessToken(forceRefresh: Boolean): String {
            if (forceRefresh) {
                forceRefreshCalls++
                currentToken = "yt-token-refreshed"
            }
            return currentToken
        }

        override suspend fun disconnect() = Unit
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        recordedDelays.clear()
        forceRefreshCalls = 0
        currentToken = "yt-token-1"
        client = YouTubeMusicApiClient(
            authProvider = fakeAuth,
            httpClient = OkHttpClient(),
            baseUrl = server.url("/youtube/v3").toString().trimEnd('/'),
            delayMs = { recordedDelays += it }
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `fetchAccountInfo reads channel id and title`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"items":[{"id":"UC123","snippet":{"title":"Rock &amp; Pop"}}]}"""
            )
        )
        val info = client.fetchAccountInfo("explicit-tok")
        assertEquals("UC123", info.id)
        assertEquals("Rock & Pop", info.title)
        val req = server.takeRequest()
        assertEquals("Bearer explicit-tok", req.getHeader("Authorization"))
        assertTrue(req.path!!.startsWith("/youtube/v3/channels?"))
    }

    @Test
    fun `listPlaylists prepends Liked Songs and paginates`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"items":[{"id":"PL1","snippet":{"title":"Favoritas"},"contentDetails":{"itemCount":12}}],"nextPageToken":"p2"}"""
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """{"items":[{"id":"PL2","snippet":{"title":"Chill &amp; Study"},"contentDetails":{"itemCount":5}}]}"""
            )
        )

        val lists = client.listPlaylists()
        assertEquals(3, lists.size)
        assertEquals(LIKED_SONGS_PLAYLIST_ID, lists[0].id)
        assertEquals(LIKED_SONGS_PLAYLIST_NAME, lists[0].name)
        assertTrue(lists[0].isLikedSongs)
        assertEquals("PL1", lists[1].id)
        assertEquals(12, lists[1].trackCount)
        assertEquals("PL2", lists[2].id)
        assertEquals("Chill & Study", lists[2].name)
        assertTrue(server.takeRequest().path!!.contains("mine=true"))
        assertTrue(server.takeRequest().path!!.contains("pageToken=p2"))
    }

    @Test
    fun `getPlaylistTracks for Liked Songs filters category 10 music only and parses ISO durations`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "items": [
                    {
                      "id": "vid-music",
                      "snippet": {"title": "Yellow", "channelTitle": "Coldplay", "categoryId": "10"},
                      "contentDetails": {"duration": "PT4M29S"}
                    },
                    {
                      "id": "vid-gaming",
                      "snippet": {"title": "Gameplay", "channelTitle": "Gamer", "categoryId": "20"},
                      "contentDetails": {"duration": "PT1H02M03S"}
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val tracks = client.getPlaylistTracks(LIKED_SONGS_PLAYLIST_ID)
        assertEquals(1, tracks.size)
        assertEquals("vid-music", tracks[0].id)
        assertEquals("Yellow", tracks[0].title)
        assertEquals(listOf("Coldplay"), tracks[0].artists)
        assertEquals(269_000L, tracks[0].durationMs)
        assertEquals(3_723_000L, YouTubeMusicApiClient.parseIsoDurationMs("PT1H02M03S"))
        assertTrue(server.takeRequest().path!!.contains("myRating=like"))
    }

    @Test
    fun `getPlaylistTracks skips deleted and private videos and enriches with videos list`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "items": [
                    {
                      "snippet": {"title": "Track 1", "videoOwnerChannelTitle": "Artist 1", "resourceId": {"videoId": "v1"}},
                      "contentDetails": {"videoId": "v1"}
                    },
                    {
                      "snippet": {"title": "Deleted video", "resourceId": {"videoId": "v2"}},
                      "contentDetails": {"videoId": "v2"}
                    },
                    {
                      "snippet": {"title": "Private video", "resourceId": {"videoId": "v3"}},
                      "contentDetails": {"videoId": "v3"}
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "items": [
                    {
                      "id": "v1",
                      "snippet": {"title": "Track 1 Official", "channelTitle": "Artist 1 - Topic"},
                      "contentDetails": {"duration": "PT3M15S"}
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val tracks = client.getPlaylistTracks("PL-100")
        assertEquals(1, tracks.size)
        assertEquals("v1", tracks[0].id)
        assertEquals("Track 1 Official", tracks[0].title)
        assertEquals(195_000L, tracks[0].durationMs)
        assertTrue(server.takeRequest().path!!.contains("playlistId=PL-100"))
        assertTrue(server.takeRequest().path!!.contains("id=v1"))
    }

    @Test
    fun `searchCandidates uses music category and decodes HTML entities`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "items": [
                    {
                      "id": {"videoId": "yt-9"},
                      "snippet": {"title": "Rock &amp; Roll &#39;Live&#39;", "channelTitle": "Band"}
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val candidates = client.searchCandidates(TrackInfo("s1", "Rock & Roll", listOf("Band")))
        assertEquals(1, candidates.size)
        assertEquals("yt-9", candidates[0].id)
        assertEquals("Rock & Roll 'Live'", candidates[0].title)
        val req = server.takeRequest()
        assertTrue(req.path!!.contains("videoCategoryId=10"))
        assertTrue(req.path!!.contains("type=video"))
        assertTrue(req.path!!.contains("maxResults=10"))
    }

    @Test
    fun `searchCandidates caches results by normalized query to avoid duplicate quota calls`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "items": [
                    {
                      "id": {"videoId": "yt-blinding"},
                      "snippet": {"title": "The Weeknd - Blinding Lights", "channelTitle": "TheWeekndVEVO"}
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val first = client.searchCandidates(TrackInfo("s1", "Blinding Lights", listOf("The Weeknd")))
        val second = client.searchCandidates(TrackInfo("s2", "Blinding Lights (Official Audio)", listOf("The Weeknd - Topic")))
        assertEquals(1, first.size)
        assertEquals("yt-blinding", second.single().id)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `createPlaylistWithTracks creates private playlist and inserts items`() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":"PL-NEW"}"""))
        server.enqueue(MockResponse().setBody("""{"id":"item1"}"""))
        server.enqueue(MockResponse().setBody("""{"id":"item2"}"""))

        val id = client.createPlaylistWithTracks("Mix", "Desc", listOf("v1", "v2"))
        assertEquals("PL-NEW", id)
        val createReq = server.takeRequest()
        assertEquals("POST", createReq.method)
        assertTrue(createReq.body.readUtf8().contains("\"privacyStatus\":\"private\""))

        val itemReq1 = server.takeRequest()
        assertEquals("POST", itemReq1.method)
        val itemBody1 = itemReq1.body.readUtf8()
        assertTrue("Expected resourceId kind in payload: $itemBody1", itemBody1.contains("\"kind\":\"youtube#video\""))
        assertTrue(itemBody1.contains("\"videoId\":\"v1\""))

        val itemReq2 = server.takeRequest()
        val itemBody2 = itemReq2.body.readUtf8()
        assertTrue("Expected resourceId kind in payload: $itemBody2", itemBody2.contains("\"kind\":\"youtube#video\""))
        assertTrue(itemBody2.contains("\"videoId\":\"v2\""))
    }

    @Test
    fun `createPlaylistWithTracks sends required youtube#video resourceId kind`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    request.method == "POST" && path.startsWith("/youtube/v3/playlists") ->
                        MockResponse().setBody("""{"id":"PL-REGALO"}""")
                    request.method == "POST" && path.startsWith("/youtube/v3/playlistItems") -> {
                        val payload = request.body.readUtf8()
                        if (!payload.contains("\"kind\":\"youtube#video\"")) {
                            MockResponse()
                                .setResponseCode(400)
                                .setBody(
                                    """{"error":{"code":400,"message":"Invalid resourceId.","errors":[{"reason":"invalidResourceId","message":"Invalid resourceId."}]}}"""
                                )
                        } else {
                            MockResponse().setBody("""{"id":"item-regalo"}""")
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val id = client.createPlaylistWithTracks("Te Regalo", "Transferida con SyncMusic", listOf("v1"))
        assertEquals("PL-REGALO", id)
    }

    @Test
    fun `addTracksToPlaylist inserts youtube#video items skips empty and rejects Liked Songs`() = runTest {
        client.addTracksToPlaylist("PL-UPD", listOf(" ", ""))
        assertEquals(0, server.requestCount)

        server.enqueue(MockResponse().setBody("""{"id":"item1"}"""))
        server.enqueue(MockResponse().setBody("""{"id":"item2"}"""))

        client.addTracksToPlaylist("PL-UPD", listOf("vid1", " vid2 "))
        val req1 = server.takeRequest()
        assertEquals("POST", req1.method)
        assertEquals("/youtube/v3/playlistItems?part=snippet", req1.path)
        val body1 = req1.body.readUtf8()
        assertTrue(body1.contains("\"playlistId\":\"PL-UPD\""))
        assertTrue(body1.contains("\"kind\":\"youtube#video\""))
        assertTrue(body1.contains("\"videoId\":\"vid1\""))

        val req2 = server.takeRequest()
        val body2 = req2.body.readUtf8()
        assertTrue(body2.contains("\"playlistId\":\"PL-UPD\""))
        assertTrue(body2.contains("\"videoId\":\"vid2\""))

        val err = runCatching { client.addTracksToPlaylist(LIKED_SONGS_PLAYLIST_ID, listOf("vid1")) }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
    }

    @Test
    fun `addTracksToPlaylist deduplicates ids skips 409 alreadyExists and continues inserting`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(409)
                .setBody("""{"error":{"code":409,"message":"Requested entity already exists.","errors":[{"reason":"alreadyExists","message":"Requested entity already exists."}]}}""")
        )
        server.enqueue(MockResponse().setBody("""{"id":"item-ok"}"""))

        client.addTracksToPlaylist("PL-UPD", listOf("vid1", "vid1", " vid2 "))
        assertEquals(2, server.requestCount)
        assertTrue(server.takeRequest().body.readUtf8().contains("\"videoId\":\"vid1\""))
        assertTrue(server.takeRequest().body.readUtf8().contains("\"videoId\":\"vid2\""))
    }

    @Test
    fun `surfaces QuotaExceededException on 429 rateLimitExceeded for daily Search Queries quota`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setBody(
                    """{"error":{"code":429,"message":"Quota exceeded for quota metric 'Search Queries' and limit 'Search Queries per day' of service 'youtube.googleapis.com'.","errors":[{"reason":"rateLimitExceeded","message":"Quota exceeded for quota metric 'Search Queries' and limit 'Search Queries per day'."}]}}"""
                )
        )
        val err = runCatching { client.searchCandidates(TrackInfo("t1", "Bajo el Sol", listOf("Artist"))) }.exceptionOrNull()
        assertTrue(err is QuotaExceededException)
        assertTrue(err!!.message.orEmpty().contains("cuota diaria"))
        assertTrue(recordedDelays.isEmpty())
    }

    @Test
    fun `retries transient non-quota 429 with backoff and succeeds`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setBody("""{"error":{"code":429,"message":"Too many requests.","errors":[{"reason":"rateLimitExceeded","message":"Too many requests."}]}}""")
        )
        server.enqueue(MockResponse().setBody("""{"items":[]}"""))

        val lists = client.listPlaylists()
        assertEquals(1, lists.size)
        assertEquals(listOf(1_500L), recordedDelays)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `deletePlaylist calls DELETE endpoint and rejects Liked Songs`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        client.deletePlaylist("PL-DEL")
        val req = server.takeRequest()
        assertEquals("DELETE", req.method)
        assertEquals("/youtube/v3/playlists?id=PL-DEL", req.path)

        val err = runCatching { client.deletePlaylist(LIKED_SONGS_PLAYLIST_ID) }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
    }

    @Test
    fun `retries once on 401 and surfaces clear Spanish error on 403 quotaExceeded`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setBody("""{"items":[]}"""))
        client.listPlaylists()
        assertEquals(1, forceRefreshCalls)
        assertEquals("Bearer yt-token-1", server.takeRequest().getHeader("Authorization"))
        assertEquals("Bearer yt-token-refreshed", server.takeRequest().getHeader("Authorization"))

        server.enqueue(
            MockResponse().setResponseCode(403)
                .setBody("""{"error":{"errors":[{"reason":"quotaExceeded"}]}}""")
        )
        val err = runCatching { client.listPlaylists() }.exceptionOrNull()
        assertTrue(err is IOException)
        assertTrue(err is QuotaExceededException)
        assertTrue(err!!.message.orEmpty().contains("cuota diaria"))
    }

    @Test
    fun `surfaces YouTube API error reason and message on 400 and falls back for non-json`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(400)
                .setBody(
                    """{"error":{"code":400,"message":"Invalid resourceId.","errors":[{"reason":"invalidResourceId","message":"Invalid resourceId."}]}}"""
                )
        )
        val jsonErr = runCatching { client.listPlaylists() }.exceptionOrNull()
        assertTrue(jsonErr is IOException)
        assertEquals(
            "YouTube API no pudo completar la solicitud (400): invalidResourceId — Invalid resourceId.",
            jsonErr!!.message
        )

        server.enqueue(
            MockResponse().setResponseCode(400).setBody("Bad Request")
        )
        val plainErr = runCatching { client.listPlaylists() }.exceptionOrNull()
        assertTrue(plainErr is IOException)
        assertEquals(
            "YouTube API no pudo completar la solicitud (400).",
            plainErr!!.message
        )
    }
}
