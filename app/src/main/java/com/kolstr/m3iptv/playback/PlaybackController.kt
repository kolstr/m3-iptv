@file:androidx.annotation.OptIn(UnstableApi::class)

package com.kolstr.m3iptv.playback

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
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
import com.kolstr.m3iptv.data.CatalogIndex
import com.kolstr.m3iptv.data.EpgProgram
import com.kolstr.m3iptv.data.EpgRepository
import com.kolstr.m3iptv.data.LiveChannel
import com.kolstr.m3iptv.data.LiveRepository
import com.kolstr.m3iptv.data.Playlist
import com.kolstr.m3iptv.data.PlaylistStore
import com.kolstr.m3iptv.data.RecentRef
import com.kolstr.m3iptv.data.XtreamUrls
import com.kolstr.m3iptv.data.channelInDirection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlaybackState(
    val playlist: Playlist? = null,
    val channel: LiveChannel? = null,
    val epg: EpgProgram? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val error: String? = null,
) {
    val isActive: Boolean get() = channel != null
}

private const val TAG = "PlaybackController"

private const val STREAM_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/120.0.0.0 Safari/537.36"

/**
 * Owns the single ExoPlayer used by the app and the currently tuned channel. Playback is kept
 * across orientation changes and shared between the embedded portrait player and the fullscreen
 * landscape player.
 */
class PlaybackController(
    context: Context,
    private val playlistStore: PlaylistStore,
    private val liveRepository: LiveRepository,
    private val epgRepository: EpgRepository,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    val player: ExoPlayer = createPlayer()

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var bouquetChannels: List<LiveChannel> = emptyList()
    private var epgJob: Job? = null
    private var useHls = true
    private var resumeOnForeground = false

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                _state.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "Playback failed (${error.errorCodeName})", error)
                val channel = _state.value.channel ?: return
                if (useHls) {
                    mainHandler.post {
                        val current = _state.value.channel
                        if (current != null && current.streamId == channel.streamId && useHls) {
                            prepare(current, hls = false)
                        }
                    }
                } else {
                    _state.update {
                        it.copy(
                            error = "This channel couldn't be played. It may be offline or unsupported.",
                            isBuffering = false,
                        )
                    }
                }
            }
        })
    }

    fun play(playlist: Playlist, channel: LiveChannel) {
        epgJob?.cancel()
        bouquetChannels = emptyList()
        _state.value = PlaybackState(
            playlist = playlist,
            channel = channel,
            isBuffering = true,
        )
        scope.launch { playlistStore.addRecent(RecentRef(playlist.id, channel.streamId)) }
        scope.launch {
            val catalog = liveRepository.cached(playlist.id)
            val channels = catalog
                ?.let { CatalogIndex(it).category(channel.categoryId) }
                ?.channels
                .orEmpty()
            if (_state.value.channel?.streamId == channel.streamId) {
                bouquetChannels = channels
            }
        }
        startEpg(playlist, channel.streamId)
        prepare(channel, hls = true)
    }

    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun retry() {
        val channel = _state.value.channel ?: return
        prepare(channel, hls = true)
    }

    fun zap(direction: Int) {
        val current = _state.value.channel ?: return
        val target = channelInDirection(bouquetChannels, current.streamId, direction) ?: return
        val playlist = _state.value.playlist ?: return
        epgJob?.cancel()
        _state.update { it.copy(channel = target, epg = null, error = null, isBuffering = true) }
        scope.launch { playlistStore.addRecent(RecentRef(playlist.id, target.streamId)) }
        startEpg(playlist, target.streamId)
        prepare(target, hls = true)
    }

    fun stop() {
        epgJob?.cancel()
        epgJob = null
        bouquetChannels = emptyList()
        useHls = true
        player.stop()
        player.clearMediaItems()
        _state.value = PlaybackState()
    }

    fun onAppBackground() {
        resumeOnForeground = player.playWhenReady
        player.pause()
    }

    fun onAppForeground() {
        if (resumeOnForeground) {
            resumeOnForeground = false
            player.play()
        }
    }

    private fun prepare(channel: LiveChannel, hls: Boolean) {
        val playlist = _state.value.playlist ?: return
        useHls = hls
        _state.update { it.copy(error = null, isBuffering = true) }
        val url = XtreamUrls.streamUrl(playlist, channel.streamId, hls = hls)
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.playWhenReady = true
    }

    private fun startEpg(playlist: Playlist, streamId: Int) {
        epgJob?.cancel()
        _state.update { it.copy(epg = null) }
        epgJob = scope.launch {
            while (isActive) {
                val program = try {
                    epgRepository.currentProgram(playlist, streamId)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                _state.update { state ->
                    if (state.channel?.streamId == streamId) state.copy(epg = program) else state
                }
                delay(30_000)
            }
        }
    }

    private fun createPlayer(): ExoPlayer {
        // Stream URLs on many Xtream panels redirect to a CDN and the HLS playlist contains
        // relative segment paths. The manual redirect handling in DefaultHttpDataSource tracks the
        // final URL, so relative segments are resolved against the CDN host instead of the
        // original server.
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent(STREAM_USER_AGENT)
        // IPTV streams commonly carry MP2 or AC3 audio, which Android's platform decoders often
        // don't support. The bundled Media3 FFmpeg audio extension decodes those formats.
        val renderersFactory = DefaultRenderersFactory(appContext)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        return ExoPlayer.Builder(appContext)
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
}
