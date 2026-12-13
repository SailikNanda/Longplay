package com.example.player

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView

class YouTubeBridgeController {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var isPlayerReady = false
    private var pendingVideoId: String? = null
    private var pendingAutoPlay: Boolean = false
    private var pendingVolume: Int = 80

    var onPlayingChanged: ((Boolean) -> Unit)? = null
    var onBufferingChanged: ((Boolean) -> Unit)? = null
    var onProgress: ((positionMs: Long, durationMs: Long) -> Unit)? = null
    var onEnded: (() -> Unit)? = null
    var onPlaybackError: ((Int) -> Unit)? = null

    fun attach(view: WebView) {
        webView = view
    }

    fun detach(view: WebView) {
        if (webView === view) {
            webView = null
            isPlayerReady = false
        }
    }

    fun loadVideo(videoId: String, autoPlay: Boolean) {
        pendingVideoId = videoId
        pendingAutoPlay = autoPlay
        val sanitized = sanitizeVideoId(videoId) ?: return
        if (isPlayerReady) {
            evalJs("window.lpLoadVideo('$sanitized', ${if (autoPlay) "true" else "false"});")
        }
    }

    fun setPlaying(play: Boolean) {
        pendingAutoPlay = play
        if (isPlayerReady) {
            evalJs(if (play) "window.lpPlay();" else "window.lpPause();")
        }
    }

    fun seekToSeconds(seconds: Float) {
        if (isPlayerReady) {
            evalJs("window.lpSeekTo(${seconds.coerceAtLeast(0f)});")
        }
    }

    fun setVolume(volume01: Float) {
        val percent = (volume01.coerceIn(0f, 1f) * 100f).toInt()
        pendingVolume = percent
        if (isPlayerReady) {
            evalJs("window.lpSetVolume($percent);")
        }
    }

    internal fun handleBridgeReady() {
        mainHandler.post {
            isPlayerReady = true
            evalJs("window.lpSetVolume($pendingVolume);")
            pendingVideoId?.let { id ->
                val sanitized = sanitizeVideoId(id) ?: return@let
                evalJs("window.lpLoadVideo('$sanitized', ${if (pendingAutoPlay) "true" else "false"});")
            }
        }
    }

    internal fun handleStateChange(state: Int) {
        mainHandler.post {
            when (state) {
                0 -> {
                    onPlayingChanged?.invoke(false)
                    onBufferingChanged?.invoke(false)
                    onEnded?.invoke()
                }
                1 -> {
                    onBufferingChanged?.invoke(false)
                    onPlayingChanged?.invoke(true)
                }
                2 -> {
                    onBufferingChanged?.invoke(false)
                    onPlayingChanged?.invoke(false)
                }
                3 -> {
                    onBufferingChanged?.invoke(true)
                }
            }
        }
    }

    internal fun handleProgress(positionSec: Double, durationSec: Double) {
        mainHandler.post {
            val posMs = (positionSec * 1000.0).toLong().coerceAtLeast(0L)
            val durMs = (durationSec * 1000.0).toLong().coerceAtLeast(0L)
            onProgress?.invoke(posMs, durMs)
        }
    }

    internal fun handleError(code: Int) {
        mainHandler.post {
            onBufferingChanged?.invoke(false)
            onPlayingChanged?.invoke(false)
            onPlaybackError?.invoke(code)
        }
    }

    private fun evalJs(script: String) {
        mainHandler.post {
            webView?.evaluateJavascript(script, null)
        }
    }

    private fun sanitizeVideoId(id: String): String? {
        return id.takeIf { it.matches(Regex("^[a-zA-Z0-9_-]{6,20}$")) }
    }
}

private class YouTubeJsInterface(
    private val controller: YouTubeBridgeController
) {
    @JavascriptInterface
    fun onReady() {
        controller.handleBridgeReady()
    }

    @JavascriptInterface
    fun onStateChange(state: Int) {
        controller.handleStateChange(state)
    }

    @JavascriptInterface
    fun onProgress(currentTime: Double, duration: Double) {
        controller.handleProgress(currentTime, duration)
    }

    @JavascriptInterface
    fun onError(code: Int) {
        controller.handleError(code)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeEmbedPlayer(
    videoId: String,
    isPlaying: Boolean,
    volume: Float,
    controller: YouTubeBridgeController,
    modifier: Modifier = Modifier
) {
    val htmlContent = remember { buildYouTubePlayerHtml() }

    LaunchedEffect(videoId) {
        controller.loadVideo(videoId, isPlaying)
    }

    LaunchedEffect(isPlaying) {
        controller.setPlaying(isPlaying)
    }

    LaunchedEffect(volume) {
        controller.setVolume(volume)
    }

    Box(modifier = modifier.background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    webChromeClient = WebChromeClient()
                    webViewClient = WebViewClient()
                    addJavascriptInterface(YouTubeJsInterface(controller), "LongplayBridge")
                    controller.attach(this)
                    loadDataWithBaseURL(
                        "https://www.youtube.com",
                        htmlContent,
                        "text/html",
                        "utf-8",
                        null
                    )
                }
            },
            onRelease = { view ->
                controller.detach(view)
                view.stopLoading()
                view.destroy()
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            controller.setPlaying(false)
        }
    }
}

private fun buildYouTubePlayerHtml(): String = """
<!DOCTYPE html>
<html>
<head>
  <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
  <style>
    html, body, #player {
      margin: 0;
      padding: 0;
      width: 100%;
      height: 100%;
      background-color: #000;
      overflow: hidden;
    }
  </style>
</head>
<body>
  <div id="player"></div>
  <script src="https://www.youtube.com/iframe_api"></script>
  <script>
    var player = null;
    var progressTimer = null;

    function startTimer() {
      if (progressTimer) return;
      progressTimer = setInterval(function() {
        if (player && typeof player.getCurrentTime === 'function') {
          var t = player.getCurrentTime() || 0;
          var d = player.getDuration() || 0;
          LongplayBridge.onProgress(t, d);
        }
      }, 400);
    }

    function stopTimer() {
      if (progressTimer) {
        clearInterval(progressTimer);
        progressTimer = null;
      }
    }

    function onYouTubeIframeAPIReady() {
      player = new YT.Player('player', {
        width: '100%',
        height: '100%',
        playerVars: {
          playsinline: 1,
          rel: 0,
          modestbranding: 1,
          origin: 'https://www.youtube.com'
        },
        events: {
          onReady: function() {
            LongplayBridge.onReady();
          },
          onStateChange: function(e) {
            LongplayBridge.onStateChange(e.data);
            if (e.data === 1) startTimer();
            else stopTimer();
          },
          onError: function(e) {
            stopTimer();
            LongplayBridge.onError(e.data);
          }
        }
      });
    }

    window.lpLoadVideo = function(id, autoPlay) {
      if (!player) return;
      if (autoPlay) player.loadVideoById(id);
      else player.cueVideoById(id);
    };
    window.lpPlay = function() { if (player && player.playVideo) player.playVideo(); };
    window.lpPause = function() { if (player && player.pauseVideo) player.pauseVideo(); };
    window.lpSeekTo = function(sec) { if (player && player.seekTo) player.seekTo(sec, true); };
    window.lpSetVolume = function(v) { if (player && player.setVolume) player.setVolume(v); };
  </script>
</body>
</html>
""".trimIndent()
