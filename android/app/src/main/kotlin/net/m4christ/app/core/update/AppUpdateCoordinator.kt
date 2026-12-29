package net.m4christ.app.core.update

import android.content.Context
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.m4christ.app.core.datastore.PreferencesRepository

@Singleton
class AppUpdateCoordinator internal constructor(
  private val updateChannel: AppUpdateChannel,
  private val persistDismissedUpdate: suspend (versionCode: Int, dismissedAtEpochMs: Long) -> Unit,
  backgroundDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

  @Inject
  constructor(
    updateChannel: AppUpdateChannel,
    preferencesRepository: PreferencesRepository
  ) : this(
    updateChannel = updateChannel,
    persistDismissedUpdate = preferencesRepository::setDismissedUpdate,
    backgroundDispatcher = Dispatchers.IO
  )

  private val coordinatorScope = CoroutineScope(SupervisorJob() + backgroundDispatcher)
  private val stateMutex = Mutex()
  private val startupChecked = AtomicBoolean(false)
  private val manualCheckWaiters = AtomicInteger(0)
  private var inFlightCheck: Deferred<UpdateCheckResult>? = null

  private val _availableUpdate = MutableStateFlow<AvailableAppUpdate?>(null)
  val availableUpdate: StateFlow<AvailableAppUpdate?> = _availableUpdate.asStateFlow()

  private val _isChecking = MutableStateFlow(false)
  val isChecking: StateFlow<Boolean> = _isChecking.asStateFlow()

  val downloadedUpdateReady: StateFlow<Boolean> = updateChannel.downloadedUpdateReady

  /**
   * Fires a single fire-and-forget background update check per app session without blocking
   * UI startup or caller coroutines. If version info is unavailable, the check is silently bypassed.
   */
  fun startStartupCheckInBackground() {
    if (!startupChecked.compareAndSet(false, true)) return
    coordinatorScope.launch {
      performOrJoinCheck()
    }
  }

  /**
   * Suspending variant of the single-per-session startup check (useful for callers/tests that
   * explicitly wish to await completion).
   */
  suspend fun checkOnStartupIfNeeded() {
    if (!startupChecked.compareAndSet(false, true)) return
    performOrJoinCheck()
  }

  /**
   * Explicit user-initiated check from Settings -> About ("检查更新 / 檢查更新").
   * Joins any already-running background check (avoiding duplicate downloads) or starts a fresh
   * background check and returns the exact result for UI feedback.
   */
  suspend fun checkManually(): UpdateCheckResult {
    _isChecking.value = manualCheckWaiters.incrementAndGet() > 0
    return try {
      startupChecked.set(true)
      performOrJoinCheck()
    } finally {
      _isChecking.value = manualCheckWaiters.decrementAndGet() > 0
    }
  }

  private suspend fun performOrJoinCheck(): UpdateCheckResult {
    val deferred = stateMutex.withLock {
      inFlightCheck?.takeIf { it.isActive } ?: coordinatorScope.async {
        val result = runCatching {
          updateChannel.checkForUpdate()
        }.getOrElse { err ->
          if (err is CancellationException) throw err
          UpdateCheckResult.Unavailable
        }
        applyCheckResult(result)
        result
      }.also { created ->
        inFlightCheck = created
      }
    }

    return try {
      deferred.await()
    } finally {
      stateMutex.withLock {
        if (inFlightCheck === deferred && !deferred.isActive) {
          inFlightCheck = null
        }
      }
    }
  }

  private fun applyCheckResult(result: UpdateCheckResult) {
    when (result) {
      is UpdateCheckResult.UpdateAvailable -> {
        _availableUpdate.value = result.update
      }
      is UpdateCheckResult.UpToDate -> {
        _availableUpdate.value = null
      }
      UpdateCheckResult.Unavailable -> {
        // Bypass version check when version info is unavailable.
      }
    }
  }

  suspend fun dismissOptionalUpdate(versionCode: Int) {
    persistDismissedUpdate(versionCode, System.currentTimeMillis())
  }

  fun triggerUpdate(context: Context, update: AvailableAppUpdate): Boolean =
    updateChannel.triggerUpdate(context, update)

  fun completeDownloadedUpdate(): Boolean =
    updateChannel.completeDownloadedUpdate()
}
