package com.giutaca123.syncmusic.domain.model

import kotlinx.serialization.Serializable

const val LIKED_SONGS_PLAYLIST_ID = "__liked_songs__"
const val LIKED_SONGS_PLAYLIST_NAME = "Canciones que me gustan"

enum class MusicProvider {
    SPOTIFY,
    YOUTUBE_MUSIC
}

enum class TransferDirection(
    val source: MusicProvider,
    val destination: MusicProvider
) {
    SPOTIFY_TO_YTM(
        source = MusicProvider.SPOTIFY,
        destination = MusicProvider.YOUTUBE_MUSIC
    ),
    YTM_TO_SPOTIFY(
        source = MusicProvider.YOUTUBE_MUSIC,
        destination = MusicProvider.SPOTIFY
    )
}

@Serializable
data class SpotifyTokens(
    val accessToken: String,
    val refreshToken: String?,
    val expiresAtEpochMs: Long,
    val userId: String,
    val displayName: String
) {
    fun isExpiringSoon(nowMs: Long) = expiresAtEpochMs <= nowMs + EXPIRY_BUFFER_MS

    companion object {
        const val EXPIRY_BUFFER_MS = 60_000L
    }
}

@Serializable
data class PendingPkceAuth(
    val state: String,
    val codeVerifier: String
)

@Serializable
data class YouTubeAuthSession(
    val accessToken: String,
    val expiresAtEpochMs: Long,
    val displayName: String,
    val channelId: String? = null
) {
    fun isExpiringSoon(nowMs: Long): Boolean = expiresAtEpochMs <= nowMs + EXPIRY_BUFFER_MS

    companion object {
        const val EXPIRY_BUFFER_MS = 60_000L
    }
}

data class PlaylistSummary(
    val id: String,
    val name: String,
    val trackCount: Int? = null,
    val isLikedSongs: Boolean = false
)

data class TrackInfo(
    val id: String,
    val title: String,
    val artists: List<String>,
    val album: String? = null,
    val durationMs: Long? = null,
    val isrc: String? = null
)

sealed class PlaylistTransferMode {
    data object CreateNew : PlaylistTransferMode()
    data class CreateWithName(val customName: String) : PlaylistTransferMode()
    data class UpdateExisting(
        val targetPlaylistId: String,
        val targetPlaylistName: String
    ) : PlaylistTransferMode()
}

data class PlaylistTransferOutcome(
    val playlistName: String,
    val destinationPlaylistId: String?,
    val totalTracks: Int,
    val matchedCount: Int,
    val unmatchedTracks: List<TrackInfo>,
    val errorMessage: String? = null,
    val warningMessage: String? = null,
    val wasUpdated: Boolean = false,
    val addedCount: Int = matchedCount,
    val alreadyPresentCount: Int = 0
)

data class TransferProgress(
    val currentPlaylistIndex: Int,
    val totalPlaylists: Int,
    val currentPlaylistName: String,
    val currentTrackIndex: Int,
    val totalTracksInPlaylist: Int
)

data class TransferReport(
    val direction: TransferDirection,
    val outcomes: List<PlaylistTransferOutcome>
) {
    val totalPlaylistsSucceeded: Int
        get() = outcomes.count { it.errorMessage == null }

    val totalPlaylistsFailed: Int
        get() = outcomes.count { it.errorMessage != null }

    val totalMatchedTracks: Int
        get() = outcomes.filter { it.errorMessage == null }.sumOf { it.matchedCount }

    val totalUnmatchedTracks: Int
        get() = outcomes.filter { it.errorMessage == null }.sumOf { it.unmatchedTracks.size }
}
