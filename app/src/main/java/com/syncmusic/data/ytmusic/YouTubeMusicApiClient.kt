package com.syncmusic.data.ytmusic

import com.syncmusic.data.session.SessionStore
import com.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_ID
import com.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_NAME
import com.syncmusic.domain.model.MusicProvider
import com.syncmusic.domain.model.PlaylistSummary
import com.syncmusic.domain.model.TrackInfo
import com.syncmusic.domain.repository.MusicServiceClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

interface YouTubeMusicAccountVerifier {
    suspend fun fetchAccountName(cookie: String, authUser: String = "0"): String
}

class YouTubeMusicApiClient(
    private val sessionStore: SessionStore,
    private val httpClient: OkHttpClient,
    private val baseUrl: String = "https://music.youtube.com/youtubei/v1",
    private val origin: String = SapisidHashGenerator.DEFAULT_ORIGIN,
    private val clockSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
    private val json: Json = Json { ignoreUnknownKeys = true }
) : MusicServiceClient, YouTubeMusicAccountVerifier {

    override val provider: MusicProvider = MusicProvider.YOUTUBE_MUSIC

    override suspend fun fetchAccountName(cookie: String, authUser: String): String {
        val payload = buildJsonObject {
            put("context", buildClientContext())
        }
        val responseRoot = postInnerTube(
            endpoint = "/account/account_menu",
            payload = payload,
            cookie = cookie,
            authUser = authUser
        )

        val accountHeader = findFirstObjectWithKey(responseRoot, "activeAccountHeaderRenderer")
            ?.get("activeAccountHeaderRenderer")
            ?.asObjectOrNull()
        val accountName = accountHeader
            ?.get("accountName")
            ?.let(::extractRunsText)
            ?.takeIf { it.isNotBlank() }

        return accountName ?: "YouTube Music"
    }

    override suspend fun listPlaylists(): List<PlaylistSummary> {
        val result = linkedMapOf<String, PlaylistSummary>()
        result[LIKED_SONGS_PLAYLIST_ID] = PlaylistSummary(
            id = LIKED_SONGS_PLAYLIST_ID,
            name = LIKED_SONGS_PLAYLIST_NAME,
            trackCount = null,
            isLikedSongs = true
        )

        val seenContinuations = mutableSetOf<String>()
        var continuationToken: String? = null
        var firstRequest = true

        while (firstRequest || continuationToken != null) {
            val payload = buildJsonObject {
                put("context", buildClientContext())
                if (firstRequest) {
                    put("browseId", "FEmusic_liked_playlists")
                } else {
                    put("continuation", continuationToken!!)
                }
            }
            val queryParams = if (continuationToken != null) {
                mapOf("continuation" to continuationToken)
            } else {
                emptyMap()
            }

            val root = postInnerTube(
                endpoint = "/browse",
                payload = payload,
                queryParams = queryParams
            )
            firstRequest = false

            parsePlaylistsFromTree(root).forEach { playlist ->
                result.putIfAbsent(playlist.id, playlist)
            }

            val nextToken = findContinuationToken(root)
            continuationToken = if (nextToken != null && seenContinuations.add(nextToken)) {
                nextToken
            } else {
                null
            }
        }

        return result.values.toList()
    }

    override suspend fun getPlaylistTracks(playlistId: String): List<TrackInfo> {
        val browseId = when {
            playlistId == LIKED_SONGS_PLAYLIST_ID -> "VLLM"
            playlistId.startsWith("VL") -> playlistId
            else -> "VL$playlistId"
        }

        val tracks = mutableListOf<TrackInfo>()
        val seenContinuations = mutableSetOf<String>()
        var continuationToken: String? = null
        var firstRequest = true

        while (firstRequest || continuationToken != null) {
            val payload = buildJsonObject {
                put("context", buildClientContext())
                if (firstRequest) {
                    put("browseId", browseId)
                } else {
                    put("continuation", continuationToken!!)
                }
            }
            val queryParams = if (continuationToken != null) {
                mapOf("continuation" to continuationToken)
            } else {
                emptyMap()
            }

            val root = postInnerTube(
                endpoint = "/browse",
                payload = payload,
                queryParams = queryParams
            )
            firstRequest = false

            tracks += parseTracksFromTree(root)

            val nextToken = findContinuationToken(root)
            continuationToken = if (nextToken != null && seenContinuations.add(nextToken)) {
                nextToken
            } else {
                null
            }
        }

        return tracks
    }

    override suspend fun searchCandidates(track: TrackInfo): List<TrackInfo> {
        val query = listOf(track.title.trim(), track.artists.firstOrNull()?.trim().orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        if (query.isBlank()) return emptyList()

        val filtered = executeSearch(query = query, params = SONGS_SEARCH_PARAMS)
        if (filtered.isNotEmpty()) return filtered

        return executeSearch(query = query, params = null)
    }

    override suspend fun createPlaylistWithTracks(
        name: String,
        description: String,
        trackIds: List<String>
    ): String {
        val createPayload = buildJsonObject {
            put("context", buildClientContext())
            put("title", name)
            put("description", description)
            put("privacyStatus", "PRIVATE")
        }
        val createRoot = postInnerTube(endpoint = "/playlist/create", payload = createPayload)
        val rawPlaylistId = createRoot["playlistId"]?.asStringOrNull()
            ?: throw IOException("YouTube Music no devolvió playlistId al crear la lista")
        val cleanPlaylistId = rawPlaylistId.removePrefix("VL")

        trackIds.chunked(ADD_VIDEOS_BATCH_SIZE).forEach { batch ->
            val editPayload = buildJsonObject {
                put("context", buildClientContext())
                put("playlistId", cleanPlaylistId)
                put(
                    "actions",
                    buildJsonArray {
                        batch.forEach { videoId ->
                            add(
                                buildJsonObject {
                                    put("action", "ACTION_ADD_VIDEO")
                                    put("addedVideoId", videoId)
                                }
                            )
                        }
                    }
                )
            }
            postInnerTube(endpoint = "/browse/edit_playlist", payload = editPayload)
        }

        return cleanPlaylistId
    }

    private suspend fun executeSearch(query: String, params: String?): List<TrackInfo> {
        val payload = buildJsonObject {
            put("context", buildClientContext())
            put("query", query)
            if (params != null) {
                put("params", params)
            }
        }
        val root = postInnerTube(endpoint = "/search", payload = payload)
        return parseTracksFromTree(root)
    }

    private suspend fun postInnerTube(
        endpoint: String,
        payload: JsonObject,
        queryParams: Map<String, String> = emptyMap(),
        cookie: String? = null,
        authUser: String? = null
    ): JsonObject {
        val session = if (cookie == null) {
            sessionStore.getYouTubeMusicSession()
                ?: throw IllegalStateException("YouTube Music no está conectado")
        } else {
            null
        }
        val effectiveCookie = cookie ?: session!!.cookie
        val effectiveAuthUser = authUser ?: session!!.authUser
        val authHeader = SapisidHashGenerator.buildAuthorizationHeader(
            cookieHeader = effectiveCookie,
            origin = origin,
            epochSeconds = clockSeconds()
        )

        val urlBuilder = "${baseUrl.trimEnd('/')}$endpoint".toHttpUrl().newBuilder()
            .addQueryParameter("prettyPrint", "false")
        queryParams.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("Authorization", authHeader)
            .header("Cookie", effectiveCookie)
            .header("Origin", origin)
            .header("Referer", "$origin/")
            .header("X-Origin", origin)
            .header("X-Goog-AuthUser", effectiveAuthUser)
            .header("X-Youtube-Client-Name", CLIENT_NAME_ID)
            .header("X-Youtube-Client-Version", CLIENT_VERSION)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return withContext(Dispatchers.IO) {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("YouTube Music API error (${response.code}): $body")
                }
                json.parseToJsonElement(body).jsonObject
            }
        }
    }

    private fun buildClientContext(): JsonObject = buildJsonObject {
        put(
            "client",
            buildJsonObject {
                put("clientName", CLIENT_NAME)
                put("clientVersion", CLIENT_VERSION)
                put("hl", "es")
                put("gl", "US")
            }
        )
    }

    private fun parsePlaylistsFromTree(root: JsonElement): List<PlaylistSummary> {
        val playlists = mutableListOf<PlaylistSummary>()
        collectObjects(root) { obj ->
            val twoRow = obj["musicTwoRowItemRenderer"]?.asObjectOrNull()
            if (twoRow != null) {
                parseTwoRowPlaylist(twoRow)?.let(playlists::add)
            }
            val responsive = obj["musicResponsiveListItemRenderer"]?.asObjectOrNull()
            if (responsive != null) {
                parseResponsivePlaylist(responsive)?.let(playlists::add)
            }
        }
        return playlists
    }

    private fun parseTwoRowPlaylist(renderer: JsonObject): PlaylistSummary? {
        val browseId = renderer["navigationEndpoint"]
            ?.asObjectOrNull()
            ?.get("browseEndpoint")
            ?.asObjectOrNull()
            ?.get("browseId")
            ?.asStringOrNull()
            ?: return null

        val normalizedId = normalizePlaylistId(browseId) ?: return null
        val title = renderer["title"]?.let(::extractRunsText)?.takeIf { it.isNotBlank() } ?: return null
        val subtitleText = renderer["subtitle"]?.let(::extractRunsText).orEmpty()
        return PlaylistSummary(
            id = normalizedId,
            name = title,
            trackCount = extractTrackCountFromText(subtitleText),
            isLikedSongs = false
        )
    }

    private fun parseResponsivePlaylist(renderer: JsonObject): PlaylistSummary? {
        val browseId = renderer["navigationEndpoint"]
            ?.asObjectOrNull()
            ?.get("browseEndpoint")
            ?.asObjectOrNull()
            ?.get("browseId")
            ?.asStringOrNull()
            ?: return null

        val normalizedId = normalizePlaylistId(browseId) ?: return null
        val columns = renderer["flexColumns"]?.asArrayOrNull() ?: return null
        val title = columns.getOrNull(0)
            ?.asObjectOrNull()
            ?.get("musicResponsiveListItemFlexColumnRenderer")
            ?.asObjectOrNull()
            ?.get("text")
            ?.let(::extractRunsText)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val subtitle = columns.getOrNull(1)
            ?.asObjectOrNull()
            ?.get("musicResponsiveListItemFlexColumnRenderer")
            ?.asObjectOrNull()
            ?.get("text")
            ?.let(::extractRunsText)
            .orEmpty()
        return PlaylistSummary(
            id = normalizedId,
            name = title,
            trackCount = extractTrackCountFromText(subtitle),
            isLikedSongs = false
        )
    }

    private fun normalizePlaylistId(browseId: String): String? {
        if (browseId in EXCLUDED_PLAYLIST_BROWSE_IDS) return null
        if (browseId.startsWith("FE") || browseId.startsWith("SP")) return null
        if (!browseId.startsWith("VL") && !browseId.startsWith("PL")) return null
        val clean = browseId.removePrefix("VL")
        if (clean == "LM" || clean == "SE" || clean.isBlank()) return null
        return clean
    }

    private fun parseTracksFromTree(root: JsonElement): List<TrackInfo> {
        val tracks = mutableListOf<TrackInfo>()
        collectObjects(root) { obj ->
            val renderer = obj["musicResponsiveListItemRenderer"]?.asObjectOrNull() ?: return@collectObjects
            parseTrackRenderer(renderer)?.let(tracks::add)
        }
        return tracks
    }

    private fun parseTrackRenderer(renderer: JsonObject): TrackInfo? {
        val videoId = renderer["playlistItemData"]
            ?.asObjectOrNull()
            ?.get("videoId")
            ?.asStringOrNull()
            ?: findFirstObjectWithKey(renderer, "watchEndpoint")
                ?.get("watchEndpoint")
                ?.asObjectOrNull()
                ?.get("videoId")
                ?.asStringOrNull()
            ?: return null

        val flexColumns = renderer["flexColumns"]?.asArrayOrNull() ?: return null
        val title = flexColumns.getOrNull(0)
            ?.asObjectOrNull()
            ?.get("musicResponsiveListItemFlexColumnRenderer")
            ?.asObjectOrNull()
            ?.get("text")
            ?.let(::extractRunsText)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null

        val secondRuns = flexColumns.getOrNull(1)
            ?.asObjectOrNull()
            ?.get("musicResponsiveListItemFlexColumnRenderer")
            ?.asObjectOrNull()
            ?.get("text")
            ?.asObjectOrNull()
            ?.get("runs")
            ?.asArrayOrNull()
            .orEmpty()

        val artists = extractArtists(secondRuns)
        val durationMs = extractDurationMs(renderer, secondRuns)

        return TrackInfo(
            id = videoId,
            title = title,
            artists = artists,
            durationMs = durationMs
        )
    }

    private fun extractArtists(runs: List<JsonElement>): List<String> {
        val artistLinked = runs.mapNotNull { runEl ->
            val run = runEl.asObjectOrNull() ?: return@mapNotNull null
            val text = run["text"]?.asStringOrNull()?.trim() ?: return@mapNotNull null
            val browseId = run["navigationEndpoint"]
                ?.asObjectOrNull()
                ?.get("browseEndpoint")
                ?.asObjectOrNull()
                ?.get("browseId")
                ?.asStringOrNull()
            if (browseId != null && (browseId.startsWith("UC") || browseId.startsWith("MPLA"))) {
                text.takeIf { it.isNotBlank() }
            } else {
                null
            }
        }
        if (artistLinked.isNotEmpty()) return artistLinked

        val rawParts = runs.mapNotNull { it.asObjectOrNull()?.get("text")?.asStringOrNull() }
            .joinToString("")
            .split("•")
            .map { it.trim() }
            .filter { it.isNotBlank() && !isDurationToken(it) && !isMediaTypeLabel(it) }

        return rawParts.firstOrNull()
            ?.split("&", ",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()
    }

    private fun extractDurationMs(renderer: JsonObject, subtitleRuns: List<JsonElement>): Long? {
        val fixedColumns = renderer["fixedColumns"]?.asArrayOrNull().orEmpty()
        fixedColumns.forEach { col ->
            val text = col.asObjectOrNull()
                ?.get("musicResponsiveListItemFixedColumnRenderer")
                ?.asObjectOrNull()
                ?.get("text")
                ?.let(::extractRunsText)
            parseDurationToMs(text)?.let { return it }
        }
        subtitleRuns.forEach { runEl ->
            val text = runEl.asObjectOrNull()?.get("text")?.asStringOrNull()
            parseDurationToMs(text)?.let { return it }
        }
        return null
    }

    private fun parseDurationToMs(raw: String?): Long? {
        val trimmed = raw?.trim() ?: return null
        if (!DURATION_REGEX.matches(trimmed)) return null
        val parts = trimmed.split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]) * 1000L
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000L
            else -> null
        }
    }

    private fun isDurationToken(value: String): Boolean = DURATION_REGEX.matches(value.trim())

    private fun isMediaTypeLabel(value: String): Boolean {
        val lower = value.lowercase()
        return lower in setOf("song", "canción", "video", "vídeo", "album", "álbum", "ep", "single")
    }

    private fun extractTrackCountFromText(text: String): Int? {
        val match = TRACK_COUNT_REGEX.find(text) ?: return null
        return match.groupValues[1].replace(",", "").replace(".", "").toIntOrNull()
    }

    private fun findContinuationToken(root: JsonElement): String? {
        findFirstObjectWithKey(root, "nextContinuationData")
            ?.get("nextContinuationData")
            ?.asObjectOrNull()
            ?.get("continuation")
            ?.asStringOrNull()
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }

        findFirstObjectWithKey(root, "continuationCommand")
            ?.get("continuationCommand")
            ?.asObjectOrNull()
            ?.get("token")
            ?.asStringOrNull()
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }

        return null
    }

    private fun extractRunsText(element: JsonElement): String {
        val obj = element.asObjectOrNull() ?: return ""
        val runs = obj["runs"]?.asArrayOrNull()
        if (runs != null) {
            return runs.mapNotNull { it.asObjectOrNull()?.get("text")?.asStringOrNull() }.joinToString("")
        }
        return obj["simpleText"]?.asStringOrNull().orEmpty()
    }

    private fun findFirstObjectWithKey(element: JsonElement, key: String): JsonObject? {
        when (element) {
            is JsonObject -> {
                if (element.containsKey(key)) return element
                element.values.forEach { child ->
                    findFirstObjectWithKey(child, key)?.let { return it }
                }
            }
            is JsonArray -> {
                element.forEach { child ->
                    findFirstObjectWithKey(child, key)?.let { return it }
                }
            }
            else -> Unit
        }
        return null
    }

    private fun collectObjects(element: JsonElement, visitor: (JsonObject) -> Unit) {
        when (element) {
            is JsonObject -> {
                visitor(element)
                element.values.forEach { child -> collectObjects(child, visitor) }
            }
            is JsonArray -> {
                element.forEach { child -> collectObjects(child, visitor) }
            }
            else -> Unit
        }
    }

    private fun JsonElement.asObjectOrNull(): JsonObject? = this as? JsonObject
    private fun JsonElement.asArrayOrNull(): JsonArray? = this as? JsonArray
    private fun JsonElement.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val CLIENT_NAME = "WEB_REMIX"
        private const val CLIENT_NAME_ID = "67"
        private const val CLIENT_VERSION = "1.20241118.01.00"
        private const val SONGS_SEARCH_PARAMS = "EgWKAQIIAWoKEAMQBBAJEAoQBQ=="
        private const val ADD_VIDEOS_BATCH_SIZE = 50
        private val EXCLUDED_PLAYLIST_BROWSE_IDS = setOf("VLLM", "LM", "VLSE", "SE", "FEmusic_liked_playlists")
        private val DURATION_REGEX = Regex("^\\d{1,2}:\\d{2}(:\\d{2})?$")
        private val TRACK_COUNT_REGEX = Regex("(\\d[\\d.,]*)\\s+(?:songs?|canciones?|tracks?|pistas?)", RegexOption.IGNORE_CASE)
    }
}
