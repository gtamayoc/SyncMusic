package com.giutaca123.syncmusic.data.spotify

import com.giutaca123.syncmusic.domain.model.AuthExpiredException
import com.giutaca123.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_ID
import com.giutaca123.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_NAME
import com.giutaca123.syncmusic.domain.model.MusicProvider
import com.giutaca123.syncmusic.domain.model.PlaylistSummary
import com.giutaca123.syncmusic.domain.model.TrackInfo
import com.giutaca123.syncmusic.domain.repository.MusicServiceClient
import com.giutaca123.syncmusic.domain.transfer.TrackMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

class SpotifyApiClient(
    private val authProvider: SpotifyAuthProvider,
    private val httpClient: OkHttpClient,
    private val baseUrl: String = "https://api.spotify.com/v1",
    private val delayMs: suspend (Long) -> Unit = { delay(it) },
    private val json: Json = Json { ignoreUnknownKeys = true }
) : MusicServiceClient {

    override val provider: MusicProvider = MusicProvider.SPOTIFY

    override suspend fun listPlaylists(): List<PlaylistSummary> {
        val tokens = authProvider.getValidTokens()
        val result = mutableListOf<PlaylistSummary>()

        val likedTotal = runCatching {
            val likedUrl = "${baseUrl.trimEnd('/')}/me/tracks".toHttpUrl().newBuilder()
                .addQueryParameter("limit", "1")
                .build()
                .toString()
            val body = executeJsonRequest(method = "GET", url = likedUrl)
            json.decodeFromString<SpotifyTotalOnlyResponse>(body).total
        }.getOrNull()

        result += PlaylistSummary(
            id = LIKED_SONGS_PLAYLIST_ID,
            name = LIKED_SONGS_PLAYLIST_NAME,
            trackCount = likedTotal,
            isLikedSongs = true
        )

        var offset = 0
        val limit = 50
        while (true) {
            val url = "${baseUrl.trimEnd('/')}/me/playlists".toHttpUrl().newBuilder()
                .addQueryParameter("limit", limit.toString())
                .addQueryParameter("offset", offset.toString())
                .build()
                .toString()
            val body = executeJsonRequest(method = "GET", url = url)
            val page = json.decodeFromString<SpotifyPlaylistsPage>(body)
            page.items.filterNotNull().forEach { item ->
                if (item.owner?.id == tokens.userId && item.id.isNotBlank() && item.name.isNotBlank()) {
                    result += PlaylistSummary(
                        id = item.id,
                        name = item.name,
                        trackCount = item.items?.total ?: item.tracks?.total,
                        isLikedSongs = false
                    )
                }
            }
            if (page.next.isNullOrBlank() || page.items.isEmpty()) break
            offset += limit
        }

        return result
    }

    override suspend fun getPlaylistTracks(playlistId: String): List<TrackInfo> {
        val tracks = mutableListOf<TrackInfo>()
        val isLiked = playlistId == LIKED_SONGS_PLAYLIST_ID
        val limit = if (isLiked) 50 else 100
        var offset = 0

        while (true) {
            val path = if (isLiked) "/me/tracks" else "/playlists/$playlistId/items"
            val url = "${baseUrl.trimEnd('/')}$path".toHttpUrl().newBuilder()
                .addQueryParameter("limit", limit.toString())
                .addQueryParameter("offset", offset.toString())
                .build()
                .toString()

            val body = executeJsonRequest(method = "GET", url = url)
            val page = json.decodeFromString<SpotifyTrackItemsPage>(body)
            page.items.filterNotNull().forEach { entry ->
                val track = entry.item ?: entry.track ?: return@forEach
                if (entry.isLocal || track.isLocal || (track.type != null && track.type != "track")) return@forEach
                val id = track.id?.takeIf { it.isNotBlank() } ?: return@forEach
                val title = track.name?.takeIf { it.isNotBlank() } ?: return@forEach
                tracks += TrackInfo(
                    id = id,
                    title = title,
                    artists = track.artists.mapNotNull { it.name?.takeIf(String::isNotBlank) },
                    album = track.album?.name,
                    durationMs = track.durationMs,
                    isrc = track.externalIds?.isrc
                )
            }
            if (page.next.isNullOrBlank() || page.items.isEmpty()) break
            offset += limit
        }

        return tracks
    }

    override suspend fun searchCandidates(track: TrackInfo): List<TrackInfo> {
        val isrc = track.isrc?.trim()
        if (!isrc.isNullOrBlank()) {
            val isrcHits = executeSearch(query = "isrc:$isrc", limit = 5)
            if (isrcHits.isNotEmpty()) return isrcHits
        }

        val rawCleanTitle = TrackMatcher.normalizeText(track.title).ifBlank { track.title.trim() }
        val primaryArtist = track.artists.firstOrNull()?.let {
            TrackMatcher.normalizeArtist(it).ifBlank { it.trim() }
        }.orEmpty()
        val cleanTitle = if (primaryArtist.isNotBlank()) {
            rawCleanTitle
                .replace(Regex("^${Regex.escape(primaryArtist)}\\s+"), "")
                .trim()
                .ifBlank { rawCleanTitle }
        } else {
            rawCleanTitle
        }

        if (cleanTitle.isNotBlank() && primaryArtist.isNotBlank()) {
            val structured = executeSearch(query = "track:$cleanTitle artist:$primaryArtist", limit = 10)
            if (structured.isNotEmpty()) return structured
        }

        val fallbackQuery = listOf(cleanTitle, primaryArtist).filter { it.isNotBlank() }.joinToString(" ")
        if (fallbackQuery.isBlank()) return emptyList()
        return executeSearch(query = fallbackQuery, limit = 10)
    }

    override suspend fun createPlaylistWithTracks(
        name: String,
        description: String,
        trackIds: List<String>
    ): String {
        val createUrl = "${baseUrl.trimEnd('/')}/me/playlists"
        val createPayload = json.encodeToString(
            CreateSpotifyPlaylistRequest(
                name = name,
                description = description,
                public = false
            )
        )
        val createdBody = executeJsonRequest(method = "POST", url = createUrl, jsonBody = createPayload)
        val created = json.decodeFromString<SpotifyCreatedPlaylist>(createdBody)

        addTracksToPlaylist(created.id, trackIds)

        return created.id
    }

    override suspend fun addTracksToPlaylist(
        playlistId: String,
        trackIds: List<String>
    ) {
        require(playlistId != LIKED_SONGS_PLAYLIST_ID) {
            "No se puede actualizar Canciones que me gustan"
        }
        val cleanIds = trackIds.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanIds.isEmpty()) return

        cleanIds.chunked(ADD_TRACKS_BATCH_SIZE).forEach { batch ->
            val addUrl = "${baseUrl.trimEnd('/')}/playlists/$playlistId/items"
            val uris = batch.map { id ->
                if (id.startsWith("spotify:track:")) id else "spotify:track:$id"
            }
            val addPayload = json.encodeToString(AddSpotifyTracksRequest(uris = uris))
            executeJsonRequest(method = "POST", url = addUrl, jsonBody = addPayload)
        }
    }

    override suspend fun deletePlaylist(playlistId: String) {
        require(playlistId != LIKED_SONGS_PLAYLIST_ID) {
            "No se puede eliminar Canciones que me gustan"
        }
        val url = "${baseUrl.trimEnd('/')}/playlists/$playlistId/followers"
        executeJsonRequest(method = "DELETE", url = url)
    }

    private suspend fun executeSearch(query: String, limit: Int): List<TrackInfo> {
        val url = "${baseUrl.trimEnd('/')}/search".toHttpUrl().newBuilder()
            .addQueryParameter("type", "track")
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("q", query)
            .build()
            .toString()

        val body = executeJsonRequest(method = "GET", url = url)
        val response = json.decodeFromString<SpotifySearchResponse>(body)
        return response.tracks?.items.orEmpty().filterNotNull().mapNotNull { track ->
            val id = track.id?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = track.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            TrackInfo(
                id = id,
                title = title,
                artists = track.artists.mapNotNull { it.name?.takeIf(String::isNotBlank) },
                album = track.album?.name,
                durationMs = track.durationMs,
                isrc = track.externalIds?.isrc
            )
        }
    }

    private suspend fun executeJsonRequest(
        method: String,
        url: String,
        jsonBody: String? = null
    ): String {
        var forceRefresh = false
        var refreshedOnce = false
        var rateLimitRetries = 0

        while (true) {
            val tokens = authProvider.getValidTokens(forceRefresh = forceRefresh)
            forceRefresh = false

            val result = withContext(Dispatchers.IO) {
                val builder = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer ${tokens.accessToken}")
                    .header("Accept", "application/json")

                when (method) {
                    "POST" -> builder.post((jsonBody ?: "{}").toRequestBody(JSON_MEDIA_TYPE))
                    "DELETE" -> builder.delete()
                    else -> builder.get()
                }

                httpClient.newCall(builder.build()).execute().use { response ->
                    HttpOutcome(
                        code = response.code,
                        body = if (response.code == 204) "" else response.body?.string().orEmpty(),
                        retryAfterHeader = response.header("Retry-After")
                    )
                }
            }

            when {
                result.code in 200..299 -> return result.body
                result.code == 401 && !refreshedOnce -> {
                    refreshedOnce = true
                    forceRefresh = true
                }
                result.code == 401 -> {
                    throw AuthExpiredException("La sesión de Spotify expiró. Vuelve a conectar tu cuenta.")
                }
                result.code == 429 && rateLimitRetries < MAX_RATE_LIMIT_RETRIES &&
                    !result.body.contains("QUOTA_EXCEEDED") -> {
                    rateLimitRetries++
                    val retrySeconds = result.retryAfterHeader?.toLongOrNull()?.coerceAtLeast(1L) ?: 2L
                    if (retrySeconds > 30L) throw IOException("Spotify limitó las solicitudes. Inténtalo más tarde.")
                    delayMs(retrySeconds * 1000L)
                }
                else -> {
                    throw IOException("Spotify no pudo completar la solicitud (${result.code})")
                }
            }
        }
    }

    private data class HttpOutcome(
        val code: Int,
        val body: String,
        val retryAfterHeader: String?
    )

    @Serializable
    private data class SpotifyTotalOnlyResponse(
        val total: Int = 0
    )

    @Serializable
    private data class SpotifyPlaylistsPage(
        val items: List<SpotifyPlaylistDto?> = emptyList(),
        val next: String? = null
    )

    @Serializable
    private data class SpotifyPlaylistDto(
        val id: String = "",
        val name: String = "",
        val owner: SpotifyOwner? = null,
        val items: SpotifyTracksRef? = null,
        val tracks: SpotifyTracksRef? = null
    )

    @Serializable
    private data class SpotifyOwner(val id: String? = null)

    @Serializable
    private data class SpotifyTracksRef(
        val total: Int? = null
    )

    @Serializable
    private data class SpotifyTrackItemsPage(
        val items: List<SpotifyTrackItemWrapper?> = emptyList(),
        val next: String? = null
    )

    @Serializable
    private data class SpotifyTrackItemWrapper(
        @SerialName("is_local") val isLocal: Boolean = false,
        val item: SpotifyTrackDto? = null,
        val track: SpotifyTrackDto? = null
    )

    @Serializable
    private data class SpotifyTrackDto(
        val id: String? = null,
        val name: String? = null,
        val type: String? = null,
        @SerialName("is_local") val isLocal: Boolean = false,
        val artists: List<SpotifyArtistDto> = emptyList(),
        val album: SpotifyAlbumDto? = null,
        @SerialName("duration_ms") val durationMs: Long? = null,
        @SerialName("external_ids") val externalIds: SpotifyExternalIds? = null
    )

    @Serializable
    private data class SpotifyArtistDto(
        val name: String? = null
    )

    @Serializable
    private data class SpotifyAlbumDto(
        val name: String? = null
    )

    @Serializable
    private data class SpotifyExternalIds(
        val isrc: String? = null
    )

    @Serializable
    private data class SpotifySearchResponse(
        val tracks: SpotifyTrackSearchPage? = null
    )

    @Serializable
    private data class SpotifyTrackSearchPage(
        val items: List<SpotifyTrackDto?> = emptyList()
    )

    @Serializable
    private data class CreateSpotifyPlaylistRequest(
        val name: String,
        val description: String,
        val public: Boolean
    )

    @Serializable
    private data class SpotifyCreatedPlaylist(
        val id: String
    )

    @Serializable
    private data class AddSpotifyTracksRequest(
        val uris: List<String>
    )

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val ADD_TRACKS_BATCH_SIZE = 100
        private const val MAX_RATE_LIMIT_RETRIES = 3
    }
}
