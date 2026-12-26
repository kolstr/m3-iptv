package com.kolstr.m3iptv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class LiveRepository(
    context: Context,
    private val api: XtreamApi,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val directory = File(context.filesDir, "catalog")

    private fun cacheFile(playlistId: String) = File(directory, "$playlistId.json")

    suspend fun cached(playlistId: String): LiveCatalog? = withContext(Dispatchers.IO) {
        runCatching {
            val file = cacheFile(playlistId)
            if (!file.exists()) return@runCatching null
            json.decodeFromString<LiveCatalog>(file.readText())
        }.getOrNull()
    }

    suspend fun fetch(playlist: Playlist): LiveCatalog = withContext(Dispatchers.IO) {
        val categories = api.fetchLiveCategories(playlist)
        val streams = api.fetchLiveStreams(playlist)
        if (streams.isEmpty()) {
            throw XtreamException("No live channels found for this playlist", XtreamException.Kind.Parsing)
        }
        buildCatalog(categories, streams, clock())
    }

    suspend fun save(playlistId: String, catalog: LiveCatalog) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val target = cacheFile(playlistId)
        val temp = File(directory, "$playlistId.json.tmp")
        temp.writeText(json.encodeToString(catalog))
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }

    suspend fun deleteCache(playlistId: String) = withContext(Dispatchers.IO) {
        cacheFile(playlistId).delete()
    }
}
