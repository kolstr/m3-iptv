package com.kolstr.m3iptv.ui

import android.content.res.Configuration
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kolstr.m3iptv.M3IptvApp as App
import com.kolstr.m3iptv.data.LiveChannel
import com.kolstr.m3iptv.data.Playlist
import com.kolstr.m3iptv.playback.PlaybackController
import com.kolstr.m3iptv.util.LOCAL_NETWORK_PERMISSION
import com.kolstr.m3iptv.util.findActivity
import com.kolstr.m3iptv.util.needsLocalNetworkPermission
import kotlinx.coroutines.launch

private data class PlaylistEditTarget(val playlist: Playlist?)

/** 16:9 aspect ratio used by the embedded portrait player on top of channel lists. */
private const val PLAYER_ASPECT_RATIO = 9f / 16f

@Composable
fun M3IptvApp(viewModel: LiveViewModel) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as App }
    val controller: PlaybackController = app.container.playbackController
    val playback by controller.state.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val activePlaylist by viewModel.activePlaylist.collectAsStateWithLifecycle()
    val catalogState by viewModel.catalogState.collectAsStateWithLifecycle()
    val index by viewModel.index.collectAsStateWithLifecycle()
    val screen by viewModel.screen.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val recents by viewModel.recents.collectAsStateWithLifecycle()
    val epg by viewModel.epg.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val playing = playback.isActive
    val fullscreen = playing && isLandscape
    val showEmbedded = playing && !isLandscape

    var showPlaylists by rememberSaveable { mutableStateOf(false) }
    var editingPlaylist by remember { mutableStateOf<PlaylistEditTarget?>(null) }
    var pendingPlayChannel by remember { mutableStateOf<LiveChannel?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val localNetworkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val channel = pendingPlayChannel
        pendingPlayChannel = null
        if (channel != null) {
            if (granted) {
                activePlaylist?.let { controller.play(it, channel) }
            } else {
                scope.launch {
                    snackbarHostState.showSnackbar(
                        "Local network access is required to play this channel.",
                    )
                }
            }
        }
    }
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

    // Playback starts from a channel list; if the app was restored into a different screen, stop it.
    LaunchedEffect(screen, playing) {
        if (playing && screen == Screen.Home) controller.stop()
    }

    LaunchedEffect(playing) {
        if (playing) focusManager.clearFocus()
    }

    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> controller.onAppBackground()
                Lifecycle.Event.ON_START -> controller.onAppForeground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // The landscape player is fullscreen; the portrait one sits on top of the channel list.
    DisposableEffect(activity, fullscreen, lifecycleOwner) {
        val window = activity?.window
        if (window == null) {
            onDispose { }
        } else {
            val insets = WindowCompat.getInsetsController(window, window.decorView)
            val originalCutout = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes.layoutInDisplayCutoutMode
            } else {
                0
            }

            fun applyWindowMode() {
                if (fullscreen) {
                    insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    insets.hide(WindowInsetsCompat.Type.systemBars())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        window.attributes = window.attributes.apply {
                            layoutInDisplayCutoutMode =
                                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                    }
                } else {
                    insets.show(WindowInsetsCompat.Type.systemBars())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        window.attributes = window.attributes.apply {
                            layoutInDisplayCutoutMode = originalCutout
                        }
                    }
                }
            }

            applyWindowMode()
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME && fullscreen) applyWindowMode()
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                if (fullscreen) {
                    insets.show(WindowInsetsCompat.Type.systemBars())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        window.attributes = window.attributes.apply {
                            layoutInDisplayCutoutMode = originalCutout
                        }
                    }
                }
            }
        }
    }

    DisposableEffect(activity, playing) {
        val window = activity?.window
        if (playing && window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val playChannel: (LiveChannel) -> Unit = { channel ->
        val playlist = activePlaylist
        if (playlist != null) {
            if (needsLocalNetworkPermission(context)) {
                pendingPlayChannel = channel
                localNetworkLauncher.launch(LOCAL_NETWORK_PERMISSION)
            } else {
                controller.play(playlist, channel)
            }
        }
    }

    BackHandler(enabled = screen != Screen.Home) {
        viewModel.back()
    }
    BackHandler(enabled = playing) {
        controller.stop()
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val embeddedPlayerHeight = maxWidth * PLAYER_ASPECT_RATIO
            val topInset = if (showEmbedded) embeddedPlayerHeight else 0.dp

            when (val current = screen) {
                Screen.Home -> HomeScreen(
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
                    topInset = topInset,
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
                        topInset = topInset,
                    )
                }

                Screen.Search -> SearchScreen(
                    query = query,
                    results = searchResults,
                    playlistName = activePlaylist?.name,
                    onQueryChange = viewModel::onQueryChange,
                    onBack = viewModel::back,
                    onPlay = playChannel,
                    topInset = topInset,
                )
            }

            if (playing) {
                val playerModifier = if (fullscreen) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(Color.Black)
                        .statusBarsPadding()
                        .height(embeddedPlayerHeight)
                }
                PlayerPane(
                    controller = controller,
                    state = playback,
                    fullscreen = fullscreen,
                    onExit = { controller.stop() },
                    modifier = playerModifier,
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
