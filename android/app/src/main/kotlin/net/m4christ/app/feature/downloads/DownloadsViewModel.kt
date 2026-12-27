package net.m4christ.app.feature.downloads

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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.m4christ.app.core.model.DownloadRecord
import net.m4christ.app.core.player.PlayerController
import net.m4christ.app.core.storage.DownloadController

enum class DownloadsGroupTab {
  VIDEO,
  AUDIO
}

@Immutable
data class DownloadsUiState(
  val selectedTab: DownloadsGroupTab = DownloadsGroupTab.VIDEO,
  val videoDownloads: List<DownloadRecord> = emptyList(),
  val audioDownloads: List<DownloadRecord> = emptyList(),
  val isSelectionMode: Boolean = false,
  val selectedKeys: Set<String> = emptySet()
) {
  val currentItems: List<DownloadRecord>
    get() = if (selectedTab == DownloadsGroupTab.VIDEO) videoDownloads else audioDownloads
}

@HiltViewModel
class DownloadsViewModel @Inject constructor(
  private val downloadController: DownloadController,
  private val playerController: PlayerController
) : ViewModel() {

  private val selectedTab = MutableStateFlow(DownloadsGroupTab.VIDEO)
  private val isSelectionMode = MutableStateFlow(false)
  private val selectedKeys = MutableStateFlow<Set<String>>(emptySet())

  val uiState: StateFlow<DownloadsUiState> = combine(
    selectedTab,
    downloadController.observeAllDownloads(),
    isSelectionMode,
    selectedKeys
  ) { tab, all, selectionMode, keys ->
    val videos = all.filter { !it.format.isAudio }
    val audios = all.filter { it.format.isAudio }
    val validKeys = keys.intersect(all.map { it.key }.toSet())
    DownloadsUiState(
      selectedTab = tab,
      videoDownloads = videos,
      audioDownloads = audios,
      isSelectionMode = selectionMode,
      selectedKeys = validKeys
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = DownloadsUiState()
  )

  fun selectTab(tab: DownloadsGroupTab) {
    selectedTab.value = tab
  }

  fun toggleSelectionMode() {
    val next = !isSelectionMode.value
    isSelectionMode.value = next
    if (!next) {
      selectedKeys.value = emptySet()
    }
  }

  fun toggleItemSelected(key: String) {
    selectedKeys.update { current ->
      if (key in current) current - key else current + key
    }
  }

  fun playDownloaded(record: DownloadRecord) {
    playerController.playDownloadedRecord(record)
  }

  fun pauseDownload(key: String) {
    viewModelScope.launch { downloadController.pauseDownload(key) }
  }

  fun resumeDownload(key: String) {
    viewModelScope.launch { downloadController.resumeDownload(key) }
  }

  fun deleteSingle(key: String) {
    viewModelScope.launch { downloadController.deleteDownloads(listOf(key)) }
  }

  fun deleteSelected() {
    val keysToDelete = selectedKeys.value.toList()
    if (keysToDelete.isEmpty()) return
    viewModelScope.launch {
      downloadController.deleteDownloads(keysToDelete)
      selectedKeys.value = emptySet()
      isSelectionMode.value = false
    }
  }
}
