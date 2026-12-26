package com.giutaca123.syncmusic.domain.transfer

import com.giutaca123.syncmusic.domain.model.MusicProvider
import com.giutaca123.syncmusic.domain.model.PlaylistSummary
import com.giutaca123.syncmusic.domain.model.PlaylistTransferOutcome
import com.giutaca123.syncmusic.domain.model.TrackInfo
import com.giutaca123.syncmusic.domain.model.TransferDirection
import com.giutaca123.syncmusic.domain.model.TransferProgress
import com.giutaca123.syncmusic.domain.model.TransferReport
import com.giutaca123.syncmusic.domain.repository.MusicServiceClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

class PlaylistTransferService(
    private val spotifyClient: MusicServiceClient,
    private val youtubeMusicClient: MusicServiceClient
) {
    private fun clientFor(provider: MusicProvider): MusicServiceClient = when (provider) {
        MusicProvider.SPOTIFY -> spotifyClient
        MusicProvider.YOUTUBE_MUSIC -> youtubeMusicClient
    }

    suspend fun transfer(
        direction: TransferDirection,
        playlists: List<PlaylistSummary>,
        onProgress: (TransferProgress) -> Unit = {}
    ): TransferReport {
        val sourceClient = clientFor(direction.source)
        val destinationClient = clientFor(direction.destination)
        val outcomes = mutableListOf<PlaylistTransferOutcome>()

        playlists.forEachIndexed { playlistIndex, playlist ->
            coroutineContext.ensureActive()

            onProgress(
                TransferProgress(
                    currentPlaylistIndex = playlistIndex + 1,
                    totalPlaylists = playlists.size,
                    currentPlaylistName = playlist.name,
                    currentTrackIndex = 0,
                    totalTracksInPlaylist = playlist.trackCount ?: 0
                )
            )

            val sourceTracks = try {
                sourceClient.getPlaylistTracks(playlist.id)
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                outcomes += PlaylistTransferOutcome(
                    playlistName = playlist.name,
                    destinationPlaylistId = null,
                    totalTracks = 0,
                    matchedCount = 0,
                    unmatchedTracks = emptyList(),
                    errorMessage = ex.message ?: "Error al leer canciones de la playlist origen"
                )
                return@forEachIndexed
            }

            val matchedTrackIds = mutableListOf<String>()
            val unmatchedTracks = mutableListOf<TrackInfo>()

            sourceTracks.forEachIndexed { trackIndex, track ->
                coroutineContext.ensureActive()
                onProgress(
                    TransferProgress(
                        currentPlaylistIndex = playlistIndex + 1,
                        totalPlaylists = playlists.size,
                        currentPlaylistName = playlist.name,
                        currentTrackIndex = trackIndex + 1,
                        totalTracksInPlaylist = sourceTracks.size
                    )
                )

                val matched = try {
                    val candidates = destinationClient.searchCandidates(track)
                    TrackMatcher.findBestMatch(track, candidates)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    null
                }

                if (matched != null) {
                    matchedTrackIds += matched.id
                } else {
                    unmatchedTracks += track
                }
            }

            coroutineContext.ensureActive()
            val outcome = try {
                val createdId = destinationClient.createPlaylistWithTracks(
                    name = playlist.name,
                    description = "Transferida con SyncMusic",
                    trackIds = matchedTrackIds
                )
                PlaylistTransferOutcome(
                    playlistName = playlist.name,
                    destinationPlaylistId = createdId,
                    totalTracks = sourceTracks.size,
                    matchedCount = matchedTrackIds.size,
                    unmatchedTracks = unmatchedTracks
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                PlaylistTransferOutcome(
                    playlistName = playlist.name,
                    destinationPlaylistId = null,
                    totalTracks = sourceTracks.size,
                    matchedCount = 0,
                    unmatchedTracks = sourceTracks,
                    errorMessage = ex.message ?: "Error al crear la playlist en destino"
                )
            }

            outcomes += outcome
        }

        return TransferReport(
            direction = direction,
            outcomes = outcomes
        )
    }
}
