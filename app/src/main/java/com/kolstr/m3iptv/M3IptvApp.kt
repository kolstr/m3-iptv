package com.kolstr.m3iptv

import android.app.Application
import com.kolstr.m3iptv.data.EpgRepository
import com.kolstr.m3iptv.data.LiveRepository
import com.kolstr.m3iptv.data.PlaylistStore
import com.kolstr.m3iptv.data.XtreamApi
import com.kolstr.m3iptv.playback.PlaybackController
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class M3IptvApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}

class AppContainer(context: Application) {
    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    val xtreamApi = XtreamApi(okHttpClient)
    val playlistStore = PlaylistStore(context)
    val liveRepository = LiveRepository(context, xtreamApi, json)
    val epgRepository = EpgRepository(xtreamApi)
    val playbackController = PlaybackController(context, playlistStore, liveRepository, epgRepository)
}
