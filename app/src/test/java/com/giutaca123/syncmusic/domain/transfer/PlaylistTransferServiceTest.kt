package com.giutaca123.syncmusic.domain.transfer

import com.giutaca123.syncmusic.domain.model.MusicProvider
import com.giutaca123.syncmusic.domain.model.PlaylistSummary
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PlaylistTransferServiceTest {

    private class FakeClient(
        override val provider: MusicProvider,
        private val tracksByPlaylist: Map<String, List<TrackInfo>> = emptyMap(),
        private val searchFn: suspend (TrackInfo) -> List<TrackInfo> = { emptyList() }
    ) : MusicServiceClient {
        val createdPlaylists = mutableListOf<Triple<String, String, List<String>>>()

        override suspend fun listPlaylists(): List<PlaylistSummary> = emptyList()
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
    fun `aborts playlist search immediately on QuotaExceededException and reports error`() = runTest {
        val tracks = listOf(
            TrackInfo(id = "t1", title = "One", artists = listOf("Artist")),
            TrackInfo(id = "t2", title = "Two", artists = listOf("Artist")),
            TrackInfo(id = "t3", title = "Three", artists = listOf("Artist"))
        )
        var searchCalls = 0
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

        val report = PlaylistTransferService(spotify, ytm).transfer(
            direction = TransferDirection.SPOTIFY_TO_YTM,
            playlists = listOf(PlaylistSummary(id = "pl-q", name = "Quota Test"))
        )

        assertEquals(2, searchCalls)
        assertTrue(ytm.createdPlaylists.isEmpty())
        assertEquals("Se alcanzó la cuota diaria de la API de YouTube.", report.outcomes.single().errorMessage)
        assertEquals(1, report.outcomes.single().matchedCount)
        assertEquals(0, report.outcomes.single().unmatchedTracks.size)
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
}
