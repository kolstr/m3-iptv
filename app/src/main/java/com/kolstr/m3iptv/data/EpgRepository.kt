package com.kolstr.m3iptv.data

import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap

class EpgRepository(
    private val api: XtreamApi,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private data class Key(val playlistId: String, val streamId: Int)
    private data class Entry(val program: EpgProgram?, val expiresAt: Long)

    private val cache = ConcurrentHashMap<Key, Entry>()

    fun cached(playlistId: String, streamId: Int): EpgProgram? {
        val entry = cache[Key(playlistId, streamId)] ?: return null
        return if (clock() < entry.expiresAt) entry.program else null
    }

    suspend fun currentProgram(playlist: Playlist, streamId: Int, force: Boolean = false): EpgProgram? {
        val key = Key(playlist.id, streamId)
        if (!force) {
            cache[key]?.let { if (clock() < it.expiresAt) return it.program }
        }
        val now = clock()
        val listings = try {
            api.fetchShortEpg(playlist, streamId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            cache[key] = Entry(null, now + ERROR_TTL_MS)
            return null
        }
        val program = selectCurrentProgram(listings, now)
        val expiresAt = program?.stopMillis?.takeIf { it > now } ?: (now + EMPTY_TTL_MS)
        cache[key] = Entry(program, expiresAt)
        return program
    }

    private companion object {
        const val EMPTY_TTL_MS = 60_000L
        const val ERROR_TTL_MS = 30_000L
    }
}
