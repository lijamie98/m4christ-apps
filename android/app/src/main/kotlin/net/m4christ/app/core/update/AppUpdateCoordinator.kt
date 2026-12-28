package net.m4christ.app.core.update

import android.content.Context
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.m4christ.app.core.datastore.PreferencesRepository

@Singleton
class AppUpdateCoordinator @Inject constructor(
  private val updateChannel: AppUpdateChannel,
  private val preferencesRepository: PreferencesRepository
) {
  private val checkMutex = Mutex()
  private val startupChecked = AtomicBoolean(false)

  private val _availableUpdate = MutableStateFlow<AvailableAppUpdate?>(null)
  val availableUpdate: StateFlow<AvailableAppUpdate?> = _availableUpdate.asStateFlow()

  private val _isChecking = MutableStateFlow(false)
  val isChecking: StateFlow<Boolean> = _isChecking.asStateFlow()

  val downloadedUpdateReady: StateFlow<Boolean> = updateChannel.downloadedUpdateReady

  /**
   * Performs a single non-blocking background update check per app session on startup.
   */
  suspend fun checkOnStartupIfNeeded() {
    if (!startupChecked.compareAndSet(false, true)) return
    checkMutex.withLock {
      when (val result = updateChannel.checkForUpdate()) {
        is UpdateCheckResult.UpdateAvailable -> {
          _availableUpdate.value = result.update
        }
        is UpdateCheckResult.UpToDate -> {
          _availableUpdate.value = null
        }
        UpdateCheckResult.Unavailable -> Unit
      }
    }
  }

  /**
   * Explicit user-initiated check from Settings -> About ("检查更新 / 檢查更新").
   * Always performs a fresh check and returns the exact result for immediate UI feedback.
   */
  suspend fun checkManually(): UpdateCheckResult {
    _isChecking.value = true
    return try {
      checkMutex.withLock {
        startupChecked.set(true)
        val result = updateChannel.checkForUpdate()
        when (result) {
          is UpdateCheckResult.UpdateAvailable -> _availableUpdate.value = result.update
          is UpdateCheckResult.UpToDate -> _availableUpdate.value = null
          UpdateCheckResult.Unavailable -> Unit
        }
        result
      }
    } finally {
      _isChecking.value = false
    }
  }

  suspend fun dismissOptionalUpdate(versionCode: Int) {
    preferencesRepository.setDismissedUpdate(
      versionCode = versionCode,
      dismissedAtEpochMs = System.currentTimeMillis()
    )
  }

  fun triggerUpdate(context: Context, update: AvailableAppUpdate): Boolean =
    updateChannel.triggerUpdate(context, update)

  fun completeDownloadedUpdate(): Boolean =
    updateChannel.completeDownloadedUpdate()
}
