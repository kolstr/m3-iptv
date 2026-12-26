package com.kolstr.m3iptv.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException

private val Context.iptvDataStore: DataStore<Preferences> by preferencesDataStore(name = "iptv")

/**
 * Persists the user's playlists, the active playlist and the recently watched channels.
 * Backed up by Android Auto Backup via res/xml/backup_rules.xml and data_extraction_rules.xml.
 */
class PlaylistStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val playlists = stringPreferencesKey("playlists")
        val activePlaylistId = stringPreferencesKey("active_playlist_id")
        val recentChannels = stringPreferencesKey("recent_channels")
    }

    private val safeData: Flow<Preferences> = context.iptvDataStore.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    val playlists: Flow<List<Playlist>> = safeData.map { decodePlaylists(it[Keys.playlists]) }
    val activePlaylistId: Flow<String?> = safeData.map { it[Keys.activePlaylistId] }
    val recents: Flow<List<RecentRef>> = safeData.map { decodeRecents(it[Keys.recentChannels]) }

    suspend fun getPlaylist(id: String): Playlist? = playlists.first().firstOrNull { it.id == id }

    suspend fun savePlaylist(playlist: Playlist, activate: Boolean = true) {
        context.iptvDataStore.edit { prefs ->
            val merged = decodePlaylists(prefs[Keys.playlists]).toMutableList()
            val index = merged.indexOfFirst { it.id == playlist.id }
            if (index >= 0) merged[index] = playlist else merged.add(playlist)
            prefs[Keys.playlists] = json.encodeToString(merged.toList())
            val active = prefs[Keys.activePlaylistId]
            if (activate || active == null || merged.none { it.id == active }) {
                prefs[Keys.activePlaylistId] = playlist.id
            }
        }
    }

    suspend fun deletePlaylist(id: String) {
        context.iptvDataStore.edit { prefs ->
            val remaining = decodePlaylists(prefs[Keys.playlists]).filterNot { it.id == id }
            prefs[Keys.playlists] = json.encodeToString(remaining)
            val active = prefs[Keys.activePlaylistId]
            if (active == null || remaining.none { it.id == active }) {
                val next = remaining.firstOrNull()?.id
                if (next != null) prefs[Keys.activePlaylistId] = next else prefs.remove(Keys.activePlaylistId)
            }
            val recents = decodeRecents(prefs[Keys.recentChannels]).filterNot { it.playlistId == id }
            prefs[Keys.recentChannels] = json.encodeToString(recents)
        }
    }

    suspend fun setActivePlaylist(id: String) {
        context.iptvDataStore.edit { prefs ->
            if (decodePlaylists(prefs[Keys.playlists]).any { it.id == id }) {
                prefs[Keys.activePlaylistId] = id
            }
        }
    }

    suspend fun addRecent(ref: RecentRef) {
        context.iptvDataStore.edit { prefs ->
            val updated = addRecentEntry(decodeRecents(prefs[Keys.recentChannels]), ref)
            prefs[Keys.recentChannels] = json.encodeToString(updated)
        }
    }

    private fun decodePlaylists(raw: String?): List<Playlist> =
        raw?.let { runCatching { json.decodeFromString<List<Playlist>>(it) }.getOrNull() }.orEmpty()

    private fun decodeRecents(raw: String?): List<RecentRef> =
        raw?.let { runCatching { json.decodeFromString<List<RecentRef>>(it) }.getOrNull() }.orEmpty()
}
