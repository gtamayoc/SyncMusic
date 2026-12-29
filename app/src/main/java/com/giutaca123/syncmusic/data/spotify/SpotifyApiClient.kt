package com.giutaca123.syncmusic.data.spotify

import android.util.Log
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
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val delayMs: suspend (Long) -> Unit = { delay(it) },
    private val json: Json = Json { ignoreUnknownKeys = true }
) : MusicServiceClient {

    override val provider: MusicProvider = MusicProvider.SPOTIFY

    private data class RecentCountEntry(
        val minCount: Int,
        val expiresAtMs: Long
    )

    private val recentCountsLock = Any()
    private val recentTrackCountFloors = mutableMapOf<String, RecentCountEntry>()

    private fun recordRecentMinTrackCount(playlistId: String, minCount: Int) {
        if (minCount <= 0) return
        val cleanId = playlistId.removePrefix("spotify:playlist:").trim()
        if (cleanId.isEmpty()) return
        val now = clockEpochMs()
        synchronized(recentCountsLock) {
            val existing = recentTrackCountFloors[cleanId]?.takeIf { it.expiresAtMs > now }
            val nextMin = maxOf(existing?.minCount ?: 0, minCount)
            recentTrackCountFloors[cleanId] = RecentCountEntry(
                minCount = nextMin,
                expiresAtMs = now + RECENT_COUNT_TTL_MS
            )
        }
    }

    private fun getRecentCountFloor(playlistId: String): RecentCountEntry? {
        val now = clockEpochMs()
        synchronized(recentCountsLock) {
            val entry = recentTrackCountFloors[playlistId] ?: return null
            if (entry.expiresAtMs <= now) {
                recentTrackCountFloors.remove(playlistId)
                return null
            }
            return entry
        }
    }

    private fun clearRecentCountFloor(playlistId: String) {
        synchronized(recentCountsLock) {
            recentTrackCountFloors.remove(playlistId)
        }
    }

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
                    val rawCount = listOfNotNull(item.items?.total, item.tracks?.total).maxOrNull()
                    val floor = getRecentCountFloor(item.id)
                    val resolvedCount = if (floor != null && (rawCount == null || rawCount < floor.minCount)) {
                        val liveTotal = runCatching {
                            val totalUrl = "${baseUrl.trimEnd('/')}/playlists/${item.id}/items".toHttpUrl().newBuilder()
                                .addQueryParameter("limit", "1")
                                .build()
                                .toString()
                            val totalBody = executeJsonRequest(method = "GET", url = totalUrl)
                            json.decodeFromString<SpotifyTotalOnlyResponse>(totalBody).total
                        }.getOrNull()
                        listOfNotNull(rawCount, liveTotal, floor.minCount).maxOrNull()
                    } else {
                        rawCount
                    }
                    result += PlaylistSummary(
                        id = item.id,
                        name = item.name,
                        trackCount = resolvedCount,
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

        val cleanIds = trackIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        addTracksToPlaylist(created.id, cleanIds)
        recordRecentMinTrackCount(created.id, cleanIds.size)

        return created.id
    }

    override suspend fun addTracksToPlaylist(
        playlistId: String,
        trackIds: List<String>
    ) {
        require(playlistId != LIKED_SONGS_PLAYLIST_ID) {
            "No se puede actualizar Canciones que me gustan"
        }
        val cleanPlaylistId = playlistId.removePrefix("spotify:playlist:").trim()
        val cleanIds = trackIds.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanIds.isEmpty()) return

        cleanIds.chunked(ADD_TRACKS_BATCH_SIZE).forEach { batch ->
            val addUrl = "${baseUrl.trimEnd('/')}/playlists/$cleanPlaylistId/items"
            val uris = batch.map { id ->
                if (id.startsWith("spotify:track:")) id else "spotify:track:$id"
            }
            val addPayload = json.encodeToString(AddSpotifyTracksRequest(uris = uris))
            executeJsonRequest(method = "POST", url = addUrl, jsonBody = addPayload)
        }
        recordRecentMinTrackCount(cleanPlaylistId, cleanIds.distinct().size)
    }

    override suspend fun deletePlaylist(playlistId: String) {
        require(playlistId != LIKED_SONGS_PLAYLIST_ID) {
            "No se puede eliminar Canciones que me gustan"
        }
        val cleanId = playlistId.removePrefix("spotify:playlist:").trim()
        val libraryUrl = "${baseUrl.trimEnd('/')}/me/library".toHttpUrl().newBuilder()
            .addQueryParameter("uris", "spotify:playlist:$cleanId")
            .build()
            .toString()
        try {
            executeJsonRequest(method = "DELETE", url = libraryUrl)
        } catch (ex: SpotifyApiException) {
            if (ex.statusCode in DELETE_FALLBACK_STATUS_CODES) {
                val legacyUrl = "${baseUrl.trimEnd('/')}/playlists/$cleanId/followers"
                executeJsonRequest(method = "DELETE", url = legacyUrl)
            } else {
                throw ex
            }
        }
        clearRecentCountFloor(cleanId)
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
                    else -> builder.header("Cache-Control", "no-cache").get()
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
                    val detail = extractApiErrorDetail(result.body)
                    val path = runCatching { url.toHttpUrl().encodedPath }.getOrDefault(url.substringBefore('?'))
                    runCatching {
                        Log.w(TAG, "Spotify API $method $path failed with HTTP ${result.code}${detail?.let { ": $it" }.orEmpty()}")
                    }
                    if (result.code == 403 && detail?.contains("scope", ignoreCase = true) == true) {
                        throw SpotifyApiException(
                            403,
                            "Faltan permisos en Spotify para esta acción (403). Desconecta y vuelve a conectar Spotify para actualizarlos."
                        )
                    }
                    val suffix = detail?.let { ": ${it.trimEnd('.')}" }.orEmpty()
                    throw SpotifyApiException(
                        result.code,
                        "Spotify no pudo completar la solicitud (${result.code})$suffix."
                    )
                }
            }
        }
    }

    private fun extractApiErrorDetail(body: String): String? {
        if (body.isBlank()) return null
        return runCatching {
            json.decodeFromString<SpotifyErrorEnvelope>(body).error?.message
                ?.replace(WHITESPACE_REGEX, " ")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.take(MAX_ERROR_MESSAGE_CHARS)
        }.getOrNull()
    }

    private class SpotifyApiException(
        val statusCode: Int,
        message: String
    ) : IOException(message)

    @Serializable
    private data class SpotifyErrorEnvelope(
        val error: SpotifyErrorBody? = null
    )

    @Serializable
    private data class SpotifyErrorBody(
        val status: Int? = null,
        val message: String? = null
    )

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
        private const val TAG = "SpotifyApiClient"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val ADD_TRACKS_BATCH_SIZE = 100
        private const val MAX_RATE_LIMIT_RETRIES = 3
        private const val RECENT_COUNT_TTL_MS = 10 * 60_000L
        private const val MAX_ERROR_MESSAGE_CHARS = 160
        private val DELETE_FALLBACK_STATUS_CODES = setOf(404, 405, 501, 502)
        private val WHITESPACE_REGEX = Regex("\\s+")
    }
}
