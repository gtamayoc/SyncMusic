package com.syncmusic.data.spotify

import com.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_ID
import com.syncmusic.domain.model.SpotifyTokens
import com.syncmusic.domain.model.TrackInfo
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SpotifyPathfinderClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: SpotifyPathfinderClient

    private val webTokens = SpotifyTokens(
        accessToken = "web-token-12345678901234567890",
        refreshToken = null,
        expiresAtEpochMs = Long.MAX_VALUE,
        userId = "user99",
        displayName = "Usuario",
        clientToken = "client-token-xyz123",
        isWebSession = true
    )

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = server.url("").toString().trimEnd('/')
        client = SpotifyPathfinderClient(
            httpClient = OkHttpClient(),
            partnerBaseUrl = base,
            spclientBaseUrl = base,
            clockEpochMs = { 1_700_000_000_000L }
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `listPlaylists parses libraryV3 Liked Songs count and playlists`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "data": {
                    "me": {
                      "libraryV3": {
                        "totalCount": 2,
                        "items": [
                          {
                            "item": {
                              "_uri": "spotify:user:user99:collection",
                              "data": {
                                "__typename": "PseudoPlaylist",
                                "count": 676,
                                "name": "Tus me gusta",
                                "uri": "spotify:user:user99:collection"
                              }
                            }
                          },
                          {
                            "item": {
                              "_uri": "spotify:playlist:plABC",
                              "data": {
                                "__typename": "Playlist",
                                "name": "Favoritas 2026",
                                "uri": "spotify:playlist:plABC"
                              }
                            }
                          }
                        ]
                      }
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val list = client.listPlaylists(webTokens)
        assertEquals(2, list.size)
        assertEquals(LIKED_SONGS_PLAYLIST_ID, list[0].id)
        assertEquals(676, list[0].trackCount)
        assertEquals("plABC", list[1].id)
        assertEquals("Favoritas 2026", list[1].name)

        val req = server.takeRequest()
        assertEquals("/pathfinder/v2/query", req.path)
        assertEquals("client-token-xyz123", req.getHeader("client-token"))
        assertEquals("WebPlayer", req.getHeader("app-platform"))
    }

    @Test
    fun `getPlaylistTracks reads Liked Songs and regular playlists`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "data": {
                    "me": {
                      "library": {
                        "tracks": {
                          "totalCount": 1,
                          "items": [
                            {
                              "track": {
                                "_uri": "spotify:track:trkLiked1",
                                "data": {
                                  "__typename": "Track",
                                  "name": "Yellow",
                                  "artists": {"items": [{"profile": {"name": "Coldplay"}}]},
                                  "albumOfTrack": {"name": "Parachutes"},
                                  "duration": {"totalMilliseconds": 269000}
                                }
                              }
                            }
                          ]
                        }
                      }
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val liked = client.getPlaylistTracks(webTokens, LIKED_SONGS_PLAYLIST_ID)
        assertEquals(1, liked.size)
        assertEquals("trkLiked1", liked[0].id)
        assertEquals(listOf("Coldplay"), liked[0].artists)
        assertEquals(269000L, liked[0].durationMs)

        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "data": {
                    "playlistV2": {
                      "content": {
                        "totalCount": 1,
                        "items": [
                          {
                            "itemV2": {
                              "data": {
                                "__typename": "Track",
                                "uri": "spotify:track:trkPl1",
                                "name": "Fix You",
                                "artists": {"items": [{"profile": {"name": "Coldplay"}}]},
                                "albumOfTrack": {"name": "X&Y"},
                                "trackDuration": {"totalMilliseconds": 295000}
                              }
                            }
                          }
                        ]
                      }
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val plTracks = client.getPlaylistTracks(webTokens, "plABC")
        assertEquals(1, plTracks.size)
        assertEquals("trkPl1", plTracks[0].id)
        assertEquals(295000L, plTracks[0].durationMs)
    }

    @Test
    fun `searchCandidates and createPlaylistWithTracks execute Pathfinder and spclient calls`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "data": {
                    "searchV2": {
                      "tracksV2": {
                        "items": [
                          {
                            "item": {
                              "data": {
                                "__typename": "Track",
                                "id": "srch1",
                                "uri": "spotify:track:srch1",
                                "name": "Yellow",
                                "artists": {"items": [{"profile": {"name": "Coldplay"}}]},
                                "duration": {"totalMilliseconds": 269000}
                              }
                            }
                          }
                        ]
                      }
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val found = client.searchCandidates(
            webTokens,
            TrackInfo(id = "src", title = "Yellow", artists = listOf("Coldplay"))
        )
        assertEquals(1, found.size)
        assertEquals("srch1", found[0].id)

        server.enqueue(MockResponse().setBody("""{"uri":"spotify:playlist:created99"}"""))
        server.enqueue(MockResponse().setBody("""{"revision":"rev1"}"""))
        server.enqueue(MockResponse().setBody("""{"data":{}}"""))

        val createdId = client.createPlaylistWithTracks(
            tokens = webTokens,
            name = "Mi Nueva Lista",
            description = "Transferida con SyncMusic",
            trackIds = listOf("srch1")
        )
        assertEquals("created99", createdId)

        server.takeRequest() // search
        assertEquals("/playlist/v2/playlist", server.takeRequest().path)
        assertEquals("/playlist/v2/user/user99/rootlist/changes", server.takeRequest().path)
        val addReq = server.takeRequest()
        assertEquals("/pathfinder/v2/query", addReq.path)
        val addBody = addReq.body.readUtf8()
        assertTrue(addBody.contains("addToPlaylist"))
        assertTrue(addBody.contains("spotify:playlist:created99"))
        assertTrue(addBody.contains("spotify:track:srch1"))
    }
}
