package com.giutaca123.syncmusic.ui

import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.giutaca123.syncmusic.data.session.SessionStore
import com.giutaca123.syncmusic.data.spotify.SpotifyAuthProvider
import com.giutaca123.syncmusic.data.spotify.SpotifyLoopbackReceiver
import com.giutaca123.syncmusic.data.ytmusic.GoogleYouTubeAuthManager
import com.giutaca123.syncmusic.data.ytmusic.YouTubeAccountVerifier
import com.giutaca123.syncmusic.data.ytmusic.YouTubeAuthProvider
import com.giutaca123.syncmusic.data.ytmusic.YouTubeAuthRequestResult
import com.giutaca123.syncmusic.domain.model.MusicProvider
import com.giutaca123.syncmusic.domain.model.PlaylistSummary
import com.giutaca123.syncmusic.domain.model.TransferDirection
import com.giutaca123.syncmusic.domain.model.TransferProgress
import com.giutaca123.syncmusic.domain.model.TransferReport
import com.giutaca123.syncmusic.domain.repository.MusicServiceClient
import com.giutaca123.syncmusic.domain.transfer.PlaylistTransferService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class SyncMusicUiState(
    val spotifyAccountName: String? = null,
    val isSpotifyClientConfigured: Boolean = false,
    val isVerifyingSpotify: Boolean = false,
    val ytMusicAccountName: String? = null,
    val isVerifyingYtMusic: Boolean = false,
    val direction: TransferDirection = TransferDirection.SPOTIFY_TO_YTM,
    val playlists: List<PlaylistSummary> = emptyList(),
    val selectedPlaylistIds: Set<String> = emptySet(),
    val isLoadingPlaylists: Boolean = false,
    val isDeletingPlaylists: Boolean = false,
    val transferProgress: TransferProgress? = null,
    val transferReport: TransferReport? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val isSpotifyConnected: Boolean
        get() = spotifyAccountName != null

    val isYtMusicConnected: Boolean
        get() = ytMusicAccountName != null

    val isSourceConnected: Boolean
        get() = when (direction.source) {
            MusicProvider.SPOTIFY -> isSpotifyConnected
            MusicProvider.YOUTUBE_MUSIC -> isYtMusicConnected
        }

    val deletableSelectedPlaylists: List<PlaylistSummary>
        get() = playlists.filter { it.id in selectedPlaylistIds && !it.isLikedSongs }

    val canDeleteSelected: Boolean
        get() = isSourceConnected &&
            deletableSelectedPlaylists.isNotEmpty() &&
            !isLoadingPlaylists &&
            !isDeletingPlaylists &&
            transferProgress == null

    val canStartTransfer: Boolean
        get() = isSpotifyConnected &&
            isYtMusicConnected &&
            selectedPlaylistIds.isNotEmpty() &&
            !isDeletingPlaylists &&
            transferProgress == null
}

class MainViewModel(
    private val sessionStore: SessionStore,
    private val spotifyAuth: SpotifyAuthProvider,
    private val spotifyClient: MusicServiceClient,
    private val ytMusicAuth: YouTubeAuthProvider,
    private val ytMusicClient: MusicServiceClient,
    private val ytMusicVerifier: YouTubeAccountVerifier,
    private val transferService: PlaylistTransferService,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private fun initialState(): SyncMusicUiState {
        return SyncMusicUiState(
            spotifyAccountName = sessionStore.getSpotifyTokens()?.displayName,
            isSpotifyClientConfigured = spotifyAuth.isClientConfigured,
            ytMusicAccountName = sessionStore.getYouTubeAuthSession()?.displayName
        )
    }

    private val _uiState = MutableStateFlow(initialState())
    val uiState: StateFlow<SyncMusicUiState> = _uiState.asStateFlow()

    private val isInForeground = MutableStateFlow(true)
    private var spotifyLoginJob: Job? = null
    private var loopbackReceiver: SpotifyLoopbackReceiver? = null
    private var playlistsJob: Job? = null
    private var transferJob: Job? = null

    fun onForegroundChanged(foreground: Boolean) {
        isInForeground.value = foreground
    }

    init {
        if (_uiState.value.isSourceConnected) {
            refreshPlaylists()
        }
    }

    private fun stopSpotifyLoopback() {
        runCatching { loopbackReceiver?.close() }
        loopbackReceiver = null
    }

    fun startSpotifyLogin(): String? {
        if (!spotifyAuth.isClientConfigured) {
            _uiState.update {
                it.copy(
                    statusMessage = null,
                    errorMessage = "Falta configurar SPOTIFY_CLIENT_ID en local.properties para iniciar sesión con Spotify (OAuth 2.0 PKCE)."
                )
            }
            return null
        }
        spotifyLoginJob?.cancel()
        stopSpotifyLoopback()
        return runCatching {
            val authUrl = spotifyAuth.buildAuthorizationUrl()
            val receiver = SpotifyLoopbackReceiver.fromAuthorizationUrl(authUrl)
            if (receiver != null) {
                loopbackReceiver = receiver
                receiver.bind()
                spotifyLoginJob = viewModelScope.launch(ioDispatcher) {
                    try {
                        val callbackUrl = receiver.awaitRedirect()
                        if (!isInForeground.value) {
                            withTimeoutOrNull(FOREGROUND_WAIT_TIMEOUT_MS) {
                                isInForeground.first { it }
                            }
                        }
                        onSpotifyAuthRedirect(callbackUrl)
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        _uiState.update {
                            it.copy(
                                errorMessage = ex.message
                                    ?: "No se pudo completar la autorización de Spotify."
                            )
                        }
                    } finally {
                        runCatching { receiver.close() }
                        if (loopbackReceiver === receiver) {
                            loopbackReceiver = null
                        }
                    }
                }
            }
            authUrl
        }.onFailure { ex ->
            stopSpotifyLoopback()
            _uiState.update {
                it.copy(errorMessage = ex.message ?: "No se pudo iniciar login con Spotify")
            }
        }.getOrNull()
    }

    fun onSpotifyAuthRedirect(redirectUrl: String) {
        if (!spotifyAuth.isClientConfigured || _uiState.value.isVerifyingSpotify) return
        _uiState.update { it.copy(isVerifyingSpotify = true, errorMessage = null, statusMessage = null) }
        viewModelScope.launch(ioDispatcher) {
            val result = spotifyAuth.handleRedirectUrl(redirectUrl)
            result.onSuccess { tokens ->
                _uiState.update {
                    it.copy(
                        spotifyAccountName = tokens.displayName,
                        isVerifyingSpotify = false,
                        errorMessage = null
                    )
                }
                if (_uiState.value.direction.source == MusicProvider.SPOTIFY) {
                    refreshPlaylists()
                }
            }.onFailure { ex ->
                _uiState.update {
                    it.copy(isVerifyingSpotify = false, errorMessage = ex.message ?: "Error al conectar Spotify")
                }
            }
        }
    }

    fun disconnectSpotify() {
        spotifyLoginJob?.cancel()
        stopSpotifyLoopback()
        spotifyAuth.disconnect()
        _uiState.update { state ->
            val clearSourceLists = state.direction.source == MusicProvider.SPOTIFY
            state.copy(
                spotifyAccountName = null,
                isVerifyingSpotify = false,
                statusMessage = null,
                errorMessage = null,
                playlists = if (clearSourceLists) emptyList() else state.playlists,
                selectedPlaylistIds = if (clearSourceLists) emptySet() else state.selectedPlaylistIds
            )
        }
    }

    fun startYtMusicLogin(onNeedsResolution: (IntentSender) -> Unit) {
        if (_uiState.value.isVerifyingYtMusic) return
        _uiState.update { it.copy(isVerifyingYtMusic = true, errorMessage = null, statusMessage = null) }
        viewModelScope.launch(ioDispatcher) {
            runCatching { ytMusicAuth.requestAuthorization() }
                .onSuccess { result ->
                    when (result) {
                        is YouTubeAuthRequestResult.Authorized -> {
                            onYtMusicAccessTokenReceived(result.accessToken)
                        }
                        is YouTubeAuthRequestResult.NeedsResolution -> {
                            onNeedsResolution(result.intentSender)
                        }
                    }
                }
                .onFailure { ex ->
                    if (ex is CancellationException) throw ex
                    _uiState.update {
                        it.copy(
                            isVerifyingYtMusic = false,
                            errorMessage = GoogleYouTubeAuthManager.describeAuthorizationFailure(ex)
                        )
                    }
                }
        }
    }

    fun onYtMusicAccessTokenReceived(accessToken: String?) {
        if (accessToken.isNullOrBlank()) {
            onYtMusicLoginFailed("Google no devolvió un token de acceso válido para YouTube Music.")
            return
        }
        _uiState.update { it.copy(isVerifyingYtMusic = true, errorMessage = null, statusMessage = null) }
        viewModelScope.launch(ioDispatcher) {
            runCatching {
                val channel = ytMusicVerifier.fetchAccountInfo(accessToken)
                ytMusicAuth.saveAuthorizedSession(
                    accessToken = accessToken,
                    displayName = channel.title,
                    channelId = channel.id
                )
            }.onSuccess { session ->
                _uiState.update {
                    it.copy(
                        ytMusicAccountName = session.displayName,
                        isVerifyingYtMusic = false,
                        errorMessage = null
                    )
                }
                if (_uiState.value.direction.source == MusicProvider.YOUTUBE_MUSIC) {
                    refreshPlaylists()
                }
            }.onFailure { ex ->
                if (ex is CancellationException) throw ex
                _uiState.update {
                    it.copy(
                        isVerifyingYtMusic = false,
                        errorMessage = ex.message ?: "No se pudo verificar la cuenta de YouTube Music."
                    )
                }
            }
        }
    }

    fun onYtMusicLoginFailed(message: String?) {
        _uiState.update {
            it.copy(
                isVerifyingYtMusic = false,
                errorMessage = message
            )
        }
    }

    fun disconnectYtMusic() {
        viewModelScope.launch(ioDispatcher) {
            ytMusicAuth.disconnect()
        }
        _uiState.update { state ->
            val clearSourceLists = state.direction.source == MusicProvider.YOUTUBE_MUSIC
            state.copy(
                ytMusicAccountName = null,
                isVerifyingYtMusic = false,
                statusMessage = null,
                playlists = if (clearSourceLists) emptyList() else state.playlists,
                selectedPlaylistIds = if (clearSourceLists) emptySet() else state.selectedPlaylistIds
            )
        }
    }

    fun setDirection(direction: TransferDirection) {
        if (_uiState.value.direction == direction) return
        _uiState.update {
            it.copy(
                direction = direction,
                playlists = emptyList(),
                selectedPlaylistIds = emptySet(),
                statusMessage = null,
                errorMessage = null
            )
        }
        if (_uiState.value.isSourceConnected) {
            refreshPlaylists()
        }
    }

    fun refreshPlaylists() {
        refreshPlaylists(clearError = true)
    }

    private fun refreshPlaylists(clearError: Boolean) {
        val currentState = _uiState.value
        if (!currentState.isSourceConnected) {
            _uiState.update { it.copy(playlists = emptyList(), selectedPlaylistIds = emptySet()) }
            return
        }

        playlistsJob?.cancel()
        val direction = currentState.direction
        val sourceClient = when (direction.source) {
            MusicProvider.SPOTIFY -> spotifyClient
            MusicProvider.YOUTUBE_MUSIC -> ytMusicClient
        }

        playlistsJob = viewModelScope.launch(ioDispatcher) {
            _uiState.update {
                it.copy(
                    isLoadingPlaylists = true,
                    errorMessage = if (clearError) null else it.errorMessage
                )
            }
            try {
                val loaded = sourceClient.listPlaylists()
                _uiState.update { state ->
                    if (state.direction != direction) {
                        state
                    } else {
                        val validIds = loaded.map { it.id }.toSet()
                        state.copy(
                            playlists = loaded,
                            selectedPlaylistIds = state.selectedPlaylistIds.intersect(validIds),
                            isLoadingPlaylists = false
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingPlaylists = false,
                        errorMessage = ex.message ?: "No se pudieron cargar las listas"
                    )
                }
            }
        }
    }

    fun togglePlaylistSelection(playlistId: String) {
        _uiState.update { state ->
            val next = if (playlistId in state.selectedPlaylistIds) {
                state.selectedPlaylistIds - playlistId
            } else {
                state.selectedPlaylistIds + playlistId
            }
            state.copy(selectedPlaylistIds = next)
        }
    }

    fun selectAllPlaylists() {
        _uiState.update { state ->
            state.copy(selectedPlaylistIds = state.playlists.map { it.id }.toSet())
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedPlaylistIds = emptySet()) }
    }

    fun deleteSelectedPlaylists() {
        val snapshot = _uiState.value
        if (!snapshot.canDeleteSelected) return
        val targets = snapshot.deletableSelectedPlaylists
        if (targets.isEmpty()) return

        val sourceClient = when (snapshot.direction.source) {
            MusicProvider.SPOTIFY -> spotifyClient
            MusicProvider.YOUTUBE_MUSIC -> ytMusicClient
        }

        viewModelScope.launch(ioDispatcher) {
            _uiState.update {
                it.copy(
                    isDeletingPlaylists = true,
                    errorMessage = null,
                    statusMessage = null
                )
            }
            val deletedIds = mutableSetOf<String>()
            var failedCount = 0
            var lastError: String? = null

            for (playlist in targets) {
                try {
                    sourceClient.deletePlaylist(playlist.id)
                    deletedIds += playlist.id
                } catch (ce: CancellationException) {
                    throw ce
                } catch (ex: Exception) {
                    failedCount++
                    lastError = ex.message ?: "Error al eliminar «${playlist.name}»"
                }
            }

            _uiState.update { state ->
                val remainingPlaylists = state.playlists.filterNot { it.id in deletedIds }
                val remainingSelected = state.selectedPlaylistIds - deletedIds
                val statusMsg = if (deletedIds.isNotEmpty() && failedCount == 0) {
                    if (deletedIds.size == 1) "Se eliminó 1 lista."
                    else "Se eliminaron ${deletedIds.size} listas."
                } else {
                    null
                }
                val errMsg = if (failedCount > 0) {
                    val base = "No se pudieron eliminar $failedCount de ${targets.size} listas."
                    if (!lastError.isNullOrBlank()) "$base $lastError" else base
                } else {
                    null
                }
                state.copy(
                    playlists = remainingPlaylists,
                    selectedPlaylistIds = remainingSelected,
                    isDeletingPlaylists = false,
                    statusMessage = statusMsg,
                    errorMessage = errMsg
                )
            }

            if (deletedIds.isNotEmpty()) {
                refreshPlaylists(clearError = failedCount == 0)
            }
        }
    }

    fun startTransfer() {
        val snapshot = _uiState.value
        if (!snapshot.canStartTransfer) return

        val selected = snapshot.playlists.filter { it.id in snapshot.selectedPlaylistIds }
        if (selected.isEmpty()) return

        transferJob?.cancel()
        transferJob = viewModelScope.launch(ioDispatcher) {
            _uiState.update {
                it.copy(
                    transferProgress = TransferProgress(
                        currentPlaylistIndex = 1,
                        totalPlaylists = selected.size,
                        currentPlaylistName = selected.first().name,
                        currentTrackIndex = 0,
                        totalTracksInPlaylist = selected.first().trackCount ?: 0
                    ),
                    transferReport = null,
                    statusMessage = null,
                    errorMessage = null
                )
            }

            try {
                val report = transferService.transfer(
                    direction = snapshot.direction,
                    playlists = selected,
                    onProgress = { progress ->
                        _uiState.update { it.copy(transferProgress = progress) }
                    }
                )
                _uiState.update {
                    it.copy(
                        transferProgress = null,
                        transferReport = report
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        transferProgress = null,
                        errorMessage = "Transferencia cancelada"
                    )
                }
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        transferProgress = null,
                        errorMessage = ex.message ?: "Ocurrió un error durante la transferencia"
                    )
                }
            }
        }
    }

    fun cancelTransfer() {
        transferJob?.cancel()
    }

    fun dismissReport() {
        _uiState.update { it.copy(transferReport = null) }
    }

    fun dismissStatus() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    override fun onCleared() {
        stopSpotifyLoopback()
        super.onCleared()
    }

    companion object {
        private const val FOREGROUND_WAIT_TIMEOUT_MS = 3_000L

        fun factory(
            sessionStore: SessionStore,
            spotifyAuth: SpotifyAuthProvider,
            spotifyClient: MusicServiceClient,
            ytMusicAuth: YouTubeAuthProvider,
            ytMusicClient: MusicServiceClient,
            ytMusicVerifier: YouTubeAccountVerifier,
            transferService: PlaylistTransferService
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return MainViewModel(
                    sessionStore = sessionStore,
                    spotifyAuth = spotifyAuth,
                    spotifyClient = spotifyClient,
                    ytMusicAuth = ytMusicAuth,
                    ytMusicClient = ytMusicClient,
                    ytMusicVerifier = ytMusicVerifier,
                    transferService = transferService
                ) as T
            }
        }
    }
}
