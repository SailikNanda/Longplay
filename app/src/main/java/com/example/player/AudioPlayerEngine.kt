package com.example.player

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class EnginePlaybackSnapshot(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val errorMessage: String? = null
)

class AudioPlayerEngine(
    context: Context,
    private val onTrackEnded: () -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var progressJob: Job? = null
    private var currentLoadedUrl: String? = null

    private val _snapshot = MutableStateFlow(EnginePlaybackSnapshot())
    val snapshot: StateFlow<EnginePlaybackSnapshot> = _snapshot.asStateFlow()

    private val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            true // Automatic audio focus management
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _snapshot.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) startProgressPolling() else stopProgressPolling()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            val duration = player.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: _snapshot.value.durationMs
            _snapshot.update {
                it.copy(
                    isBuffering = buffering,
                    durationMs = duration,
                    positionMs = player.currentPosition.coerceAtLeast(0L)
                )
            }
            if (playbackState == Player.STATE_ENDED) {
                stopProgressPolling()
                onTrackEnded()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            stopProgressPolling()
            val friendly = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                    "Connection issue while streaming. Check your network and try again."
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                    "This stream is temporarily unavailable on the remote server."
                else -> "Couldn't play this audio stream. Try the next track."
            }
            _snapshot.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = friendly
                )
            }
        }
    }

    init {
        player.addListener(listener)
    }

    fun load(url: String, autoPlay: Boolean, fallbackDurationMs: Long = 0L) {
        _snapshot.update {
            it.copy(
                errorMessage = null,
                isBuffering = true,
                positionMs = 0L,
                durationMs = fallbackDurationMs
            )
        }
        if (currentLoadedUrl == url && player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED) {
            player.seekTo(0L)
            player.playWhenReady = autoPlay
            return
        }
        currentLoadedUrl = url
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.playWhenReady = autoPlay
    }

    fun play() {
        _snapshot.update { it.copy(errorMessage = null) }
        if (player.playbackState == Player.STATE_ENDED) {
            player.seekTo(0L)
        } else if (player.playbackState == Player.STATE_IDLE && currentLoadedUrl != null) {
            player.prepare()
        }
        player.playWhenReady = true
    }

    fun pause() {
        player.playWhenReady = false
    }

    fun stopAndClear() {
        stopProgressPolling()
        player.playWhenReady = false
        player.pause()
        _snapshot.update { it.copy(isPlaying = false, isBuffering = false) }
    }

    fun seekTo(positionMs: Long) {
        val bounded = positionMs.coerceAtLeast(0L)
        player.seekTo(bounded)
        _snapshot.update { it.copy(positionMs = bounded) }
    }

    fun setVolume(volume: Float) {
        player.volume = volume.coerceIn(0f, 1f)
    }

    fun clearError() {
        _snapshot.update { it.copy(errorMessage = null) }
    }

    private fun startProgressPolling() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration.takeIf { it > 0L && it != C.TIME_UNSET }
                    ?: _snapshot.value.durationMs
                _snapshot.update { it.copy(positionMs = pos, durationMs = dur) }
                delay(250L)
            }
        }
    }

    private fun stopProgressPolling() {
        progressJob?.cancel()
        progressJob = null
    }

    fun release() {
        stopProgressPolling()
        player.removeListener(listener)
        player.release()
        scope.cancel()
    }
}
