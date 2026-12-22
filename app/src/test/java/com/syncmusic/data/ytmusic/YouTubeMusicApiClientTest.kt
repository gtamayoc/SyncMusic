package com.syncmusic.data.ytmusic

import com.syncmusic.data.session.InMemorySessionStore
import com.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_ID
import com.syncmusic.domain.model.TrackInfo
import com.syncmusic.domain.model.YouTubeMusicSession
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class YouTubeMusicApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var store: InMemorySessionStore
    private lateinit var client: YouTubeMusicApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = InMemorySessionStore().apply {
            saveYouTubeMusicSession(
                YouTubeMusicSession(
                    cookie = "SID=sid1; SAPISID=test_sapisid",
                    authUser = "0",
                    displayName = "Luis"
                )
            )
        }
        client = YouTubeMusicApiClient(
            sessionStore = store,
            httpClient = OkHttpClient(),
            baseUrl = server.url("/youtubei/v1").toString().trimEnd('/'),
            clockSeconds = { 1_700_000_000L }
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `listPlaylists prepends Liked Songs deduplicates VLLM and sends SAPISIDHASH`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "contents": {
                    "items": [
                      {
                        "musicTwoRowItemRenderer": {
                          "title": {"runs": [{"text": "Liked Music"}]},
                          "subtitle": {"runs": [{"text": "Auto playlist"}]},
                          "navigationEndpoint": {"browseEndpoint": {"browseId": "VLLM"}}
                        }
                      },
                      {
                        "musicTwoRowItemRenderer": {
                          "title": {"runs": [{"text": "Gym Mix"}]},
                          "subtitle": {"runs": [{"text": "Playlist • 24 songs"}]},
                          "navigationEndpoint": {"browseEndpoint": {"browseId": "VLPL12345"}}
                        }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val playlists = client.listPlaylists()
        assertEquals(2, playlists.size)
        assertEquals(LIKED_SONGS_PLAYLIST_ID, playlists[0].id)
        assertEquals("PL12345", playlists[1].id)
        assertEquals("Gym Mix", playlists[1].name)
        assertEquals(24, playlists[1].trackCount)

        val req = server.takeRequest()
        assertTrue(req.getHeader("Authorization")!!.startsWith("SAPISIDHASH 1700000000_"))
        assertEquals("https://music.youtube.com", req.getHeader("Origin"))
        assertEquals("67", req.getHeader("X-Youtube-Client-Name"))
    }

    @Test
    fun `getPlaylistTracks follows continuations cleanly`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "contents": {
                    "musicPlaylistShelfRenderer": {
                      "contents": [
                        {
                          "musicResponsiveListItemRenderer": {
                            "playlistItemData": {"videoId": "vid1"},
                            "flexColumns": [
                              {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Track One"}]}}},
                              {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Artist A", "navigationEndpoint": {"browseEndpoint": {"browseId": "UC123"}}}]}}}
                            ],
                            "fixedColumns": [
                              {"musicResponsiveListItemFixedColumnRenderer": {"text": {"runs": [{"text": "3:20"}]}}}
                            ]
                          }
                        }
                      ],
                      "continuations": [{"nextContinuationData": {"continuation": "tok-page-2"}}]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "continuationContents": {
                    "musicPlaylistShelfContinuation": {
                      "contents": [
                        {
                          "musicResponsiveListItemRenderer": {
                            "playlistItemData": {"videoId": "vid2"},
                            "flexColumns": [
                              {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Track Two"}]}}},
                              {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Artist B • Album"}]}}}
                            ],
                            "fixedColumns": [
                              {"musicResponsiveListItemFixedColumnRenderer": {"text": {"runs": [{"text": "4:05"}]}}}
                            ]
                          }
                        }
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val tracks = client.getPlaylistTracks("PL12345")
        assertEquals(2, tracks.size)
        assertEquals("vid1", tracks[0].id)
        assertEquals(listOf("Artist A"), tracks[0].artists)
        assertEquals(200_000L, tracks[0].durationMs)
        assertEquals("vid2", tracks[1].id)
        assertEquals(listOf("Artist B"), tracks[1].artists)
        assertEquals(245_000L, tracks[1].durationMs)

        val req1 = server.takeRequest()
        assertTrue(req1.body.readUtf8().contains("VLPL12345"))
        val req2 = server.takeRequest()
        assertTrue(req2.path!!.contains("continuation=tok-page-2"))
    }

    @Test
    fun `searchCandidates falls back to unfiltered search when songs filter is empty`() = runTest {
        server.enqueue(MockResponse().setBody("""{"contents":{}}"""))
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "contents": {
                    "items": [
                      {
                        "musicResponsiveListItemRenderer": {
                          "playlistItemData": {"videoId": "vid99"},
                          "flexColumns": [
                            {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Bohemian Rhapsody"}]}}},
                            {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Queen"}]}}}
                          ]
                        }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val hits = client.searchCandidates(
            TrackInfo(id = "s1", title = "Bohemian Rhapsody", artists = listOf("Queen"))
        )
        assertEquals(1, hits.size)
        assertEquals("vid99", hits[0].id)
        assertTrue(server.takeRequest().body.readUtf8().contains("\"params\""))
        assertTrue(!server.takeRequest().body.readUtf8().contains("\"params\""))
    }

    @Test
    fun `createPlaylistWithTracks strips VL prefix and batches edit_playlist by 50`() = runTest {
        server.enqueue(MockResponse().setBody("""{"playlistId":"VLPLNEW99"}"""))
        server.enqueue(MockResponse().setBody("""{"status":"STATUS_SUCCEEDED"}"""))
        server.enqueue(MockResponse().setBody("""{"status":"STATUS_SUCCEEDED"}"""))

        val videoIds = (1..65).map { "v$it" }
        val created = client.createPlaylistWithTracks("Nueva", "Desc", videoIds)
        assertEquals("PLNEW99", created)

        val createReq = server.takeRequest()
        assertEquals("/youtubei/v1/playlist/create?prettyPrint=false", createReq.path)

        val edit1 = server.takeRequest()
        val edit1Body = edit1.body.readUtf8()
        assertEquals("/youtubei/v1/browse/edit_playlist?prettyPrint=false", edit1.path)
        assertTrue(edit1Body.contains("\"playlistId\":\"PLNEW99\""))
        assertTrue(edit1Body.contains("\"addedVideoId\":\"v50\""))

        val edit2 = server.takeRequest()
        val edit2Body = edit2.body.readUtf8()
        assertTrue(edit2Body.contains("\"addedVideoId\":\"v51\""))
        assertTrue(edit2Body.contains("\"addedVideoId\":\"v65\""))
    }
}
