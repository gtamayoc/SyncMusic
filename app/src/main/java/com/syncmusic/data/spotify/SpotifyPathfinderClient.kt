package com.syncmusic.data.spotify

import com.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_ID
import com.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_NAME
import com.syncmusic.domain.model.PlaylistSummary
import com.syncmusic.domain.model.SpotifyTokens
import com.syncmusic.domain.model.TrackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class SpotifyPathfinderClient(
    private val httpClient: OkHttpClient,
    private val partnerBaseUrl: String = "https://api-partner.spotify.com",
    private val spclientBaseUrl: String = "https://spclient.wg.spotify.com",
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val json: Json = Json { ignoreUnknownKeys = true }
) {

    suspend fun listPlaylists(tokens: SpotifyTokens): List<PlaylistSummary> {
        var likedCount: Int? = null
        val playlists = linkedMapOf<String, PlaylistSummary>()
        var offset = 0
        val limit = 50

        while (true) {
            val variables = buildJsonObject {
                put("filters", buildJsonArray { add(JsonPrimitive("Playlists")) })
                put("order", JsonNull)
                put("textFilter", JsonNull)
                put("features", buildJsonArray { add(JsonPrimitive("LIKED_SONGS")) })
                put("limit", limit)
                put("offset", offset)
                put("flatten", true)
                put("expandedFolders", buildJsonArray {})
                put("folderUri", JsonNull)
                put("includeFoldersWhenFlattening", false)
            }

            val root = postPathfinder(
                tokens = tokens,
                operationName = "libraryV3",
                sha256Hash = HASH_LIBRARY_V3,
                variables = variables
            )
            val library = root["data"]?.asObjectOrNull()
                ?.get("me")?.asObjectOrNull()
                ?.get("libraryV3")?.asObjectOrNull()
                ?: break

            val totalCount = library["totalCount"]?.asIntOrNull() ?: 0
            val items = library["items"]?.asArrayOrNull().orEmpty()

            items.forEach { entryEl ->
                val itemWrapper = entryEl.asObjectOrNull()?.get("item")?.asObjectOrNull() ?: return@forEach
                val dataObj = itemWrapper["data"]?.asObjectOrNull() ?: return@forEach
                val typeName = dataObj["__typename"]?.asStringOrNull()
                val uri = dataObj["uri"]?.asStringOrNull()
                    ?: itemWrapper["_uri"]?.asStringOrNull()
                    ?: return@forEach

                if (typeName == "PseudoPlaylist" && uri.endsWith(":collection")) {
                    likedCount = dataObj["count"]?.asIntOrNull() ?: likedCount
                } else if (typeName == "Playlist" && uri.startsWith("spotify:playlist:")) {
                    val id = uri.removePrefix("spotify:playlist:")
                    val name = dataObj["name"]?.asStringOrNull()?.trim()
                    if (id.isNotBlank() && !name.isNullOrBlank()) {
                        playlists.putIfAbsent(
                            id,
                            PlaylistSummary(
                                id = id,
                                name = name,
                                trackCount = null,
                                isLikedSongs = false
                            )
                        )
                    }
                }
            }

            if (items.isEmpty() || offset + items.size >= totalCount) break
            offset += items.size
        }

        if (likedCount == null) {
            likedCount = runCatching {
                val root = postPathfinder(
                    tokens = tokens,
                    operationName = "fetchLibraryTracks",
                    sha256Hash = HASH_FETCH_LIBRARY_TRACKS,
                    variables = buildJsonObject {
                        put("offset", 0)
                        put("limit", 1)
                    }
                )
                root["data"]?.asObjectOrNull()
                    ?.get("me")?.asObjectOrNull()
                    ?.get("library")?.asObjectOrNull()
                    ?.get("tracks")?.asObjectOrNull()
                    ?.get("totalCount")?.asIntOrNull()
            }.getOrNull()
        }

        val result = mutableListOf(
            PlaylistSummary(
                id = LIKED_SONGS_PLAYLIST_ID,
                name = LIKED_SONGS_PLAYLIST_NAME,
                trackCount = likedCount,
                isLikedSongs = true
            )
        )
        result += playlists.values
        return result
    }

    suspend fun getPlaylistTracks(tokens: SpotifyTokens, playlistId: String): List<TrackInfo> {
        return if (playlistId == LIKED_SONGS_PLAYLIST_ID) {
            getLikedTracks(tokens)
        } else {
            getRegularPlaylistTracks(tokens, playlistId)
        }
    }

    private suspend fun getLikedTracks(tokens: SpotifyTokens): List<TrackInfo> {
        val tracks = mutableListOf<TrackInfo>()
        var offset = 0
        val limit = 50

        while (true) {
            val root = postPathfinder(
                tokens = tokens,
                operationName = "fetchLibraryTracks",
                sha256Hash = HASH_FETCH_LIBRARY_TRACKS,
                variables = buildJsonObject {
                    put("offset", offset)
                    put("limit", limit)
                }
            )
            val page = root["data"]?.asObjectOrNull()
                ?.get("me")?.asObjectOrNull()
                ?.get("library")?.asObjectOrNull()
                ?.get("tracks")?.asObjectOrNull()
                ?: break

            val totalCount = page["totalCount"]?.asIntOrNull() ?: 0
            val items = page["items"]?.asArrayOrNull().orEmpty()

            items.forEach { entryEl ->
                val trackWrapper = entryEl.asObjectOrNull()?.get("track")?.asObjectOrNull() ?: return@forEach
                val dataObj = trackWrapper["data"]?.asObjectOrNull() ?: return@forEach
                val fallbackUri = trackWrapper["_uri"]?.asStringOrNull()
                parseTrackData(dataObj, fallbackUri)?.let(tracks::add)
            }

            if (items.isEmpty() || offset + items.size >= totalCount) break
            offset += items.size
        }

        return tracks
    }

    private suspend fun getRegularPlaylistTracks(
        tokens: SpotifyTokens,
        playlistId: String
    ): List<TrackInfo> {
        val playlistUri = if (playlistId.startsWith("spotify:playlist:")) {
            playlistId
        } else {
            "spotify:playlist:$playlistId"
        }

        val tracks = mutableListOf<TrackInfo>()
        var offset = 0
        val limit = 50

        while (true) {
            val root = postPathfinder(
                tokens = tokens,
                operationName = "fetchPlaylistContents",
                sha256Hash = HASH_FETCH_PLAYLIST_CONTENTS,
                variables = buildJsonObject {
                    put("uri", playlistUri)
                    put("offset", offset)
                    put("limit", limit)
                    put("includeEpisodeContentRatingsV2", false)
                }
            )
            val content = root["data"]?.asObjectOrNull()
                ?.get("playlistV2")?.asObjectOrNull()
                ?.get("content")?.asObjectOrNull()
                ?: break

            val totalCount = content["totalCount"]?.asIntOrNull() ?: 0
            val items = content["items"]?.asArrayOrNull().orEmpty()

            items.forEach { entryEl ->
                val itemV2 = entryEl.asObjectOrNull()?.get("itemV2")?.asObjectOrNull() ?: return@forEach
                val dataObj = itemV2["data"]?.asObjectOrNull() ?: return@forEach
                val fallbackUri = itemV2["_uri"]?.asStringOrNull()
                parseTrackData(dataObj, fallbackUri)?.let(tracks::add)
            }

            if (items.isEmpty() || offset + items.size >= totalCount) break
            offset += items.size
        }

        return tracks
    }

    suspend fun searchCandidates(tokens: SpotifyTokens, track: TrackInfo): List<TrackInfo> {
        val query = listOf(track.title.trim(), track.artists.firstOrNull()?.trim().orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        if (query.isBlank()) return emptyList()

        val root = postPathfinder(
            tokens = tokens,
            operationName = "searchTracks",
            sha256Hash = HASH_SEARCH_TRACKS,
            variables = buildJsonObject {
                put("searchTerm", query)
                put("offset", 0)
                put("limit", 10)
                put("numberOfTopResults", 5)
                put("includeAudiobooks", false)
                put("includeAuthors", false)
                put("includePreReleases", false)
            }
        )

        val items = root["data"]?.asObjectOrNull()
            ?.get("searchV2")?.asObjectOrNull()
            ?.get("tracksV2")?.asObjectOrNull()
            ?.get("items")?.asArrayOrNull()
            .orEmpty()

        return items.mapNotNull { entryEl ->
            val wrapper = entryEl.asObjectOrNull()?.get("item")?.asObjectOrNull() ?: return@mapNotNull null
            val dataObj = wrapper["data"]?.asObjectOrNull() ?: return@mapNotNull null
            parseTrackData(dataObj, wrapper["_uri"]?.asStringOrNull())
        }
    }

    suspend fun createPlaylistWithTracks(
        tokens: SpotifyTokens,
        name: String,
        description: String,
        trackIds: List<String>
    ): String {
        val createBody = buildJsonObject {
            put(
                "ops",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("kind", "UPDATE_LIST_ATTRIBUTES")
                            put(
                                "updateListAttributes",
                                buildJsonObject {
                                    put(
                                        "newAttributes",
                                        buildJsonObject {
                                            put(
                                                "values",
                                                buildJsonObject {
                                                    put("name", name)
                                                    put("description", description)
                                                }
                                            )
                                        }
                                    )
                                }
                            )
                        }
                    )
                }
            )
            put(
                "info",
                buildJsonObject {
                    put("source", buildJsonObject { put("client", "WEBPLAYER") })
                }
            )
        }

        val createResponse = postJson(
            tokens = tokens,
            url = "${spclientBaseUrl.trimEnd('/')}/playlist/v2/playlist",
            payload = createBody
        )
        val playlistUri = createResponse["uri"]?.asStringOrNull()?.takeIf { it.isNotBlank() }
            ?: throw IOException("Spotify Web Player no devolvió URI al crear la playlist")

        // Best-effort registration in the user's rootlist so the new playlist shows immediately in library.
        runCatching {
            val encodedUser = URLEncoder.encode(tokens.userId, StandardCharsets.UTF_8.name())
            val rootlistBody = buildJsonObject {
                put(
                    "deltas",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put(
                                    "ops",
                                    buildJsonArray {
                                        add(
                                            buildJsonObject {
                                                put("kind", "ADD")
                                                put(
                                                    "add",
                                                    buildJsonObject {
                                                        put("addFirst", true)
                                                        put(
                                                            "items",
                                                            buildJsonArray {
                                                                add(
                                                                    buildJsonObject {
                                                                        put("uri", playlistUri)
                                                                        put(
                                                                            "attributes",
                                                                            buildJsonObject {
                                                                                put(
                                                                                    "timestamp",
                                                                                    clockEpochMs().toString()
                                                                                )
                                                                            }
                                                                        )
                                                                    }
                                                                )
                                                            }
                                                        )
                                                    }
                                                )
                                            }
                                        )
                                    }
                                )
                                put(
                                    "info",
                                    buildJsonObject {
                                        put("source", buildJsonObject { put("client", "WEBPLAYER") })
                                    }
                                )
                            }
                        )
                    }
                )
            }
            postJson(
                tokens = tokens,
                url = "${spclientBaseUrl.trimEnd('/')}/playlist/v2/user/$encodedUser/rootlist/changes",
                payload = rootlistBody
            )
        }

        trackIds.chunked(ADD_TRACKS_BATCH_SIZE).forEach { batch ->
            val uris = batch.map { id ->
                if (id.startsWith("spotify:track:")) id else "spotify:track:$id"
            }
            postPathfinder(
                tokens = tokens,
                operationName = "addToPlaylist",
                sha256Hash = HASH_ADD_TO_PLAYLIST,
                variables = buildJsonObject {
                    put("playlistUri", playlistUri)
                    put(
                        "playlistItemUris",
                        buildJsonArray { uris.forEach { add(JsonPrimitive(it)) } }
                    )
                    put(
                        "newPosition",
                        buildJsonObject {
                            put("moveType", "BOTTOM_OF_PLAYLIST")
                            put("fromUid", JsonNull)
                        }
                    )
                    put("interactionId", JsonNull)
                }
            )
        }

        return playlistUri.removePrefix("spotify:playlist:")
    }

    private suspend fun postPathfinder(
        tokens: SpotifyTokens,
        operationName: String,
        sha256Hash: String,
        variables: JsonObject
    ): JsonObject {
        val body = buildJsonObject {
            put("variables", variables)
            put("operationName", operationName)
            put(
                "extensions",
                buildJsonObject {
                    put(
                        "persistedQuery",
                        buildJsonObject {
                            put("version", 1)
                            put("sha256Hash", sha256Hash)
                        }
                    )
                }
            )
        }
        return postJson(
            tokens = tokens,
            url = "${partnerBaseUrl.trimEnd('/')}/pathfinder/v2/query",
            payload = body
        )
    }

    private suspend fun postJson(
        tokens: SpotifyTokens,
        url: String,
        payload: JsonObject
    ): JsonObject = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${tokens.accessToken}")
            .header("Origin", "https://open.spotify.com")
            .header("Referer", "https://open.spotify.com/")
            .header("app-platform", "WebPlayer")
            .header("Accept", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))

        if (!tokens.clientToken.isNullOrBlank()) {
            builder.header("client-token", tokens.clientToken)
        }

        httpClient.newCall(builder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Spotify Web API error (${response.code}): $raw")
            }
            if (raw.isBlank()) {
                buildJsonObject {}
            } else {
                json.parseToJsonElement(raw).jsonObject
            }
        }
    }

    private fun parseTrackData(dataObj: JsonObject, fallbackUri: String?): TrackInfo? {
        val typeName = dataObj["__typename"]?.asStringOrNull()
        if (typeName != null && typeName != "Track") return null

        val uri = dataObj["uri"]?.asStringOrNull() ?: fallbackUri
        val id = dataObj["id"]?.asStringOrNull()?.takeIf { it.isNotBlank() }
            ?: uri?.takeIf { it.startsWith("spotify:track:") }?.removePrefix("spotify:track:")
            ?: return null

        val title = dataObj["name"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?: return null

        val artists = dataObj["artists"]?.asObjectOrNull()
            ?.get("items")?.asArrayOrNull()
            .orEmpty()
            .mapNotNull { artistEl ->
                val obj = artistEl.asObjectOrNull() ?: return@mapNotNull null
                obj["profile"]?.asObjectOrNull()?.get("name")?.asStringOrNull()?.trim()
                    ?: obj["name"]?.asStringOrNull()?.trim()
            }
            .filter { it.isNotBlank() }

        val album = dataObj["albumOfTrack"]?.asObjectOrNull()
            ?.get("name")?.asStringOrNull()

        val durationMs = (dataObj["trackDuration"] ?: dataObj["duration"])
            ?.asObjectOrNull()
            ?.get("totalMilliseconds")
            ?.asLongOrNull()

        return TrackInfo(
            id = id,
            title = title,
            artists = artists,
            album = album,
            durationMs = durationMs
        )
    }

    private fun JsonElement.asObjectOrNull(): JsonObject? = this as? JsonObject
    private fun JsonElement.asArrayOrNull(): JsonArray? = this as? JsonArray
    private fun JsonElement.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement.asIntOrNull(): Int? = (this as? JsonPrimitive)?.intOrNull
    private fun JsonElement.asLongOrNull(): Long? = (this as? JsonPrimitive)?.longOrNull

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val ADD_TRACKS_BATCH_SIZE = 100

        const val HASH_LIBRARY_V3 =
            "83c39c86ce0bd2f045ba068154ef1bf7a75483951fa1c7f1bf28a77b9540f38c"
        const val HASH_FETCH_LIBRARY_TRACKS =
            "087278b20b743578a6262c2b0b4bcd20d879c503cc359a2285baf083ef944240"
        const val HASH_FETCH_PLAYLIST_CONTENTS =
            "9d10e82a075b6d371a5a8161fc8b1b802ca55971d52bb79d127a0251a432c57e"
        const val HASH_SEARCH_TRACKS =
            "b02683192a98dde7966b5e6655a79eeb62713eab703eda9902c932818dd52751"
        const val HASH_ADD_TO_PLAYLIST =
            "b907ad6b088d5bf7680fa81198996d58398c2d55dfcdf59fcc959e0be98a418a"
    }
}
