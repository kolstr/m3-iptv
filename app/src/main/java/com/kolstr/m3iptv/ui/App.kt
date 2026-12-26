package com.kolstr.m3iptv.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kolstr.m3iptv.PlayerActivity
import com.kolstr.m3iptv.data.LiveChannel
import com.kolstr.m3iptv.data.Playlist
import com.kolstr.m3iptv.util.LOCAL_NETWORK_PERMISSION
import com.kolstr.m3iptv.util.needsLocalNetworkPermission

private data class PlaylistEditTarget(val playlist: Playlist?)

@Composable
fun M3IptvApp(viewModel: LiveViewModel) {
    val context = LocalContext.current
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val activePlaylist by viewModel.activePlaylist.collectAsStateWithLifecycle()
    val catalogState by viewModel.catalogState.collectAsStateWithLifecycle()
    val index by viewModel.index.collectAsStateWithLifecycle()
    val screen by viewModel.screen.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val recents by viewModel.recents.collectAsStateWithLifecycle()
    val epg by viewModel.epg.collectAsStateWithLifecycle()

    var showPlaylists by rememberSaveable { mutableStateOf(false) }
    var editingPlaylist by remember { mutableStateOf<PlaylistEditTarget?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val localNetworkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Denial is handled when a connection attempt is made. */ }
    LaunchedEffect(Unit) {
        if (needsLocalNetworkPermission(context)) {
            localNetworkLauncher.launch(LOCAL_NETWORK_PERMISSION)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val playChannel: (LiveChannel) -> Unit = { channel ->
        val playlist = activePlaylist
        if (playlist != null) {
            context.startActivity(PlayerActivity.intent(context, playlist.id, channel))
        }
    }

    BackHandler(enabled = screen != Screen.Home) {
        viewModel.back()
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            when (val current = screen) {
            Screen.Home -> HomeScreen(
                activePlaylist = activePlaylist,
                catalogState = catalogState,
                recentCount = recents.size,
                onOpenPlaylists = { showPlaylists = true },
                onAddPlaylist = { editingPlaylist = PlaylistEditTarget(null) },
                onOpenRecent = viewModel::openRecent,
                onOpenBouquet = viewModel::openBouquet,
                onOpenSearch = viewModel::openSearch,
                onRefresh = viewModel::refresh,
            )

            Screen.Recent -> ChannelListScreen(
                title = "Recently viewed",
                channels = recents,
                epg = epg,
                emptyIcon = Icons.Rounded.History,
                emptyTitle = "Nothing watched yet",
                emptyMessage = "Channels you play will show up here for quick access.",
                onBack = viewModel::back,
                onOpenSearch = viewModel::openSearch,
                onPlay = playChannel,
                onVisibleChannels = viewModel::onVisibleChannels,
            )

            is Screen.Bouquet -> {
                val category = index?.category(current.categoryId)
                ChannelListScreen(
                    title = category?.name ?: "Channels",
                    channels = category?.channels.orEmpty(),
                    epg = epg,
                    emptyIcon = Icons.Rounded.LiveTv,
                    emptyTitle = "No channels",
                    emptyMessage = "This bouquet doesn't contain any channels.",
                    onBack = viewModel::back,
                    onOpenSearch = viewModel::openSearch,
                    onPlay = playChannel,
                    onVisibleChannels = viewModel::onVisibleChannels,
                )
            }

            Screen.Search -> SearchScreen(
                query = query,
                results = searchResults,
                playlistName = activePlaylist?.name,
                onQueryChange = viewModel::onQueryChange,
                onBack = viewModel::back,
                onPlay = playChannel,
            )
        }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(12.dp),
            )
        }
    }

    if (showPlaylists) {
        PlaylistsSheet(
            playlists = playlists,
            activePlaylistId = activePlaylist?.id,
            onSelect = { playlist ->
                viewModel.selectPlaylist(playlist.id)
                showPlaylists = false
            },
            onEdit = { playlist ->
                showPlaylists = false
                editingPlaylist = PlaylistEditTarget(playlist)
            },
            onDelete = viewModel::deletePlaylist,
            onAdd = {
                showPlaylists = false
                editingPlaylist = PlaylistEditTarget(null)
            },
            onDismiss = { showPlaylists = false },
        )
    }

    editingPlaylist?.let { target ->
        PlaylistEditorSheet(
            existing = target.playlist,
            onDismiss = { editingPlaylist = null },
            onSave = { name, serverUrl, username, password ->
                viewModel.savePlaylist(target.playlist?.id, name, serverUrl, username, password)
            },
            onSaved = { editingPlaylist = null },
        )
    }
}
