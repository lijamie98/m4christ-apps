package net.m4christ.app.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import net.m4christ.app.R
import net.m4christ.app.core.player.PlayerUiState

@Composable
fun MiniPlayerBar(
  state: PlayerUiState,
  onOpenCurrentVideo: (String) -> Unit,
  onTogglePlayPause: () -> Unit,
  onSkipForward: () -> Unit,
  onStopAndClose: () -> Unit,
  modifier: Modifier = Modifier
) {
  val videoId = state.currentVideoId ?: return
  Surface(
    modifier = modifier
      .fillMaxWidth()
      .clickable { onOpenCurrentVideo(videoId) },
    tonalElevation = 4.dp,
    shadowElevation = 2.dp,
    color = MaterialTheme.colorScheme.secondaryContainer
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
      } else {
        0f
      }
      LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier.fillMaxWidth()
      )
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        AsyncImage(
          model = state.artworkUrl,
          contentDescription = null,
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .size(width = 56.dp, height = 36.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
          Text(
            text = state.title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          val badge = when {
            state.isLocalFile -> stringResource(R.string.player_local_file)
            state.isAudioOnly -> stringResource(R.string.video_play_audio_only)
            else -> stringResource(R.string.player_quality_sd)
          }
          Text(
            text = badge,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1
          )
        }
        IconButton(onClick = onTogglePlayPause) {
          Icon(
            imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
            contentDescription = stringResource(
              if (state.isPlaying) R.string.player_pause else R.string.player_play
            )
          )
        }
        IconButton(onClick = onSkipForward) {
          Icon(
            imageVector = Icons.Default.Forward10,
            contentDescription = stringResource(R.string.player_forward_15)
          )
        }
        IconButton(onClick = onStopAndClose) {
          Icon(
            imageVector = Icons.Default.Close,
            contentDescription = stringResource(R.string.player_stop_close)
          )
        }
      }
    }
  }
}
