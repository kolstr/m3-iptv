package com.kolstr.m3iptv.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kolstr.m3iptv.M3IptvApp
import com.kolstr.m3iptv.data.CatalogIndex
import com.kolstr.m3iptv.data.EpgProgram
import com.kolstr.m3iptv.data.LiveCatalog
import com.kolstr.m3iptv.data.LiveChannel
import com.kolstr.m3iptv.data.Playlist
import com.kolstr.m3iptv.data.SearchResult
import com.kolstr.m3iptv.data.XtreamUrls
import com.kolstr.m3iptv.data.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.UUID

sealed interface Screen {
    data object Home : Screen
    data object Recent : Screen
    data class Bouquet(val categoryId: String) : Screen
    data object Search : Screen
}

sealed interface CatalogState {
    data object NoPlaylist : CatalogState
    data object Loading : CatalogState
    data class Ready(val catalog: LiveCatalog, val refreshing: Boolean = false) : CatalogState
    data class Error(val message: String) : CatalogState
}

sealed interface EpgUi {
    data object Loading : EpgUi
    data class Loaded(val program: EpgProgram?, val loadedAt: Long) : EpgUi
}

class LiveViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as M3IptvApp).container
    private val store = container.playlistStore
    private val liveRepository = container.liveRepository
    private val epgRepository = container.epgRepository
    private val api = container.xtreamApi
    private val clock: () -> Long = System::currentTimeMillis

    val playlists: StateFlow<List<Playlist>> = store.playlists
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val activePlaylistFlow: Flow<Playlist?> = combine(
        store.playlists,
        store.activePlaylistId,
    ) { list, activeId ->
        list.firstOrNull { it.id == activeId } ?: list.firstOrNull()
    }.distinctUntilChanged()

    val activePlaylist: StateFlow<Playlist?> = activePlaylistFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _catalogState = MutableStateFlow<CatalogState>(CatalogState.Loading)
    val catalogState: StateFlow<CatalogState> = _catalogState.asStateFlow()

    val index: StateFlow<CatalogIndex?> = _catalogState
        .map { (it as? CatalogState.Ready)?.catalog }
        .distinctUntilChanged()
        .map { catalog -> catalog?.let(::CatalogIndex) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _screen = MutableStateFlow<Screen>(Screen.Home)
    val screen: StateFlow<Screen> = _screen.asStateFlow()
    private var screenBeforeSearch: Screen = Screen.Home

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    val searchResults: StateFlow<SearchResult> = combine(_query, index) { query, catalogIndex ->
        if (query.isBlank() || catalogIndex == null) SearchResult() else catalogIndex.search(query, SEARCH_LIMIT)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchResult())

    val recents: StateFlow<List<LiveChannel>> = combine(store.recents, activePlaylistFlow, index) { refs, playlist, catalogIndex ->
        if (playlist == null || catalogIndex == null) {
            emptyList()
        } else {
            refs.asSequence()
                .filter { it.playlistId == playlist.id }
                .mapNotNull { catalogIndex.byStreamId[it.streamId] }
                .toList()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _epg = MutableStateFlow<Map<Int, EpgUi>>(emptyMap())
    val epg: StateFlow<Map<Int, EpgUi>> = _epg.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    private val refreshMutex = Mutex()
    private val epgSemaphore = Semaphore(EPG_CONCURRENCY)
    private val epgFetching = HashSet<Int>()
    private var lastVisibleIds: Set<Int> = emptySet()
    private var epgGeneration = 0

    init {
        viewModelScope.launch {
            activePlaylistFlow.collectLatest { playlist ->
                _screen.value = Screen.Home
                _query.value = ""
                clearEpg()
                if (playlist == null) {
                    _catalogState.value = CatalogState.NoPlaylist
                } else {
                    loadPlaylist(playlist)
                }
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(EPG_TICK_MS)
                if (lastVisibleIds.isNotEmpty()) {
                    requestEpg(lastVisibleIds.toList())
                }
            }
        }
    }

    private suspend fun loadPlaylist(playlist: Playlist) {
        val cached = liveRepository.cached(playlist.id)
        if (cached != null) {
            _catalogState.value = CatalogState.Ready(cached)
            if (clock() - cached.fetchedAt > STALE_AFTER_MS) {
                refreshCatalog(playlist, announceError = false)
            }
        } else {
            _catalogState.value = CatalogState.Loading
            refreshCatalog(playlist, announceError = false)
        }
    }

    private suspend fun refreshCatalog(playlist: Playlist, announceError: Boolean) {
        refreshMutex.withLock {
            if (activePlaylist.value?.id != playlist.id) return
            val before = _catalogState.value
            if (before is CatalogState.Ready) {
                _catalogState.value = before.copy(refreshing = true)
            }
            try {
                val catalog = liveRepository.fetch(playlist)
                try {
                    liveRepository.save(playlist.id, catalog)
                } catch (_: Exception) {
                    // A cache write failure must not discard the freshly loaded catalogue.
                }
                if (activePlaylist.value?.id == playlist.id) {
                    _catalogState.value = CatalogState.Ready(catalog)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (activePlaylist.value?.id != playlist.id) return
                val message = e.userMessage()
                when (val current = _catalogState.value) {
                    is CatalogState.Ready -> {
                        _catalogState.value = current.copy(refreshing = false)
                        if (announceError) sendMessage("Couldn't refresh: $message")
                    }
                    CatalogState.Loading -> _catalogState.value = CatalogState.Error(message)
                    else -> if (announceError) sendMessage("Couldn't refresh: $message")
                }
            }
        }
    }

    fun refresh() {
        val playlist = activePlaylist.value ?: return
        viewModelScope.launch {
            if (_catalogState.value is CatalogState.Error) {
                _catalogState.value = CatalogState.Loading
            }
            refreshCatalog(playlist, announceError = true)
        }
    }

    fun selectPlaylist(id: String) {
        viewModelScope.launch { store.setActivePlaylist(id) }
    }

    suspend fun savePlaylist(
        editingId: String?,
        rawName: String,
        rawServerUrl: String,
        rawUsername: String,
        rawPassword: String,
    ): Result<Playlist> = withContext(Dispatchers.IO) {
        try {
            val serverUrl = XtreamUrls.normalizeServerUrl(rawServerUrl)
            if (serverUrl.isEmpty()) {
                throw IllegalArgumentException("Server URL is required")
            }
            if (!XtreamUrls.isValidServerUrl(serverUrl)) {
                throw IllegalArgumentException("Enter a valid server URL, e.g. http://example.com:8080")
            }
            val username = rawUsername.trim()
            if (username.isEmpty()) {
                throw IllegalArgumentException("Username is required")
            }
            if (rawPassword.isEmpty()) {
                throw IllegalArgumentException("Password is required")
            }

            api.verifyCredentials(serverUrl, username, rawPassword)

            val existing = editingId?.let { store.getPlaylist(it) }
            val playlist = Playlist(
                id = editingId ?: UUID.randomUUID().toString(),
                name = rawName.trim().ifEmpty { XtreamUrls.derivePlaylistName(serverUrl) },
                serverUrl = serverUrl,
                username = username,
                password = rawPassword,
            )
            val credentialsChanged = existing == null ||
                existing.serverUrl != playlist.serverUrl ||
                existing.username != playlist.username ||
                existing.password != playlist.password
            if (credentialsChanged) {
                liveRepository.deleteCache(playlist.id)
            }
            store.savePlaylist(playlist, activate = true)
            Result.success(playlist)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun deletePlaylist(playlist: Playlist) {
        viewModelScope.launch {
            store.deletePlaylist(playlist.id)
            liveRepository.deleteCache(playlist.id)
            sendMessage("Deleted ${playlist.name}")
        }
    }

    fun openBouquet(categoryId: String) {
        _screen.value = Screen.Bouquet(categoryId)
    }

    fun openRecent() {
        _screen.value = Screen.Recent
    }

    fun openSearch() {
        screenBeforeSearch = _screen.value
        _query.value = ""
        _screen.value = Screen.Search
    }

    fun closeSearch() {
        _query.value = ""
        _screen.value = screenBeforeSearch.takeUnless { it is Screen.Search } ?: Screen.Home
    }

    fun back() {
        when (_screen.value) {
            Screen.Home -> Unit
            Screen.Search -> closeSearch()
            Screen.Recent, is Screen.Bouquet -> _screen.value = Screen.Home
        }
    }

    fun onQueryChange(value: String) {
        _query.value = value
    }

    fun onVisibleChannels(ids: List<Int>) {
        lastVisibleIds = ids.toSet()
        requestEpg(ids)
    }

    private fun requestEpg(ids: List<Int>) {
        val playlist = activePlaylist.value ?: return
        val now = clock()
        val generation = epgGeneration
        for (id in ids) {
            val state = _epg.value[id]
            val needsFetch = when (state) {
                null -> true
                EpgUi.Loading -> false
                is EpgUi.Loaded -> when {
                    state.program != null -> state.program.stopMillis <= now
                    else -> now - state.loadedAt >= EPG_EMPTY_RETRY_MS
                }
            }
            if (!needsFetch || !epgFetching.add(id)) continue
            _epg.update { it + (id to EpgUi.Loading) }
            viewModelScope.launch {
                var program: EpgProgram? = null
                try {
                    program = epgSemaphore.withPermit { epgRepository.currentProgram(playlist, id) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Leave the programme empty; the next tick retries.
                } finally {
                    if (generation == epgGeneration) {
                        epgFetching.remove(id)
                    }
                }
                if (generation == epgGeneration) {
                    _epg.update { it + (id to EpgUi.Loaded(program, clock())) }
                }
            }
        }
    }

    private fun clearEpg() {
        epgGeneration++
        epgFetching.clear()
        lastVisibleIds = emptySet()
        _epg.value = emptyMap()
    }

    private fun sendMessage(message: String) {
        viewModelScope.launch { _messages.send(message) }
    }

    private companion object {
        const val SEARCH_LIMIT = 200
        const val STALE_AFTER_MS = 12L * 60 * 60 * 1000
        const val EPG_CONCURRENCY = 6
        const val EPG_TICK_MS = 30_000L
        const val EPG_EMPTY_RETRY_MS = 60_000L
    }
}
