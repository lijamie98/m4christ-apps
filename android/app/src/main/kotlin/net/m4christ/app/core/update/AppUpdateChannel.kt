package net.m4christ.app.core.update

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.IOException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import net.m4christ.app.BuildConfig
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.Response

interface AppUpdateChannel {
  /**
   * True when a background flexible update has finished downloading and is waiting for user
   * confirmation to restart/install (used by Google Play In-App Updates).
   */
  val downloadedUpdateReady: StateFlow<Boolean>

  suspend fun checkForUpdate(
    currentVersionCode: Int = BuildConfig.VERSION_CODE,
    currentVersionName: String = BuildConfig.VERSION_NAME
  ): UpdateCheckResult

  fun triggerUpdate(
    context: Context,
    update: AvailableAppUpdate
  ): Boolean

  fun completeDownloadedUpdate(): Boolean
}

tailrec fun Context.findActivity(): Activity? = when (this) {
  is Activity -> this
  is ContextWrapper -> baseContext.findActivity()
  else -> null
}

/**
 * Dedicated low-priority OkHttp [Dispatcher] for background version checks so downloading
 * `version.json` never contends with sermon catalog API calls or thumbnail loading.
 */
internal fun createBackgroundUpdateHttpDispatcher(): Dispatcher {
  val executor = ThreadPoolExecutor(
    0,
    Int.MAX_VALUE,
    30L,
    TimeUnit.SECONDS,
    SynchronousQueue()
  ) { runnable ->
    Thread(runnable, "m4christ-update-check").apply {
      isDaemon = true
      priority = (Thread.NORM_PRIORITY - 1).coerceAtLeast(Thread.MIN_PRIORITY)
    }
  }
  return Dispatcher(executor).apply {
    maxRequests = 4
    maxRequestsPerHost = 2
  }
}

/**
 * Fast non-blocking connectivity check so offline launches bypass version downloads immediately.
 */
internal fun Context.hasActiveInternetCapability(): Boolean = runCatching {
  val connectivityManager = getSystemService(ConnectivityManager::class.java)
    ?: return@runCatching true
  val activeNetwork = connectivityManager.activeNetwork ?: return@runCatching false
  val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork)
    ?: return@runCatching false
  capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}.getOrDefault(true)

/**
 * Executes an OkHttp [Call] asynchronously via [Call.enqueue] with prompt socket cancellation
 * when the awaiting coroutine times out or is cancelled, ensuring response bodies are always closed.
 */
internal suspend fun <T> Call.awaitMappedOrNull(
  mapper: (Response) -> T?
): T? = suspendCancellableCoroutine { cont ->
  cont.invokeOnCancellation {
    runCatching { cancel() }
  }
  enqueue(
    object : Callback {
      override fun onResponse(call: Call, response: Response) {
        val mapped = runCatching {
          response.use(mapper)
        }.getOrNull()
        if (cont.isActive) {
          cont.resume(mapped)
        }
      }

      override fun onFailure(call: Call, e: IOException) {
        if (cont.isActive) {
          cont.resume(null)
        }
      }
    }
  )
}
