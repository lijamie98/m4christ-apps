package net.m4christ.app.feature.media

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.media3.common.Player
import net.m4christ.app.core.data.CatalogRepository
import net.m4christ.app.core.database.DownloadDao
import net.m4christ.app.core.database.PlaybackProgressDao
import net.m4christ.app.core.database.PlaybackProgressEntity
import net.m4christ.app.core.datastore.PreferencesRepository
import net.m4christ.app.core.model.ChannelSectionItem
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.model.DownloadRecord
import net.m4christ.app.core.model.DownloadStatus
import net.m4christ.app.core.model.MediaSortOption
import net.m4christ.app.core.model.PlaylistSummary
import net.m4christ.app.core.model.UserPreferences
import net.m4christ.app.core.model.VideoItem
import net.m4christ.app.core.player.PlayerController
import net.m4christ.app.core.player.PlayerUiState
import net.m4christ.app.core.storage.DownloadController

enum class MediaBrowseTab {
  SECTIONS,
  PLAYLISTS
}

@Immutable
data class MediaUiState(
  val selectedTab: MediaBrowseTab = MediaBrowseTab.SECTIONS,
  val sortOption: MediaSortOption = MediaSortOption.PUBLISH_DATE_DESC,
  val isRefreshing: Boolean = false,
  val isOfflineOrError: Boolean = false,
  val sections: List<ChannelSectionItem> = emptyList(),
  val playlists: List<PlaylistSummary> = emptyList(),
  val downloadedVideoIds: Set<String> = emptySet()
)

@HiltViewModel
class MediaViewModel @Inject constructor(
  private val catalogRepository: CatalogRepository,
  downloadController: DownloadController
) : ViewModel() {

  private val selectedTab = MutableStateFlow(MediaBrowseTab.SECTIONS)
  private val sortOption = MutableStateFlow(MediaSortOption.PUBLISH_DATE_DESC)
  private val isRefreshing = MutableStateFlow(false)
  private val hasError = MutableStateFlow(false)

  val uiState: StateFlow<MediaUiState> = combine(
    selectedTab,
    sortOption,
    isRefreshing,
    hasError,
    catalogRepository.observeChannelSections(),
    catalogRepository.observePlaylists(),
    downloadController.observeAllDownloads()
  ) { args ->
    val tab = args[0] as MediaBrowseTab
    val sort = args[1] as MediaSortOption
    val refreshing = args[2] as Boolean
    val err = args[3] as Boolean
    @Suppress("UNCHECKED_CAST")
    val sections = args[4] as List<ChannelSectionItem>
    @Suppress("UNCHECKED_CAST")
    val playlists = args[5] as List<PlaylistSummary>
    @Suppress("UNCHECKED_CAST")
    val downloads = args[6] as List<DownloadRecord>

    val completedIds = downloads
      .asSequence()
      .filter { it.status == DownloadStatus.COMPLETED }
      .map { it.videoId }
      .toSet()

    MediaUiState(
      selectedTab = tab,
      sortOption = sort,
      isRefreshing = refreshing,
      isOfflineOrError = err,
      sections = sections,
      playlists = sort.sortPlaylists(playlists),
      downloadedVideoIds = completedIds
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = MediaUiState()
  )

  init {
    viewModelScope.launch {
      val result = catalogRepository.ensureInitialCatalogLoaded()
      hasError.value = result.isFailure
    }
  }

  fun selectTab(tab: MediaBrowseTab) {
    selectedTab.value = tab
  }

  fun selectSortOption(option: MediaSortOption) {
    sortOption.value = option
  }

  fun refresh() {
    viewModelScope.launch {
      isRefreshing.value = true
      val result = catalogRepository.refreshCatalog(force = true)
      hasError.value = result.isFailure
      isRefreshing.value = false
    }
  }
}

@Immutable
data class PlaylistDetailUiState(
  val playlist: PlaylistSummary? = null,
  val videos: List<VideoItem> = emptyList(),
  val sortOption: MediaSortOption = MediaSortOption.PUBLISH_DATE_DESC,
  val downloadedVideoIds: Set<String> = emptySet(),
  val isRefreshing: Boolean = false
)

@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
  savedStateHandle: SavedStateHandle,
  private val catalogRepository: CatalogRepository,
  downloadController: DownloadController
) : ViewModel() {

  private val playlistId: String = checkNotNull(savedStateHandle["playlistId"])
  private val isRefreshing = MutableStateFlow(false)
  private val sortOption = MutableStateFlow(MediaSortOption.PUBLISH_DATE_DESC)

  val uiState: StateFlow<PlaylistDetailUiState> = combine(
    catalogRepository.observePlaylistSummary(playlistId),
    catalogRepository.observePlaylistVideos(playlistId),
    downloadController.observeAllDownloads(),
    isRefreshing,
    sortOption
  ) { summary, videos, downloads, refreshing, sort ->
    val completedIds = downloads
      .asSequence()
      .filter { it.status == DownloadStatus.COMPLETED }
      .map { it.videoId }
      .toSet()

    PlaylistDetailUiState(
      playlist = summary,
      videos = sort.sortVideos(videos),
      sortOption = sort,
      downloadedVideoIds = completedIds,
      isRefreshing = refreshing
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = PlaylistDetailUiState()
  )

  init {
    viewModelScope.launch {
      catalogRepository.refreshPlaylistDetail(playlistId)
    }
  }

  fun selectSortOption(option: MediaSortOption) {
    sortOption.value = option
  }

  fun refresh() {
    viewModelScope.launch {
      isRefreshing.value = true
      catalogRepository.refreshPlaylistDetail(playlistId)
      isRefreshing.value = false
    }
  }
}

@HiltViewModel
class SearchViewModel @Inject constructor(
  private val catalogRepository: CatalogRepository,
  downloadController: DownloadController
) : ViewModel() {

  private val _query = MutableStateFlow("")
  val query: StateFlow<String> = _query.asStateFlow()

  private val _sortOption = MutableStateFlow(MediaSortOption.PUBLISH_DATE_DESC)
  val sortOption: StateFlow<MediaSortOption> = _sortOption.asStateFlow()

  @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
  val results: StateFlow<List<VideoItem>> = combine(
    _query
      .debounce(180L)
      .flatMapLatest { q -> catalogRepository.searchVideos(q) },
    _sortOption
  ) { items, sort ->
    sort.sortVideos(items)
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = emptyList()
  )

  val downloadedVideoIds: StateFlow<Set<String>> = downloadController.observeAllDownloads()
    .combine(_query) { downloads, _ ->
      downloads
        .asSequence()
        .filter { it.status == DownloadStatus.COMPLETED }
        .map { it.videoId }
        .toSet()
    }
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = emptySet()
    )

  fun updateQuery(newQuery: String) {
    _query.value = newQuery
  }

  fun selectSortOption(option: MediaSortOption) {
    _sortOption.value = option
  }
}

@Immutable
data class VideoDetailUiState(
  val video: VideoItem? = null,
  val downloads: List<DownloadRecord> = emptyList(),
  val preferences: UserPreferences = UserPreferences(),
  val probedSizes: Map<DownloadFormat, Long> = emptyMap(),
  val isProbingSizes: Boolean = false,
  val isYouTubeActive: Boolean = false,
  val youTubeStartPositionMs: Long = 0L,
  val showYouTubeFallbackNotice: Boolean = false
) {
  val hasCompletedLocalCopy: Boolean
    get() = downloads.any { it.status == DownloadStatus.COMPLETED }

  /**
   * Default to embedded YouTube playback when GeoIP resolves outside Mainland China (CN) and
   * no local offline file has been downloaded yet (FR-P3 keeps local copies offline-first).
   */
  val prefersYouTubeDefault: Boolean
    get() = !hasCompletedLocalCopy && preferences.prefersYouTubePlayback
}

private data class DownloadProbeState(
  val probedSizes: Map<DownloadFormat, Long> = emptyMap(),
  val isProbing: Boolean = false
)

private data class YouTubeStageState(
  val isActive: Boolean = false,
  val startPositionMs: Long = 0L,
  val showFallbackNotice: Boolean = false
)

@HiltViewModel
class VideoDetailViewModel @Inject constructor(
  savedStateHandle: SavedStateHandle,
  catalogRepository: CatalogRepository,
  private val preferencesRepository: PreferencesRepository,
  private val downloadDao: DownloadDao,
  private val playbackProgressDao: PlaybackProgressDao,
  private val downloadController: DownloadController,
  private val playerController: PlayerController
) : ViewModel() {

  private val videoId: String = checkNotNull(savedStateHandle["videoId"])
  private val probeState = MutableStateFlow(DownloadProbeState())
  private val youTubeStage = MutableStateFlow(YouTubeStageState())

  val playerState: StateFlow<PlayerUiState> = playerController.uiState
  val playerFlow: StateFlow<Player?> = playerController.playerFlow

  val uiState: StateFlow<VideoDetailUiState> = combine(
    catalogRepository.observeVideoById(videoId),
    downloadController.observeDownloadsForVideo(videoId),
    preferencesRepository.preferencesFlow,
    probeState,
    youTubeStage
  ) { video, downloads, prefs, probe, yt ->
    VideoDetailUiState(
      video = video,
      downloads = downloads,
      preferences = prefs,
      probedSizes = probe.probedSizes,
      isProbingSizes = probe.isProbing,
      isYouTubeActive = yt.isActive,
      youTubeStartPositionMs = yt.startPositionMs,
      showYouTubeFallbackNotice = yt.showFallbackNotice
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = VideoDetailUiState()
  )

  init {
    viewModelScope.launch {
      preferencesRepository.refreshGeoIpIfNeeded()
    }
  }

  fun probeSizesIfNeeded() {
    val video = uiState.value.video ?: return
    val currentProbe = probeState.value
    if (currentProbe.probedSizes.isNotEmpty() || currentProbe.isProbing) return
    viewModelScope.launch {
      probeState.update { it.copy(isProbing = true) }
      val sizes = downloadController.probeFormatSizes(video)
      probeState.update { DownloadProbeState(probedSizes = sizes, isProbing = false) }
    }
  }

  fun playVideo(audioOnly: Boolean = false) {
    val video = uiState.value.video ?: return
    youTubeStage.update {
      it.copy(isActive = false, showFallbackNotice = false)
    }
    playerController.playVideo(video = video, audioOnly = audioOnly)
  }

  fun playYouTube() {
    val video = uiState.value.video ?: return
    viewModelScope.launch {
      youTubeStage.update { it.copy(showFallbackNotice = false) }
      // Flush and stop ExoPlayer first so audio never overlaps and resume position is up to date
      playerController.stopAndCloseSuspend()
      val now = System.currentTimeMillis()
      val resumeMs = withContext(Dispatchers.IO) {
        downloadDao.touchLastPlayedForVideo(video.id, now)
        val saved = playbackProgressDao.getProgress(video.id)
        saved?.let { progress ->
          if (progress.durationMs > 0L && progress.positionMs >= progress.durationMs - 5_000L) {
            0L
          } else {
            progress.positionMs.coerceAtLeast(0L)
          }
        } ?: 0L
      }
      youTubeStage.value = YouTubeStageState(
        isActive = true,
        startPositionMs = resumeMs,
        showFallbackNotice = false
      )
    }
  }

  fun onYouTubeProgress(positionMs: Long, durationMs: Long) {
    if (positionMs <= 0L && durationMs <= 0L) return
    val now = System.currentTimeMillis()
    viewModelScope.launch(Dispatchers.IO) {
      playbackProgressDao.upsertProgress(
        PlaybackProgressEntity(
          videoId = videoId,
          positionMs = positionMs,
          durationMs = durationMs,
          lastPlayedAtEpochMs = now
        )
      )
      downloadDao.touchLastPlayedForVideo(videoId, now)
    }
  }

  fun onYouTubePlaybackError() {
    val video = uiState.value.video ?: return
    if (!youTubeStage.value.isActive) return
    youTubeStage.update {
      it.copy(isActive = false, showFallbackNotice = true)
    }
    playerController.playVideo(video = video, audioOnly = false)
  }

  fun togglePlayPause() = playerController.togglePlayPause()

  fun skipBackward() = playerController.seekBy(-PlayerUiState.SKIP_INCREMENT_MS)

  fun skipForward() = playerController.seekBy(PlayerUiState.SKIP_INCREMENT_MS)

  fun seekTo(positionMs: Long) = playerController.seekTo(positionMs)

  fun cycleSpeed() = playerController.cyclePlaybackSpeed()

  fun startDownload(format: DownloadFormat) {
    val video = uiState.value.video ?: return
    val probed = probeState.value.probedSizes[format]
    viewModelScope.launch {
      downloadController.requestDownload(
        video = video,
        format = format,
        preProbedBytes = probed
      )
    }
  }
}
