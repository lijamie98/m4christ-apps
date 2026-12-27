package net.m4christ.app.feature.media

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import net.m4christ.app.R
import net.m4christ.app.core.model.MediaSortOption
import net.m4christ.app.core.model.PlaylistSummary
import net.m4christ.app.core.ui.components.MediaSortBar
import net.m4christ.app.feature.home.OfflineCachedBanner
import net.m4christ.app.feature.home.VideoCarouselBlock

@Composable
fun MediaScreen(
  onOpenPlaylist: (String) -> Unit,
  onOpenVideo: (String) -> Unit,
  viewModel: MediaViewModel = hiltViewModel()
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()

  MediaScreenContent(
    state = state,
    onSelectTab = viewModel::selectTab,
    onSelectSortOption = viewModel::selectSortOption,
    onRefresh = viewModel::refresh,
    onOpenPlaylist = onOpenPlaylist,
    onOpenVideo = onOpenVideo
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaScreenContent(
  state: MediaUiState,
  onSelectTab: (MediaBrowseTab) -> Unit = {},
  onSelectSortOption: (MediaSortOption) -> Unit = {},
  onRefresh: () -> Unit = {},
  onOpenPlaylist: (String) -> Unit = {},
  onOpenVideo: (String) -> Unit = {}
) {
  Column(modifier = Modifier.fillMaxSize()) {
    PrimaryTabRow(selectedTabIndex = state.selectedTab.ordinal) {
      Tab(
        selected = state.selectedTab == MediaBrowseTab.SECTIONS,
        onClick = { onSelectTab(MediaBrowseTab.SECTIONS) },
        text = { Text(text = stringResource(R.string.media_tab_sections)) }
      )
      Tab(
        selected = state.selectedTab == MediaBrowseTab.PLAYLISTS,
        onClick = { onSelectTab(MediaBrowseTab.PLAYLISTS) },
        text = { Text(text = stringResource(R.string.media_tab_playlists)) }
      )
    }

    PullToRefreshBox(
      isRefreshing = state.isRefreshing,
      onRefresh = onRefresh,
      modifier = Modifier.fillMaxSize()
    ) {
      when (state.selectedTab) {
        MediaBrowseTab.SECTIONS -> {
          if (state.sections.isEmpty() && !state.isRefreshing) {
            EmptyCatalogView(onRetry = onRefresh)
          } else {
            LazyColumn(
              modifier = Modifier.fillMaxSize(),
              contentPadding = PaddingValues(vertical = 12.dp),
              verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
              if (state.isOfflineOrError) {
                item(key = "offline_banner") {
                  OfflineCachedBanner(modifier = Modifier.padding(horizontal = 16.dp))
                }
              }
              items(items = state.sections, key = { it.id }) { section ->
                VideoCarouselBlock(
                  title = section.title,
                  videos = section.videos,
                  downloadedVideoIds = state.downloadedVideoIds,
                  onOpenVideo = onOpenVideo,
                  onViewAll = { onOpenPlaylist(section.playlistId) }
                )
              }
            }
          }
        }

        MediaBrowseTab.PLAYLISTS -> {
          if (state.playlists.isEmpty() && !state.isRefreshing) {
            EmptyCatalogView(onRetry = onRefresh)
          } else {
            LazyColumn(
              modifier = Modifier.fillMaxSize(),
              contentPadding = PaddingValues(bottom = 12.dp)
            ) {
              if (state.isOfflineOrError) {
                item(key = "offline_banner") {
                  OfflineCachedBanner(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                  )
                }
              }
              item(key = "playlist_sort_bar") {
                MediaSortBar(
                  selectedSort = state.sortOption,
                  onSelectSort = onSelectSortOption,
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                )
              }
              items(items = state.playlists, key = { it.id }) { playlist ->
                PlaylistRowItem(
                  playlist = playlist,
                  onClick = { onOpenPlaylist(playlist.id) }
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PlaylistRowItem(
  playlist: PlaylistSummary,
  onClick: () -> Unit
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick)
      .padding(horizontal = 10.dp, vertical = 3.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Box(
      modifier = Modifier
        .width(140.dp)
        .aspectRatio(16f / 9f)
        .clip(RoundedCornerShape(7.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant),
      contentAlignment = Alignment.Center
    ) {
      if (playlist.coverThumbnailLowUrl.isNotBlank()) {
        AsyncImage(
          model = playlist.coverThumbnailLowUrl,
          contentDescription = playlist.title,
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize()
        )
      } else {
        Icon(
          imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    }
    Spacer(modifier = Modifier.width(10.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = playlist.title,
        style = MaterialTheme.typography.titleSmall,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
      )
      if (playlist.videoCount > 0 || playlist.formattedLatestDate.isNotEmpty()) {
        Spacer(modifier = Modifier.height(2.dp))
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          if (playlist.videoCount > 0) {
            Text(
              text = stringResource(R.string.media_video_count, playlist.videoCount),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary
            )
          }
          if (playlist.formattedLatestDate.isNotEmpty()) {
            Text(
              text = playlist.formattedLatestDate,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
      }
      if (playlist.description.isNotBlank()) {
        Text(
          text = playlist.description,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
      }
    }
  }
}

@Composable
private fun EmptyCatalogView(onRetry: () -> Unit) {
  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(24.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally
  ) {
    Text(
      text = stringResource(R.string.media_empty_title),
      style = MaterialTheme.typography.titleMedium
    )
    Spacer(modifier = Modifier.height(6.dp))
    Text(
      text = stringResource(R.string.media_empty_desc),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.height(16.dp))
    Button(onClick = onRetry) {
      Text(text = stringResource(R.string.action_retry))
    }
  }
}
