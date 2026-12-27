package net.m4christ.app.feature.home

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
import net.m4christ.app.core.model.ChannelSectionItem
import net.m4christ.app.core.model.DownloadStatus
import net.m4christ.app.core.model.VideoItem
import net.m4christ.app.core.storage.DownloadController

@Immutable
data class HomeUiState(
  val isRefreshing: Boolean = false,
  val isOfflineOrError: Boolean = false,
  val latestVideos: List<VideoItem> = emptyList(),
  val featuredSections: List<ChannelSectionItem> = emptyList(),
  val downloadedVideoIds: Set<String> = emptySet()
)

@HiltViewModel
class HomeViewModel @Inject constructor(
  private val catalogRepository: CatalogRepository,
  downloadController: DownloadController
) : ViewModel() {

  private val isRefreshing = MutableStateFlow(false)
  private val hasRefreshError = MutableStateFlow(false)

  val uiState: StateFlow<HomeUiState> = combine(
    isRefreshing,
    hasRefreshError,
    catalogRepository.observeLatestVideos(limit = 12),
    catalogRepository.observeChannelSections(),
    downloadController.observeAllDownloads()
  ) { refreshing, error, latest, sections, downloads ->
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
      downloadedVideoIds = completedIds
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
}
