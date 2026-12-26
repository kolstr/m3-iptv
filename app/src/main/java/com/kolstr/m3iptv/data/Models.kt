package com.kolstr.m3iptv.data

import kotlinx.serialization.Serializable

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val serverUrl: String,
    val username: String,
    val password: String,
)

@Serializable
data class RecentRef(
    val playlistId: String,
    val streamId: Int,
)

@Serializable
data class LiveChannel(
    val streamId: Int,
    val name: String,
    val icon: String? = null,
    val epgChannelId: String? = null,
    val categoryId: String = "",
)

@Serializable
data class LiveCategory(
    val id: String,
    val name: String,
    val channels: List<LiveChannel>,
)

@Serializable
data class LiveCatalog(
    val categories: List<LiveCategory>,
    val fetchedAt: Long,
) {
    val channelCount: Int
        get() = categories.sumOf { it.channels.size }
}

data class EpgProgram(
    val title: String,
    val description: String?,
    val startMillis: Long,
    val stopMillis: Long,
) {
    fun isLiveAt(nowMillis: Long): Boolean = nowMillis >= startMillis && nowMillis < stopMillis

    fun progressAt(nowMillis: Long): Float {
        val span = stopMillis - startMillis
        if (span <= 0L) return 0f
        return ((nowMillis - startMillis).toFloat() / span).coerceIn(0f, 1f)
    }
}

data class EpgListing(
    val program: EpgProgram,
    val nowPlaying: Boolean,
)
