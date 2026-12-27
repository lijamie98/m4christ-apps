package net.m4christ.app.feature.media

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Sd
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import net.m4christ.app.R
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.model.DownloadRecord
import net.m4christ.app.core.model.DownloadStatus
import net.m4christ.app.core.model.Formatters
import net.m4christ.app.core.model.VideoItem
import net.m4christ.app.core.player.PlayerUiState
import net.m4christ.app.core.player.YouTubeEmbedPlayer

@Composable
fun VideoDetailScreen(
  onFullscreenChanged: (Boolean) -> Unit = {},
  viewModel: VideoDetailViewModel = hiltViewModel()
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val playerState by viewModel.playerState.collectAsStateWithLifecycle()
  val player by viewModel.playerFlow.collectAsStateWithLifecycle()

  VideoDetailScreenContent(
    state = state,
    playerState = playerState,
    player = player,
    onPlayVideo = { audioOnly -> viewModel.playVideo(audioOnly = audioOnly) },
    onPlayYouTube = viewModel::playYouTube,
    onYouTubeProgress = viewModel::onYouTubeProgress,
    onYouTubeError = viewModel::onYouTubePlaybackError,
    onTogglePlayPause = viewModel::togglePlayPause,
    onSkipBackward = viewModel::skipBackward,
    onSkipForward = viewModel::skipForward,
    onSeekTo = viewModel::seekTo,
    onCycleSpeed = viewModel::cycleSpeed,
    onProbeSizesIfNeeded = viewModel::probeSizesIfNeeded,
    onStartDownload = viewModel::startDownload,
    onFullscreenChanged = onFullscreenChanged
  )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VideoDetailScreenContent(
  state: VideoDetailUiState,
  playerState: PlayerUiState,
  player: Player? = null,
  onPlayVideo: (Boolean) -> Unit = {},
  onPlayYouTube: () -> Unit = {},
  onYouTubeProgress: (Long, Long) -> Unit = { _, _ -> },
  onYouTubeError: () -> Unit = {},
  onTogglePlayPause: () -> Unit = {},
  onSkipBackward: () -> Unit = {},
  onSkipForward: () -> Unit = {},
  onSeekTo: (Long) -> Unit = {},
  onCycleSpeed: () -> Unit = {},
  onProbeSizesIfNeeded: () -> Unit = {},
  onStartDownload: (DownloadFormat) -> Unit = {},
  onFullscreenChanged: (Boolean) -> Unit = {}
) {
  var showDownloadSheet by remember { mutableStateOf(false) }
  var isFullscreen by rememberSaveable { mutableStateOf(false) }
  val scrollState = rememberScrollState()

  fun updateFullscreen(target: Boolean) {
    if (isFullscreen != target) {
      isFullscreen = target
      onFullscreenChanged(target)
    }
  }

  val video = state.video
  if (video == null) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      CircularProgressIndicator()
    }
    return
  }

  val isThisVideoActive = !state.isYouTubeActive && playerState.currentVideoId == video.id
  val isVideoStagePlaying = state.isYouTubeActive || (isThisVideoActive && !playerState.isAudioOnly)

  // Automatically exit fullscreen if user switches to audio-only or stops video playback
  LaunchedEffect(isVideoStagePlaying) {
    if (!isVideoStagePlaying && isFullscreen) {
      updateFullscreen(false)
    }
  }

  BackHandler(enabled = isFullscreen) {
    updateFullscreen(false)
  }

  FullscreenSystemBarsAndOrientationEffect(
    isFullscreen = isFullscreen,
    onDisposedWhileFullscreen = { onFullscreenChanged(false) }
  )

  // BoxWithConstraints provides finite viewportHeight so toggling fullscreen resizes
  // VideoStageHeader in place without unmounting/reloading YouTube WebView or ExoPlayer PlayerView.
  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val viewportHeight = maxHeight

    Column(
      modifier = Modifier
        .fillMaxSize()
        .then(
          if (isFullscreen) {
            Modifier.background(Color.Black)
          } else {
            Modifier.verticalScroll(scrollState)
          }
        )
    ) {
      VideoStageHeader(
        video = video,
        isYouTubeActive = state.isYouTubeActive,
        youTubeStartPositionMs = state.youTubeStartPositionMs,
        isActiveInPlayer = isThisVideoActive,
        isFullscreen = isFullscreen,
        playerState = playerState,
        player = player,
        onStartPlayback = {
          if (state.prefersYouTubeDefault) {
            onPlayYouTube()
          } else {
            onPlayVideo(false)
          }
        },
        onToggleFullscreen = { updateFullscreen(!isFullscreen) },
        onTogglePlayPause = onTogglePlayPause,
        onSkipBackward = onSkipBackward,
        onSkipForward = onSkipForward,
        onSeekTo = onSeekTo,
        onCycleSpeed = onCycleSpeed,
        onYouTubeProgress = onYouTubeProgress,
        onYouTubeError = onYouTubeError,
        modifier = if (isFullscreen) {
          Modifier
            .fillMaxWidth()
            .height(viewportHeight)
        } else {
          Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
        }
      )

      if (!isFullscreen) {
        if (isThisVideoActive) {
          InlinePlayerControlsCard(
            playerState = playerState,
            onTogglePlayPause = onTogglePlayPause,
            onSkipBackward = onSkipBackward,
            onSkipForward = onSkipForward,
            onSeekTo = onSeekTo,
            onCycleSpeed = onCycleSpeed,
            onEnterFullscreen = if (!playerState.isAudioOnly) {
              { updateFullscreen(true) }
            } else {
              null
            },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
          )
        } else if (state.isYouTubeActive) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.End
          ) {
            AssistChip(
              onClick = { updateFullscreen(true) },
              leadingIcon = {
                Icon(
                  imageVector = Icons.Default.Fullscreen,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp)
                )
              },
              label = { Text(text = stringResource(R.string.player_fullscreen_label)) }
            )
          }
        }

        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          if (state.showYouTubeFallbackNotice) {
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.tertiaryContainer,
              modifier = Modifier.fillMaxWidth()
            ) {
              Text(
                text = stringResource(R.string.video_youtube_fallback_notice),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
              )
            }
          }

          Text(
            text = video.title,
            style = MaterialTheme.typography.titleLarge
          )

          if (video.playlistName.isNotBlank()) {
            Text(
              text = video.playlistName,
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary
            )
          }

          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            val streamOrLocalLabel = stringResource(
              if (state.hasCompletedLocalCopy) {
                R.string.video_play_local
              } else {
                R.string.video_play_stream
              }
            )

            if (state.prefersYouTubeDefault) {
              Button(onClick = onPlayYouTube) {
                Icon(
                  imageVector = Icons.Default.SmartDisplay,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(text = stringResource(R.string.video_play_youtube))
              }

              FilledTonalButton(onClick = { onPlayVideo(false) }) {
                Icon(
                  imageVector = Icons.Default.PlayArrow,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(text = streamOrLocalLabel)
              }
            } else {
              Button(onClick = { onPlayVideo(false) }) {
                Icon(
                  imageVector = Icons.Default.PlayArrow,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(text = streamOrLocalLabel)
              }

              FilledTonalButton(onClick = onPlayYouTube) {
                Icon(
                  imageVector = Icons.Default.SmartDisplay,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(text = stringResource(R.string.video_play_youtube))
              }
            }

            FilledTonalButton(onClick = { onPlayVideo(true) }) {
              Icon(
                imageVector = Icons.Default.Headphones,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
              )
              Spacer(modifier = Modifier.size(6.dp))
              Text(text = stringResource(R.string.video_play_audio_only))
            }

            OutlinedButton(
              onClick = {
                showDownloadSheet = true
                onProbeSizesIfNeeded()
              }
            ) {
              Icon(
                imageVector = Icons.Default.Download,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
              )
              Spacer(modifier = Modifier.size(6.dp))
              Text(text = stringResource(R.string.video_download))
            }
          }

          // Live download status badges for this sermon if any exist
          state.downloads.forEach { record ->
            DownloadStatusInlineRow(record = record)
          }

          if (video.description.isNotBlank()) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            Text(
              text = stringResource(R.string.video_description_header),
              style = MaterialTheme.typography.titleMedium
            )
            Text(
              text = video.description,
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }

          Spacer(modifier = Modifier.height(24.dp))
        }
      }
    }
  }

  if (showDownloadSheet && !isFullscreen) {
    ModalBottomSheet(onDismissRequest = { showDownloadSheet = false }) {
      DownloadFormatPickerSheet(
        defaultFormat = state.preferences.defaultDownloadFormat,
        probedSizes = state.probedSizes,
        isProbing = state.isProbingSizes,
        existingDownloads = state.downloads.associateBy { it.format },
        onPickFormat = { format ->
          showDownloadSheet = false
          onStartDownload(format)
        }
      )
    }
  }
}

@Composable
private fun VideoStageHeader(
  video: VideoItem,
  isYouTubeActive: Boolean,
  youTubeStartPositionMs: Long,
  isActiveInPlayer: Boolean,
  isFullscreen: Boolean,
  playerState: PlayerUiState,
  player: Player?,
  onStartPlayback: () -> Unit,
  onToggleFullscreen: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onSkipBackward: () -> Unit,
  onSkipForward: () -> Unit,
  onSeekTo: (Long) -> Unit,
  onCycleSpeed: () -> Unit,
  onYouTubeProgress: (Long, Long) -> Unit,
  onYouTubeError: () -> Unit,
  modifier: Modifier = Modifier
) {
  var showFullscreenControls by remember { mutableStateOf(true) }
  var controlsInteractionTick by remember { mutableIntStateOf(0) }

  LaunchedEffect(isFullscreen) {
    if (isFullscreen) {
      showFullscreenControls = true
      controlsInteractionTick++
    }
  }

  LaunchedEffect(isFullscreen, showFullscreenControls, playerState.isPlaying, controlsInteractionTick) {
    if (isFullscreen && !isYouTubeActive && showFullscreenControls && playerState.isPlaying) {
      delay(4_000L)
      showFullscreenControls = false
    }
  }

  Box(
    modifier = modifier.background(Color.Black),
    contentAlignment = Alignment.Center
  ) {
    if (isYouTubeActive) {
      YouTubeEmbedPlayer(
        videoId = video.id,
        initialPositionMs = youTubeStartPositionMs,
        onProgress = onYouTubeProgress,
        onPlaybackError = onYouTubeError,
        modifier = Modifier.fillMaxSize()
      )
      // Placed at top-right so it never overlaps YouTube's bottom seek bar or settings controls
      FullscreenCornerButton(
        isFullscreen = isFullscreen,
        onClick = onToggleFullscreen,
        modifier = Modifier
          .align(Alignment.TopEnd)
          .then(
            if (isFullscreen) {
              Modifier.windowInsetsPadding(WindowInsets.displayCutout)
            } else {
              Modifier
            }
          )
          .padding(6.dp)
      )
    } else if (isActiveInPlayer && !playerState.isAudioOnly) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .then(
            if (isFullscreen) {
              Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
              ) {
                showFullscreenControls = !showFullscreenControls
                controlsInteractionTick++
              }
            } else {
              Modifier
            }
          ),
        contentAlignment = Alignment.Center
      ) {
        if (player != null) {
          AndroidView(
            factory = { ctx ->
              PlayerView(ctx).apply {
                useController = false
                this.player = player
              }
            },
            update = { view ->
              if (view.player !== player) {
                view.player = player
              }
            },
            modifier = Modifier.fillMaxSize()
          )
        }
        if (playerState.isBuffering) {
          CircularProgressIndicator(color = Color.White)
        }

        if (isFullscreen) {
          if (showFullscreenControls || !playerState.isPlaying) {
            ExoFullscreenControlsOverlay(
              title = video.title,
              playerState = playerState,
              onTogglePlayPause = {
                controlsInteractionTick++
                onTogglePlayPause()
              },
              onSkipBackward = {
                controlsInteractionTick++
                onSkipBackward()
              },
              onSkipForward = {
                controlsInteractionTick++
                onSkipForward()
              },
              onSeekTo = { posMs ->
                controlsInteractionTick++
                onSeekTo(posMs)
              },
              onCycleSpeed = {
                controlsInteractionTick++
                onCycleSpeed()
              },
              onExitFullscreen = onToggleFullscreen,
              modifier = Modifier.fillMaxSize()
            )
          }
        } else {
          FullscreenCornerButton(
            isFullscreen = false,
            onClick = onToggleFullscreen,
            modifier = Modifier
              .align(Alignment.BottomEnd)
              .padding(6.dp)
          )
        }
      }
    } else {
      AsyncImage(
        model = video.thumbnailUrl.ifBlank { video.thumbnailLowUrl },
        contentDescription = video.title,
        contentScale = ContentScale.Crop,
        modifier = Modifier
          .fillMaxSize()
          .clickable(onClick = onStartPlayback)
      )
      Surface(
        onClick = onStartPlayback,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
        modifier = Modifier.size(64.dp)
      ) {
        Icon(
          imageVector = Icons.Default.PlayArrow,
          contentDescription = stringResource(R.string.player_play),
          tint = MaterialTheme.colorScheme.onPrimary,
          modifier = Modifier.padding(14.dp)
        )
      }
    }
  }
}

@Composable
private fun FullscreenCornerButton(
  isFullscreen: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier
) {
  IconButton(
    onClick = onClick,
    modifier = modifier
  ) {
    Box(
      modifier = Modifier
        .size(36.dp)
        .background(Color.Black.copy(alpha = 0.62f), CircleShape),
      contentAlignment = Alignment.Center
    ) {
      Icon(
        imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
        contentDescription = stringResource(
          if (isFullscreen) R.string.player_exit_fullscreen else R.string.player_enter_fullscreen
        ),
        tint = Color.White,
        modifier = Modifier.size(22.dp)
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExoFullscreenControlsOverlay(
  title: String,
  playerState: PlayerUiState,
  onTogglePlayPause: () -> Unit,
  onSkipBackward: () -> Unit,
  onSkipForward: () -> Unit,
  onSeekTo: (Long) -> Unit,
  onCycleSpeed: () -> Unit,
  onExitFullscreen: () -> Unit,
  modifier: Modifier = Modifier
) {
  Box(
    modifier = modifier
      .background(Color.Black.copy(alpha = 0.45f))
      .windowInsetsPadding(WindowInsets.displayCutout)
      .padding(horizontal = 20.dp, vertical = 12.dp)
  ) {
    // Top header: title
    Text(
      text = title,
      style = MaterialTheme.typography.titleMedium,
      color = Color.White,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier
        .align(Alignment.TopStart)
        .fillMaxWidth()
        .padding(end = 48.dp, top = 4.dp)
    )

    // Center transport controls: -15s, Play/Pause, +15s
    Row(
      modifier = Modifier.align(Alignment.Center),
      horizontalArrangement = Arrangement.spacedBy(28.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      IconButton(onClick = onSkipBackward) {
        Icon(
          imageVector = Icons.Default.Replay10,
          contentDescription = stringResource(R.string.player_rewind_15),
          tint = Color.White,
          modifier = Modifier.size(34.dp)
        )
      }
      Surface(
        onClick = onTogglePlayPause,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(60.dp)
      ) {
        Icon(
          imageVector = if (playerState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
          contentDescription = stringResource(
            if (playerState.isPlaying) R.string.player_pause else R.string.player_play
          ),
          tint = MaterialTheme.colorScheme.onPrimary,
          modifier = Modifier.padding(14.dp)
        )
      }
      IconButton(onClick = onSkipForward) {
        Icon(
          imageVector = Icons.Default.Forward10,
          contentDescription = stringResource(R.string.player_forward_15),
          tint = Color.White,
          modifier = Modifier.size(34.dp)
        )
      }
    }

    // Bottom bar: seek slider, timestamps, speed/quality chips, and Exit Fullscreen button
    Column(
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .fillMaxWidth()
    ) {
      val duration = playerState.durationMs.coerceAtLeast(1L)
      val sliderFraction = (playerState.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

      Slider(
        value = sliderFraction,
        onValueChange = { frac ->
          if (playerState.durationMs > 0L) {
            onSeekTo((frac * playerState.durationMs).toLong())
          }
        },
        colors = SliderDefaults.colors(
          thumbColor = Color.White,
          activeTrackColor = MaterialTheme.colorScheme.primary,
          inactiveTrackColor = Color.White.copy(alpha = 0.35f)
        ),
        modifier = Modifier.fillMaxWidth()
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          text = "${Formatters.formatDurationMs(playerState.positionMs)} / ${Formatters.formatDurationMs(playerState.durationMs)}",
          style = MaterialTheme.typography.labelLarge,
          color = Color.White
        )

        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          AssistChip(
            onClick = onCycleSpeed,
            colors = AssistChipDefaults.assistChipColors(
              containerColor = Color.Black.copy(alpha = 0.55f),
              labelColor = Color.White
            ),
            label = {
              Text(
                text = stringResource(
                  R.string.player_speed_label,
                  playerState.playbackSpeed.toString().removeSuffix(".0")
                )
              )
            }
          )

          IconButton(onClick = onExitFullscreen) {
            Icon(
              imageVector = Icons.Default.FullscreenExit,
              contentDescription = stringResource(R.string.player_exit_fullscreen),
              tint = Color.White,
              modifier = Modifier.size(26.dp)
            )
          }
        }
      }
    }
  }
}

@Composable
private fun FullscreenSystemBarsAndOrientationEffect(
  isFullscreen: Boolean,
  onDisposedWhileFullscreen: () -> Unit
) {
  val context = LocalContext.current
  var appliedFullscreenToWindow by remember { mutableStateOf(false) }

  DisposableEffect(isFullscreen) {
    val activity = context.findHostActivity()
    if (isFullscreen) {
      appliedFullscreenToWindow = true
      if (activity != null) {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        setWindowFullscreenSystemBars(activity, fullscreen = true)
      }
    } else if (appliedFullscreenToWindow) {
      appliedFullscreenToWindow = false
      if (activity != null) {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        setWindowFullscreenSystemBars(activity, fullscreen = false)
      }
    }

    onDispose {
      if (isFullscreen) {
        onDisposedWhileFullscreen()
        if (activity != null) {
          activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
          setWindowFullscreenSystemBars(activity, fullscreen = false)
        }
      }
    }
  }
}

private fun setWindowFullscreenSystemBars(activity: Activity, fullscreen: Boolean) {
  val window = activity.window ?: return
  val controller = WindowCompat.getInsetsController(window, window.decorView)
  if (fullscreen) {
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    controller.systemBarsBehavior =
      WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    controller.hide(WindowInsetsCompat.Type.systemBars())
  } else {
    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    controller.show(WindowInsetsCompat.Type.systemBars())
  }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
  is Activity -> this
  is ContextWrapper -> baseContext.findHostActivity()
  else -> null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InlinePlayerControlsCard(
  playerState: PlayerUiState,
  onTogglePlayPause: () -> Unit,
  onSkipBackward: () -> Unit,
  onSkipForward: () -> Unit,
  onSeekTo: (Long) -> Unit,
  onCycleSpeed: () -> Unit,
  onEnterFullscreen: (() -> Unit)? = null,
  modifier: Modifier = Modifier
) {
  Card(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.surfaceVariant
    )
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      val duration = playerState.durationMs.coerceAtLeast(1L)
      val sliderFraction = (playerState.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

      Slider(
        value = sliderFraction,
        onValueChange = { frac ->
          if (playerState.durationMs > 0L) {
            onSeekTo((frac * playerState.durationMs).toLong())
          }
        },
        modifier = Modifier.fillMaxWidth()
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Text(
          text = Formatters.formatDurationMs(playerState.positionMs),
          style = MaterialTheme.typography.labelMedium
        )
        Text(
          text = Formatters.formatDurationMs(playerState.durationMs),
          style = MaterialTheme.typography.labelMedium
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
      ) {
        IconButton(onClick = onSkipBackward) {
          Icon(
            imageVector = Icons.Default.Replay10,
            contentDescription = stringResource(R.string.player_rewind_15),
            modifier = Modifier.size(28.dp)
          )
        }
        Surface(
          onClick = onTogglePlayPause,
          shape = CircleShape,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(52.dp)
        ) {
          Icon(
            imageVector = if (playerState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
            contentDescription = stringResource(
              if (playerState.isPlaying) R.string.player_pause else R.string.player_play
            ),
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.padding(12.dp)
          )
        }
        IconButton(onClick = onSkipForward) {
          Icon(
            imageVector = Icons.Default.Forward10,
            contentDescription = stringResource(R.string.player_forward_15),
            modifier = Modifier.size(28.dp)
          )
        }
      }

      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        AssistChip(
          onClick = onCycleSpeed,
          label = {
            Text(
              text = stringResource(
                R.string.player_speed_label,
                playerState.playbackSpeed.toString().removeSuffix(".0")
              )
            )
          }
        )

        if (onEnterFullscreen != null) {
          AssistChip(
            onClick = onEnterFullscreen,
            leadingIcon = {
              Icon(
                imageVector = Icons.Default.Fullscreen,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
              )
            },
            label = { Text(text = stringResource(R.string.player_fullscreen_label)) }
          )
        }
      }
    }
  }
}

@Composable
private fun DownloadStatusInlineRow(record: DownloadRecord) {
  Surface(
    shape = RoundedCornerShape(10.dp),
    color = MaterialTheme.colorScheme.secondaryContainer,
    modifier = Modifier.fillMaxWidth()
  ) {
    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
      val statusLabel = when (record.status) {
        DownloadStatus.COMPLETED ->
          "${record.format.code} • ${stringResource(R.string.video_downloaded_badge)} (${Formatters.formatBytes(record.downloadedBytes)})"
        DownloadStatus.DOWNLOADING ->
          "${record.format.code} • ${stringResource(R.string.download_in_progress, record.progressPercent)}"
        DownloadStatus.QUEUED ->
          "${record.format.code} • ${stringResource(R.string.download_queued)}"
        DownloadStatus.PAUSED ->
          "${record.format.code} • ${stringResource(R.string.download_paused)}"
        DownloadStatus.FAILED ->
          "${record.format.code} • ${stringResource(R.string.download_failed)}"
      }
      Text(
        text = statusLabel,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSecondaryContainer
      )
      if (record.status == DownloadStatus.DOWNLOADING) {
        Spacer(modifier = Modifier.height(6.dp))
        LinearProgressIndicator(
          progress = { record.progressPercent / 100f },
          modifier = Modifier.fillMaxWidth()
        )
      }
    }
  }
}

@Composable
private fun DownloadFormatPickerSheet(
  defaultFormat: DownloadFormat,
  probedSizes: Map<DownloadFormat, Long>,
  isProbing: Boolean,
  existingDownloads: Map<DownloadFormat, DownloadRecord>,
  onPickFormat: (DownloadFormat) -> Unit
) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 20.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    Text(
      text = stringResource(R.string.download_picker_title),
      style = MaterialTheme.typography.titleLarge
    )
    if (isProbing) {
      Text(
        text = stringResource(R.string.download_picker_probing),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }

    val options = listOf(
      Triple(
        DownloadFormat.VIDEO_SD,
        stringResource(R.string.download_format_sd),
        stringResource(R.string.download_format_sd_desc)
      ),
      Triple(
        DownloadFormat.VIDEO_HD,
        stringResource(R.string.download_format_hd),
        stringResource(R.string.download_format_hd_desc)
      ),
      Triple(
        DownloadFormat.AUDIO_MP3,
        stringResource(R.string.download_format_mp3),
        stringResource(R.string.download_format_mp3_desc)
      )
    )

    options.forEach { (format, label, desc) ->
      val existing = existingDownloads[format]
      val isCompleted = existing?.status == DownloadStatus.COMPLETED
      val sizeText = probedSizes[format]?.let { Formatters.formatBytes(it) }

      Card(
        modifier = Modifier
          .fillMaxWidth()
          .clickable(enabled = !isCompleted) { onPickFormat(format) },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
          containerColor = if (format == defaultFormat) {
            MaterialTheme.colorScheme.primaryContainer
          } else {
            MaterialTheme.colorScheme.surfaceVariant
          }
        )
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Icon(
            imageVector = when (format) {
              DownloadFormat.VIDEO_SD -> Icons.Default.Sd
              DownloadFormat.VIDEO_HD -> Icons.Default.HighQuality
              DownloadFormat.AUDIO_MP3 -> Icons.Default.AudioFile
            },
            contentDescription = null
          )
          Column(modifier = Modifier.weight(1f)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Text(
                text = label,
                style = MaterialTheme.typography.titleSmall
              )
              if (sizeText != null) {
                Text(
                  text = sizeText,
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.primary
                )
              }
            }
            Text(
              text = if (isCompleted) {
                stringResource(R.string.download_already_exists)
              } else {
                desc
              },
              style = MaterialTheme.typography.bodyMedium
            )
          }
          if (isCompleted) {
            Icon(
              imageVector = Icons.Default.CheckCircle,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.tertiary
            )
          }
        }
      }
    }

    Spacer(modifier = Modifier.height(20.dp))
  }
}
