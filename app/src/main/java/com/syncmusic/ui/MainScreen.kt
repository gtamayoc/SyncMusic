package com.syncmusic.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.syncmusic.R
import com.syncmusic.domain.model.MusicProvider
import com.syncmusic.domain.model.PlaylistSummary
import com.syncmusic.domain.model.SpotifyWebStatus
import com.syncmusic.domain.model.TransferDirection
import com.syncmusic.domain.model.TransferProgress
import com.syncmusic.domain.model.TransferReport

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    uiState: SyncMusicUiState,
    onConnectSpotify: () -> Unit,
    onDisconnectSpotify: () -> Unit,
    onSpotifyPlayerSignedIn: (String?, String?) -> Unit,
    onDismissSpotifyLogin: () -> Unit,
    onConnectYtMusic: () -> Unit,
    onDisconnectYtMusic: () -> Unit,
    onYtMusicCookiesCaptured: (String) -> Unit,
    onDismissYtMusicLogin: () -> Unit,
    onSelectDirection: (TransferDirection) -> Unit,
    onRefreshPlaylists: () -> Unit,
    onTogglePlaylist: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onStartTransfer: () -> Unit,
    onCancelTransfer: () -> Unit,
    onDismissReport: () -> Unit,
    onDismissError: () -> Unit
) {
    var showPrivacyPolicy by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("SyncMusic", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = { showPrivacyPolicy = true }) {
                        Icon(
                            imageVector = Icons.Default.PrivacyTip,
                            contentDescription = stringResource(R.string.privacy_policy_content_description)
                        )
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    val count = uiState.selectedPlaylistIds.size
                    val label = when (count) {
                        0 -> "Selecciona listas para transferir"
                        1 -> "Transferir 1 lista"
                        else -> "Transferir $count listas"
                    }
                    Button(
                        onClick = onStartTransfer,
                        enabled = uiState.canStartTransfer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(label)
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            if (uiState.errorMessage != null) {
                ErrorBanner(
                    message = uiState.errorMessage,
                    onDismiss = onDismissError
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            AccountsCard(
                spotifyAccountName = uiState.spotifyAccountName,
                spotifyWebStatus = uiState.spotifyWebStatus,
                isSpotifyClientConfigured = uiState.isSpotifyClientConfigured,
                isVerifyingSpotify = uiState.isVerifyingSpotify,
                ytMusicAccountName = uiState.ytMusicAccountName,
                isVerifyingYtMusic = uiState.isVerifyingYtMusic,
                onConnectSpotify = onConnectSpotify,
                onDisconnectSpotify = onDisconnectSpotify,
                onConnectYtMusic = onConnectYtMusic,
                onDisconnectYtMusic = onDisconnectYtMusic
            )

            Spacer(modifier = Modifier.height(14.dp))

            DirectionSelector(
                direction = uiState.direction,
                onSelectDirection = onSelectDirection
            )

            Spacer(modifier = Modifier.height(14.dp))

            PlaylistHeaderRow(
                totalCount = uiState.playlists.size,
                selectedCount = uiState.selectedPlaylistIds.size,
                enabled = uiState.isSourceConnected && !uiState.isLoadingPlaylists,
                onSelectAll = onSelectAll,
                onClearSelection = onClearSelection,
                onRefresh = onRefreshPlaylists
            )

            Spacer(modifier = Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when {
                    !uiState.isSourceConnected -> {
                        val sourceLabel = when (uiState.direction.source) {
                            MusicProvider.SPOTIFY -> "Spotify"
                            MusicProvider.YOUTUBE_MUSIC -> "YouTube Music"
                        }
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when {
                                    uiState.direction.source != MusicProvider.SPOTIFY || !uiState.hasSpotifyWebSession ->
                                        "Conecta tu cuenta de $sourceLabel para ver tus listas."
                                    uiState.isVerifyingSpotify -> "Verificando el acceso a tus listas…"
                                    uiState.isSpotifyClientConfigured -> "Toca Autorizar para dar acceso a tus listas de Spotify."
                                    uiState.spotifyWebStatus == SpotifyWebStatus.ACCESS_DENIED ->
                                        "No se pueden mostrar ni transferir listas hasta que Spotify permita el acceso."
                                    else -> "Toca Verificar para consultar tus listas de Spotify."
                                },
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    uiState.isLoadingPlaylists -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    uiState.playlists.isEmpty() -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No se encontraron playlists en esta cuenta.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(
                                items = uiState.playlists,
                                key = { it.id }
                            ) { playlist ->
                                PlaylistRow(
                                    playlist = playlist,
                                    selected = playlist.id in uiState.selectedPlaylistIds,
                                    onToggle = { onTogglePlaylist(playlist.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (uiState.showSpotifyLoginWebView) {
        SpotifyLoginDialog(
            onPlayerSignedIn = onSpotifyPlayerSignedIn,
            onDismiss = onDismissSpotifyLogin
        )
    }

    if (uiState.showYtMusicLoginWebView) {
        YouTubeMusicLoginDialog(
            onCookiesCaptured = onYtMusicCookiesCaptured,
            onDismiss = onDismissYtMusicLogin
        )
    }

    uiState.transferProgress?.let { progress ->
        TransferProgressDialog(
            progress = progress,
            onCancel = onCancelTransfer
        )
    }

    uiState.transferReport?.let { report ->
        TransferReportDialog(
            report = report,
            onDismiss = onDismissReport
        )
    }

    if (showPrivacyPolicy) {
        PrivacyPolicyDialog(
            onDismiss = { showPrivacyPolicy = false }
        )
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    onDismiss: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss) {
                Text("OK")
            }
        }
    }
}

@Composable
private fun AccountsCard(
    spotifyAccountName: String?,
    spotifyWebStatus: SpotifyWebStatus,
    isSpotifyClientConfigured: Boolean,
    isVerifyingSpotify: Boolean,
    ytMusicAccountName: String?,
    isVerifyingYtMusic: Boolean,
    onConnectSpotify: () -> Unit,
    onDisconnectSpotify: () -> Unit,
    onConnectYtMusic: () -> Unit,
    onDisconnectYtMusic: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            AccountRow(
                serviceName = "Spotify",
                accountName = spotifyAccountName,
                webSessionLabel = when (spotifyWebStatus) {
                    SpotifyWebStatus.NONE -> null
                    SpotifyWebStatus.COOKIE_DETECTED -> "Sesión web detectada"
                    SpotifyWebStatus.SIGNED_IN, SpotifyWebStatus.ACCESS_DENIED -> "Sesión web iniciada"
                },
                webActionLabel = if (isSpotifyClientConfigured) "Autorizar" else "Verificar",
                isBusy = isVerifyingSpotify,
                onConnect = onConnectSpotify,
                onDisconnect = onDisconnectSpotify
            )
            if (spotifyWebStatus == SpotifyWebStatus.ACCESS_DENIED &&
                spotifyAccountName == null && !isSpotifyClientConfigured
            ) {
                Text(
                    text = "Spotify no autorizó a SyncMusic a acceder a tus listas.",
                    modifier = Modifier.padding(top = 6.dp),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
            AccountRow(
                serviceName = "YouTube Music",
                accountName = ytMusicAccountName,
                isBusy = isVerifyingYtMusic,
                onConnect = onConnectYtMusic,
                onDisconnect = onDisconnectYtMusic
            )
        }
    }
}

@Composable
private fun AccountRow(
    serviceName: String,
    accountName: String?,
    isBusy: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    webSessionLabel: String? = null,
    webActionLabel: String = "Verificar"
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = serviceName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = when {
                    accountName != null -> "Conectado: $accountName"
                    webSessionLabel != null -> webSessionLabel
                    isBusy -> "Verificando sesión…"
                    else -> "No conectado"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (webSessionLabel == null || accountName != null) 1 else 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        if (isBusy) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(24.dp)
                    .semantics { contentDescription = "Verificando sesión" },
                strokeWidth = 2.dp
            )
        } else if (accountName != null) {
            OutlinedButton(onClick = onDisconnect) {
                Text("Desconectar")
            }
        } else if (webSessionLabel != null) {
            TextButton(onClick = onConnect) {
                Text(webActionLabel)
            }
            IconButton(onClick = onDisconnect) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Desconectar Spotify")
            }
        } else {
            Button(onClick = onConnect) {
                Text("Conectar")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DirectionSelector(
    direction: TransferDirection,
    onSelectDirection: (TransferDirection) -> Unit
) {
    val options = listOf(
        TransferDirection.SPOTIFY_TO_YTM to "Spotify → YT Music",
        TransferDirection.YTM_TO_SPOTIFY to "YT Music → Spotify"
    )
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (item, label) ->
            SegmentedButton(
                selected = direction == item,
                onClick = { onSelectDirection(item) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size)
            ) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun PlaylistHeaderRow(
    totalCount: Int,
    selectedCount: Int,
    enabled: Boolean,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onRefresh: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Listas ($selectedCount/$totalCount)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onSelectAll, enabled = enabled && totalCount > 0) {
            Text("Todas")
        }
        TextButton(onClick = onClearSelection, enabled = enabled && selectedCount > 0) {
            Text("Ninguna")
        }
        IconButton(onClick = onRefresh, enabled = enabled) {
            Icon(imageVector = Icons.Default.Refresh, contentDescription = "Actualizar listas")
        }
    }
}

@Composable
private fun PlaylistRow(
    playlist: PlaylistSummary,
    selected: Boolean,
    onToggle: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = selected, onCheckedChange = { onToggle() })
            Icon(
                imageVector = if (playlist.isLikedSongs) Icons.Default.Favorite else Icons.AutoMirrored.Filled.QueueMusic,
                contentDescription = null,
                tint = if (playlist.isLikedSongs) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                playlist.trackCount?.let { count ->
                    Text(
                        text = "$count canciones",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun TransferProgressDialog(
    progress: TransferProgress,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Transfiriendo playlists...") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Lista ${progress.currentPlaylistIndex} de ${progress.totalPlaylists}: ${progress.currentPlaylistName}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(8.dp))
                val trackText = if (progress.totalTracksInPlaylist > 0) {
                    "Buscando canción ${progress.currentTrackIndex} de ${progress.totalTracksInPlaylist}"
                } else {
                    "Leyendo canciones..."
                }
                Text(
                    text = trackText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                if (progress.totalTracksInPlaylist > 0) {
                    val fraction = progress.currentTrackIndex.toFloat() / progress.totalTracksInPlaylist.toFloat()
                    LinearProgressIndicator(
                        progress = { fraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
private fun TransferReportDialog(
    report: TransferReport,
    onDismiss: () -> Unit
) {
    val directionLabel = when (report.direction) {
        TransferDirection.SPOTIFY_TO_YTM -> "Spotify → YouTube Music"
        TransferDirection.YTM_TO_SPOTIFY -> "YouTube Music → Spotify"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Resumen de transferencia") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "$directionLabel • ${report.totalMatchedTracks} transferidas, ${report.totalUnmatchedTracks} no encontradas",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(12.dp))

                report.outcomes.forEach { outcome ->
                    Text(
                        text = outcome.playlistName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (outcome.errorMessage != null) {
                        Text(
                            text = "Error: ${outcome.errorMessage}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else {
                        Text(
                            text = "${outcome.matchedCount} de ${outcome.totalTracks} canciones transferidas",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (outcome.unmatchedTracks.isNotEmpty() && outcome.errorMessage == null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "No encontradas:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        outcome.unmatchedTracks.forEach { track ->
                            val artists = track.artists.joinToString(", ").ifBlank { "Artista desconocido" }
                            Text(
                                text = "• ${track.title} — $artists",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Listo")
            }
        }
    )
}

@Composable
private fun PrivacyPolicyDialog(
    onDismiss: () -> Unit
) {
    val privacyPolicyText = stringResource(R.string.privacy_policy_summary)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.privacy_policy_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = privacyPolicyText,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Entendido")
            }
        }
    )
}
