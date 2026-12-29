package com.giutaca123.syncmusic

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.giutaca123.syncmusic.data.ytmusic.GoogleYouTubeAuthManager
import com.giutaca123.syncmusic.ui.MainScreen
import com.giutaca123.syncmusic.ui.MainViewModel

class MainActivity : ComponentActivity() {

    private val appContainer: AppContainer
        get() = (application as SyncMusicApplication).appContainer

    private val viewModel: MainViewModel by viewModels {
        val container = appContainer
        MainViewModel.factory(
            sessionStore = container.sessionStore,
            spotifyAuth = container.spotifyAuthManager,
            spotifyClient = container.spotifyApiClient,
            ytMusicAuth = container.youTubeAuthManager,
            ytMusicClient = container.youTubeMusicApiClient,
            ytMusicVerifier = container.youTubeMusicApiClient,
            transferService = container.transferService
        )
    }

    private val ytAuthLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val data = result.data
        if (data != null) {
            val outcome = runCatching {
                appContainer.youTubeAuthManager.extractAccessTokenFromIntent(data)
            }
            outcome.onSuccess { token ->
                if (result.resultCode == Activity.RESULT_OK && !token.isNullOrBlank()) {
                    viewModel.onYtMusicAccessTokenReceived(token)
                } else {
                    viewModel.onYtMusicLoginFailed("Se canceló la autorización con Google.")
                }
            }.onFailure { ex ->
                viewModel.onYtMusicLoginFailed(
                    GoogleYouTubeAuthManager.describeAuthorizationFailure(ex)
                )
            }
        } else {
            viewModel.onYtMusicLoginFailed("Se canceló la autorización con Google.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleSpotifyCallbackIntent(intent)

        setContent {
            MaterialTheme {
                Surface {
                    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                    MainScreen(
                        uiState = uiState,
                        onConnectSpotify = {
                            val authUrl = viewModel.startSpotifyLogin()
                            if (authUrl != null) {
                                launchBrowser(authUrl)
                            }
                        },
                        onDisconnectSpotify = viewModel::disconnectSpotify,
                        onConnectYtMusic = {
                            viewModel.startYtMusicLogin { intentSender ->
                                runOnUiThread {
                                    ytAuthLauncher.launch(
                                        IntentSenderRequest.Builder(intentSender).build()
                                    )
                                }
                            }
                        },
                        onDisconnectYtMusic = viewModel::disconnectYtMusic,
                        onSelectDirection = viewModel::setDirection,
                        onRefreshPlaylists = viewModel::refreshPlaylists,
                        onTogglePlaylist = viewModel::togglePlaylistSelection,
                        onSelectAll = viewModel::selectAllPlaylists,
                        onClearSelection = viewModel::clearSelection,
                        onDeleteSelectedPlaylists = viewModel::deleteSelectedPlaylists,
                        onStartTransfer = viewModel::startTransfer,
                        onResolvePlaylistConflict = viewModel::resolveCurrentPlaylistConflict,
                        onDeleteConflictPlaylists = viewModel::deleteConflictPlaylists,
                        onCancelConflictResolution = viewModel::cancelConflictResolution,
                        onCancelTransfer = viewModel::cancelTransfer,
                        onDismissReport = viewModel::dismissReport,
                        onDismissStatus = viewModel::dismissStatus,
                        onDismissError = viewModel::dismissError
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onForegroundChanged(true)
    }

    override fun onPause() {
        viewModel.onForegroundChanged(false)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSpotifyCallbackIntent(intent)
    }

    private fun handleSpotifyCallbackIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme.equals("syncmusic", ignoreCase = true) &&
            data.host.equals("spotify-callback", ignoreCase = true) &&
            data.query.isNullOrBlank()
        ) {
            intent.data = null
            viewModel.onForegroundChanged(true)
            return
        }
        val expected = Uri.parse(BuildConfig.SPOTIFY_REDIRECT_URI)
        if (data.scheme.equals(expected.scheme, ignoreCase = true) &&
            data.host.equals(expected.host, ignoreCase = true)
        ) {
            intent.data = null
            viewModel.onSpotifyAuthRedirect(data.toString())
        }
    }

    private fun launchBrowser(url: String) {
        val uri = Uri.parse(url)
        val launched = runCatching {
            CustomTabsIntent.Builder().build().launchUrl(this, uri)
            true
        }.getOrDefault(false)

        if (!launched) {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        }
    }
}
