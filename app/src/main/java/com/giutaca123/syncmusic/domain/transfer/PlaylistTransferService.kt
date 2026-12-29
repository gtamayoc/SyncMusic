package com.giutaca123.syncmusic.domain.transfer

import android.util.Log
import com.giutaca123.syncmusic.data.cache.InMemoryTrackMatchCache
import com.giutaca123.syncmusic.data.cache.TrackMatchCache
import com.giutaca123.syncmusic.domain.model.AuthExpiredException
import com.giutaca123.syncmusic.domain.model.LIKED_SONGS_PLAYLIST_ID
import com.giutaca123.syncmusic.domain.model.MusicProvider
import com.giutaca123.syncmusic.domain.model.PlaylistSummary
import com.giutaca123.syncmusic.domain.model.PlaylistTransferMode
import com.giutaca123.syncmusic.domain.model.PlaylistTransferOutcome
import com.giutaca123.syncmusic.domain.model.QuotaExceededException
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
    private val youtubeMusicClient: MusicServiceClient,
    private val trackMatchCache: TrackMatchCache = InMemoryTrackMatchCache(),
    private val enableDestinationCatalogIndex: Boolean = false
) {
    private fun clientFor(provider: MusicProvider): MusicServiceClient = when (provider) {
        MusicProvider.SPOTIFY -> spotifyClient
        MusicProvider.YOUTUBE_MUSIC -> youtubeMusicClient
    }

    suspend fun transfer(
        direction: TransferDirection,
        playlists: List<PlaylistSummary>,
        modesBySourcePlaylistId: Map<String, PlaylistTransferMode> = emptyMap(),
        onProgress: (TransferProgress) -> Unit = {}
    ): TransferReport {
        val sourceClient = clientFor(direction.source)
        val destinationClient = clientFor(direction.destination)
        val outcomes = mutableListOf<PlaylistTransferOutcome>()
        val resolvedByTrackKey = mutableMapOf<String, String?>()

        var searchQuotaExhausted = false
        var quotaNoticeMessage: String? = null
        var destinationCatalogLoaded = false
        var destinationCatalog: List<TrackInfo> = emptyList()

        suspend fun ensureDestinationCatalog(skipPlaylistId: String?): List<TrackInfo> {
            if (!enableDestinationCatalogIndex || destinationClient.provider != MusicProvider.YOUTUBE_MUSIC) {
                return emptyList()
            }
            if (destinationCatalogLoaded) return destinationCatalog
            destinationCatalogLoaded = true

            val loadedTracks = LinkedHashMap<String, TrackInfo>()
            val destPlaylists = try {
                destinationClient.listPlaylists()
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: AuthExpiredException) {
                throw ex
            } catch (ex: Exception) {
                runCatching {
                    Log.w(TAG, "Destination catalog list failed: ${ex.javaClass.simpleName}")
                }
                return emptyList()
            }

            val candidatesToIndex = buildList {
                destPlaylists
                    .firstOrNull { it.id == LIKED_SONGS_PLAYLIST_ID || it.isLikedSongs }
                    ?.takeIf { it.id != skipPlaylistId }
                    ?.let { add(it) }
                destPlaylists
                    .filter { !it.isLikedSongs && it.id != LIKED_SONGS_PLAYLIST_ID && it.id != skipPlaylistId }
                    .take(MAX_CATALOG_PLAYLISTS)
                    .forEach { add(it) }
            }

            for (destPlaylist in candidatesToIndex) {
                coroutineContext.ensureActive()
                try {
                    val tracks = destinationClient.getPlaylistTracks(destPlaylist.id)
                    tracks.forEach { track ->
                        if (track.id.isNotBlank()) {
                            loadedTracks.putIfAbsent(track.id, track)
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (ex: AuthExpiredException) {
                    throw ex
                } catch (ex: Exception) {
                    runCatching {
                        Log.w(TAG, "Destination catalog playlist read failed: ${ex.javaClass.simpleName}")
                    }
                }
            }

            destinationCatalog = loadedTracks.values.toList()
            return destinationCatalog
        }

        fun storePositiveMatch(trackKeys: List<String>, destinationTrackId: String) {
            trackKeys.forEach { key -> resolvedByTrackKey[key] = destinationTrackId }
            trackMatchCache.put(direction.destination, trackKeys, destinationTrackId)
        }

        suspend fun resolveTrackId(
            track: TrackInfo,
            trackKeys: List<String>,
            skipCatalogPlaylistId: String?
        ): Pair<String?, String?> {
            // 1. In-memory cache from this transfer
            for (key in trackKeys) {
                if (resolvedByTrackKey.containsKey(key)) {
                    return resolvedByTrackKey[key] to null
                }
            }

            // 2. Persistent on-device cache across transfers/restarts (0 API units)
            trackMatchCache.get(direction.destination, trackKeys)?.let { cachedId ->
                trackKeys.forEach { key -> resolvedByTrackKey[key] = cachedId }
                return cachedId to null
            }

            // 3. Zero-search YouTube library catalog (Liked Songs + up to 10 playlists)
            if (direction.destination == MusicProvider.YOUTUBE_MUSIC) {
                val catalog = try {
                    ensureDestinationCatalog(skipPlaylistId = skipCatalogPlaylistId)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (ex: TransferFatalException) {
                    return null to (ex.message ?: "No se pudo continuar la transferencia.")
                }
                val catalogMatch = TrackMatcher.findBestMatch(track, catalog)
                if (catalogMatch != null) {
                    storePositiveMatch(trackKeys, catalogMatch.id)
                    return catalogMatch.id to null
                }
            }

            // 4. If daily search quota is already exhausted, skip search.list cleanly
            if (searchQuotaExhausted) {
                return null to null
            }

            // 5. Fallback to official destination search API
            return try {
                val candidates = destinationClient.searchCandidates(track)
                val bestId = TrackMatcher.findBestMatch(track, candidates)?.id
                if (bestId != null) {
                    storePositiveMatch(trackKeys, bestId)
                } else {
                    trackKeys.forEach { key -> resolvedByTrackKey[key] = null }
                }
                bestId to null
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: QuotaExceededException) {
                searchQuotaExhausted = true
                quotaNoticeMessage = ex.message ?: "Se alcanzó la cuota diaria de la API de YouTube."
                null to null
            } catch (ex: TransferFatalException) {
                null to (ex.message ?: "No se pudo continuar la transferencia.")
            } catch (ex: Exception) {
                runCatching {
                    Log.w(TAG, "Search failed for track '${track.title}': ${ex.javaClass.simpleName}")
                }
                null to null
            }
        }

        playlists.forEachIndexed { playlistIndex, playlist ->
            coroutineContext.ensureActive()

            val mode = modesBySourcePlaylistId[playlist.id] ?: PlaylistTransferMode.CreateNew
            val effectivePlaylistName = when (mode) {
                is PlaylistTransferMode.CreateNew -> playlist.name
                is PlaylistTransferMode.CreateWithName -> mode.customName.trim().ifBlank { playlist.name }
                is PlaylistTransferMode.UpdateExisting -> mode.targetPlaylistName
            }
            val isUpdateMode = mode is PlaylistTransferMode.UpdateExisting

            onProgress(
                TransferProgress(
                    currentPlaylistIndex = playlistIndex + 1,
                    totalPlaylists = playlists.size,
                    currentPlaylistName = effectivePlaylistName,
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
                    playlistName = effectivePlaylistName,
                    destinationPlaylistId = (mode as? PlaylistTransferMode.UpdateExisting)?.targetPlaylistId,
                    totalTracks = 0,
                    matchedCount = 0,
                    unmatchedTracks = emptyList(),
                    errorMessage = ex.message ?: "Error al leer canciones de la playlist origen",
                    wasUpdated = isUpdateMode,
                    addedCount = 0
                )
                return@forEachIndexed
            }

            if (mode is PlaylistTransferMode.UpdateExisting) {
                val existingDestTracks = try {
                    destinationClient.getPlaylistTracks(mode.targetPlaylistId)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (ex: Exception) {
                    outcomes += PlaylistTransferOutcome(
                        playlistName = effectivePlaylistName,
                        destinationPlaylistId = mode.targetPlaylistId,
                        totalTracks = sourceTracks.size,
                        matchedCount = 0,
                        unmatchedTracks = emptyList(),
                        errorMessage = ex.message ?: "Error al leer canciones de la playlist existente en destino",
                        wasUpdated = true,
                        addedCount = 0
                    )
                    return@forEachIndexed
                }

                val existingDestIds = existingDestTracks.map { it.id }.toMutableSet()
                val tracksToAdd = mutableListOf<String>()
                val unmatchedTracks = mutableListOf<TrackInfo>()
                var alreadyPresentCount = 0
                var fatalErrorMessage: String? = null

                for ((trackIndex, track) in sourceTracks.withIndex()) {
                    coroutineContext.ensureActive()
                    onProgress(
                        TransferProgress(
                            currentPlaylistIndex = playlistIndex + 1,
                            totalPlaylists = playlists.size,
                            currentPlaylistName = effectivePlaylistName,
                            currentTrackIndex = trackIndex + 1,
                            totalTracksInPlaylist = sourceTracks.size
                        )
                    )

                    val trackKeys = buildTrackKeys(track)
                    val existingMatch = TrackMatcher.findBestMatch(track, existingDestTracks)
                    if (existingMatch != null) {
                        alreadyPresentCount++
                        storePositiveMatch(trackKeys, existingMatch.id)
                        continue
                    }

                    val (matchedId, fatalErr) = resolveTrackId(
                        track = track,
                        trackKeys = trackKeys,
                        skipCatalogPlaylistId = mode.targetPlaylistId
                    )
                    if (fatalErr != null) {
                        fatalErrorMessage = fatalErr
                        break
                    }

                    if (matchedId == null) {
                        unmatchedTracks += track
                    } else if (matchedId in existingDestIds) {
                        alreadyPresentCount++
                    } else {
                        tracksToAdd += matchedId
                        existingDestIds += matchedId
                    }
                }

                if (fatalErrorMessage != null) {
                    outcomes += PlaylistTransferOutcome(
                        playlistName = effectivePlaylistName,
                        destinationPlaylistId = mode.targetPlaylistId,
                        totalTracks = sourceTracks.size,
                        matchedCount = alreadyPresentCount + tracksToAdd.size,
                        unmatchedTracks = unmatchedTracks,
                        errorMessage = fatalErrorMessage,
                        wasUpdated = true,
                        addedCount = 0,
                        alreadyPresentCount = alreadyPresentCount
                    )
                    return@forEachIndexed
                }

                val quotaWarning = if (searchQuotaExhausted && unmatchedTracks.isNotEmpty()) {
                    "Se alcanzó la cuota diaria de búsquedas de YouTube. Usa «Actualizar existente» más tarde para completar las canciones faltantes."
                } else {
                    null
                }

                if (searchQuotaExhausted && tracksToAdd.isEmpty() && alreadyPresentCount == 0) {
                    outcomes += PlaylistTransferOutcome(
                        playlistName = effectivePlaylistName,
                        destinationPlaylistId = mode.targetPlaylistId,
                        totalTracks = sourceTracks.size,
                        matchedCount = 0,
                        unmatchedTracks = unmatchedTracks,
                        errorMessage = quotaNoticeMessage ?: "Se alcanzó la cuota diaria de la API de YouTube.",
                        wasUpdated = true,
                        addedCount = 0
                    )
                    return@forEachIndexed
                }

                coroutineContext.ensureActive()
                val outcome = try {
                    if (tracksToAdd.isNotEmpty()) {
                        destinationClient.addTracksToPlaylist(
                            playlistId = mode.targetPlaylistId,
                            trackIds = tracksToAdd
                        )
                    }
                    PlaylistTransferOutcome(
                        playlistName = effectivePlaylistName,
                        destinationPlaylistId = mode.targetPlaylistId,
                        totalTracks = sourceTracks.size,
                        matchedCount = alreadyPresentCount + tracksToAdd.size,
                        unmatchedTracks = unmatchedTracks,
                        warningMessage = quotaWarning,
                        wasUpdated = true,
                        addedCount = tracksToAdd.size,
                        alreadyPresentCount = alreadyPresentCount
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (ex: Exception) {
                    PlaylistTransferOutcome(
                        playlistName = effectivePlaylistName,
                        destinationPlaylistId = mode.targetPlaylistId,
                        totalTracks = sourceTracks.size,
                        matchedCount = alreadyPresentCount,
                        unmatchedTracks = unmatchedTracks,
                        errorMessage = ex.message ?: "Error al actualizar la playlist en destino",
                        wasUpdated = true,
                        addedCount = 0,
                        alreadyPresentCount = alreadyPresentCount
                    )
                }

                outcomes += outcome
            } else {
                val matchedTrackIds = mutableListOf<String>()
                val unmatchedTracks = mutableListOf<TrackInfo>()
                var fatalErrorMessage: String? = null

                for ((trackIndex, track) in sourceTracks.withIndex()) {
                    coroutineContext.ensureActive()
                    onProgress(
                        TransferProgress(
                            currentPlaylistIndex = playlistIndex + 1,
                            totalPlaylists = playlists.size,
                            currentPlaylistName = effectivePlaylistName,
                            currentTrackIndex = trackIndex + 1,
                            totalTracksInPlaylist = sourceTracks.size
                        )
                    )

                    val trackKeys = buildTrackKeys(track)
                    val (matchedId, fatalErr) = resolveTrackId(
                        track = track,
                        trackKeys = trackKeys,
                        skipCatalogPlaylistId = null
                    )
                    if (fatalErr != null) {
                        fatalErrorMessage = fatalErr
                        break
                    }

                    if (matchedId != null) {
                        matchedTrackIds += matchedId
                    } else {
                        unmatchedTracks += track
                    }
                }

                if (fatalErrorMessage != null) {
                    outcomes += PlaylistTransferOutcome(
                        playlistName = effectivePlaylistName,
                        destinationPlaylistId = null,
                        totalTracks = sourceTracks.size,
                        matchedCount = matchedTrackIds.size,
                        unmatchedTracks = unmatchedTracks,
                        errorMessage = fatalErrorMessage
                    )
                    return@forEachIndexed
                }

                val uniqueMatchedIds = matchedTrackIds.distinct()
                if (searchQuotaExhausted && uniqueMatchedIds.isEmpty()) {
                    outcomes += PlaylistTransferOutcome(
                        playlistName = effectivePlaylistName,
                        destinationPlaylistId = null,
                        totalTracks = sourceTracks.size,
                        matchedCount = 0,
                        unmatchedTracks = unmatchedTracks,
                        errorMessage = quotaNoticeMessage ?: "Se alcanzó la cuota diaria de la API de YouTube."
                    )
                    return@forEachIndexed
                }

                if (sourceTracks.isNotEmpty() && uniqueMatchedIds.isEmpty()) {
                    outcomes += PlaylistTransferOutcome(
                        playlistName = effectivePlaylistName,
                        destinationPlaylistId = null,
                        totalTracks = sourceTracks.size,
                        matchedCount = 0,
                        unmatchedTracks = unmatchedTracks,
                        warningMessage = "No se creó la lista porque no se encontró ninguna canción coincidente."
                    )
                    return@forEachIndexed
                }

                val quotaWarning = if (searchQuotaExhausted && unmatchedTracks.isNotEmpty()) {
                    "Se alcanzó la cuota diaria de búsquedas de YouTube. Se guardaron ${uniqueMatchedIds.size} canciones; usa «Actualizar existente» más tarde para completar las faltantes."
                } else {
                    null
                }

                coroutineContext.ensureActive()
                val outcome = try {
                    val createdId = destinationClient.createPlaylistWithTracks(
                        name = effectivePlaylistName,
                        description = "Transferida con SyncMusic",
                        trackIds = uniqueMatchedIds
                    )
                    PlaylistTransferOutcome(
                        playlistName = effectivePlaylistName,
                        destinationPlaylistId = createdId,
                        totalTracks = sourceTracks.size,
                        matchedCount = uniqueMatchedIds.size,
                        unmatchedTracks = unmatchedTracks,
                        warningMessage = quotaWarning
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (ex: Exception) {
                    PlaylistTransferOutcome(
                        playlistName = effectivePlaylistName,
                        destinationPlaylistId = null,
                        totalTracks = sourceTracks.size,
                        matchedCount = 0,
                        unmatchedTracks = unmatchedTracks,
                        errorMessage = ex.message ?: "Error al crear la playlist en destino"
                    )
                }

                outcomes += outcome
            }
        }

        return TransferReport(
            direction = direction,
            outcomes = outcomes
        )
    }

    private fun buildTrackKeys(track: TrackInfo): List<String> = buildList {
        val isrc = track.isrc?.trim()?.lowercase()
        if (!isrc.isNullOrBlank()) {
            add("isrc:$isrc")
        }
        val title = TrackMatcher.normalizeText(track.title)
        val artists = track.artists
            .map(TrackMatcher::normalizeArtist)
            .filter { it.isNotBlank() }
            .sorted()
            .joinToString("|")
        if (title.isNotBlank()) {
            add("ta:$title::$artists")
        }
    }.distinct()

    companion object {
        private const val TAG = "PlaylistTransferService"
        private const val MAX_CATALOG_PLAYLISTS = 10
    }
}
