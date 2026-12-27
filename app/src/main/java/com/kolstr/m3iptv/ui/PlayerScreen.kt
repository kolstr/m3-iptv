@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.kolstr.m3iptv.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.content.ContextWrapper
import android.media.AudioManager
import android.provider.Settings
import android.util.Log
import android.view.Window
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.kolstr.m3iptv.M3IptvApp
import com.kolstr.m3iptv.data.EpgProgram
import com.kolstr.m3iptv.data.LiveCatalog
import com.kolstr.m3iptv.data.LiveChannel
import com.kolstr.m3iptv.data.Playlist
import com.kolstr.m3iptv.data.RecentRef
import com.kolstr.m3iptv.data.XtreamUrls
import com.kolstr.m3iptv.data.channelInDirection
import com.kolstr.m3iptv.data.timeRangeLabel
import com.kolstr.m3iptv.ui.components.ChannelIcon
import com.kolstr.m3iptv.util.LOCAL_NETWORK_PERMISSION
import com.kolstr.m3iptv.util.hasLocalNetworkPermission
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private const val TAG = "PlayerScreen"

private const val STREAM_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/120.0.0.0 Safari/537.36"

private data class SwipeFeedback(
    val isBrightness: Boolean,
    val value: Float,
)

private enum class SwipeMode { None, Horizontal, Vertical }

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    playlistId: String,
    streamId: Int,
    channelName: String,
    channelIcon: String?,
    categoryId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val isPortrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    val activity = remember(context) { context.findActivity() }
    val app = remember(context) { context.applicationContext as M3IptvApp }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    var playlist by remember { mutableStateOf<Playlist?>(null) }
    var localNetworkReady by remember { mutableStateOf(hasLocalNetworkPermission(context)) }
    val localNetworkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Proceed regardless; a blocked connection shows the retry card. */
        localNetworkReady = true
    }
    LaunchedEffect(Unit) {
        if (!localNetworkReady) {
            localNetworkLauncher.launch(LOCAL_NETWORK_PERMISSION)
        }
    }
    LaunchedEffect(playlistId) {
        val loaded = app.container.playlistStore.getPlaylist(playlistId)
        if (loaded == null) onBack() else playlist = loaded
    }

    val exo = remember {
        // Stream URLs on many Xtream panels redirect to a CDN and the HLS playlist contains
        // relative segment paths. The manual redirect handling in DefaultHttpDataSource tracks the
        // final URL, so relative segments are resolved against the CDN host instead of the
        // original server.
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent(STREAM_USER_AGENT)
        // IPTV streams commonly carry MP2 or AC3 audio, which Android's platform decoders often
        // don't support. The bundled Media3 FFmpeg audio extension decodes those formats.
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpDataSourceFactory))
            .build()
            .apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    true,
                )
                setHandleAudioBecomingNoisy(true)
                playWhenReady = true
            }
    }

    var currentStreamId by remember { mutableStateOf(streamId) }
    var currentName by remember { mutableStateOf(channelName) }
    var currentIcon by remember { mutableStateOf(channelIcon) }
    var currentCategoryId by remember { mutableStateOf(categoryId) }
    var catalog by remember { mutableStateOf<LiveCatalog?>(null) }
    var showChannelPicker by remember { mutableStateOf(false) }
    val bouquetChannels = remember(catalog, currentCategoryId) {
        catalog?.categories?.firstOrNull { it.id == currentCategoryId }?.channels.orEmpty()
    }

    var useHls by remember { mutableStateOf(true) }
    var loadNonce by remember { mutableIntStateOf(0) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var epg by remember { mutableStateOf<EpgProgram?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var showHint by remember { mutableStateOf(true) }

    val feedback = remember { mutableStateOf<SwipeFeedback?>(null) }
    val hideFeedbackJob = remember { mutableStateOf<Job?>(null) }
    val toggleControls = rememberUpdatedState {
        controlsVisible = !controlsVisible
        interaction++
    }
    val zapHandler = rememberUpdatedState<(Int) -> Unit> { direction ->
        val target = channelInDirection(bouquetChannels, currentStreamId, direction)
        if (target != null) {
            currentStreamId = target.streamId
            currentName = target.name
            currentIcon = target.icon
            useHls = true
            playbackError = null
            controlsVisible = true
            interaction++
        }
    }

    LaunchedEffect(playlist) {
        val current = playlist ?: return@LaunchedEffect
        catalog = app.container.liveRepository.cached(current.id)
    }

    val switchChannel: (LiveChannel) -> Unit = { target ->
        if (target.categoryId.isNotEmpty() && target.categoryId != currentCategoryId) {
            currentCategoryId = target.categoryId
        }
        currentStreamId = target.streamId
        currentName = target.name
        currentIcon = target.icon
        useHls = true
        playbackError = null
        controlsVisible = true
        interaction++
        showChannelPicker = false
    }

    LaunchedEffect(playlist, currentStreamId) {
        val current = playlist ?: return@LaunchedEffect
        app.container.playlistStore.addRecent(RecentRef(current.id, currentStreamId))
    }

    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(15_000)
            value = System.currentTimeMillis()
        }
    }

    LaunchedEffect(Unit) {
        delay(6000)
        showHint = false
    }

    LaunchedEffect(playlist, currentStreamId, useHls, loadNonce, localNetworkReady) {
        if (!localNetworkReady) return@LaunchedEffect
        val current = playlist ?: return@LaunchedEffect
        val url = XtreamUrls.streamUrl(current, currentStreamId, hls = useHls)
        playbackError = null
        isBuffering = true
        exo.setMediaItem(MediaItem.fromUri(url))
        exo.prepare()
        exo.playWhenReady = true
    }

    val onPlaybackError = rememberUpdatedState<(PlaybackException) -> Unit> { _ ->
        if (useHls) {
            useHls = false
        } else {
            playbackError = "This channel couldn't be played. It may be offline or unsupported."
        }
    }

    val listener = remember {
        object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "Playback failed (${error.errorCodeName})", error)
                onPlaybackError.value(error)
            }
        }
    }

    DisposableEffect(exo, listener) {
        exo.addListener(listener)
        onDispose {
            exo.removeListener(listener)
            exo.release()
        }
    }

    DisposableEffect(lifecycleOwner, exo) {
        var resumeOnStart = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    resumeOnStart = exo.playWhenReady
                    exo.pause()
                }

                Lifecycle.Event.ON_START -> {
                    if (resumeOnStart) {
                        exo.play()
                        resumeOnStart = false
                    }
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(playlist, currentStreamId) {
        val current = playlist ?: return@LaunchedEffect
        epg = null
        while (true) {
            epg = try {
                app.container.epgRepository.currentProgram(current, currentStreamId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            delay(30_000)
        }
    }

    LaunchedEffect(controlsVisible, isPlaying, isBuffering, playbackError, interaction, showChannelPicker) {
        if (!showChannelPicker && controlsVisible && isPlaying && playbackError == null) {
            delay(4500)
            controlsVisible = false
        }
    }

    LaunchedEffect(playbackError) {
        if (playbackError != null) {
            controlsVisible = true
            interaction++
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    keepScreenOn = true
                    player = exo
                }
            },
            update = { view -> view.player = exo },
            modifier = Modifier.fillMaxSize(),
        )

        // Gesture surface: vertical swipes on the left half control brightness, vertical swipes on
        // the right half control volume, horizontal swipes zap to the previous/next channel.
        Box(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(Unit) {
                    val swipeThreshold = 64.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        val window = activity?.window
                        val isBrightness = down.position.x < size.width / 2f
                        val startX = down.position.x
                        val startY = down.position.y
                        val height = size.height.toFloat().coerceAtLeast(1f)
                        val startBrightness = if (window != null) readBrightness(window, context) else 0.5f
                        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume
                        var mode = SwipeMode.None

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                when (mode) {
                                    SwipeMode.None -> if (!change.isConsumed) {
                                        val onTap = toggleControls.value
                                        onTap()
                                    }

                                    SwipeMode.Horizontal -> {
                                        val dx = change.position.x - startX
                                        if (abs(dx) >= swipeThreshold) {
                                            val onZap = zapHandler.value
                                            onZap(if (dx < 0f) 1 else -1)
                                        }
                                    }

                                    SwipeMode.Vertical -> {
                                        hideFeedbackJob.value?.cancel()
                                        hideFeedbackJob.value = scope.launch {
                                            delay(650)
                                            feedback.value = null
                                        }
                                    }
                                }
                                break
                            }
                            val dx = change.position.x - startX
                            val dy = change.position.y - startY
                            if (mode == SwipeMode.None) {
                                if (abs(dx) > viewConfiguration.touchSlop || abs(dy) > viewConfiguration.touchSlop) {
                                    mode = if (abs(dx) > abs(dy)) SwipeMode.Horizontal else SwipeMode.Vertical
                                    if (mode == SwipeMode.Vertical) hideFeedbackJob.value?.cancel()
                                }
                            }
                            when (mode) {
                                SwipeMode.Horizontal -> change.consume()

                                SwipeMode.Vertical -> {
                                    val delta = -dy / (height * 0.65f)
                                    val base = if (isBrightness) startBrightness else startVolume
                                    val value = (base + delta).coerceIn(0f, 1f)
                                    if (isBrightness) {
                                        val brightness = value.coerceAtLeast(0.01f)
                                        window?.let { w ->
                                            val attributes = w.attributes
                                            attributes.screenBrightness = brightness
                                            w.attributes = attributes
                                        }
                                    } else {
                                        val target = (value * maxVolume).roundToInt().coerceIn(0, maxVolume)
                                        try {
                                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                                        } catch (_: Exception) {
                                            // Volume can be restricted by the system (e.g. Do Not Disturb).
                                        }
                                    }
                                    feedback.value = SwipeFeedback(
                                        isBrightness = isBrightness,
                                        value = if (isBrightness) value.coerceAtLeast(0.01f) else value,
                                    )
                                    change.consume()
                                }

                                SwipeMode.None -> Unit
                            }
                        }
                    }
                },
        )

        SwipeFeedbackOverlay(
            feedback = feedback.value,
            modifier = Modifier.align(Alignment.Center),
        )

        val error = playbackError
        if (error != null) {
            PlaybackErrorCard(
                message = error,
                onRetry = {
                    playbackError = null
                    useHls = true
                    loadNonce++
                },
                onBack = onBack,
                modifier = Modifier.align(Alignment.Center),
            )
        } else if (isBuffering) {
            LoadingIndicator(
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(64.dp),
            )
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            PlayerControls(
                channelName = currentName,
                channelIcon = currentIcon,
                epg = epg,
                now = now,
                isPlaying = isPlaying,
                showPlayPause = error == null && !isBuffering,
                atBottom = isPortrait,
                onBack = onBack,
                onOpenChannels = {
                    controlsVisible = true
                    interaction++
                    showChannelPicker = true
                },
                onTogglePlay = {
                    if (exo.isPlaying) exo.pause() else exo.play()
                    interaction++
                },
            )
        }

        AnimatedVisibility(
            visible = showHint,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(if (isPortrait) Alignment.TopCenter else Alignment.BottomCenter)
                .padding(
                    top = if (isPortrait) 28.dp else 0.dp,
                    bottom = if (isPortrait) 0.dp else 28.dp,
                ),
        ) {
            HintPill()
        }
    }

    if (showChannelPicker) {
        ChannelPickerSheet(
            categories = catalog?.categories.orEmpty(),
            initialCategoryId = currentCategoryId,
            currentStreamId = currentStreamId,
            onDismiss = { showChannelPicker = false },
            onSelectChannel = switchChannel,
        )
    }
}

@Composable
private fun PlayerControls(
    channelName: String,
    channelIcon: String?,
    epg: EpgProgram?,
    now: Long,
    isPlaying: Boolean,
    showPlayPause: Boolean,
    atBottom: Boolean,
    onBack: () -> Unit,
    onOpenChannels: () -> Unit,
    onTogglePlay: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        val gradient = if (atBottom) {
            Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)))
        } else {
            Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent))
        }
        Column(
            modifier = Modifier
                .align(if (atBottom) Alignment.BottomCenter else Alignment.TopCenter)
                .fillMaxWidth()
                .background(gradient)
                .padding(
                    start = 8.dp,
                    end = 12.dp,
                    top = if (atBottom) 28.dp else 8.dp,
                    bottom = if (atBottom) 8.dp else 28.dp,
                ),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White,
                    )
                }
                ChannelIcon(
                    iconUrl = channelIcon,
                    modifier = Modifier.size(40.dp),
                    shape = MaterialTheme.shapes.small,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = channelName,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (epg != null) {
                        Text(
                            text = "${epg.title} · ${epg.timeRangeLabel()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = onOpenChannels) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                        contentDescription = "Browse channels",
                        tint = Color.White,
                    )
                }
                Spacer(Modifier.width(4.dp))
                LiveBadge()
            }
            if (epg != null) {
                LinearWavyProgressIndicator(
                    progress = { epg.progressAt(now) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 52.dp, end = 8.dp, top = 6.dp)
                        .height(14.dp),
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.28f),
                )
            }
        }

        if (showPlayPause) {
            Surface(
                onClick = onTogglePlay,
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.45f),
                contentColor = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(72.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SwipeFeedbackOverlay(
    feedback: SwipeFeedback?,
    modifier: Modifier = Modifier,
) {
    var lastFeedback by remember { mutableStateOf<SwipeFeedback?>(null) }
    LaunchedEffect(feedback) {
        if (feedback != null) lastFeedback = feedback
    }
    AnimatedVisibility(
        visible = feedback != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        val current = lastFeedback ?: return@AnimatedVisibility
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = Color.Black.copy(alpha = 0.72f),
            contentColor = Color.White,
        ) {
            Column(
                modifier = Modifier
                    .width(190.dp)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = if (current.isBrightness) Icons.Rounded.BrightnessHigh else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                )
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { current.value.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp),
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.25f),
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${(current.value.coerceIn(0f, 1f) * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun LiveBadge() {
    Surface(
        shape = CircleShape,
        color = Color(0xFFD32F2F),
        contentColor = Color.White,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).background(Color.White, CircleShape))
            Spacer(Modifier.width(5.dp))
            Text(
                text = "LIVE",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun HintPill() {
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.55f),
        contentColor = Color.White.copy(alpha = 0.9f),
    ) {
        Text(
            text = "Swipe left/right to change channel\nSwipe up/down: left = brightness, right = volume",
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun PlaybackErrorCard(
    message: String,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = Color.Black.copy(alpha = 0.78f),
        contentColor = Color.White,
        modifier = modifier.padding(24.dp),
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                modifier = Modifier.size(36.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Can't play this channel",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.78f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = onBack) {
                    Text("Back", color = Color.White)
                }
                Button(onClick = onRetry, shape = CircleShape) {
                    Text("Retry")
                }
            }
        }
    }
}

private fun readBrightness(window: Window, context: Context): Float {
    val current = window.attributes.screenBrightness
    if (current >= 0f) return current.coerceIn(0f, 1f)
    val system = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
    }.getOrDefault(128)
    return (system / 255f).coerceIn(0.01f, 1f)
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
