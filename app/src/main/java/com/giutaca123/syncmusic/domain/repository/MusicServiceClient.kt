package com.giutaca123.syncmusic.domain.repository

import com.giutaca123.syncmusic.domain.model.MusicProvider
import com.giutaca123.syncmusic.domain.model.PlaylistSummary
import com.giutaca123.syncmusic.domain.model.TrackInfo

interface MusicServiceClient {
    val provider: MusicProvider
    suspend fun listPlaylists(): List<PlaylistSummary>
    suspend fun getPlaylistTracks(playlistId: String): List<TrackInfo>
    suspend fun searchCandidates(track: TrackInfo): List<TrackInfo>
    suspend fun createPlaylistWithTracks(
        name: String,
        description: String,
        trackIds: List<String>
    ): String
    suspend fun addTracksToPlaylist(
        playlistId: String,
        trackIds: List<String>
    )
    suspend fun deletePlaylist(playlistId: String)
}
