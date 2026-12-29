package com.giutaca123.syncmusic.data.ytmusic

import com.giutaca123.syncmusic.data.session.InMemorySessionStore
import com.giutaca123.syncmusic.domain.model.AuthExpiredException
import com.giutaca123.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_ID
import com.giutaca123.syncmusic.domain.model.TrackInfo
import com.giutaca123.syncmusic.domain.model.YouTubeMusicSession
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException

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
                    displayName = "Luis",
                    clientVersion = "1.20260301.01.00"
                )
            )
        }
        client = YouTubeMusicApiClient(
            sessionStore = store,
            httpClient = OkHttpClient(),
            baseUrl = server.url("/youtubei/v1").toString().trimEnd('/'),
            clockSeconds = { 1_700_000_000L },
            delayMs = {}
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `fetchAccountName sends X-Goog-AuthUser X-Goog-PageId and onBehalfOfUser for Brand Account`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "actions": [{
                    "openPopupAction": {
                      "popup": {
                        "multiPageMenuRenderer": {
                          "header": {
                            "activeAccountHeaderRenderer": {
                              "accountName": {"runs": [{"text": "Canal Marca"}]}
                            }
                          }
                        }
                      }
                    }
                  }]
                }
                """.trimIndent()
            )
        )

        val name = client.fetchAccountName(
            cookie = "SID=s; SAPISID=brand_sapisid",
            authUser = "1",
            pageId = "1029384756",
            clientVersion = "1.20260315.01.00"
        )
        assertEquals("Canal Marca", name)

        val req = server.takeRequest()
        assertEquals("/youtubei/v1/account/account_menu?prettyPrint=false", req.path)
        assertEquals("1", req.getHeader("X-Goog-AuthUser"))
        assertEquals("1029384756", req.getHeader("X-Goog-PageId"))
        assertEquals("1.20260315.01.00", req.getHeader("X-Youtube-Client-Version"))
        val body = req.body.readUtf8()
        assertTrue(body.contains("\"onBehalfOfUser\":\"1029384756\""))
    }

    @Test
    fun `listPlaylists prepends Liked Songs deduplicates VLLM follows continuations and sends SAPISIDHASH`() = runTest {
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
                    ],
                    "continuations": [{"nextContinuationData": {"continuation": "pl-page-2"}}]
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
                    "items": [
                      {
                        "musicResponsiveListItemRenderer": {
                          "navigationEndpoint": {"browseEndpoint": {"browseId": "VLPL999"}},
                          "flexColumns": [
                            {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Roadtrip"}]}}},
                            {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "12 canciones"}]}}}
                          ]
                        }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val playlists = client.listPlaylists()
        assertEquals(3, playlists.size)
        assertEquals(LIKED_SONGS_PLAYLIST_ID, playlists[0].id)
        assertEquals("PL12345", playlists[1].id)
        assertEquals("Gym Mix", playlists[1].name)
        assertEquals(24, playlists[1].trackCount)
        assertEquals("PL999", playlists[2].id)
        assertEquals(12, playlists[2].trackCount)

        val req1 = server.takeRequest()
        assertTrue(req1.getHeader("Authorization")!!.startsWith("SAPISIDHASH 1700000000_"))
        assertEquals("https://music.youtube.com", req1.getHeader("Origin"))
        assertEquals("67", req1.getHeader("X-Youtube-Client-Name"))

        val req2 = server.takeRequest()
        assertTrue(req2.path!!.contains("continuation=pl-page-2"))
    }

    @Test
    fun `getPlaylistTracks follows continuations for VLLM and VL playlists`() = runTest {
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
                              {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Artist B • 2:45"}]}}}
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

        val tracks = client.getPlaylistTracks(LIKED_SONGS_PLAYLIST_ID)
        assertEquals(2, tracks.size)
        assertEquals("vid1", tracks[0].id)
        assertEquals(200_000L, tracks[0].durationMs)
        assertEquals("vid2", tracks[1].id)
        assertEquals(165_000L, tracks[1].durationMs)

        val req1 = server.takeRequest()
        assertTrue(req1.body.readUtf8().contains("\"browseId\":\"VLLM\""))
        val req2 = server.takeRequest()
        assertTrue(req2.path!!.contains("continuation=tok-page-2"))
    }

    @Test
    fun `searchCandidates falls back to unfiltered search when songs filter has no good match and caches result`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "contents": {
                    "musicShelfRenderer": {
                      "contents": [
                        {
                          "musicResponsiveListItemRenderer": {
                            "playlistItemData": {"videoId": "wrong-id"},
                            "flexColumns": [
                              {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Unrelated Track"}]}}},
                              {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Someone Else"}]}}}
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
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "contents": {
                    "musicShelfRenderer": {
                      "contents": [
                        {
                          "musicResponsiveListItemRenderer": {
                            "playlistItemData": {"videoId": "right-id"},
                            "flexColumns": [
                              {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Yellow"}]}}},
                              {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Coldplay"}]}}}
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

        val track = TrackInfo(id = "sp1", title = "Yellow", artists = listOf("Coldplay"))
        val first = client.searchCandidates(track)
        val second = client.searchCandidates(track)

        assertEquals(listOf("wrong-id", "right-id"), first.map { it.id })
        assertEquals(first, second)
        assertEquals(2, server.requestCount)
        assertTrue(server.takeRequest().body.readUtf8().contains("\"params\""))
        assertTrue(!server.takeRequest().body.readUtf8().contains("\"params\""))
    }

    @Test
    fun `createPlaylistWithTracks creates playlist and inserts deduplicated videos in batches of 50 with DEDUPE_OPTION_SKIP`() = runTest {
        server.enqueue(MockResponse().setBody("""{"playlistId":"VLPLcreated"}"""))
        server.enqueue(MockResponse().setBody("""{"status":"STATUS_SUCCEEDED"}"""))
        server.enqueue(MockResponse().setBody("""{"status":"STATUS_SUCCEEDED"}"""))

        val ids = (1..55).map { "vid-$it" } + "vid-1"
        val createdId = client.createPlaylistWithTracks(
            name = "My Mix",
            description = "Transferida con SyncMusic",
            trackIds = ids
        )
        assertEquals("PLcreated", createdId)

        val createReq = server.takeRequest()
        assertEquals("/youtubei/v1/playlist/create?prettyPrint=false", createReq.path)
        assertTrue(createReq.body.readUtf8().contains("\"privacyStatus\":\"PRIVATE\""))

        val batch1 = server.takeRequest()
        assertEquals("/youtubei/v1/browse/edit_playlist?prettyPrint=false", batch1.path)
        val batch1Body = batch1.body.readUtf8()
        assertTrue(batch1Body.contains("\"action\":\"ACTION_ADD_VIDEO\""))
        assertTrue(batch1Body.contains("\"dedupeOption\":\"DEDUPE_OPTION_SKIP\""))
        assertTrue(batch1Body.contains("\"vid-50\""))
        assertTrue(!batch1Body.contains("\"vid-51\""))

        val batch2 = server.takeRequest()
        assertEquals("/youtubei/v1/browse/edit_playlist?prettyPrint=false", batch2.path)
        val batch2Body = batch2.body.readUtf8()
        assertTrue(batch2Body.contains("\"vid-51\""))
        assertTrue(batch2Body.contains("\"vid-55\""))
    }

    @Test
    fun `addTracksToPlaylist rejects Liked Songs and throws IOException on STATUS_FAILED`() = runTest {
        try {
            client.addTracksToPlaylist(LIKED_SONGS_PLAYLIST_ID, listOf("v1"))
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        server.enqueue(MockResponse().setBody("""{"status":"STATUS_FAILED"}"""))
        try {
            client.addTracksToPlaylist("PL123", listOf("v1"))
            fail("Expected IOException")
        } catch (_: IOException) {
            // expected
        }
    }

    @Test
    fun `deletePlaylist rejects Liked Songs and posts to playlist delete`() = runTest {
        try {
            client.deletePlaylist(LIKED_SONGS_PLAYLIST_ID)
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        server.enqueue(MockResponse().setBody("""{"status":"STATUS_SUCCEEDED"}"""))
        client.deletePlaylist("VLPLdel1")
        val req = server.takeRequest()
        assertEquals("/youtubei/v1/playlist/delete?prettyPrint=false", req.path)
        assertTrue(req.body.readUtf8().contains("\"playlistId\":\"PLdel1\""))
    }

    @Test
    fun `maps 401 and 403 to AuthExpiredException and retries 429`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        try {
            client.listPlaylists()
            fail("Expected AuthExpiredException")
        } catch (_: AuthExpiredException) {
            // expected
        }

        server.enqueue(MockResponse().setResponseCode(403).setBody("{}"))
        try {
            client.listPlaylists()
            fail("Expected AuthExpiredException")
        } catch (_: AuthExpiredException) {
            // expected
        }

        server.enqueue(MockResponse().setResponseCode(429).setBody("{}"))
        server.enqueue(MockResponse().setBody("""{"contents":{}}"""))
        val playlists = client.listPlaylists()
        assertEquals(1, playlists.size)
        assertEquals(LIKED_SONGS_PLAYLIST_ID, playlists[0].id)
    }
}
