package com.giutaca123.syncmusic.data.ytmusic

import android.util.Log
import com.giutaca123.syncmusic.domain.model.AuthExpiredException
import com.giutaca123.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_ID
import com.giutaca123.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_NAME
import com.giutaca123.syncmusic.domain.model.MusicProvider
import com.giutaca123.syncmusic.domain.model.PlaylistSummary
import com.giutaca123.syncmusic.domain.model.QuotaExceededException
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

data class YouTubeChannelInfo(
    val id: String?,
    val title: String
)

interface YouTubeAccountVerifier {
    suspend fun fetchAccountInfo(accessToken: String): YouTubeChannelInfo
}

class YouTubeMusicApiClient(
    private val authProvider: YouTubeAuthProvider,
    private val httpClient: OkHttpClient,
    private val baseUrl: String = "https://www.googleapis.com/youtube/v3",
    private val delayMs: suspend (Long) -> Unit = { delay(it) },
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
) : MusicServiceClient, YouTubeAccountVerifier {

    override val provider: MusicProvider = MusicProvider.YOUTUBE_MUSIC

    private val searchCacheLock = Any()
    private val searchCache = object : LinkedHashMap<String, List<TrackInfo>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<TrackInfo>>?): Boolean =
            size > MAX_SEARCH_CACHE_ENTRIES
    }

    override suspend fun fetchAccountInfo(accessToken: String): YouTubeChannelInfo {
        val url = "${baseUrl.trimEnd('/')}/channels".toHttpUrl().newBuilder()
            .addQueryParameter("part", "snippet")
            .addQueryParameter("mine", "true")
            .build()
            .toString()

        val body = executeJsonRequest(
            method = "GET",
            url = url,
            explicitAccessToken = accessToken
        )
        val response = json.decodeFromString<YouTubeChannelsResponse>(body)
        val channel = response.items.firstOrNull()
        val title = channel?.snippet?.title
            ?.let(::decodeHtmlEntities)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "YouTube Music"
        return YouTubeChannelInfo(
            id = channel?.id?.takeIf { it.isNotBlank() },
            title = title
        )
    }

    override suspend fun listPlaylists(): List<PlaylistSummary> {
        val result = mutableListOf(
            PlaylistSummary(
                id = LIKED_SONGS_PLAYLIST_ID,
                name = LIKED_SONGS_PLAYLIST_NAME,
                trackCount = null,
                isLikedSongs = true
            )
        )

        var pageToken: String? = null
        do {
            val urlBuilder = "${baseUrl.trimEnd('/')}/playlists".toHttpUrl().newBuilder()
                .addQueryParameter("part", "snippet,contentDetails")
                .addQueryParameter("mine", "true")
                .addQueryParameter("maxResults", MAX_RESULTS.toString())
            if (!pageToken.isNullOrBlank()) {
                urlBuilder.addQueryParameter("pageToken", pageToken)
            }

            val body = executeJsonRequest(method = "GET", url = urlBuilder.build().toString())
            val page = json.decodeFromString<YouTubePlaylistsResponse>(body)
            page.items.forEach { item ->
                val id = item.id.takeIf { it.isNotBlank() } ?: return@forEach
                val name = item.snippet?.title
                    ?.let(::decodeHtmlEntities)
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: return@forEach
                result += PlaylistSummary(
                    id = id,
                    name = name,
                    trackCount = item.contentDetails?.itemCount,
                    isLikedSongs = false
                )
            }
            pageToken = page.nextPageToken
        } while (!pageToken.isNullOrBlank())

        return result
    }

    override suspend fun getPlaylistTracks(playlistId: String): List<TrackInfo> {
        return if (playlistId == LIKED_SONGS_PLAYLIST_ID) {
            fetchLikedMusicTracks()
        } else {
            fetchRegularPlaylistTracks(playlistId)
        }
    }

    override suspend fun searchCandidates(track: TrackInfo): List<TrackInfo> {
        val cleanTitle = TrackMatcher.normalizeText(track.title).ifBlank { track.title.trim() }
        val primaryArtist = track.artists.firstOrNull()?.let {
            TrackMatcher.normalizeArtist(it).ifBlank { it.trim() }
        }.orEmpty()
        val query = listOf(cleanTitle, primaryArtist).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return emptyList()

        val cacheKey = query.lowercase().trim()
        synchronized(searchCacheLock) {
            searchCache[cacheKey]?.let { return it }
        }

        val url = "${baseUrl.trimEnd('/')}/search".toHttpUrl().newBuilder()
            .addQueryParameter("part", "snippet")
            .addQueryParameter("type", "video")
            .addQueryParameter("videoCategoryId", MUSIC_CATEGORY_ID)
            .addQueryParameter("maxResults", SEARCH_MAX_RESULTS.toString())
            .addQueryParameter("q", query)
            .build()
            .toString()

        val body = executeJsonRequest(method = "GET", url = url)
        val response = json.decodeFromString<YouTubeSearchResponse>(body)
        val candidates = response.items.mapNotNull { item ->
            val videoId = item.id?.videoId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val snippet = item.snippet ?: return@mapNotNull null
            val title = decodeHtmlEntities(snippet.title.orEmpty()).trim().takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val artist = decodeHtmlEntities(snippet.channelTitle.orEmpty()).trim()
            TrackInfo(
                id = videoId,
                title = title,
                artists = if (artist.isNotBlank()) listOf(artist) else emptyList()
            )
        }
        synchronized(searchCacheLock) {
            searchCache[cacheKey] = candidates
        }
        return candidates
    }

    override suspend fun createPlaylistWithTracks(
        name: String,
        description: String,
        trackIds: List<String>
    ): String {
        val createUrl = "${baseUrl.trimEnd('/')}/playlists".toHttpUrl().newBuilder()
            .addQueryParameter("part", "snippet,status")
            .build()
            .toString()

        val createPayload = json.encodeToString(
            CreatePlaylistRequest(
                snippet = CreatePlaylistSnippet(title = name, description = description),
                status = CreatePlaylistStatus(privacyStatus = "private")
            )
        )
        val createdBody = executeJsonRequest(
            method = "POST",
            url = createUrl,
            jsonBody = createPayload
        )
        val created = json.decodeFromString<YouTubeCreatedPlaylist>(createdBody)
        require(created.id.isNotBlank()) { "YouTube no devolvió el identificador de la lista creada." }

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
        val cleanIds = trackIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanIds.isEmpty()) return

        val insertUrl = "${baseUrl.trimEnd('/')}/playlistItems".toHttpUrl().newBuilder()
            .addQueryParameter("part", "snippet")
            .build()
            .toString()

        cleanIds.forEach { videoId ->
            val itemPayload = json.encodeToString(
                InsertPlaylistItemRequest(
                    snippet = InsertPlaylistItemSnippet(
                        playlistId = playlistId,
                        resourceId = InsertPlaylistItemResourceId(kind = "youtube#video", videoId = videoId)
                    )
                )
            )
            executeJsonRequest(
                method = "POST",
                url = insertUrl,
                jsonBody = itemPayload,
                ignoreAlreadyExists = true
            )
        }
    }

    override suspend fun deletePlaylist(playlistId: String) {
        require(playlistId != LIKED_SONGS_PLAYLIST_ID) {
            "No se puede eliminar Canciones que me gustan"
        }
        val url = "${baseUrl.trimEnd('/')}/playlists".toHttpUrl().newBuilder()
            .addQueryParameter("id", playlistId)
            .build()
            .toString()
        executeJsonRequest(method = "DELETE", url = url)
    }

    private suspend fun fetchLikedMusicTracks(): List<TrackInfo> {
        val tracks = mutableListOf<TrackInfo>()
        var pageToken: String? = null
        do {
            val urlBuilder = "${baseUrl.trimEnd('/')}/videos".toHttpUrl().newBuilder()
                .addQueryParameter("part", "snippet,contentDetails")
                .addQueryParameter("myRating", "like")
                .addQueryParameter("maxResults", MAX_RESULTS.toString())
            if (!pageToken.isNullOrBlank()) {
                urlBuilder.addQueryParameter("pageToken", pageToken)
            }

            val body = executeJsonRequest(method = "GET", url = urlBuilder.build().toString())
            val page = json.decodeFromString<YouTubeVideosResponse>(body)
            page.items.forEach { video ->
                val snippet = video.snippet ?: return@forEach
                if (snippet.categoryId != MUSIC_CATEGORY_ID) return@forEach
                val id = video.id.takeIf { it.isNotBlank() } ?: return@forEach
                val title = decodeHtmlEntities(snippet.title.orEmpty()).trim().takeIf { it.isNotBlank() }
                    ?: return@forEach
                val artist = decodeHtmlEntities(snippet.channelTitle.orEmpty()).trim()
                tracks += TrackInfo(
                    id = id,
                    title = title,
                    artists = if (artist.isNotBlank()) listOf(artist) else emptyList(),
                    durationMs = parseIsoDurationMs(video.contentDetails?.duration)
                )
            }
            pageToken = page.nextPageToken
        } while (!pageToken.isNullOrBlank())

        return tracks
    }

    private suspend fun fetchRegularPlaylistTracks(playlistId: String): List<TrackInfo> {
        data class RawPlaylistEntry(
            val videoId: String,
            val fallbackTitle: String,
            val fallbackArtist: String
        )

        val rawEntries = mutableListOf<RawPlaylistEntry>()
        var pageToken: String? = null
        do {
            val urlBuilder = "${baseUrl.trimEnd('/')}/playlistItems".toHttpUrl().newBuilder()
                .addQueryParameter("part", "snippet,contentDetails")
                .addQueryParameter("playlistId", playlistId)
                .addQueryParameter("maxResults", MAX_RESULTS.toString())
            if (!pageToken.isNullOrBlank()) {
                urlBuilder.addQueryParameter("pageToken", pageToken)
            }

            val body = executeJsonRequest(method = "GET", url = urlBuilder.build().toString())
            val page = json.decodeFromString<YouTubePlaylistItemsResponse>(body)
            page.items.forEach { item ->
                val snippet = item.snippet ?: return@forEach
                val videoId = item.contentDetails?.videoId
                    ?: snippet.resourceId?.videoId
                    ?: return@forEach
                if (videoId.isBlank()) return@forEach
                val title = decodeHtmlEntities(snippet.title.orEmpty()).trim()
                if (title.isBlank() || title == "Deleted video" || title == "Private video") {
                    return@forEach
                }
                val artist = decodeHtmlEntities(
                    snippet.videoOwnerChannelTitle ?: snippet.channelTitle.orEmpty()
                ).trim()
                rawEntries += RawPlaylistEntry(
                    videoId = videoId,
                    fallbackTitle = title,
                    fallbackArtist = artist
                )
            }
            pageToken = page.nextPageToken
        } while (!pageToken.isNullOrBlank())

        if (rawEntries.isEmpty()) return emptyList()

        val videoDetailsById = mutableMapOf<String, YouTubeVideoDto>()
        rawEntries.map { it.videoId }.distinct().chunked(MAX_RESULTS).forEach { batchIds ->
            val url = "${baseUrl.trimEnd('/')}/videos".toHttpUrl().newBuilder()
                .addQueryParameter("part", "snippet,contentDetails")
                .addQueryParameter("id", batchIds.joinToString(","))
                .build()
                .toString()
            val body = executeJsonRequest(method = "GET", url = url)
            val response = json.decodeFromString<YouTubeVideosResponse>(body)
            response.items.forEach { video ->
                if (video.id.isNotBlank()) {
                    videoDetailsById[video.id] = video
                }
            }
        }

        return rawEntries.map { entry ->
            val details = videoDetailsById[entry.videoId]
            val title = details?.snippet?.title
                ?.let(::decodeHtmlEntities)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: entry.fallbackTitle
            val artist = details?.snippet?.channelTitle
                ?.let(::decodeHtmlEntities)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: entry.fallbackArtist
            TrackInfo(
                id = entry.videoId,
                title = title,
                artists = if (artist.isNotBlank()) listOf(artist) else emptyList(),
                durationMs = parseIsoDurationMs(details?.contentDetails?.duration)
            )
        }
    }

    private suspend fun executeJsonRequest(
        method: String,
        url: String,
        jsonBody: String? = null,
        explicitAccessToken: String? = null,
        ignoreAlreadyExists: Boolean = false
    ): String {
        var forceRefresh = false
        var refreshedOnce = false
        var rateLimitRetries = 0

        while (true) {
            val accessToken = explicitAccessToken ?: authProvider.getValidAccessToken(forceRefresh = forceRefresh)
            forceRefresh = false

            val result = withContext(Dispatchers.IO) {
                val builder = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $accessToken")
                    .header("Accept", "application/json")

                when (method) {
                    "POST" -> builder.post((jsonBody ?: "{}").toRequestBody(JSON_MEDIA_TYPE))
                    "DELETE" -> builder.delete()
                    else -> builder.get()
                }

                httpClient.newCall(builder.build()).execute().use { response ->
                    HttpOutcome(
                        code = response.code,
                        body = if (response.code == 204) "" else response.body?.string().orEmpty()
                    )
                }
            }

            when {
                result.code in 200..299 -> return result.body
                result.code == 401 && explicitAccessToken == null && !refreshedOnce -> {
                    refreshedOnce = true
                    forceRefresh = true
                }
                result.code == 401 -> {
                    throw AuthExpiredException("La sesión de YouTube Music expiró. Vuelve a conectar tu cuenta.")
                }
                result.code == 409 && ignoreAlreadyExists && isAlreadyExistsError(result.body) -> {
                    val path = runCatching { url.toHttpUrl().encodedPath }.getOrDefault(url.substringBefore('?'))
                    runCatching {
                        Log.w(TAG, "YouTube API $method $path returned 409 alreadyExists; skipping duplicate item")
                    }
                    return ""
                }
                (result.code == 403 || result.code == 429) && isQuotaError(result.body) -> {
                    throw QuotaExceededException("Se alcanzó la cuota diaria de la API de YouTube. Inténtalo más tarde.")
                }
                result.code == 429 && rateLimitRetries < MAX_RATE_LIMIT_RETRIES -> {
                    rateLimitRetries++
                    delayMs(TRANSIENT_RATE_LIMIT_DELAY_MS)
                }
                else -> {
                    val detail = extractApiErrorDetail(result.body)
                    val path = runCatching { url.toHttpUrl().encodedPath }.getOrDefault(url.substringBefore('?'))
                    runCatching {
                        Log.w(TAG, "YouTube API $method $path failed with HTTP ${result.code}${detail?.let { ": $it" }.orEmpty()}")
                    }
                    val suffix = detail?.let { ": ${it.trimEnd('.')}" }.orEmpty()
                    throw IOException("YouTube API no pudo completar la solicitud (${result.code})$suffix.")
                }
            }
        }
    }

    private fun isQuotaError(body: String): Boolean =
        body.contains("quotaExceeded", ignoreCase = true) ||
            body.contains("dailyLimitExceeded", ignoreCase = true) ||
            body.contains("quota exceeded", ignoreCase = true)

    private fun isAlreadyExistsError(body: String): Boolean =
        body.contains("alreadyExists", ignoreCase = true) ||
            body.contains("already exists", ignoreCase = true)

    private fun extractApiErrorDetail(body: String): String? {
        if (body.isBlank()) return null
        val error = runCatching { json.decodeFromString<YouTubeErrorEnvelope>(body).error }.getOrNull()
            ?: return null
        val reason = error.errors.firstOrNull()?.reason
            ?.replace(WHITESPACE_REGEX, " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val message = (error.errors.firstOrNull()?.message ?: error.message)
            ?.replace(WHITESPACE_REGEX, " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.take(MAX_ERROR_MESSAGE_CHARS)
        return when {
            reason != null && message != null -> "$reason — $message"
            reason != null -> reason
            message != null -> message
            else -> null
        }
    }

    private data class HttpOutcome(
        val code: Int,
        val body: String
    )

    @Serializable
    private data class YouTubeChannelsResponse(
        val items: List<YouTubeChannelDto> = emptyList()
    )

    @Serializable
    private data class YouTubeChannelDto(
        val id: String = "",
        val snippet: YouTubeSnippetDto? = null
    )

    @Serializable
    private data class YouTubePlaylistsResponse(
        val items: List<YouTubePlaylistDto> = emptyList(),
        val nextPageToken: String? = null
    )

    @Serializable
    private data class YouTubePlaylistDto(
        val id: String = "",
        val snippet: YouTubeSnippetDto? = null,
        val contentDetails: YouTubePlaylistContentDetails? = null
    )

    @Serializable
    private data class YouTubePlaylistContentDetails(
        val itemCount: Int? = null
    )

    @Serializable
    private data class YouTubePlaylistItemsResponse(
        val items: List<YouTubePlaylistItemDto> = emptyList(),
        val nextPageToken: String? = null
    )

    @Serializable
    private data class YouTubePlaylistItemDto(
        val snippet: YouTubeSnippetDto? = null,
        val contentDetails: YouTubePlaylistItemContentDetails? = null
    )

    @Serializable
    private data class YouTubePlaylistItemContentDetails(
        val videoId: String? = null
    )

    @Serializable
    private data class YouTubeVideosResponse(
        val items: List<YouTubeVideoDto> = emptyList(),
        val nextPageToken: String? = null
    )

    @Serializable
    private data class YouTubeVideoDto(
        val id: String = "",
        val snippet: YouTubeSnippetDto? = null,
        val contentDetails: YouTubeVideoContentDetails? = null
    )

    @Serializable
    private data class YouTubeVideoContentDetails(
        val duration: String? = null
    )

    @Serializable
    private data class YouTubeSearchResponse(
        val items: List<YouTubeSearchItemDto> = emptyList()
    )

    @Serializable
    private data class YouTubeSearchItemDto(
        val id: YouTubeSearchId? = null,
        val snippet: YouTubeSnippetDto? = null
    )

    @Serializable
    private data class YouTubeSearchId(
        val videoId: String? = null
    )

    @Serializable
    private data class YouTubeSnippetDto(
        val title: String? = null,
        val channelTitle: String? = null,
        val videoOwnerChannelTitle: String? = null,
        val categoryId: String? = null,
        val resourceId: YouTubeResourceId? = null
    )

    @Serializable
    private data class YouTubeResourceId(
        val kind: String = "youtube#video",
        val videoId: String? = null
    )

    @Serializable
    private data class CreatePlaylistRequest(
        val snippet: CreatePlaylistSnippet,
        val status: CreatePlaylistStatus
    )

    @Serializable
    private data class CreatePlaylistSnippet(
        val title: String,
        val description: String
    )

    @Serializable
    private data class CreatePlaylistStatus(
        val privacyStatus: String
    )

    @Serializable
    private data class YouTubeCreatedPlaylist(
        val id: String = ""
    )

    @Serializable
    private data class InsertPlaylistItemRequest(
        val snippet: InsertPlaylistItemSnippet
    )

    @Serializable
    private data class InsertPlaylistItemSnippet(
        val playlistId: String,
        val resourceId: InsertPlaylistItemResourceId
    )

    @Serializable
    private data class InsertPlaylistItemResourceId(
        val kind: String,
        val videoId: String
    )

    @Serializable
    private data class YouTubeErrorEnvelope(
        val error: YouTubeErrorBody? = null
    )

    @Serializable
    private data class YouTubeErrorBody(
        val message: String? = null,
        val errors: List<YouTubeErrorDetail> = emptyList()
    )

    @Serializable
    private data class YouTubeErrorDetail(
        val reason: String? = null,
        val message: String? = null
    )

    companion object {
        private const val TAG = "YouTubeMusicApiClient"
        private const val MUSIC_CATEGORY_ID = "10"
        private const val MAX_RESULTS = 50
        private const val SEARCH_MAX_RESULTS = 10
        private const val MAX_SEARCH_CACHE_ENTRIES = 500
        private const val MAX_ERROR_MESSAGE_CHARS = 160
        private const val MAX_RATE_LIMIT_RETRIES = 2
        private const val TRANSIENT_RATE_LIMIT_DELAY_MS = 1_500L
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val ISO_DURATION_REGEX = Regex("^PT(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?$")

        internal fun parseIsoDurationMs(iso: String?): Long? {
            if (iso.isNullOrBlank()) return null
            val match = ISO_DURATION_REGEX.matchEntire(iso.trim()) ?: return null
            val hours = match.groupValues[1].toLongOrNull() ?: 0L
            val minutes = match.groupValues[2].toLongOrNull() ?: 0L
            val seconds = match.groupValues[3].toLongOrNull() ?: 0L
            val totalSeconds = hours * 3600L + minutes * 60L + seconds
            return if (totalSeconds > 0L) totalSeconds * 1000L else null
        }

        internal fun decodeHtmlEntities(input: String): String {
            if (!input.contains('&')) return input
            return input
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&")
        }
    }
}
