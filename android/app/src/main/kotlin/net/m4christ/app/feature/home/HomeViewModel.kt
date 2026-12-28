package net.m4christ.app.feature.home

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
import net.m4christ.app.core.data.CatalogRepository
import net.m4christ.app.core.datastore.PreferencesRepository
import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.model.ChannelSectionItem
import net.m4christ.app.core.model.DownloadStatus
import net.m4christ.app.core.model.VideoItem
import net.m4christ.app.core.storage.DownloadController
import net.m4christ.app.core.update.AppUpdateCoordinator
import net.m4christ.app.core.update.AvailableAppUpdate
import net.m4christ.app.core.update.VersionManifestEvaluator

@Immutable
data class HomeUiState(
  val isRefreshing: Boolean = false,
  val isOfflineOrError: Boolean = false,
  val latestVideos: List<VideoItem> = emptyList(),
  val featuredSections: List<ChannelSectionItem> = emptyList(),
  val downloadedVideoIds: Set<String> = emptySet(),
  val language: AppLanguage = AppLanguage.SIMPLIFIED_CHINESE,
  val promptedOptionalUpdate: AvailableAppUpdate? = null
)

private data class HomeUpdateSlice(
  val language: AppLanguage,
  val optionalUpdate: AvailableAppUpdate?
)

@HiltViewModel
class HomeViewModel @Inject constructor(
  private val catalogRepository: CatalogRepository,
  downloadController: DownloadController,
  private val appUpdateCoordinator: AppUpdateCoordinator,
  preferencesRepository: PreferencesRepository
) : ViewModel() {

  private val isRefreshing = MutableStateFlow(false)
  private val hasRefreshError = MutableStateFlow(false)

  private val syncStatusFlow = combine(isRefreshing, hasRefreshError) { refreshing, error ->
    refreshing to error
  }

  private val updateSliceFlow = combine(
    appUpdateCoordinator.availableUpdate,
    preferencesRepository.preferencesFlow
  ) { available, prefs ->
    val visibleOptional = available?.takeIf { candidate ->
      !candidate.isRequired && !VersionManifestEvaluator.isSoftUpdateSnoozed(
        update = candidate,
        dismissedVersionCode = prefs.dismissedUpdateVersionCode,
        dismissedAtEpochMs = prefs.dismissedUpdateAtEpochMs,
        nowEpochMs = System.currentTimeMillis()
      )
    }
    HomeUpdateSlice(
      language = prefs.language,
      optionalUpdate = visibleOptional
    )
  }

  val uiState: StateFlow<HomeUiState> = combine(
    syncStatusFlow,
    catalogRepository.observeLatestVideos(limit = 12),
    catalogRepository.observeChannelSections(),
    downloadController.observeAllDownloads(),
    updateSliceFlow
  ) { (refreshing, error), latest, sections, downloads, updateSlice ->
    val completedIds = downloads
      .asSequence()
      .filter { it.status == DownloadStatus.COMPLETED }
      .map { it.videoId }
      .toSet()

    HomeUiState(
      isRefreshing = refreshing,
      isOfflineOrError = error,
      latestVideos = latest,
      featuredSections = sections.take(4),
      downloadedVideoIds = completedIds,
      language = updateSlice.language,
      promptedOptionalUpdate = updateSlice.optionalUpdate
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = HomeUiState(isRefreshing = true)
  )

  init {
    initialSync()
  }

  private fun initialSync() {
    viewModelScope.launch {
      isRefreshing.value = true
      val result = catalogRepository.refreshCatalog(force = false)
      hasRefreshError.value = result.isFailure
      isRefreshing.value = false
    }
  }

  fun refresh() {
    viewModelScope.launch {
      isRefreshing.value = true
      val result = catalogRepository.refreshCatalog(force = true)
      hasRefreshError.value = result.isFailure
      isRefreshing.value = false
    }
  }

  fun installUpdate(context: Context, update: AvailableAppUpdate) {
    appUpdateCoordinator.triggerUpdate(context, update)
  }

  fun dismissUpdate(update: AvailableAppUpdate) {
    viewModelScope.launch {
      appUpdateCoordinator.dismissOptionalUpdate(update.latestVersionCode)
    }
  }
}
