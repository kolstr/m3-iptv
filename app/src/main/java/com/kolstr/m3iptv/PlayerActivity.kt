package com.kolstr.m3iptv

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.kolstr.m3iptv.data.LiveChannel
import com.kolstr.m3iptv.ui.PlayerScreen
import com.kolstr.m3iptv.ui.theme.M3IptvTheme

class PlayerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val playlistId = intent.getStringExtra(EXTRA_PLAYLIST_ID)
        val streamId = intent.getIntExtra(EXTRA_STREAM_ID, -1)
        if (playlistId == null || streamId < 0) {
            finish()
            return
        }
        val channelName = intent.getStringExtra(EXTRA_CHANNEL_NAME).orEmpty()
        val channelIcon = intent.getStringExtra(EXTRA_CHANNEL_ICON)
        val categoryId = intent.getStringExtra(EXTRA_CATEGORY_ID).orEmpty()

        setContent {
            M3IptvTheme(darkTheme = true) {
                PlayerScreen(
                    playlistId = playlistId,
                    streamId = streamId,
                    channelName = channelName,
                    channelIcon = channelIcon,
                    categoryId = categoryId,
                    onBack = { finish() },
                )
            }
        }
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    companion object {
        private const val EXTRA_PLAYLIST_ID = "playlist_id"
        private const val EXTRA_STREAM_ID = "stream_id"
        private const val EXTRA_CHANNEL_NAME = "channel_name"
        private const val EXTRA_CHANNEL_ICON = "channel_icon"
        private const val EXTRA_CATEGORY_ID = "category_id"

        fun intent(context: Context, playlistId: String, channel: LiveChannel): Intent =
            Intent(context, PlayerActivity::class.java)
                .putExtra(EXTRA_PLAYLIST_ID, playlistId)
                .putExtra(EXTRA_STREAM_ID, channel.streamId)
                .putExtra(EXTRA_CHANNEL_NAME, channel.name)
                .putExtra(EXTRA_CHANNEL_ICON, channel.icon)
                .putExtra(EXTRA_CATEGORY_ID, channel.categoryId)
    }
}
