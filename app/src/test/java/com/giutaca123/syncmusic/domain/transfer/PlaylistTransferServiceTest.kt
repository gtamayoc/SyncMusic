package com.giutaca123.syncmusic.domain.transfer

import com.giutaca123.syncmusic.data.cache.InMemoryTrackMatchCache
import com.giutaca123.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_ID
import com.giutaca123.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_NAME
import com.giutaca123.syncmusic.domain.model.MusicProvider
import com.giutaca123.syncmusic.domain.model.PlaylistSummary
import com.giutaca123.syncmusic.domain.model.PlaylistTransferMode
import com.giutaca123.syncmusic.domain.model.QuotaExceededException
import com.giutaca123.syncmusic.domain.model.TrackInfo
import com.giutaca123.syncmusic.domain.model.TransferDirection
import com.giutaca123.syncmusic.domain.model.TransferProgress
import com.giutaca123.syncmusic.domain.repository.MusicServiceClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PlaylistTransferServiceTest {

    private class FakeClient(
        override val provider: MusicProvider,
        private val playlists: List<PlaylistSummary> = emptyList(),
        private val tracksByPlaylist: Map<String, List<TrackInfo>> = emptyMap(),
        private val searchFn: suspend (TrackInfo) -> List<TrackInfo> = { emptyList() }
    ) : MusicServiceClient {
        val createdPlaylists = mutableListOf<Triple<String, String, List<String>>>()
        val addedTracksByPlaylist = mutableListOf<Pair<String, List<String>>>()

        override suspend fun listPlaylists(): List<PlaylistSummary> = playlists
        override suspend fun getPlaylistTracks(playlistId: String): List<TrackInfo> =
            tracksByPlaylist[playlistId].orEmpty()

        override suspend fun searchCandidates(track: TrackInfo): List<TrackInfo> = searchFn(track)

        override suspend fun createPlaylistWithTracks(
            name: String,
            description: String,
            trackIds: List<String>
        ): String {
            createdPlaylists += Triple(name, description, trackIds)
            return "created-${createdPlaylists.size}"
        }

        override suspend fun addTracksToPlaylist(
            playlistId: String,
            trackIds: List<String>
        ) {
            addedTracksByPlaylist += playlistId to trackIds
        }

        override suspend fun deletePlaylist(playlistId: String) = Unit
    }

    @Test
    fun `transfers bidirectionally reports unmatched tracks and survives single track search error`() = runTest {
        val track1 = TrackInfo(id = "sp1", title = "Yellow", artists = listOf("Coldplay"), durationMs = 269_000L)
        val track2 = TrackInfo(id = "sp2", title = "Rare Song", artists = listOf("Unknown"), durationMs = 180_000L)
        val track3 = TrackInfo(id = "sp3", title = "Flaky Network Track", artists = listOf("Band"), durationMs = 190_000L)

        val spotify = FakeClient(
            provider = MusicProvider.SPOTIFY,
            tracksByPlaylist = mapOf("pl-a" to listOf(track1, track2, track3))
        )
        val ytm = FakeClient(
            provider = MusicProvider.YOUTUBE_MUSIC,
            searchFn = { track ->
                when (track.id) {
                    "sp1" -> listOf(TrackInfo(id = "yt-yellow", title = "Yellow", artists = listOf("Coldplay"), durationMs = 270_000L))
                    "sp3" -> throw IOException("transient failure")
                    else -> emptyList()
                }
            }
        )

        val service = PlaylistTransferService(spotify, ytm)
        val progressEvents = mutableListOf<TransferProgress>()

        val report = service.transfer(
            direction = TransferDirection.SPOTIFY_TO_YTM,
            playlists = listOf(PlaylistSummary(id = "pl-a", name = "Favoritas", trackCount = 3)),
            onProgress = { progressEvents += it }
        )

        assertEquals(TransferDirection.SPOTIFY_TO_YTM, report.direction)
        assertEquals(1, report.outcomes.size)
        assertEquals(1, report.totalMatchedTracks)
        assertEquals(2, report.totalUnmatchedTracks)
        assertEquals(listOf("yt-yellow"), ytm.createdPlaylists.single().third)
        assertEquals(listOf("Rare Song", "Flaky Network Track"), report.outcomes[0].unmatchedTracks.map { it.title })
        assertTrue(progressEvents.any { it.currentTrackIndex == 3 && it.totalTracksInPlaylist == 3 })
    }

    @Test
    fun `respects coroutine cancellation cleanly`() = runTest {
        val tracks = (1..5).map { TrackInfo(id = "t$it", title = "Song $it", artists = listOf("Artist")) }
        val ytm = FakeClient(
            provider = MusicProvider.YOUTUBE_MUSIC,
            tracksByPlaylist = mapOf("p1" to tracks)
        )
        var cancelled = false
        val spotify = FakeClient(
            provider = MusicProvider.SPOTIFY,
            searchFn = { track ->
                if (track.id == "t2") throw CancellationException("User cancelled")
                listOf(track)
            }
        )

        val service = PlaylistTransferService(spotify, ytm)
        val job = launch {
            try {
                service.transfer(
                    direction = TransferDirection.YTM_TO_SPOTIFY,
                    playlists = listOf(PlaylistSummary(id = "p1", name = "Mix"))
                )
            } catch (_: CancellationException) {
                cancelled = true
                cancel()
            }
        }
        job.join()

        assertTrue(cancelled)
        assertTrue(spotify.createdPlaylists.isEmpty())
    }

    @Test
    fun `stops searching on QuotaExceededException preserves partial matches and caches resolved track`() = runTest {
        val tracks = listOf(
            TrackInfo(id = "t1", title = "One", artists = listOf("Artist")),
            TrackInfo(id = "t2", title = "Two", artists = listOf("Artist")),
            TrackInfo(id = "t3", title = "Three", artists = listOf("Artist"))
        )
        var searchCalls = 0
        val cache = InMemoryTrackMatchCache()
        val spotify = FakeClient(
            provider = MusicProvider.SPOTIFY,
            tracksByPlaylist = mapOf("pl-q" to tracks)
        )
        val ytm = FakeClient(
            provider = MusicProvider.YOUTUBE_MUSIC,
            searchFn = { track ->
                searchCalls++
                if (track.id == "t2") {
                    throw QuotaExceededException("Se alcanzó la cuota diaria de la API de YouTube.")
                }
                listOf(track)
            }
        )

        val report = PlaylistTransferService(spotify, ytm, cache).transfer(
            direction = TransferDirection.SPOTIFY_TO_YTM,
            playlists = listOf(PlaylistSummary(id = "pl-q", name = "Quota Test"))
        )

        assertEquals(2, searchCalls)
        assertEquals(listOf("t1"), ytm.createdPlaylists.single().third)
        val outcome = report.outcomes.single()
        assertNull(outcome.errorMessage)
        assertNotNull(outcome.warningMessage)
        assertEquals(1, outcome.matchedCount)
        assertEquals(listOf("Two", "Three"), outcome.unmatchedTracks.map { it.title })

        // Second transfer must resolve t1 directly from persistent cache without calling searchCandidates
        searchCalls = 0
        val spotify2 = FakeClient(
            provider = MusicProvider.SPOTIFY,
            tracksByPlaylist = mapOf("pl-q" to listOf(tracks.first()))
        )
        val ytm2 = FakeClient(
            provider = MusicProvider.YOUTUBE_MUSIC,
            searchFn = {
                searchCalls++
                error("Should not search cached track")
            }
        )
        val report2 = PlaylistTransferService(spotify2, ytm2, cache).transfer(
            direction = TransferDirection.SPOTIFY_TO_YTM,
            playlists = listOf(PlaylistSummary(id = "pl-q", name = "Quota Test 2"))
        )
        assertEquals(0, searchCalls)
        assertEquals(1, report2.totalMatchedTracks)
    }

    @Test
    fun `does not create empty playlist when QuotaExceededException occurs before any match`() = runTest {
        val tracks = listOf(
            TrackInfo(id = "t1", title = "One", artists = listOf("Artist")),
            TrackInfo(id = "t2", title = "Two", artists = listOf("Artist"))
        )
        var searchCalls = 0
        val spotify = FakeClient(
            provider = MusicProvider.SPOTIFY,
            tracksByPlaylist = mapOf("pl-q" to tracks)
        )
        val ytm = FakeClient(
            provider = MusicProvider.YOUTUBE_MUSIC,
            searchFn = {
                searchCalls++
                throw QuotaExceededException("Se alcanzó la cuota diaria de la API de YouTube.")
            }
        )

        val report = PlaylistTransferService(spotify, ytm).transfer(
            direction = TransferDirection.SPOTIFY_TO_YTM,
            playlists = listOf(PlaylistSummary(id = "pl-q", name = "Quota Test"))
        )

        assertEquals(1, searchCalls)
        assertTrue(ytm.createdPlaylists.isEmpty())
        assertEquals("Se alcanzó la cuota diaria de la API de YouTube.", report.outcomes.single().errorMessage)
        assertEquals(0, report.totalMatchedTracks)
    }

    @Test
    fun `destination YouTube library catalog resolves tracks with zero search calls and caches matches`() = runTest {
        val trackFromLiked = TrackInfo(id = "sp-1", title = "Yellow", artists = listOf("Coldplay"), durationMs = 269_000L)
        val trackFromOtherList = TrackInfo(id = "sp-2", title = "Clocks", artists = listOf("Coldplay"), durationMs = 307_000L)
        var searchCalls = 0
        val cache = InMemoryTrackMatchCache()

        val spotify = FakeClient(
            provider = MusicProvider.SPOTIFY,
            tracksByPlaylist = mapOf("pl-src" to listOf(trackFromLiked, trackFromOtherList))
        )
        val ytm = FakeClient(
            provider = MusicProvider.YOUTUBE_MUSIC,
            playlists = listOf(
                PlaylistSummary(LIKED_SONGS_PLAYLIST_ID, LIKED_SONGS_PLAYLIST_NAME, isLikedSongs = true),
                PlaylistSummary("yt-other", "Coldplay Hits", trackCount = 1)
            ),
            tracksByPlaylist = mapOf(
                LIKED_SONGS_PLAYLIST_ID to listOf(
                    TrackInfo(id = "yt-yellow", title = "Yellow", artists = listOf("Coldplay"), durationMs = 269_000L)
                ),
                "yt-other" to listOf(
                    TrackInfo(id = "yt-clocks", title = "Clocks", artists = listOf("Coldplay"), durationMs = 307_000L)
                )
            ),
            searchFn = {
                searchCalls++
                throw QuotaExceededException("Daily search quota exhausted")
            }
        )

        val report = PlaylistTransferService(
            spotifyClient = spotify,
            youtubeMusicClient = ytm,
            trackMatchCache = cache,
            enableDestinationCatalogIndex = true
        ).transfer(
            direction = TransferDirection.SPOTIFY_TO_YTM,
            playlists = listOf(PlaylistSummary(id = "pl-src", name = "Coldplay Copy", trackCount = 2))
        )

        assertEquals(0, searchCalls)
        assertEquals(listOf("yt-yellow", "yt-clocks"), ytm.createdPlaylists.single().third)
        assertEquals(2, report.totalMatchedTracks)
        assertEquals(0, report.totalUnmatchedTracks)
        assertEquals("yt-yellow", cache.get(MusicProvider.YOUTUBE_MUSIC, listOf("ta:yellow::coldplay")))
        assertEquals("yt-clocks", cache.get(MusicProvider.YOUTUBE_MUSIC, listOf("ta:clocks::coldplay")))
    }

    @Test
    fun `deduplicates identical tracks across multiple playlists within one transfer`() = runTest {
        val shared = TrackInfo(id = "s1", title = "Blinding Lights", artists = listOf("The Weeknd"), isrc = "USUG11904206")
        val unique = TrackInfo(id = "s2", title = "Yellow", artists = listOf("Coldplay"), isrc = "GBAYE0000370")
        var searchCalls = 0
        val spotify = FakeClient(
            provider = MusicProvider.SPOTIFY,
            tracksByPlaylist = mapOf(
                "pl-1" to listOf(shared, unique),
                "pl-2" to listOf(shared)
            )
        )
        val ytm = FakeClient(
            provider = MusicProvider.YOUTUBE_MUSIC,
            searchFn = { track ->
                searchCalls++
                listOf(track)
            }
        )

        val report = PlaylistTransferService(spotify, ytm).transfer(
            direction = TransferDirection.SPOTIFY_TO_YTM,
            playlists = listOf(
                PlaylistSummary(id = "pl-1", name = "List 1"),
                PlaylistSummary(id = "pl-2", name = "List 2")
            )
        )

        assertEquals(2, searchCalls)
        assertEquals(3, report.totalMatchedTracks)
        assertEquals(0, report.totalUnmatchedTracks)
    }

    @Test
    fun `update existing skips already present tracks without searching and appends only missing ones`() = runTest {
        val alreadyThere = TrackInfo(id = "sp-1", title = "Yellow", artists = listOf("Coldplay"), durationMs = 269_000L)
        val matchedViaSearchButExisting = TrackInfo(id = "sp-2", title = "Clocks", artists = listOf("Coldplay"), durationMs = 307_000L)
        val missing = TrackInfo(id = "sp-3", title = "Fix You", artists = listOf("Coldplay"), durationMs = 295_000L)
        val unmatched = TrackInfo(id = "sp-4", title = "Unfindable Track", artists = listOf("Nobody"), durationMs = 180_000L)

        val destExistingYellow = TrackInfo(id = "yt-yellow", title = "Yellow", artists = listOf("Coldplay"), durationMs = 270_000L)
        val destExistingClocks = TrackInfo(id = "yt-clocks", title = "Coldplay - Different Label", artists = listOf("Other"), durationMs = 307_000L)

        val searchedTitles = mutableListOf<String>()
        val spotify = FakeClient(
            provider = MusicProvider.SPOTIFY,
            tracksByPlaylist = mapOf("pl-salir" to listOf(alreadyThere, matchedViaSearchButExisting, missing, unmatched))
        )
        val ytm = FakeClient(
            provider = MusicProvider.YOUTUBE_MUSIC,
            tracksByPlaylist = mapOf("yt-salir" to listOf(destExistingYellow, destExistingClocks)),
            searchFn = { track ->
                searchedTitles += track.title
                when (track.id) {
                    "sp-2" -> listOf(TrackInfo(id = "yt-clocks", title = "Clocks", artists = listOf("Coldplay"), durationMs = 307_000L))
                    "sp-3" -> listOf(TrackInfo(id = "yt-fix-you", title = "Fix You", artists = listOf("Coldplay"), durationMs = 295_000L))
                    else -> emptyList()
                }
            }
        )

        val report = PlaylistTransferService(spotify, ytm).transfer(
            direction = TransferDirection.SPOTIFY_TO_YTM,
            playlists = listOf(PlaylistSummary(id = "pl-salir", name = "Salir 2.0", trackCount = 4)),
            modesBySourcePlaylistId = mapOf(
                "pl-salir" to PlaylistTransferMode.UpdateExisting(
                    targetPlaylistId = "yt-salir",
                    targetPlaylistName = "Salir 2.0"
                )
            )
        )

        assertTrue(ytm.createdPlaylists.isEmpty())
        assertEquals(listOf("Clocks", "Fix You", "Unfindable Track"), searchedTitles)
        assertEquals(listOf("yt-salir" to listOf("yt-fix-you")), ytm.addedTracksByPlaylist)

        val outcome = report.outcomes.single()
        assertTrue(outcome.wasUpdated)
        assertEquals("yt-salir", outcome.destinationPlaylistId)
        assertEquals(4, outcome.totalTracks)
        assertEquals(3, outcome.matchedCount)
        assertEquals(1, outcome.addedCount)
        assertEquals(2, outcome.alreadyPresentCount)
        assertEquals(listOf("Unfindable Track"), outcome.unmatchedTracks.map { it.title })
    }

    @Test
    fun `update existing does not call addTracksToPlaylist when all tracks are already present`() = runTest {
        val song = TrackInfo(id = "sp-1", title = "Yellow", artists = listOf("Coldplay"), durationMs = 269_000L)
        val spotify = FakeClient(
            provider = MusicProvider.SPOTIFY,
            tracksByPlaylist = mapOf("pl-salir" to listOf(song))
        )
        val ytm = FakeClient(
            provider = MusicProvider.YOUTUBE_MUSIC,
            tracksByPlaylist = mapOf("yt-salir" to listOf(TrackInfo(id = "yt-yellow", title = "Yellow", artists = listOf("Coldplay"), durationMs = 269_000L)))
        )

        val report = PlaylistTransferService(spotify, ytm).transfer(
            direction = TransferDirection.SPOTIFY_TO_YTM,
            playlists = listOf(PlaylistSummary(id = "pl-salir", name = "Salir 2.0", trackCount = 1)),
            modesBySourcePlaylistId = mapOf(
                "pl-salir" to PlaylistTransferMode.UpdateExisting("yt-salir", "Salir 2.0")
            )
        )

        assertTrue(ytm.createdPlaylists.isEmpty())
        assertTrue(ytm.addedTracksByPlaylist.isEmpty())
        val outcome = report.outcomes.single()
        assertTrue(outcome.wasUpdated)
        assertEquals(0, outcome.addedCount)
        assertEquals(1, outcome.alreadyPresentCount)
        assertEquals(1, outcome.matchedCount)
    }

    @Test
    fun `create with custom name trims name and reports it in outcome`() = runTest {
        val song = TrackInfo(id = "sp-1", title = "Yellow", artists = listOf("Coldplay"))
        val spotify = FakeClient(
            provider = MusicProvider.SPOTIFY,
            tracksByPlaylist = mapOf("pl-salir" to listOf(song))
        )
        val ytm = FakeClient(
            provider = MusicProvider.YOUTUBE_MUSIC,
            searchFn = { listOf(it.copy(id = "yt-yellow")) }
        )

        val report = PlaylistTransferService(spotify, ytm).transfer(
            direction = TransferDirection.SPOTIFY_TO_YTM,
            playlists = listOf(PlaylistSummary(id = "pl-salir", name = "Salir 2.0", trackCount = 1)),
            modesBySourcePlaylistId = mapOf(
                "pl-salir" to PlaylistTransferMode.CreateWithName("  Salir 2.0 Nueva  ")
            )
        )

        assertEquals("Salir 2.0 Nueva", ytm.createdPlaylists.single().first)
        assertEquals("Salir 2.0 Nueva", report.outcomes.single().playlistName)
        assertEquals(listOf("yt-yellow"), ytm.createdPlaylists.single().third)
    }

    @Test
    fun `create new deduplicates matched destination track ids`() = runTest {
        val t1 = TrackInfo(id = "sp-1", title = "Song", artists = listOf("Artist"))
        val t2 = TrackInfo(id = "sp-2", title = "Song (Radio Edit)", artists = listOf("Artist"))
        val spotify = FakeClient(
            provider = MusicProvider.SPOTIFY,
            tracksByPlaylist = mapOf("pl-dup" to listOf(t1, t2))
        )
        val ytm = FakeClient(
            provider = MusicProvider.YOUTUBE_MUSIC,
            searchFn = { listOf(TrackInfo(id = "yt-same", title = "Song", artists = listOf("Artist"))) }
        )

        val report = PlaylistTransferService(spotify, ytm).transfer(
            direction = TransferDirection.SPOTIFY_TO_YTM,
            playlists = listOf(PlaylistSummary(id = "pl-dup", name = "Dup List", trackCount = 2))
        )

        assertEquals(listOf("yt-same"), ytm.createdPlaylists.single().third)
        assertEquals(1, report.totalMatchedTracks)
        assertEquals(0, report.totalUnmatchedTracks)
    }

    @Test
    fun `failed playlist creation does not inflate totalUnmatchedTracks in TransferReport`() = runTest {
        val t1 = TrackInfo(id = "sp-1", title = "Song One", artists = listOf("Artist"))
        val t2 = TrackInfo(id = "sp-2", title = "Song Two", artists = listOf("Artist"))
        val spotify = FakeClient(
            provider = MusicProvider.SPOTIFY,
            tracksByPlaylist = mapOf("pl-err" to listOf(t1, t2))
        )
        val failingYtm = object : MusicServiceClient {
            override val provider: MusicProvider = MusicProvider.YOUTUBE_MUSIC
            override suspend fun listPlaylists(): List<PlaylistSummary> = emptyList()
            override suspend fun getPlaylistTracks(playlistId: String): List<TrackInfo> = emptyList()
            override suspend fun searchCandidates(track: TrackInfo): List<TrackInfo> = listOf(track.copy(id = "yt-${track.id}"))
            override suspend fun createPlaylistWithTracks(name: String, description: String, trackIds: List<String>): String {
                throw IOException("YouTube API error")
            }
            override suspend fun addTracksToPlaylist(playlistId: String, trackIds: List<String>) = Unit
            override suspend fun deletePlaylist(playlistId: String) = Unit
        }

        val report = PlaylistTransferService(spotify, failingYtm).transfer(
            direction = TransferDirection.SPOTIFY_TO_YTM,
            playlists = listOf(PlaylistSummary(id = "pl-err", name = "Sailor Song", trackCount = 2))
        )

        assertEquals(0, report.totalPlaylistsSucceeded)
        assertEquals(1, report.totalPlaylistsFailed)
        assertEquals(0, report.totalMatchedTracks)
        assertEquals(0, report.totalUnmatchedTracks)
        assertEquals("YouTube API error", report.outcomes.single().errorMessage)
    }

    @Test
    fun `does not create empty playlist when no tracks match`() = runTest {
        val spotify = FakeClient(
            provider = MusicProvider.SPOTIFY,
            tracksByPlaylist = mapOf(
                "pl-empty" to listOf(
                    TrackInfo(id = "sp-1", title = "Missing One", artists = listOf("Nobody")),
                    TrackInfo(id = "sp-2", title = "Missing Two", artists = listOf("Nobody"))
                )
            )
        )
        val ytm = FakeClient(
            provider = MusicProvider.YOUTUBE_MUSIC,
            searchFn = { emptyList() }
        )

        val report = PlaylistTransferService(spotify, ytm).transfer(
            direction = TransferDirection.SPOTIFY_TO_YTM,
            playlists = listOf(PlaylistSummary(id = "pl-empty", name = "No Matches", trackCount = 2))
        )

        assertTrue(ytm.createdPlaylists.isEmpty())
        val outcome = report.outcomes.single()
        assertNull(outcome.destinationPlaylistId)
        assertNull(outcome.errorMessage)
        assertNotNull(outcome.warningMessage)
        assertEquals(0, outcome.matchedCount)
        assertEquals(2, outcome.unmatchedTracks.size)
    }
}
