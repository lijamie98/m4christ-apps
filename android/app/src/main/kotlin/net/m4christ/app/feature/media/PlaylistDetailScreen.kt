package net.m4christ.app.feature.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.m4christ.app.R
import net.m4christ.app.core.model.MediaSortOption
import net.m4christ.app.core.ui.components.MediaSortBar
import net.m4christ.app.core.ui.components.VerticalVideoRowCard

@Composable
fun PlaylistDetailScreen(
  onOpenVideo: (String) -> Unit,
  viewModel: PlaylistDetailViewModel = hiltViewModel()
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()

  PlaylistDetailScreenContent(
    state = state,
    onSelectSortOption = viewModel::selectSortOption,
    onRefresh = viewModel::refresh,
    onOpenVideo = onOpenVideo
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreenContent(
  state: PlaylistDetailUiState,
  onSelectSortOption: (MediaSortOption) -> Unit = {},
  onRefresh: () -> Unit = {},
  onOpenVideo: (String) -> Unit = {}
) {
  PullToRefreshBox(
    isRefreshing = state.isRefreshing,
    onRefresh = onRefresh,
    modifier = Modifier.fillMaxSize()
  ) {
    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(bottom = 12.dp)
    ) {
      state.playlist?.let { summary ->
        item(key = "playlist_header") {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 8.dp)
          ) {
            Text(
              text = summary.title,
              style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
              text = stringResource(R.string.media_video_count, state.videos.size),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary
            )
            if (summary.description.isNotBlank()) {
              Spacer(modifier = Modifier.height(4.dp))
              Text(
                text = summary.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }
        }
      }

      if (state.videos.size > 1) {
        item(key = "playlist_detail_sort_bar") {
          MediaSortBar(
            selectedSort = state.sortOption,
            onSelectSort = onSelectSortOption,
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 4.dp)
          )
        }
      }

      items(items = state.videos, key = { it.id }) { video ->
        VerticalVideoRowCard(
          video = video,
          isDownloaded = video.id in state.downloadedVideoIds,
          showPlaylistName = false,
          onClick = { onOpenVideo(video.id) }
        )
      }
    }
  }
}
