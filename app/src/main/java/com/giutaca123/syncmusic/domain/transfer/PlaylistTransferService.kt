package com.giutaca123.syncmusic.domain.transfer

import android.util.Log
import com.giutaca123.syncmusic.domain.model.MusicProvider
import com.giutaca123.syncmusic.domain.model.PlaylistSummary
import com.giutaca123.syncmusic.domain.model.PlaylistTransferOutcome
import com.giutaca123.syncmusic.domain.model.TrackInfo
import com.giutaca123.syncmusic.domain.model.TransferDirection
import com.giutaca123.syncmusic.domain.model.TransferFatalException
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
        val resolvedByTrackKey = mutableMapOf<String, String?>()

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
            var fatalErrorMessage: String? = null

            for ((trackIndex, track) in sourceTracks.withIndex()) {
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

                val trackKey = buildTrackKey(track)
                val matchedId: String? = if (resolvedByTrackKey.containsKey(trackKey)) {
                    resolvedByTrackKey[trackKey]
                } else {
                    try {
                        val candidates = destinationClient.searchCandidates(track)
                        val bestId = TrackMatcher.findBestMatch(track, candidates)?.id
                        resolvedByTrackKey[trackKey] = bestId
                        bestId
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (ex: TransferFatalException) {
                        fatalErrorMessage = ex.message ?: "No se pudo continuar la transferencia."
                        break
                    } catch (ex: Exception) {
                        runCatching {
                            Log.w(TAG, "Search failed for track '${track.title}': ${ex.javaClass.simpleName}")
                        }
                        null
                    }
                }

                if (matchedId != null) {
                    matchedTrackIds += matchedId
                } else {
                    unmatchedTracks += track
                }
            }

            if (fatalErrorMessage != null) {
                outcomes += PlaylistTransferOutcome(
                    playlistName = playlist.name,
                    destinationPlaylistId = null,
                    totalTracks = sourceTracks.size,
                    matchedCount = matchedTrackIds.size,
                    unmatchedTracks = unmatchedTracks,
                    errorMessage = fatalErrorMessage
                )
                return@forEachIndexed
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

    private fun buildTrackKey(track: TrackInfo): String {
        val isrc = track.isrc?.trim()?.lowercase()
        if (!isrc.isNullOrBlank()) return "isrc:$isrc"
        val title = TrackMatcher.normalizeText(track.title)
        val artists = track.artists.map(TrackMatcher::normalizeArtist).filter { it.isNotBlank() }.sorted().joinToString("|")
        return "ta:$title::$artists"
    }

    companion object {
        private const val TAG = "PlaylistTransferService"
    }
}
