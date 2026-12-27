package net.m4christ.app.feature.downloads

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import net.m4christ.app.core.model.DownloadRecord
import net.m4christ.app.core.model.DownloadStatus
import net.m4christ.app.core.model.Formatters

@Composable
fun DownloadsScreen(
  onOpenVideoDetail: (String) -> Unit,
  viewModel: DownloadsViewModel = hiltViewModel()
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()

  DownloadsScreenContent(
    state = state,
    onSelectTab = viewModel::selectTab,
    onToggleSelectionMode = viewModel::toggleSelectionMode,
    onToggleItemSelected = viewModel::toggleItemSelected,
    onPlayDownloaded = viewModel::playDownloaded,
    onPauseDownload = viewModel::pauseDownload,
    onResumeDownload = viewModel::resumeDownload,
    onDeleteSingle = viewModel::deleteSingle,
    onDeleteSelected = viewModel::deleteSelected,
    onOpenVideoDetail = onOpenVideoDetail
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreenContent(
  state: DownloadsUiState,
  onSelectTab: (DownloadsGroupTab) -> Unit = {},
  onToggleSelectionMode: () -> Unit = {},
  onToggleItemSelected: (String) -> Unit = {},
  onPlayDownloaded: (DownloadRecord) -> Unit = {},
  onPauseDownload: (String) -> Unit = {},
  onResumeDownload: (String) -> Unit = {},
  onDeleteSingle: (String) -> Unit = {},
  onDeleteSelected: () -> Unit = {},
  onOpenVideoDetail: (String) -> Unit = {}
) {
  var pendingDeleteKeys by remember { mutableStateOf<List<String>?>(null) }

  Column(modifier = Modifier.fillMaxSize()) {
    PrimaryTabRow(selectedTabIndex = state.selectedTab.ordinal) {
      Tab(
        selected = state.selectedTab == DownloadsGroupTab.VIDEO,
        onClick = { onSelectTab(DownloadsGroupTab.VIDEO) },
        text = {
          Text(
            text = stringResource(R.string.downloads_tab_video, state.videoDownloads.size)
          )
        }
      )
      Tab(
        selected = state.selectedTab == DownloadsGroupTab.AUDIO,
        onClick = { onSelectTab(DownloadsGroupTab.AUDIO) },
        text = {
          Text(
            text = stringResource(R.string.downloads_tab_audio, state.audioDownloads.size)
          )
        }
      )
    }

    if (state.currentItems.isNotEmpty()) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        if (state.isSelectionMode) {
          Text(
            text = stringResource(R.string.downloads_selected_count, state.selectedKeys.size),
            style = MaterialTheme.typography.labelLarge
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.selectedKeys.isNotEmpty()) {
              Button(
                onClick = { pendingDeleteKeys = state.selectedKeys.toList() },
                colors = ButtonDefaults.buttonColors(
                  containerColor = MaterialTheme.colorScheme.error
                )
              ) {
                Text(
                  text = stringResource(
                    R.string.downloads_delete_selected,
                    state.selectedKeys.size
                  )
                )
              }
            }
            TextButton(onClick = onToggleSelectionMode) {
              Text(text = stringResource(R.string.action_cancel))
            }
          }
        } else {
          Spacer(modifier = Modifier.width(1.dp))
          FilledTonalButton(onClick = onToggleSelectionMode) {
            Icon(
              imageVector = Icons.Default.Checklist,
              contentDescription = null,
              modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(R.string.downloads_multi_select))
          }
        }
      }
    }

    if (state.currentItems.isEmpty()) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(24.dp),
        contentAlignment = Alignment.Center
      ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Text(
            text = stringResource(
              if (state.selectedTab == DownloadsGroupTab.VIDEO) {
                R.string.downloads_empty_video
              } else {
                R.string.downloads_empty_audio
              }
            ),
            style = MaterialTheme.typography.titleMedium
          )
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = stringResource(R.string.downloads_empty_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        items(items = state.currentItems, key = { it.key }) { record ->
          val dismissState = rememberSwipeToDismissBoxState()
          LaunchedEffect(dismissState.currentValue) {
            if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
              if (!state.isSelectionMode) {
                pendingDeleteKeys = listOf(record.key)
              }
              dismissState.snapTo(SwipeToDismissBoxValue.Settled)
            }
          }
          SwipeToDismissBox(
            state = dismissState,
            enableDismissFromStartToEnd = false,
            enableDismissFromEndToStart = !state.isSelectionMode,
            backgroundContent = {
              Box(
                modifier = Modifier
                  .fillMaxSize()
                  .clip(RoundedCornerShape(12.dp))
                  .background(MaterialTheme.colorScheme.errorContainer)
                  .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterEnd
              ) {
                Icon(
                  imageVector = Icons.Default.Delete,
                  contentDescription = stringResource(R.string.action_delete),
                  tint = MaterialTheme.colorScheme.onErrorContainer
                )
              }
            }
          ) {
            DownloadItemCard(
              record = record,
              isSelectionMode = state.isSelectionMode,
              isSelected = record.key in state.selectedKeys,
              onClick = {
                when {
                  state.isSelectionMode -> onToggleItemSelected(record.key)
                  record.status == DownloadStatus.COMPLETED -> onPlayDownloaded(record)
                  else -> onOpenVideoDetail(record.videoId)
                }
              },
              onLongClick = {
                if (!state.isSelectionMode) {
                  onToggleSelectionMode()
                }
                onToggleItemSelected(record.key)
              },
              onPause = { onPauseDownload(record.key) },
              onResume = { onResumeDownload(record.key) },
              onDelete = { pendingDeleteKeys = listOf(record.key) }
            )
          }
        }
      }
    }
  }

  pendingDeleteKeys?.let { keys ->
    AlertDialog(
      onDismissRequest = { pendingDeleteKeys = null },
      title = { Text(text = stringResource(R.string.downloads_delete_confirm_title)) },
      text = {
        Text(text = stringResource(R.string.downloads_delete_confirm_message, keys.size))
      },
      confirmButton = {
        Button(
          onClick = {
            if (state.isSelectionMode && keys.size == state.selectedKeys.size) {
              onDeleteSelected()
            } else {
              keys.forEach { onDeleteSingle(it) }
            }
            pendingDeleteKeys = null
          },
          colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error
          )
        ) {
          Text(text = stringResource(R.string.action_delete))
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingDeleteKeys = null }) {
          Text(text = stringResource(R.string.action_cancel))
        }
      }
    )
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadItemCard(
  record: DownloadRecord,
  isSelectionMode: Boolean,
  isSelected: Boolean,
  onClick: () -> Unit,
  onLongClick: () -> Unit,
  onPause: () -> Unit,
  onResume: () -> Unit,
  onDelete: () -> Unit
) {
  Card(
    modifier = Modifier
      .fillMaxWidth()
      .combinedClickable(
        onClick = onClick,
        onLongClick = onLongClick
      ),
    shape = RoundedCornerShape(12.dp),
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.surface
    ),
    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
  ) {
    Column(modifier = Modifier.padding(10.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
      ) {
        if (isSelectionMode) {
          Checkbox(
            checked = isSelected,
            onCheckedChange = { onClick() }
          )
        }

        Box(
          modifier = Modifier
            .width(104.dp)
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
          AsyncImage(
            model = record.thumbnailLowUrl,
            contentDescription = record.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
          )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = record.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
          )
          Spacer(modifier = Modifier.height(4.dp))
          val sizeBytes = if (record.status == DownloadStatus.COMPLETED) {
            record.downloadedBytes
          } else {
            record.totalBytes
          }
          val dateStr = Formatters.formatEpochDate(record.createdAtEpochMs)
          Text(
            text = "${record.format.code} • ${Formatters.formatBytes(sizeBytes)} • $dateStr",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }

        if (!isSelectionMode) {
          when (record.status) {
            DownloadStatus.COMPLETED -> {
              IconButton(onClick = onClick) {
                Icon(
                  imageVector = Icons.Default.PlayArrow,
                  contentDescription = stringResource(R.string.player_play),
                  tint = MaterialTheme.colorScheme.primary
                )
              }
            }
            DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
              IconButton(onClick = onPause) {
                Icon(
                  imageVector = Icons.Default.Pause,
                  contentDescription = stringResource(R.string.downloads_action_pause)
                )
              }
            }
            DownloadStatus.PAUSED, DownloadStatus.FAILED -> {
              IconButton(onClick = onResume) {
                Icon(
                  imageVector = Icons.Default.Refresh,
                  contentDescription = stringResource(R.string.downloads_action_resume)
                )
              }
            }
          }
          IconButton(onClick = onDelete) {
            Icon(
              imageVector = Icons.Default.Delete,
              contentDescription = stringResource(R.string.action_delete),
              tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
      }

      if (record.status != DownloadStatus.COMPLETED) {
        Spacer(modifier = Modifier.height(8.dp))
        val statusText = when (record.status) {
          DownloadStatus.DOWNLOADING ->
            stringResource(R.string.download_in_progress, record.progressPercent)
          DownloadStatus.QUEUED ->
            stringResource(R.string.download_queued)
          DownloadStatus.PAUSED ->
            stringResource(R.string.download_paused)
          DownloadStatus.FAILED ->
            stringResource(R.string.download_failed)
          DownloadStatus.COMPLETED -> ""
        }
        Text(
          text = statusText,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(4.dp))
        LinearProgressIndicator(
          progress = { record.progressPercent / 100f },
          modifier = Modifier.fillMaxWidth()
        )
      }
    }
  }
}
