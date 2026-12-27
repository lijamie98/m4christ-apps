package net.m4christ.app.core.player

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay

/**
 * Google Play-compliant embedded YouTube player backed by the official YouTube IFrame Player API
 * inside an Android [WebView]:
 * - Uses `https://www.m4christ.net` as the document base URL / `Referer` / `origin` to satisfy
 *   YouTube's embedded player origin verification on mobile WebViews.
 * - Automatically pauses playback when the screen locks or the app moves to the background.
 * - Destroys the WebView immediately when removed from composition to keep RAM usage low on
 *   budget smartphones.
 * - Invokes [onPlaybackError] if YouTube is unreachable (e.g. blocked network / timeout) or
 *   returns an embed error so the caller can fall back to `video.m4christ.net`.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeEmbedPlayer(
  videoId: String,
  initialPositionMs: Long = 0L,
  onProgress: (positionMs: Long, durationMs: Long) -> Unit = { _, _ -> },
  onPlaybackError: () -> Unit = {},
  modifier: Modifier = Modifier
) {
  val safeVideoId = remember(videoId) { sanitizeYouTubeVideoId(videoId) }
  val currentOnProgress by rememberUpdatedState(onProgress)
  val currentOnPlaybackError by rememberUpdatedState(onPlaybackError)

  if (safeVideoId == null) {
    LaunchedEffect(videoId) {
      currentOnPlaybackError()
    }
    Box(modifier = modifier.background(Color.Black))
    return
  }

  key(safeVideoId) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val errorDispatched = remember { AtomicBoolean(false) }

    var isPlayerReady by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var fullscreenCustomView by remember { mutableStateOf<View?>(null) }
    var fullscreenCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    fun dispatchErrorOnce() {
      if (errorDispatched.compareAndSet(false, true)) {
        mainHandler.post {
          currentOnPlaybackError()
        }
      }
    }

    fun exitFullscreenIfNeeded() {
      val customView = fullscreenCustomView
      val activity = context.findActivity()
      if (customView != null && activity != null) {
        (activity.window.decorView as? ViewGroup)?.removeView(customView)
        setImmersiveSystemBars(activity, immersive = false)
      }
      fullscreenCustomView = null
      runCatching { fullscreenCallback?.onCustomViewHidden() }
      fullscreenCallback = null
    }

    BackHandler(enabled = fullscreenCustomView != null) {
      exitFullscreenIfNeeded()
    }

    // Watchdog for silent TCP blackholes (e.g. GFW packet drops where script load neither
    // succeeds nor immediately resets). Falls back cleanly to website streaming.
    LaunchedEffect(safeVideoId) {
      delay(YOUTUBE_READY_TIMEOUT_MS)
      if (!isPlayerReady) {
        dispatchErrorOnce()
      }
    }

    DisposableEffect(lifecycleOwner, safeVideoId) {
      val observer = LifecycleEventObserver { _, event ->
        val wv = webViewRef ?: return@LifecycleEventObserver
        when (event) {
          Lifecycle.Event.ON_STOP -> {
            // Google Play policy: embedded YouTube WebViews must not continue playing in background
            wv.evaluateJavascript("window.pauseYouTubeVideo && window.pauseYouTubeVideo();", null)
            wv.onPause()
          }
          Lifecycle.Event.ON_RESUME -> {
            wv.onResume()
          }
          else -> Unit
        }
      }
      lifecycleOwner.lifecycle.addObserver(observer)

      onDispose {
        lifecycleOwner.lifecycle.removeObserver(observer)
        exitFullscreenIfNeeded()
        webViewRef?.let { wv ->
          (wv.parent as? ViewGroup)?.removeView(wv)
          runCatching {
            wv.removeJavascriptInterface(JS_BRIDGE_NAME)
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.clearHistory()
            wv.destroy()
          }
        }
        webViewRef = null
      }
    }

    val startSeconds = remember(safeVideoId) {
      (initialPositionMs / 1_000L).coerceAtLeast(0L)
    }

    Box(
      modifier = modifier.background(Color.Black),
      contentAlignment = Alignment.Center
    ) {
      AndroidView(
        factory = { ctx ->
          WebView(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(
              ViewGroup.LayoutParams.MATCH_PARENT,
              ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(AndroidColor.BLACK)

            settings.apply {
              javaScriptEnabled = true
              domStorageEnabled = true
              mediaPlaybackRequiresUserGesture = false
              loadsImagesAutomatically = true
              mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
              allowFileAccess = false
              allowContentAccess = false
            }

            addJavascriptInterface(
              YouTubeJsBridge(
                onReadyCallback = {
                  mainHandler.post { isPlayerReady = true }
                },
                onProgressCallback = { posMs, durMs ->
                  mainHandler.post { currentOnProgress(posMs, durMs) }
                },
                onErrorCallback = {
                  dispatchErrorOnce()
                }
              ),
              JS_BRIDGE_NAME
            )

            webViewClient = object : WebViewClient() {
              override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
              ): Boolean {
                val req = request ?: return false
                // Allow sub-frame loads (the YouTube embed iframe itself)
                if (!req.isForMainFrame) return false
                val uri = req.url ?: return false
                val host = uri.host?.lowercase().orEmpty()
                if (host == "www.m4christ.net" || host == "m4christ.net") {
                  return false
                }
                // Open external top-level links (e.g. "Watch on YouTube") in YouTube app / browser
                runCatching {
                  ctx.startActivity(
                    Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                  )
                }
                return true
              }
            }

            webChromeClient = object : WebChromeClient() {
              override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                val customView = view ?: return
                val activity = ctx.findActivity()
                if (activity == null || fullscreenCustomView != null) {
                  callback?.onCustomViewHidden()
                  return
                }
                customView.setBackgroundColor(AndroidColor.BLACK)
                val decor = activity.window.decorView as? ViewGroup
                decor?.addView(
                  customView,
                  FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                  )
                )
                fullscreenCustomView = customView
                fullscreenCallback = callback
                setImmersiveSystemBars(activity, immersive = true)
              }

              override fun onHideCustomView() {
                exitFullscreenIfNeeded()
              }
            }

            val html = buildYouTubeIframeHtml(
              videoId = safeVideoId,
              startSeconds = startSeconds
            )
            loadDataWithBaseURL(
              /* baseUrl = */ EMBED_ORIGIN_URL,
              /* data = */ html,
              /* mimeType = */ "text/html",
              /* encoding = */ "utf-8",
              /* historyUrl = */ null
            )
            webViewRef = this
          }
        },
        modifier = Modifier.fillMaxSize()
      )

      if (!isPlayerReady) {
        CircularProgressIndicator(color = Color.White)
      }
    }
  }
}

private class YouTubeJsBridge(
  private val onReadyCallback: () -> Unit,
  private val onProgressCallback: (positionMs: Long, durationMs: Long) -> Unit,
  private val onErrorCallback: (errorCode: Int) -> Unit
) {
  @JavascriptInterface
  fun onReady() {
    onReadyCallback()
  }

  @JavascriptInterface
  fun onProgress(positionSeconds: Double, durationSeconds: Double) {
    if (positionSeconds.isNaN() || durationSeconds.isNaN()) return
    val posMs = (positionSeconds * 1_000.0).toLong().coerceAtLeast(0L)
    val durMs = (durationSeconds * 1_000.0).toLong().coerceAtLeast(0L)
    if (posMs > 0L || durMs > 0L) {
      onProgressCallback(posMs, durMs)
    }
  }

  @JavascriptInterface
  fun onError(errorCode: Int) {
    onErrorCallback(errorCode)
  }

  @JavascriptInterface
  fun onScriptLoadError() {
    onErrorCallback(-1)
  }
}

internal fun sanitizeYouTubeVideoId(rawVideoId: String?): String? {
  val trimmed = rawVideoId?.trim() ?: return null
  if (trimmed.isEmpty() || trimmed.length > 32) return null
  val isValid = trimmed.all { ch ->
    ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '_' || ch == '-'
  }
  return if (isValid) trimmed else null
}

internal fun buildYouTubeIframeHtml(
  videoId: String,
  startSeconds: Long
): String = """
<!DOCTYPE html>
<html>
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
  <meta name="referrer" content="strict-origin-when-cross-origin" />
  <style>
    html, body {
      margin: 0;
      padding: 0;
      width: 100%;
      height: 100%;
      background-color: #000000;
      overflow: hidden;
    }
    #player {
      position: fixed;
      top: 0;
      left: 0;
      width: 100%;
      height: 100%;
      border: 0;
    }
  </style>
</head>
<body>
  <div id="player"></div>
  <script>
    var player = null;
    var progressTimer = null;

    function notifyError(code) {
      if (window.$JS_BRIDGE_NAME && window.$JS_BRIDGE_NAME.onError) {
        window.$JS_BRIDGE_NAME.onError(code);
      }
    }

    function reportProgress() {
      try {
        if (player && typeof player.getCurrentTime === 'function' && typeof player.getDuration === 'function') {
          var pos = player.getCurrentTime() || 0;
          var dur = player.getDuration() || 0;
          if (window.$JS_BRIDGE_NAME && window.$JS_BRIDGE_NAME.onProgress) {
            window.$JS_BRIDGE_NAME.onProgress(pos, dur);
          }
        }
      } catch (e) {}
    }

    function startTicker() {
      stopTicker();
      progressTimer = setInterval(reportProgress, 4000);
    }

    function stopTicker() {
      if (progressTimer !== null) {
        clearInterval(progressTimer);
        progressTimer = null;
      }
    }

    window.pauseYouTubeVideo = function() {
      try {
        reportProgress();
        stopTicker();
        if (player && typeof player.pauseVideo === 'function') {
          player.pauseVideo();
        }
      } catch (e) {}
    };

    function onYouTubeIframeAPIReady() {
      try {
        player = new YT.Player('player', {
          width: '100%',
          height: '100%',
          videoId: '$videoId',
          playerVars: {
            autoplay: 1,
            playsinline: 1,
            rel: 0,
            modestbranding: 1,
            fs: 0,
            start: $startSeconds,
            origin: '$EMBED_ORIGIN_URL'
          },
          events: {
            onReady: function(event) {
              if (window.$JS_BRIDGE_NAME && window.$JS_BRIDGE_NAME.onReady) {
                window.$JS_BRIDGE_NAME.onReady();
              }
              try {
                event.target.playVideo();
              } catch (e) {}
            },
            onStateChange: function(event) {
              reportProgress();
              if (event.data === 1) {
                startTicker();
              } else {
                stopTicker();
              }
            },
            onError: function(event) {
              stopTicker();
              notifyError(typeof event.data === 'number' ? event.data : -1);
            }
          }
        });
      } catch (e) {
        notifyError(-2);
      }
    }
  </script>
  <script
    src="https://www.youtube.com/iframe_api"
    onerror="window.$JS_BRIDGE_NAME && window.$JS_BRIDGE_NAME.onScriptLoadError()">
  </script>
</body>
</html>
""".trimIndent()

private fun setImmersiveSystemBars(activity: Activity, immersive: Boolean) {
  val window = activity.window ?: return
  val controller = WindowCompat.getInsetsController(window, window.decorView)
  if (immersive) {
    controller.systemBarsBehavior =
      WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    controller.hide(WindowInsetsCompat.Type.systemBars())
  } else {
    controller.show(WindowInsetsCompat.Type.systemBars())
  }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
  is Activity -> this
  is ContextWrapper -> baseContext.findActivity()
  else -> null
}

private const val JS_BRIDGE_NAME = "M4YouTubeBridge"
private const val EMBED_ORIGIN_URL = "https://www.m4christ.net"
private const val YOUTUBE_READY_TIMEOUT_MS = 10_000L
