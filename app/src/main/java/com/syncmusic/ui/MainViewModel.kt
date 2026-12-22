package com.syncmusic.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.syncmusic.data.session.SessionStore
import com.syncmusic.data.spotify.SpotifyAuthProvider
import com.syncmusic.data.spotify.SpotifyLoopbackReceiver
import com.syncmusic.data.spotify.SpotifyProfileException
import com.syncmusic.data.ytmusic.YouTubeMusicAccountVerifier
import com.syncmusic.domain.model.MusicProvider
import com.syncmusic.domain.model.PlaylistSummary
import com.syncmusic.domain.model.SpotifyWebStatus
import com.syncmusic.domain.model.TransferDirection
import com.syncmusic.domain.model.TransferProgress
import com.syncmusic.domain.model.TransferReport
import com.syncmusic.domain.model.YouTubeMusicSession
import com.syncmusic.domain.repository.MusicServiceClient
import com.syncmusic.domain.transfer.PlaylistTransferService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SyncMusicUiState(
    val spotifyAccountName: String? = null,
    val spotifyWebStatus: SpotifyWebStatus = SpotifyWebStatus.NONE,
    val isSpotifyClientConfigured: Boolean = false,
    val showSpotifyLoginWebView: Boolean = false,
    val isVerifyingSpotify: Boolean = false,
    val ytMusicAccountName: String? = null,
    val showYtMusicLoginWebView: Boolean = false,
    val isVerifyingYtMusic: Boolean = false,
    val direction: TransferDirection = TransferDirection.SPOTIFY_TO_YTM,
    val playlists: List<PlaylistSummary> = emptyList(),
    val selectedPlaylistIds: Set<String> = emptySet(),
    val isLoadingPlaylists: Boolean = false,
    val transferProgress: TransferProgress? = null,
    val transferReport: TransferReport? = null,
    val errorMessage: String? = null
) {
    val hasSpotifyWebSession: Boolean
        get() = spotifyWebStatus != SpotifyWebStatus.NONE

    val isSpotifyConnected: Boolean
        get() = spotifyAccountName != null

    val isYtMusicConnected: Boolean
        get() = ytMusicAccountName != null

    val isSourceConnected: Boolean
        get() = when (direction.source) {
            MusicProvider.SPOTIFY -> isSpotifyConnected
            MusicProvider.YOUTUBE_MUSIC -> isYtMusicConnected
        }

    val canStartTransfer: Boolean
        get() = isSpotifyConnected &&
            isYtMusicConnected &&
            selectedPlaylistIds.isNotEmpty() &&
            transferProgress == null
}

class MainViewModel(
    private val sessionStore: SessionStore,
    private val spotifyAuth: SpotifyAuthProvider,
    private val spotifyClient: MusicServiceClient,
    private val ytMusicClient: MusicServiceClient,
    private val ytMusicVerifier: YouTubeMusicAccountVerifier,
    private val transferService: PlaylistTransferService,
    private val onClearSpotifyCookies: () -> Unit = {},
    private val onClearYtMusicCookies: () -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    hasSpotifyWebCookie: Boolean = false
) : ViewModel() {

    private fun initialState(hasWebCookie: Boolean): SyncMusicUiState {
        val stored = sessionStore.getSpotifyTokens()
        val webStatus = when {
            !hasWebCookie -> SpotifyWebStatus.NONE
            sessionStore.spotifyWebStatus == SpotifyWebStatus.NONE -> SpotifyWebStatus.COOKIE_DETECTED
            else -> sessionStore.spotifyWebStatus
        }
        if (!hasWebCookie && sessionStore.spotifyWebStatus != SpotifyWebStatus.NONE) {
            sessionStore.spotifyWebStatus = SpotifyWebStatus.NONE
        }
        val usableTokens = stored?.takeUnless {
            it.isWebSession && (!hasWebCookie || it.isExpiringSoon(System.currentTimeMillis()) || spotifyAuth.isClientConfigured)
        }
        if (stored != null && usableTokens == null) sessionStore.clearSpotifyTokens()
        return SyncMusicUiState(
            spotifyAccountName = usableTokens?.displayName,
            spotifyWebStatus = webStatus,
            isSpotifyClientConfigured = spotifyAuth.isClientConfigured,
            ytMusicAccountName = sessionStore.getYouTubeMusicSession()?.displayName
        )
    }

    private val _uiState = MutableStateFlow(initialState(hasSpotifyWebCookie))
    val uiState: StateFlow<SyncMusicUiState> = _uiState.asStateFlow()

    private var spotifyLoginJob: Job? = null
    private var loopbackReceiver: SpotifyLoopbackReceiver? = null
    private var playlistsJob: Job? = null
    private var transferJob: Job? = null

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
            spotifyLoginJob?.cancel()
            stopSpotifyLoopback()
            _uiState.update {
                it.copy(
                    showSpotifyLoginWebView = true,
                    isVerifyingSpotify = false,
                    errorMessage = null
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

    fun dismissSpotifyLogin() {
        spotifyLoginJob?.cancel()
        stopSpotifyLoopback()
        _uiState.update { it.copy(showSpotifyLoginWebView = false, isVerifyingSpotify = false) }
    }

    fun onSpotifyPlayerSignedIn(accessToken: String?, clientToken: String?) {
        // Only accept one result from the current login dialog, even on redirects.
        val state = _uiState.value
        if (!state.showSpotifyLoginWebView || state.isSpotifyConnected) return
        val canVerify = !accessToken.isNullOrBlank()
        sessionStore.spotifyWebStatus = SpotifyWebStatus.SIGNED_IN
        _uiState.update {
            it.copy(
                spotifyWebStatus = SpotifyWebStatus.SIGNED_IN,
                showSpotifyLoginWebView = false,
                isVerifyingSpotify = canVerify,
                errorMessage = if (canVerify) null else "Spotify no confirmó el acceso a las listas. Vuelve a intentarlo."
            )
        }
        if (accessToken.isNullOrBlank()) return

        spotifyLoginJob = viewModelScope.launch {
            val result = spotifyAuth.authenticateWithWebAccessToken(accessToken, clientToken = clientToken)
            ensureActive()
            result.onSuccess { tokens ->
                _uiState.update {
                    it.copy(
                        spotifyAccountName = tokens.displayName,
                        isVerifyingSpotify = false,
                        errorMessage = null
                    )
                }
                if (_uiState.value.direction.source == MusicProvider.SPOTIFY) refreshPlaylists()
            }.onFailure { error ->
                val code = (error as? SpotifyProfileException)?.statusCode
                val status = when (code) {
                    401 -> SpotifyWebStatus.COOKIE_DETECTED
                    403 -> SpotifyWebStatus.ACCESS_DENIED
                    else -> SpotifyWebStatus.SIGNED_IN
                }
                sessionStore.spotifyWebStatus = status
                val message = when (code) {
                    403 -> null // The account card explains the restriction while it applies.
                    429 -> "Spotify limitó las solicitudes. Vuelve a intentarlo más tarde."
                    401 -> "Spotify no pudo validar la sesión. Vuelve a iniciar sesión."
                    else -> "No se pudo verificar la cuenta de Spotify. Vuelve a intentarlo."
                }
                _uiState.update {
                    it.copy(spotifyWebStatus = status, isVerifyingSpotify = false, errorMessage = message)
                }
            }
        }
    }

    fun onSpotifyAuthRedirect(redirectUrl: String) {
        if (!spotifyAuth.isClientConfigured || _uiState.value.isVerifyingSpotify) return
        _uiState.update { it.copy(isVerifyingSpotify = true, errorMessage = null) }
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
        dismissSpotifyLogin()
        spotifyAuth.disconnect()
        sessionStore.spotifyWebStatus = SpotifyWebStatus.NONE
        onClearSpotifyCookies()
        _uiState.update { state ->
            val clearSourceLists = state.direction.source == MusicProvider.SPOTIFY
            state.copy(
                spotifyAccountName = null,
                spotifyWebStatus = SpotifyWebStatus.NONE,
                errorMessage = null,
                playlists = if (clearSourceLists) emptyList() else state.playlists,
                selectedPlaylistIds = if (clearSourceLists) emptySet() else state.selectedPlaylistIds
            )
        }
    }

    fun openYtMusicLogin() {
        _uiState.update { it.copy(showYtMusicLoginWebView = true, errorMessage = null) }
    }

    fun dismissYtMusicLogin() {
        _uiState.update { it.copy(showYtMusicLoginWebView = false) }
    }

    fun onYtMusicCookiesCaptured(cookie: String) {
        _uiState.update { it.copy(showYtMusicLoginWebView = false, isVerifyingYtMusic = true, errorMessage = null) }
        viewModelScope.launch(ioDispatcher) {
            runCatching {
                val displayName = ytMusicVerifier.fetchAccountName(cookie = cookie, authUser = "0")
                val session = YouTubeMusicSession(
                    cookie = cookie,
                    authUser = "0",
                    displayName = displayName
                )
                sessionStore.saveYouTubeMusicSession(session)
                session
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
                _uiState.update {
                    it.copy(
                        isVerifyingYtMusic = false,
                        errorMessage = ex.message ?: "No se pudo verificar la sesión de YouTube Music"
                    )
                }
            }
        }
    }

    fun disconnectYtMusic() {
        sessionStore.clearYouTubeMusicSession()
        onClearYtMusicCookies()
        _uiState.update { state ->
            val clearSourceLists = state.direction.source == MusicProvider.YOUTUBE_MUSIC
            state.copy(
                ytMusicAccountName = null,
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
                errorMessage = null
            )
        }
        if (_uiState.value.isSourceConnected) {
            refreshPlaylists()
        }
    }

    fun refreshPlaylists() {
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
            _uiState.update { it.copy(isLoadingPlaylists = true, errorMessage = null) }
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

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    override fun onCleared() {
        stopSpotifyLoopback()
        super.onCleared()
    }

    companion object {
        fun factory(
            sessionStore: SessionStore,
            spotifyAuth: SpotifyAuthProvider,
            spotifyClient: MusicServiceClient,
            ytMusicClient: MusicServiceClient,
            ytMusicVerifier: YouTubeMusicAccountVerifier,
            transferService: PlaylistTransferService,
            onClearSpotifyCookies: () -> Unit,
            onClearYtMusicCookies: () -> Unit,
            hasSpotifyWebCookie: Boolean
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return MainViewModel(
                    sessionStore = sessionStore,
                    spotifyAuth = spotifyAuth,
                    spotifyClient = spotifyClient,
                    ytMusicClient = ytMusicClient,
                    ytMusicVerifier = ytMusicVerifier,
                    transferService = transferService,
                    onClearSpotifyCookies = onClearSpotifyCookies,
                    onClearYtMusicCookies = onClearYtMusicCookies,
                    hasSpotifyWebCookie = hasSpotifyWebCookie
                ) as T
            }
        }
    }
}
