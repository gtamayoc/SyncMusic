package com.giutaca123.syncmusic.ui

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.giutaca123.syncmusic.R
import com.giutaca123.syncmusic.domain.model.MusicProvider
import com.giutaca123.syncmusic.domain.model.PlaylistSummary
import com.giutaca123.syncmusic.domain.model.PlaylistTransferMode
import com.giutaca123.syncmusic.domain.model.TransferDirection
import com.giutaca123.syncmusic.domain.model.TransferProgress
import com.giutaca123.syncmusic.domain.model.TransferReport

private const val PRIVACY_POLICY_URL = "https://gtamayoc.github.io/SyncMusic/privacy-policy.html"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    uiState: SyncMusicUiState,
    onConnectSpotify: () -> Unit,
    onDisconnectSpotify: () -> Unit,
    onConnectYtMusic: () -> Unit,
    onDismissYtMusicLogin: () -> Unit,
    onYtMusicAuthCaptured: (CapturedYouTubeMusicAuth) -> Unit,
    onDisconnectYtMusic: () -> Unit,
    onSelectDirection: (TransferDirection) -> Unit,
    onRefreshPlaylists: () -> Unit,
    onTogglePlaylist: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onDeleteSelectedPlaylists: () -> Unit,
    onStartTransfer: () -> Unit,
    onResolvePlaylistConflict: (PlaylistTransferMode) -> Unit,
    onDeleteConflictPlaylists: (Set<String>) -> Unit,
    onCancelConflictResolution: () -> Unit,
    onCancelTransfer: () -> Unit,
    onDismissReport: () -> Unit,
    onDismissStatus: () -> Unit,
    onDismissError: () -> Unit
) {
    var showPrivacyPolicy by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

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
                        .navigationBarsPadding()
                        .padding(16.dp)
                ) {
                    val count = uiState.selectedPlaylistIds.size
                    val label = when {
                        uiState.isCheckingConflicts -> "Verificando listas en destino..."
                        count == 0 -> "Selecciona listas para transferir"
                        count == 1 -> "Transferir 1 lista"
                        else -> "Transferir $count listas"
                    }
                    Button(
                        onClick = onStartTransfer,
                        enabled = uiState.canStartTransfer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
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
                BannerCard(
                    message = uiState.errorMessage,
                    isError = true,
                    onDismiss = onDismissError
                )
                Spacer(modifier = Modifier.height(12.dp))
            } else if (uiState.statusMessage != null) {
                BannerCard(
                    message = uiState.statusMessage,
                    isError = false,
                    onDismiss = onDismissStatus
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            AccountsCard(
                spotifyAccountName = uiState.spotifyAccountName,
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
                deletableCount = uiState.deletableSelectedPlaylists.size,
                enabled = uiState.isSourceConnected && !uiState.isLoadingPlaylists && !uiState.isDeletingPlaylists,
                canDelete = uiState.canDeleteSelected,
                isDeleting = uiState.isDeletingPlaylists,
                onSelectAll = onSelectAll,
                onClearSelection = onClearSelection,
                onDeleteSelected = { showDeleteConfirm = true },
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
                                text = "Conecta tu cuenta de $sourceLabel para ver tus listas.",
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

    if (showDeleteConfirm) {
        DeletePlaylistsConfirmDialog(
            sourceProvider = uiState.direction.source,
            count = uiState.deletableSelectedPlaylists.size,
            hasLikedSongsSelected = uiState.selectedPlaylistIds.size > uiState.deletableSelectedPlaylists.size,
            onConfirm = {
                showDeleteConfirm = false
                onDeleteSelectedPlaylists()
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }

    uiState.pendingConflicts?.let { pending ->
        PlaylistConflictDialog(
            pending = pending,
            onConfirm = onResolvePlaylistConflict,
            onDeleteExisting = onDeleteConflictPlaylists,
            onDismiss = onCancelConflictResolution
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

    if (uiState.showYtMusicLoginDialog) {
        YouTubeMusicLoginDialog(
            onAuthCaptured = onYtMusicAuthCaptured,
            onDismiss = onDismissYtMusicLogin
        )
    }

    if (showPrivacyPolicy) {
        PrivacyPolicyDialog(
            onDismiss = { showPrivacyPolicy = false }
        )
    }
}

@Composable
private fun BannerCard(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit
) {
    val containerColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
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
                color = contentColor,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("OK")
            }
        }
    }
}

@Composable
private fun AccountsCard(
    spotifyAccountName: String?,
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
                subtitle = if (spotifyAccountName == null && !isSpotifyClientConfigured) {
                    "Configura SPOTIFY_CLIENT_ID (OAuth PKCE)"
                } else {
                    null
                },
                isBusy = isVerifyingSpotify,
                onConnect = onConnectSpotify,
                onDisconnect = onDisconnectSpotify
            )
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
    subtitle: String? = null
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
                    isBusy -> "Verificando sesión…"
                    !subtitle.isNullOrBlank() -> subtitle
                    else -> "No conectado"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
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
            OutlinedButton(
                onClick = onDisconnect,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Desconectar")
            }
        } else {
            Button(
                onClick = onConnect,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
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
    deletableCount: Int,
    enabled: Boolean,
    canDelete: Boolean,
    isDeleting: Boolean,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onDeleteSelected: () -> Unit,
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
        TextButton(
            onClick = onSelectAll,
            enabled = enabled && totalCount > 0,
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text("Todas")
        }
        TextButton(
            onClick = onClearSelection,
            enabled = enabled && selectedCount > 0,
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text("Ninguna")
        }
        if (isDeleting) {
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .size(20.dp)
                    .semantics { contentDescription = "Eliminando listas" },
                strokeWidth = 2.dp
            )
        } else if (canDelete) {
            IconButton(
                onClick = onDeleteSelected,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Eliminar $deletableCount listas seleccionadas",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
        IconButton(
            onClick = onRefresh,
            enabled = enabled,
            modifier = Modifier.size(48.dp)
        ) {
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
private fun DeletePlaylistsConfirmDialog(
    sourceProvider: MusicProvider,
    count: Int,
    hasLikedSongsSelected: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val label = if (count == 1) "1 lista seleccionada" else "$count listas seleccionadas"
    val effectText = when (sourceProvider) {
        MusicProvider.SPOTIFY ->
            "En Spotify, esto quitará o dejará de seguir $label de tu biblioteca."
        MusicProvider.YOUTUBE_MUSIC ->
            "En YouTube Music, esto eliminará permanentemente $label de tu cuenta."
    }
    val likedNote = if (hasLikedSongsSelected) {
        "\n\n«Canciones que me gustan» nunca se elimina y se omitirá."
    } else {
        "\n\n«Canciones que me gustan» nunca se elimina."
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Eliminar listas") },
        text = {
            Text(
                text = effectText + likedNote,
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text("Eliminar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

private enum class ConflictOption {
    UPDATE_EXISTING,
    DELETE_EXISTING,
    CREATE_SAME_NAME,
    CREATE_CUSTOM_NAME
}

@Composable
private fun PlaylistConflictDialog(
    pending: PendingPlaylistConflicts,
    onConfirm: (PlaylistTransferMode) -> Unit,
    onDeleteExisting: (Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val conflict = pending.currentConflict
    val source = conflict.sourcePlaylist
    val existingList = conflict.existingPlaylists
    val existingIdsKey = existingList.map { it.id }
    val primary = conflict.primaryExistingPlaylist
    val destLabel = when (pending.direction.destination) {
        MusicProvider.SPOTIFY -> "Spotify"
        MusicProvider.YOUTUBE_MUSIC -> "YouTube Music"
    }
    val hasStrictLargest = existingList.size > 1 &&
        primary.trackCount != null &&
        primary.trackCount > (existingList[1].trackCount ?: -1)

    var selectedOption by remember(source.id, existingIdsKey) { mutableStateOf(ConflictOption.UPDATE_EXISTING) }
    var selectedUpdateTargetId by remember(source.id, existingIdsKey) { mutableStateOf(primary.id) }
    var selectedDeleteIds by remember(source.id, existingIdsKey) {
        mutableStateOf(
            if (existingList.size > 1) {
                existingList.drop(1).map { it.id }.toSet()
            } else {
                setOf(primary.id)
            }
        )
    }
    var customName by remember(source.id) {
        mutableStateOf(
            suggestAlternativePlaylistName(
                baseName = source.name,
                existingNormalizedNames = pending.existingDestinationNames
            )
        )
    }

    val title = if (pending.conflicts.size > 1) {
        "La lista ya existe (${pending.currentIndex + 1} de ${pending.conflicts.size})"
    } else {
        "La lista ya existe"
    }

    val primaryTrackInfo = primary.trackCount?.let { " ($it canciones)" }.orEmpty()
    val headerText = if (existingList.size > 1) {
        "Ya existen ${existingList.size} listas llamadas «${source.name}» en $destLabel. Elige qué hacer o borra duplicadas antes de continuar."
    } else {
        "Ya existe una lista llamada «${primary.name}»$primaryTrackInfo en $destLabel."
    }

    val isCustomNameBlank = customName.isBlank()
    val isCustomNameExisting = !isCustomNameBlank &&
        normalizePlaylistName(customName) in pending.existingDestinationNames

    AlertDialog(
        onDismissRequest = { if (!pending.isDeleting) onDismiss() },
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                if (pending.errorMessage != null) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = pending.errorMessage,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                } else if (pending.feedbackMessage != null) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = pending.feedbackMessage,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                Text(
                    text = headerText,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(12.dp))

                ConflictOptionRow(
                    selected = selectedOption == ConflictOption.UPDATE_EXISTING,
                    enabled = !pending.isDeleting,
                    title = "Actualizar existente",
                    subtitle = if (existingList.size > 1) {
                        "Elige cuál actualizar agregando solo las canciones faltantes."
                    } else {
                        "Agrega las canciones faltantes sin duplicar las que ya están."
                    },
                    onClick = { selectedOption = ConflictOption.UPDATE_EXISTING }
                )

                if (selectedOption == ConflictOption.UPDATE_EXISTING && existingList.size > 1) {
                    Column(modifier = Modifier.padding(start = 28.dp, bottom = 6.dp)) {
                        existingList.forEachIndexed { idx, item ->
                            val countText = item.trackCount?.let { "$it canciones" } ?: "Sin conteo de canciones"
                            val badge = if (idx == 0 && hasStrictLargest) " · Más canciones" else ""
                            ConflictOptionRow(
                                selected = selectedUpdateTargetId == item.id,
                                enabled = !pending.isDeleting,
                                title = "#${idx + 1} · ${item.name}",
                                subtitle = countText + badge,
                                onClick = { selectedUpdateTargetId = item.id }
                            )
                        }
                    }
                }

                ConflictOptionRow(
                    selected = selectedOption == ConflictOption.DELETE_EXISTING,
                    enabled = !pending.isDeleting,
                    title = if (existingList.size > 1) "Borrar listas existentes" else "Borrar lista existente",
                    subtitle = if (existingList.size > 1) {
                        "Elimina las duplicadas que elijas en $destLabel (menores, algunas o todas) y luego decide cómo continuar."
                    } else {
                        "Elimina la lista actual en $destLabel y crea una nueva."
                    },
                    onClick = { selectedOption = ConflictOption.DELETE_EXISTING }
                )

                if (selectedOption == ConflictOption.DELETE_EXISTING) {
                    Column(modifier = Modifier.padding(start = 20.dp, bottom = 6.dp)) {
                        if (existingList.size > 1) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                TextButton(
                                    onClick = {
                                        selectedDeleteIds = existingList.drop(1).map { it.id }.toSet()
                                    },
                                    enabled = !pending.isDeleting,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text(if (hasStrictLargest) "Solo las menores" else "Dejar solo 1")
                                }
                                TextButton(
                                    onClick = {
                                        selectedDeleteIds = existingList.map { it.id }.toSet()
                                    },
                                    enabled = !pending.isDeleting,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Todas")
                                }
                            }
                        }

                        existingList.forEachIndexed { idx, item ->
                            val countText = item.trackCount?.let { "$it canciones" } ?: "Sin conteo de canciones"
                            val badge = if (idx == 0 && hasStrictLargest) " · Más canciones" else ""
                            val isChecked = item.id in selectedDeleteIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable(enabled = !pending.isDeleting) {
                                        selectedDeleteIds = if (isChecked) {
                                            selectedDeleteIds - item.id
                                        } else {
                                            selectedDeleteIds + item.id
                                        }
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = null,
                                    enabled = !pending.isDeleting
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (existingList.size > 1) "#${idx + 1} · ${item.name}" else item.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = countText + badge,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        val remaining = existingList.size - selectedDeleteIds.size
                        val deleteSummary = when {
                            selectedDeleteIds.isEmpty() ->
                                "Selecciona al menos una lista para borrar."
                            selectedDeleteIds.size == existingList.size ->
                                "Se borrarán todas y se creará «${source.name}» como lista nueva."
                            else ->
                                "Se borrarán ${selectedDeleteIds.size} y quedará${if (remaining == 1) " 1 lista" else "n $remaining listas"} para continuar."
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = deleteSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                ConflictOptionRow(
                    selected = selectedOption == ConflictOption.CREATE_SAME_NAME,
                    enabled = !pending.isDeleting,
                    title = "Crear otra con el mismo nombre",
                    subtitle = "Crea una lista nueva llamada «${source.name}».",
                    onClick = { selectedOption = ConflictOption.CREATE_SAME_NAME }
                )
                ConflictOptionRow(
                    selected = selectedOption == ConflictOption.CREATE_CUSTOM_NAME,
                    enabled = !pending.isDeleting,
                    title = "Crear con otro nombre",
                    subtitle = "Crea una lista nueva con el nombre que elijas.",
                    onClick = { selectedOption = ConflictOption.CREATE_CUSTOM_NAME }
                )

                if (selectedOption == ConflictOption.CREATE_CUSTOM_NAME) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        enabled = !pending.isDeleting,
                        label = { Text("Nuevo nombre") },
                        singleLine = true,
                        isError = isCustomNameBlank,
                        supportingText = when {
                            isCustomNameBlank -> {
                                { Text("Ingresa un nombre para la nueva lista.") }
                            }
                            isCustomNameExisting -> {
                                { Text("Ya existe una lista con este nombre en $destLabel; se creará una nueva.") }
                            }
                            else -> null
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            if (selectedOption == ConflictOption.DELETE_EXISTING) {
                val deleteLabel = when {
                    pending.isDeleting -> "Eliminando..."
                    selectedDeleteIds.size == existingList.size && existingList.size > 1 ->
                        "Borrar todas (${selectedDeleteIds.size})"
                    selectedDeleteIds.size == 1 -> "Borrar 1 lista"
                    else -> "Borrar ${selectedDeleteIds.size} listas"
                }
                Button(
                    enabled = !pending.isDeleting && selectedDeleteIds.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    onClick = { onDeleteExisting(selectedDeleteIds) }
                ) {
                    if (pending.isDeleting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onError
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(deleteLabel)
                }
            } else {
                val confirmEnabled = !pending.isDeleting &&
                    (selectedOption != ConflictOption.CREATE_CUSTOM_NAME || !isCustomNameBlank)
                val confirmLabel = if (pending.hasNextConflict) "Siguiente" else "Continuar"
                Button(
                    enabled = confirmEnabled,
                    onClick = {
                        val mode = when (selectedOption) {
                            ConflictOption.UPDATE_EXISTING -> {
                                val target = existingList.firstOrNull { it.id == selectedUpdateTargetId } ?: primary
                                PlaylistTransferMode.UpdateExisting(
                                    targetPlaylistId = target.id,
                                    targetPlaylistName = target.name
                                )
                            }
                            ConflictOption.CREATE_SAME_NAME -> PlaylistTransferMode.CreateNew
                            ConflictOption.CREATE_CUSTOM_NAME -> PlaylistTransferMode.CreateWithName(customName.trim())
                            ConflictOption.DELETE_EXISTING -> error("Handled above")
                        }
                        onConfirm(mode)
                    }
                ) {
                    Text(confirmLabel)
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !pending.isDeleting
            ) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
private fun ConflictOptionRow(
    selected: Boolean,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(
                selected = selected,
                enabled = enabled,
                onClick = onClick,
                role = Role.RadioButton
            )
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            enabled = enabled
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
    val uriHandler = LocalUriHandler.current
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
                val summaryLine = when {
                    report.totalPlaylistsSucceeded == 0 && report.totalPlaylistsFailed > 0 -> {
                        val label = if (report.totalPlaylistsFailed == 1) "1 lista con error" else "${report.totalPlaylistsFailed} listas con error"
                        "$directionLabel • $label"
                    }
                    report.totalPlaylistsFailed > 0 -> {
                        val errLabel = if (report.totalPlaylistsFailed == 1) "1 con error" else "${report.totalPlaylistsFailed} con error"
                        "$directionLabel • ${report.totalMatchedTracks} transferidas, ${report.totalUnmatchedTracks} no encontradas • $errLabel"
                    }
                    else -> {
                        "$directionLabel • ${report.totalMatchedTracks} transferidas, ${report.totalUnmatchedTracks} no encontradas"
                    }
                }
                Text(
                    text = summaryLine,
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
                    } else if (outcome.wasUpdated) {
                        val updateSummary = when {
                            outcome.addedCount > 0 && outcome.alreadyPresentCount > 0 ->
                                "Actualizada • ${outcome.addedCount} agregadas, ${outcome.alreadyPresentCount} ya existían (${outcome.matchedCount} de ${outcome.totalTracks})"
                            outcome.addedCount > 0 ->
                                "Actualizada • ${outcome.addedCount} de ${outcome.totalTracks} canciones agregadas"
                            else ->
                                "Actualizada • Ya tenía todas las canciones encontradas (${outcome.alreadyPresentCount} de ${outcome.totalTracks})"
                        }
                        Text(
                            text = updateSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "${outcome.matchedCount} de ${outcome.totalTracks} canciones transferidas",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (outcome.warningMessage != null && outcome.errorMessage == null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = outcome.warningMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }

                    if (report.direction.destination == MusicProvider.YOUTUBE_MUSIC &&
                        outcome.errorMessage == null &&
                        !outcome.destinationPlaylistId.isNullOrBlank()
                    ) {
                        TextButton(
                            onClick = {
                                uriHandler.openUri(
                                    "https://music.youtube.com/playlist?list=${outcome.destinationPlaylistId}"
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Abrir en YT Music")
                        }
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
    val uriHandler = LocalUriHandler.current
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
        },
        dismissButton = {
            TextButton(onClick = { uriHandler.openUri(PRIVACY_POLICY_URL) }) {
                Text("Ver política completa")
            }
        }
    )
}
