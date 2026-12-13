package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CuratedCatalog
import com.example.data.MusicRepository
import com.example.data.Playlist
import com.example.data.RepeatMode
import com.example.data.SearchFilter
import com.example.data.SettingsStore
import com.example.data.Track
import com.example.data.YouTubeLookupResult
import com.example.player.AudioPlayerEngine
import com.example.player.YouTubeBridgeController
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LongplayUiState(
    val curatedTracks: List<Track> = CuratedCatalog.tracks,
    val playlists: List<Playlist> = CuratedCatalog.playlists,
    val trendingTracks: List<Track> = emptyList(),
    val isTrendingLoading: Boolean = true,
    val trendingError: String? = null,
    val searchQuery: String = "",
    val searchFilter: SearchFilter = SearchFilter.ALL,
    val searchResults: List<Track> = emptyList(),
    val isSearching: Boolean = false,
    val searchError: String? = null,
    val searchWarning: String? = null,
    val queue: List<Track> = CuratedCatalog.tracks,
    val queueIndex: Int = 0,
    val queueSourceLabel: String = "Longplay Picks",
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = CuratedCatalog.tracks.firstOrNull()?.durationSec?.times(1000L) ?: 0L,
    val volume: Float = 0.85f,
    val isMuted: Boolean = false,
    val isShuffle: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val playbackError: String? = null,
    val likedTrackIds: Set<String> = emptySet(),
    val likedTracks: List<Track> = emptyList(),
    val youtubeApiKey: String = "",
    val cachedYouTubeCount: Int = 0,
    val activeYouTubeVideoId: String? = null,
    val isLookingUpYouTube: Boolean = false,
    val youtubeStatusMessage: String? = null,
    val isYouTubeError: Boolean = false,
    val isNowPlayingExpanded: Boolean = false,
    val isQueueSheetOpen: Boolean = false,
    val userNotice: String? = null
) {
    val currentTrack: Track?
        get() = queue.getOrNull(queueIndex)

    val effectiveVolume: Float
        get() = if (isMuted) 0f else volume

    val isUsingYouTube: Boolean
        get() = activeYouTubeVideoId != null

    val filteredSearchResults: List<Track>
        get() = when (searchFilter) {
            SearchFilter.ALL -> searchResults
            SearchFilter.FULL_TRACKS -> searchResults.filter { !it.isPreview }
            SearchFilter.PREVIEWS -> searchResults.filter { it.isPreview }
        }
}

class LongplayViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsStore = SettingsStore(application.applicationContext)
    private val repository = MusicRepository(settingsStore)

    private val _uiState = MutableStateFlow(LongplayUiState())
    val uiState: StateFlow<LongplayUiState> = _uiState.asStateFlow()

    val youtubeController = YouTubeBridgeController()

    private val audioEngine = AudioPlayerEngine(
        context = application.applicationContext,
        onTrackEnded = { handleTrackEnded() }
    )

    // Registry of seen tracks so Liked Songs resolves tracks from trending & search as well as curated picks
    private val knownTracksById = LinkedHashMap<String, Track>().apply {
        CuratedCatalog.tracks.forEach { put(it.id, it) }
    }

    // Shuffle permutation state so shuffle never repeats current track and Previous walks back properly
    private var shuffleOrder: List<Int> = emptyList()
    private var shuffleCursor: Int = 0

    private var trendingJob: Job? = null
    private var searchJob: Job? = null
    private var youtubeLookupJob: Job? = null
    private var lastLoadedTrackKey: String? = null

    init {
        configureYouTubeCallbacks()
        observeSettings()
        observeAudioEngine()
        loadTrending(forceRefresh = false)
    }

    private fun configureYouTubeCallbacks() {
        youtubeController.onPlayingChanged = { playing ->
            if (_uiState.value.isUsingYouTube) {
                _uiState.update { it.copy(isPlaying = playing) }
            }
        }
        youtubeController.onBufferingChanged = { buffering ->
            if (_uiState.value.isUsingYouTube) {
                _uiState.update { it.copy(isBuffering = buffering) }
            }
        }
        youtubeController.onProgress = { posMs, durMs ->
            if (_uiState.value.isUsingYouTube) {
                _uiState.update {
                    it.copy(
                        positionMs = posMs,
                        durationMs = if (durMs > 0L) durMs else it.durationMs
                    )
                }
            }
        }
        youtubeController.onEnded = {
            if (_uiState.value.isUsingYouTube) {
                handleTrackEnded()
            }
        }
        youtubeController.onPlaybackError = {
            if (_uiState.value.isUsingYouTube) {
                fallbackFromYouTubeToPreview("YouTube restricted embedding for this track. Playing 30s preview.")
            }
        }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            settingsStore.youtubeApiKey.collectLatest { key ->
                val previousKey = _uiState.value.youtubeApiKey
                _uiState.update {
                    it.copy(
                        youtubeApiKey = key,
                        youtubeStatusMessage = null,
                        isYouTubeError = false
                    )
                }
                if (previousKey != key) {
                    repository.clearSessionCaches()
                    val current = _uiState.value.currentTrack
                    if (current != null && current.isPreview && _uiState.value.isPlaying) {
                        prepareAndPlayCurrentTrack(autoPlay = true, forceReload = true)
                    } else if (key.isEmpty() && _uiState.value.isUsingYouTube) {
                        fallbackFromYouTubeToPreview("YouTube key removed. Switched back to 30s preview.")
                    }
                }
            }
        }

        viewModelScope.launch {
            settingsStore.likedTrackIds.collectLatest { ids ->
                val resolved = ids.mapNotNull { knownTracksById[it] }
                _uiState.update { it.copy(likedTrackIds = ids, likedTracks = resolved) }
            }
        }

        viewModelScope.launch {
            settingsStore.cachedYouTubeCount.collectLatest { count ->
                _uiState.update { it.copy(cachedYouTubeCount = count) }
            }
        }
    }

    private fun observeAudioEngine() {
        viewModelScope.launch {
            audioEngine.snapshot.collectLatest { snap ->
                if (!_uiState.value.isUsingYouTube && !_uiState.value.isLookingUpYouTube) {
                    _uiState.update { state ->
                        state.copy(
                            isPlaying = snap.isPlaying,
                            isBuffering = snap.isBuffering,
                            positionMs = snap.positionMs,
                            durationMs = if (snap.durationMs > 0L) snap.durationMs else state.durationMs,
                            playbackError = snap.errorMessage
                        )
                    }
                }
            }
        }
    }

    fun loadTrending(forceRefresh: Boolean = false) {
        trendingJob?.cancel()
        trendingJob = viewModelScope.launch {
            _uiState.update { it.copy(isTrendingLoading = true, trendingError = null) }
            repository.fetchTrending(forceRefresh = forceRefresh)
                .onSuccess { tracks ->
                    registerTracks(tracks)
                    _uiState.update {
                        it.copy(
                            trendingTracks = tracks,
                            isTrendingLoading = false,
                            trendingError = if (tracks.isEmpty()) "No trending tracks returned right now." else null
                        )
                    }
                }
                .onFailure {
                    _uiState.update {
                        it.copy(
                            isTrendingLoading = false,
                            trendingError = "Couldn't reach Audius trending right now. Check connection and retry."
                        )
                    }
                }
        }
    }

    fun updateSearchQuery(newQuery: String) {
        _uiState.update { it.copy(searchQuery = newQuery) }
        searchJob?.cancel()

        val trimmed = newQuery.trim()
        if (trimmed.length < 2) {
            _uiState.update {
                it.copy(
                    searchResults = emptyList(),
                    isSearching = false,
                    searchError = null,
                    searchWarning = null
                )
            }
            return
        }

        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, searchError = null, searchWarning = null) }
            delay(350L)
            repository.searchMusic(trimmed)
                .onSuccess { response ->
                    registerTracks(response.tracks)
                    _uiState.update {
                        it.copy(
                            searchResults = response.tracks,
                            isSearching = false,
                            searchError = null,
                            searchWarning = response.partialWarning
                        )
                    }
                }
                .onFailure {
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            searchError = "Search couldn't complete. Check your internet connection and retry."
                        )
                    }
                }
        }
    }

    fun retrySearch() {
        updateSearchQuery(_uiState.value.searchQuery)
    }

    fun clearSearch() {
        updateSearchQuery("")
    }

    fun setSearchFilter(filter: SearchFilter) {
        _uiState.update { it.copy(searchFilter = filter) }
    }

    fun playFrom(
        list: List<Track>,
        startIndex: Int,
        sourceLabel: String,
        enableShuffle: Boolean = false
    ) {
        if (list.isEmpty()) return
        registerTracks(list)
        val safeIndex = startIndex.coerceIn(0, list.lastIndex)
        _uiState.update {
            it.copy(
                queue = list,
                queueIndex = safeIndex,
                queueSourceLabel = sourceLabel,
                isShuffle = enableShuffle || it.isShuffle,
                playbackError = null
            )
        }
        if (_uiState.value.isShuffle) {
            rebuildShuffleOrder(list.size, safeIndex)
        }
        prepareAndPlayCurrentTrack(autoPlay = true, forceReload = true)
    }

    fun playNextInQueue(track: Track) {
        registerTracks(listOf(track))
        val currentQueue = _uiState.value.queue.toMutableList()
        if (currentQueue.isEmpty()) {
            playFrom(listOf(track), 0, track.album)
            return
        }
        val insertIndex = (_uiState.value.queueIndex + 1).coerceAtMost(currentQueue.size)
        currentQueue.add(insertIndex, track)
        _uiState.update {
            it.copy(
                queue = currentQueue,
                userNotice = "Playing \"${track.title}\" next"
            )
        }
        if (_uiState.value.isShuffle) {
            rebuildShuffleOrder(currentQueue.size, _uiState.value.queueIndex)
        }
    }

    fun addToQueue(track: Track) {
        registerTracks(listOf(track))
        val currentQueue = _uiState.value.queue.toMutableList()
        if (currentQueue.isEmpty()) {
            playFrom(listOf(track), 0, track.album)
            return
        }
        currentQueue.add(track)
        _uiState.update {
            it.copy(
                queue = currentQueue,
                userNotice = "Added \"${track.title}\" to queue"
            )
        }
        if (_uiState.value.isShuffle) {
            rebuildShuffleOrder(currentQueue.size, _uiState.value.queueIndex)
        }
    }

    fun jumpToQueueIndex(targetIndex: Int) {
        val queue = _uiState.value.queue
        if (targetIndex !in queue.indices) return
        _uiState.update { it.copy(queueIndex = targetIndex, playbackError = null) }
        if (_uiState.value.isShuffle) {
            val foundCursor = shuffleOrder.indexOf(targetIndex)
            if (foundCursor >= 0) shuffleCursor = foundCursor
            else rebuildShuffleOrder(queue.size, targetIndex)
        }
        prepareAndPlayCurrentTrack(autoPlay = true, forceReload = true)
    }

    fun removeFromQueue(indexToRemove: Int) {
        val currentQueue = _uiState.value.queue.toMutableList()
        if (indexToRemove !in currentQueue.indices || currentQueue.size <= 1) return
        val activeIndex = _uiState.value.queueIndex
        currentQueue.removeAt(indexToRemove)

        val newIndex = when {
            indexToRemove < activeIndex -> activeIndex - 1
            indexToRemove == activeIndex -> activeIndex.coerceAtMost(currentQueue.lastIndex)
            else -> activeIndex
        }
        _uiState.update { it.copy(queue = currentQueue, queueIndex = newIndex) }
        if (_uiState.value.isShuffle) {
            rebuildShuffleOrder(currentQueue.size, newIndex)
        }
        if (indexToRemove == activeIndex) {
            prepareAndPlayCurrentTrack(autoPlay = _uiState.value.isPlaying, forceReload = true)
        }
    }

    fun togglePlayPause() {
        val state = _uiState.value
        val current = state.currentTrack ?: return
        if (state.isLookingUpYouTube) return

        val currentKey = "${current.id}:${state.activeYouTubeVideoId ?: "audio"}"
        if (lastLoadedTrackKey != currentKey) {
            prepareAndPlayCurrentTrack(autoPlay = true, forceReload = true)
            return
        }

        if (state.isUsingYouTube) {
            val nextPlaying = !state.isPlaying
            _uiState.update { it.copy(isPlaying = nextPlaying) }
            youtubeController.setPlaying(nextPlaying)
        } else {
            if (state.isPlaying) {
                audioEngine.pause()
            } else {
                audioEngine.play()
            }
        }
    }

    fun nextTrack() {
        val state = _uiState.value
        val queueSize = state.queue.size
        if (queueSize == 0) return

        val nextIdx = if (state.isShuffle && queueSize > 1) {
            if (shuffleOrder.size != queueSize) {
                rebuildShuffleOrder(queueSize, state.queueIndex)
            }
            if (shuffleCursor + 1 < shuffleOrder.size) {
                shuffleCursor++
                shuffleOrder[shuffleCursor]
            } else {
                rebuildShuffleOrder(queueSize, state.queueIndex)
                shuffleCursor = if (shuffleOrder.size > 1) 1 else 0
                shuffleOrder[shuffleCursor]
            }
        } else {
            (state.queueIndex + 1) % queueSize
        }

        _uiState.update { it.copy(queueIndex = nextIdx, playbackError = null) }
        prepareAndPlayCurrentTrack(autoPlay = true, forceReload = true)
    }

    fun previousTrack() {
        val state = _uiState.value
        val queueSize = state.queue.size
        if (queueSize == 0) return

        if (state.positionMs > 3000L) {
            seekTo(0L)
            return
        }

        val prevIdx = if (state.isShuffle && shuffleOrder.size == queueSize && shuffleCursor > 0) {
            shuffleCursor--
            shuffleOrder[shuffleCursor]
        } else {
            (state.queueIndex - 1 + queueSize) % queueSize
        }

        _uiState.update { it.copy(queueIndex = prevIdx, playbackError = null) }
        prepareAndPlayCurrentTrack(autoPlay = true, forceReload = true)
    }

    fun seekTo(positionMs: Long) {
        val state = _uiState.value
        val clamped = positionMs.coerceIn(0L, state.durationMs.coerceAtLeast(1L))
        _uiState.update { it.copy(positionMs = clamped) }
        if (state.isUsingYouTube) {
            youtubeController.seekToSeconds(clamped / 1000f)
        } else {
            audioEngine.seekTo(clamped)
        }
    }

    fun toggleShuffle() {
        val nextShuffle = !_uiState.value.isShuffle
        _uiState.update { it.copy(isShuffle = nextShuffle) }
        if (nextShuffle) {
            rebuildShuffleOrder(_uiState.value.queue.size, _uiState.value.queueIndex)
        }
    }

    fun cycleRepeatMode() {
        _uiState.update { it.copy(repeatMode = it.repeatMode.next()) }
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _uiState.update { it.copy(volume = clamped, isMuted = clamped == 0f) }
        audioEngine.setVolume(clamped)
        youtubeController.setVolume(clamped)
    }

    fun toggleMute() {
        val nextMuted = !_uiState.value.isMuted
        _uiState.update { it.copy(isMuted = nextMuted) }
        val effective = if (nextMuted) 0f else _uiState.value.volume
        audioEngine.setVolume(effective)
        youtubeController.setVolume(effective)
    }

    fun toggleLikeTrack(track: Track) {
        registerTracks(listOf(track))
        viewModelScope.launch {
            settingsStore.toggleLikedTrack(track.id)
        }
    }

    fun setNowPlayingExpanded(expanded: Boolean) {
        _uiState.update { it.copy(isNowPlayingExpanded = expanded) }
    }

    fun setQueueSheetOpen(open: Boolean) {
        _uiState.update { it.copy(isQueueSheetOpen = open) }
    }

    fun saveYoutubeApiKey(rawKey: String) {
        viewModelScope.launch {
            settingsStore.saveYoutubeApiKey(rawKey)
            val trimmed = rawKey.trim()
            _uiState.update {
                it.copy(
                    userNotice = if (trimmed.isNotEmpty()) {
                        "YouTube API key saved on this device."
                    } else {
                        "YouTube API key removed."
                    }
                )
            }
        }
    }

    fun clearYoutubeCache() {
        viewModelScope.launch {
            settingsStore.clearYoutubeCache()
            repository.clearSessionCaches()
            _uiState.update { it.copy(userNotice = "Cleared cached YouTube song matches.") }
        }
    }

    fun dismissUserNotice() {
        _uiState.update { it.copy(userNotice = null) }
    }

    fun retryCurrentTrack() {
        prepareAndPlayCurrentTrack(autoPlay = true, forceReload = true)
    }

    private fun prepareAndPlayCurrentTrack(autoPlay: Boolean, forceReload: Boolean) {
        youtubeLookupJob?.cancel()
        val state = _uiState.value
        val track = state.currentTrack ?: return
        val expectedDurationMs = track.durationSec * 1000L

        audioEngine.setVolume(state.effectiveVolume)
        youtubeController.setVolume(state.effectiveVolume)

        if (track.isPreview && state.youtubeApiKey.isNotBlank()) {
            audioEngine.stopAndClear()
            _uiState.update {
                it.copy(
                    activeYouTubeVideoId = null,
                    isLookingUpYouTube = true,
                    isBuffering = true,
                    isPlaying = autoPlay,
                    positionMs = 0L,
                    durationMs = expectedDurationMs,
                    playbackError = null,
                    youtubeStatusMessage = null,
                    isYouTubeError = false
                )
            }

            youtubeLookupJob = viewModelScope.launch {
                when (val result = repository.findYoutubeVideoId(track.title, track.artist, state.youtubeApiKey)) {
                    is YouTubeLookupResult.Success -> {
                        lastLoadedTrackKey = "${track.id}:${result.videoId}"
                        _uiState.update {
                            it.copy(
                                activeYouTubeVideoId = result.videoId,
                                isLookingUpYouTube = false,
                                isBuffering = true,
                                isPlaying = autoPlay,
                                youtubeStatusMessage = "Full track via YouTube",
                                isYouTubeError = false
                            )
                        }
                        youtubeController.loadVideo(result.videoId, autoPlay)
                    }
                    is YouTubeLookupResult.AuthOrQuotaError -> {
                        lastLoadedTrackKey = "${track.id}:audio"
                        _uiState.update {
                            it.copy(
                                activeYouTubeVideoId = null,
                                isLookingUpYouTube = false,
                                youtubeStatusMessage = result.message,
                                isYouTubeError = true,
                                userNotice = result.message
                            )
                        }
                        audioEngine.load(track.streamUrl, autoPlay, expectedDurationMs)
                    }
                    YouTubeLookupResult.NotFound,
                    YouTubeLookupResult.NetworkError -> {
                        lastLoadedTrackKey = "${track.id}:audio"
                        _uiState.update {
                            it.copy(
                                activeYouTubeVideoId = null,
                                isLookingUpYouTube = false,
                                youtubeStatusMessage = "No embeddable YouTube match found; playing 30s preview.",
                                isYouTubeError = false
                            )
                        }
                        audioEngine.load(track.streamUrl, autoPlay, expectedDurationMs)
                    }
                }
            }
        } else {
            youtubeController.setPlaying(false)
            val targetKey = "${track.id}:audio"
            if (!forceReload && lastLoadedTrackKey == targetKey) return
            lastLoadedTrackKey = targetKey
            _uiState.update {
                it.copy(
                    activeYouTubeVideoId = null,
                    isLookingUpYouTube = false,
                    positionMs = 0L,
                    durationMs = expectedDurationMs,
                    playbackError = null
                )
            }
            audioEngine.load(track.streamUrl, autoPlay, expectedDurationMs)
        }
    }

    private fun fallbackFromYouTubeToPreview(reason: String) {
        val track = _uiState.value.currentTrack ?: return
        lastLoadedTrackKey = "${track.id}:audio"
        _uiState.update {
            it.copy(
                activeYouTubeVideoId = null,
                isLookingUpYouTube = false,
                youtubeStatusMessage = reason,
                isYouTubeError = false,
                userNotice = reason
            )
        }
        audioEngine.load(track.streamUrl, autoPlay = true, fallbackDurationMs = track.durationSec * 1000L)
    }

    private fun handleTrackEnded() {
        val state = _uiState.value
        when (state.repeatMode) {
            RepeatMode.ONE -> {
                seekTo(0L)
                if (state.isUsingYouTube) {
                    youtubeController.setPlaying(true)
                } else {
                    audioEngine.play()
                }
            }
            RepeatMode.ALL -> {
                nextTrack()
            }
            RepeatMode.OFF -> {
                val isLast = if (state.isShuffle) {
                    shuffleCursor >= shuffleOrder.lastIndex
                } else {
                    state.queueIndex >= state.queue.lastIndex
                }
                if (!isLast) {
                    nextTrack()
                } else {
                    _uiState.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
                }
            }
        }
    }

    private fun rebuildShuffleOrder(size: Int, anchorIndex: Int) {
        if (size <= 0) {
            shuffleOrder = emptyList()
            shuffleCursor = 0
            return
        }
        val remaining = (0 until size).filter { it != anchorIndex }.shuffled()
        shuffleOrder = listOf(anchorIndex) + remaining
        shuffleCursor = 0
    }

    private fun registerTracks(tracks: List<Track>) {
        tracks.forEach { knownTracksById[it.id] = it }
        val likedIds = _uiState.value.likedTrackIds
        if (likedIds.isNotEmpty()) {
            _uiState.update { it.copy(likedTracks = likedIds.mapNotNull { id -> knownTracksById[id] }) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        audioEngine.release()
    }
}
