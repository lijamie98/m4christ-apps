package net.m4christ.app.feature.settings

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import net.m4christ.app.core.datastore.PreferencesRepository
import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.model.DownloadRecord
import net.m4christ.app.core.model.DownloadStatus
import net.m4christ.app.core.model.StorageUsage
import net.m4christ.app.core.model.UserPreferences
import net.m4christ.app.core.storage.DownloadController
import net.m4christ.app.core.storage.LimitChangeDecision
import net.m4christ.app.core.storage.StorageManager
import net.m4christ.app.core.storage.StorageQuotaCalculator
import net.m4christ.app.core.update.AppUpdateCoordinator
import net.m4christ.app.core.update.AvailableAppUpdate
import net.m4christ.app.core.update.UpdateCheckResult

@Immutable
data class SettingsUiState(
  val preferences: UserPreferences = UserPreferences(),
  val storageUsage: StorageUsage = StorageUsage(),
  val pendingLowerLimitDecision: LimitChangeDecision.ExceedsNewLimit? = null,
  val availableUpdate: AvailableAppUpdate? = null,
  val isCheckingUpdate: Boolean = false,
  val activeUpdateDialog: AvailableAppUpdate? = null
)

private data class SettingsUpdateSlice(
  val availableUpdate: AvailableAppUpdate?,
  val isChecking: Boolean,
  val activeDialog: AvailableAppUpdate?
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
  private val preferencesRepository: PreferencesRepository,
  private val storageManager: StorageManager,
  private val downloadController: DownloadController,
  private val appUpdateCoordinator: AppUpdateCoordinator
) : ViewModel() {

  private val pendingLowerLimit =
    MutableStateFlow<LimitChangeDecision.ExceedsNewLimit?>(null)
  private val allDownloads = MutableStateFlow<List<DownloadRecord>>(emptyList())
  private val activeUpdateDialog = MutableStateFlow<AvailableAppUpdate?>(null)

  private val updateSliceFlow = combine(
    appUpdateCoordinator.availableUpdate,
    appUpdateCoordinator.isChecking,
    activeUpdateDialog
  ) { available, checking, dialog ->
    SettingsUpdateSlice(
      availableUpdate = available,
      isChecking = checking,
      activeDialog = dialog
    )
  }

  val uiState: StateFlow<SettingsUiState> = combine(
    preferencesRepository.preferencesFlow,
    storageManager.usageFlow,
    pendingLowerLimit,
    updateSliceFlow
  ) { prefs, usage, lowerDecision, updateSlice ->
    SettingsUiState(
      preferences = prefs,
      storageUsage = usage,
      pendingLowerLimitDecision = lowerDecision,
      availableUpdate = updateSlice.availableUpdate,
      isCheckingUpdate = updateSlice.isChecking,
      activeUpdateDialog = updateSlice.activeDialog
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = SettingsUiState()
  )

  init {
    viewModelScope.launch {
      storageManager.recalculateDiskUsage()
    }
    viewModelScope.launch {
      downloadController.observeAllDownloads().collect { list ->
        allDownloads.value = list
      }
    }
  }

  fun setLanguage(language: AppLanguage) {
    viewModelScope.launch {
      preferencesRepository.setLanguage(language)
    }
  }

  /**
   * FR-S5: If the user lowers the storage limit below current usage, alert first and offer
   * manual deletion or consented LRU cleanup (never delete silently).
   */
  fun requestStorageLimitChange(newLimitBytes: Long) {
    viewModelScope.launch {
      val usage = storageManager.recalculateDiskUsage()
      val completed = allDownloads.value.filter { it.status == DownloadStatus.COMPLETED }
      val decision = StorageQuotaCalculator.evaluateLoweredLimit(
        newLimitBytes = newLimitBytes,
        currentUsageBytes = usage.downloadedBytes,
        completedDownloads = completed
      )
      when (decision) {
        LimitChangeDecision.FitsWithinNewLimit -> {
          preferencesRepository.setStorageLimitBytes(newLimitBytes)
        }
        is LimitChangeDecision.ExceedsNewLimit -> {
          pendingLowerLimit.value = decision
        }
      }
    }
  }

  fun confirmLowerLimitWithConsentCleanup() {
    val decision = pendingLowerLimit.value ?: return
    pendingLowerLimit.value = null
    viewModelScope.launch {
      val keys = decision.lruCandidates.map { it.key }
      downloadController.deleteDownloads(keys)
      preferencesRepository.setStorageLimitBytes(decision.newLimitBytes)
    }
  }

  fun applyLowerLimitWithoutDeleting(onOpenDownloads: () -> Unit) {
    val decision = pendingLowerLimit.value ?: return
    pendingLowerLimit.value = null
    viewModelScope.launch {
      preferencesRepository.setStorageLimitBytes(decision.newLimitBytes)
      onOpenDownloads()
    }
  }

  fun dismissLowerLimitDialog() {
    pendingLowerLimit.value = null
  }

  fun setAutoCleanConsented(consented: Boolean) {
    viewModelScope.launch {
      preferencesRepository.setAutoCleanConsented(consented)
    }
  }

  fun setWifiOnlyDownloads(wifiOnly: Boolean) {
    viewModelScope.launch {
      preferencesRepository.setWifiOnlyDownloads(wifiOnly)
    }
  }

  fun setDefaultDownloadFormat(format: DownloadFormat) {
    viewModelScope.launch {
      preferencesRepository.setDefaultDownloadFormat(format)
    }
  }

  fun clearCache(onCleared: () -> Unit) {
    viewModelScope.launch {
      storageManager.clearCache()
      onCleared()
    }
  }

  fun checkForUpdates(
    onUpToDate: (String) -> Unit,
    onCheckFailed: () -> Unit
  ) {
    viewModelScope.launch {
      when (val result = appUpdateCoordinator.checkManually()) {
        is UpdateCheckResult.UpdateAvailable -> {
          activeUpdateDialog.value = result.update
        }
        is UpdateCheckResult.UpToDate -> {
          onUpToDate(result.currentVersionName)
        }
        UpdateCheckResult.Unavailable -> {
          onCheckFailed()
        }
      }
    }
  }

  fun confirmUpdateFromDialog(context: Context, update: AvailableAppUpdate) {
    activeUpdateDialog.value = null
    appUpdateCoordinator.triggerUpdate(context, update)
  }

  fun dismissUpdateDialog() {
    activeUpdateDialog.value = null
  }
}
