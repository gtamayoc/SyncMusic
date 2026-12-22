package com.syncmusic

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syncmusic.ui.MainScreen
import com.syncmusic.ui.MainViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        val container = (application as SyncMusicApplication).appContainer
        MainViewModel.factory(
            sessionStore = container.sessionStore,
            spotifyAuth = container.spotifyAuthManager,
            spotifyClient = container.spotifyApiClient,
            ytMusicClient = container.youTubeMusicApiClient,
            ytMusicVerifier = container.youTubeMusicApiClient,
            transferService = container.transferService,
            onClearSpotifyCookies = container::clearSpotifyWebCookies,
            hasSpotifyWebCookie = container.hasSpotifyWebCookie(),
            onClearYtMusicCookies = container::clearYtMusicWebCookies
        )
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
                        onSpotifyPlayerSignedIn = viewModel::onSpotifyPlayerSignedIn,
                        onDismissSpotifyLogin = viewModel::dismissSpotifyLogin,
                        onConnectYtMusic = viewModel::openYtMusicLogin,
                        onDisconnectYtMusic = viewModel::disconnectYtMusic,
                        onYtMusicCookiesCaptured = viewModel::onYtMusicCookiesCaptured,
                        onDismissYtMusicLogin = viewModel::dismissYtMusicLogin,
                        onSelectDirection = viewModel::setDirection,
                        onRefreshPlaylists = viewModel::refreshPlaylists,
                        onTogglePlaylist = viewModel::togglePlaylistSelection,
                        onSelectAll = viewModel::selectAllPlaylists,
                        onClearSelection = viewModel::clearSelection,
                        onStartTransfer = viewModel::startTransfer,
                        onCancelTransfer = viewModel::cancelTransfer,
                        onDismissReport = viewModel::dismissReport,
                        onDismissError = viewModel::dismissError
                    )
                }
            }
        }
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
