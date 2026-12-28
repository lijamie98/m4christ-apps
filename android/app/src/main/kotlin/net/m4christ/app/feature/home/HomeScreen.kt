package net.m4christ.app.feature.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.m4christ.app.R
import net.m4christ.app.core.model.ChannelSectionItem
import net.m4christ.app.core.model.VideoItem
import net.m4christ.app.core.ui.components.HomeUpdateBannerCard
import net.m4christ.app.core.ui.components.HorizontalVideoCard
import net.m4christ.app.core.update.AvailableAppUpdate

/**
 * Modular Home feed block definitions so Schedule (聚会时间) & Articles (文章) blocks
 * can be inserted in Phase 1.2 without restructuring HomeScreen (§5.2, §5.8).
 */
private sealed interface HomeFeedBlock {
  val key: String

  data object BrandHero : HomeFeedBlock {
    override val key: String = "brand_hero"
  }

  data class UpdateBanner(val update: AvailableAppUpdate) : HomeFeedBlock {
    override val key: String = "update_banner_${update.latestVersionCode}"
  }

  data object QuickEntries : HomeFeedBlock {
    override val key: String = "quick_entries"
  }

  data class VideoCarousel(
    override val key: String,
    val title: String,
    val videos: List<VideoItem>,
    val playlistIdToOpen: String? = null
  ) : HomeFeedBlock
}

@Composable
fun HomeScreen(
  onNavigateToMedia: () -> Unit,
  onNavigateToDownloads: () -> Unit,
  onOpenPlaylist: (String) -> Unit,
  onOpenVideo: (String) -> Unit,
  viewModel: HomeViewModel = hiltViewModel()
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current

  HomeScreenContent(
    state = state,
    onRefresh = viewModel::refresh,
    onNavigateToMedia = onNavigateToMedia,
    onNavigateToDownloads = onNavigateToDownloads,
    onOpenPlaylist = onOpenPlaylist,
    onOpenVideo = onOpenVideo,
    onInstallUpdate = { update -> viewModel.installUpdate(context, update) },
    onDismissUpdate = viewModel::dismissUpdate
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreenContent(
  state: HomeUiState,
  onRefresh: () -> Unit = {},
  onNavigateToMedia: () -> Unit = {},
  onNavigateToDownloads: () -> Unit = {},
  onOpenPlaylist: (String) -> Unit = {},
  onOpenVideo: (String) -> Unit = {},
  onInstallUpdate: (AvailableAppUpdate) -> Unit = {},
  onDismissUpdate: (AvailableAppUpdate) -> Unit = {}
) {
  val blocks = buildList {
    add(HomeFeedBlock.BrandHero)
    state.promptedOptionalUpdate?.let { optionalUpdate ->
      add(HomeFeedBlock.UpdateBanner(optionalUpdate))
    }
    add(HomeFeedBlock.QuickEntries)
    if (state.latestVideos.isNotEmpty()) {
      add(
        HomeFeedBlock.VideoCarousel(
          key = "latest_videos",
          title = stringResource(R.string.home_latest_videos),
          videos = state.latestVideos,
          playlistIdToOpen = null
        )
      )
    }
    state.featuredSections.forEach { section: ChannelSectionItem ->
      add(
        HomeFeedBlock.VideoCarousel(
          key = "section_${section.id}",
          title = section.title,
          videos = section.videos,
          playlistIdToOpen = section.playlistId
        )
      )
    }
  }

  PullToRefreshBox(
    isRefreshing = state.isRefreshing,
    onRefresh = onRefresh,
    modifier = Modifier.fillMaxSize()
  ) {
    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
      if (state.isOfflineOrError) {
        item(key = "offline_banner") {
          OfflineCachedBanner(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
      }

      items(items = blocks, key = { it.key }) { block ->
        when (block) {
          HomeFeedBlock.BrandHero -> BrandHeroCard(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
          )

          is HomeFeedBlock.UpdateBanner -> HomeUpdateBannerCard(
            update = block.update,
            language = state.language,
            onInstallUpdate = onInstallUpdate,
            onDismissUpdate = onDismissUpdate,
            modifier = Modifier.padding(horizontal = 16.dp)
          )

          HomeFeedBlock.QuickEntries -> QuickEntriesSection(
            onNavigateToMedia = onNavigateToMedia,
            onNavigateToDownloads = onNavigateToDownloads,
            modifier = Modifier.padding(horizontal = 16.dp)
          )

          is HomeFeedBlock.VideoCarousel -> VideoCarouselBlock(
            title = block.title,
            videos = block.videos,
            downloadedVideoIds = state.downloadedVideoIds,
            onOpenVideo = onOpenVideo,
            onViewAll = if (block.playlistIdToOpen != null) {
              { onOpenPlaylist(block.playlistIdToOpen) }
            } else {
              onNavigateToMedia
            }
          )
        }
      }
    }
  }
}

@Composable
private fun BrandHeroCard(modifier: Modifier = Modifier) {
  Card(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.secondaryContainer
    )
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 18.dp, vertical = 16.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
      Image(
        painter = painterResource(R.drawable.m4christ_logo),
        contentDescription = stringResource(R.string.app_name),
        contentScale = ContentScale.Fit,
        modifier = Modifier.size(84.dp)
      )
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        Surface(
          shape = RoundedCornerShape(6.dp),
          color = MaterialTheme.colorScheme.tertiaryContainer
        ) {
          Text(
            text = stringResource(R.string.home_mission_overline),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
          )
        }
        Text(
          text = stringResource(R.string.home_mission),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSecondaryContainer
        )
      }
    }
  }
}

@Composable
private fun QuickEntriesSection(
  onNavigateToMedia: () -> Unit,
  onNavigateToDownloads: () -> Unit,
  modifier: Modifier = Modifier
) {
  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    QuickEntryCard(
      icon = Icons.Default.VideoLibrary,
      title = stringResource(R.string.home_quick_media_title),
      description = stringResource(R.string.home_quick_media_desc),
      onClick = onNavigateToMedia
    )
    QuickEntryCard(
      icon = Icons.Default.Download,
      title = stringResource(R.string.home_quick_downloads_title),
      description = stringResource(R.string.home_quick_downloads_desc),
      onClick = onNavigateToDownloads
    )
  }
}

@Composable
private fun QuickEntryCard(
  icon: ImageVector,
  title: String,
  description: String,
  onClick: () -> Unit
) {
  Card(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick),
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.surface
    ),
    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.size(48.dp)
      ) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onPrimaryContainer,
          modifier = Modifier.padding(12.dp)
        )
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
          text = description,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
      Icon(
        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.tertiary
      )
    }
  }
}

@Composable
fun VideoCarouselBlock(
  title: String,
  videos: List<VideoItem>,
  downloadedVideoIds: Set<String>,
  onOpenVideo: (String) -> Unit,
  onViewAll: (() -> Unit)? = null
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f)
      )
      if (onViewAll != null) {
        TextButton(onClick = onViewAll) {
          Text(text = stringResource(R.string.home_view_all))
        }
      }
    }
    LazyRow(
      contentPadding = PaddingValues(horizontal = 16.dp),
      horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      items(items = videos, key = { it.id }) { video ->
        HorizontalVideoCard(
          video = video,
          isDownloaded = video.id in downloadedVideoIds,
          onClick = { onOpenVideo(video.id) }
        )
      }
    }
  }
}

@Composable
fun OfflineCachedBanner(modifier: Modifier = Modifier) {
  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(10.dp),
    color = MaterialTheme.colorScheme.surfaceVariant
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      Icon(
        imageVector = Icons.Default.CloudOff,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(18.dp)
      )
      Text(
        text = stringResource(R.string.media_offline_cached_banner),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
  }
}
