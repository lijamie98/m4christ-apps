package net.m4christ.app.core.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.m4christ.app.core.database.CatalogDao
import net.m4christ.app.core.database.DownloadDao
import net.m4christ.app.core.database.PlaybackProgressDao
import net.m4christ.app.core.database.PlaybackProgressEntity
import net.m4christ.app.core.datastore.PreferencesRepository
import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.model.ChineseScriptConverter
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.model.DownloadRecord
import net.m4christ.app.core.model.VideoItem

@Immutable
data class PlayerUiState(
  val currentVideoId: String? = null,
  val title: String = "",
  val playlistName: String = "",
  val artworkUrl: String = "",
  val isPlaying: Boolean = false,
  val isBuffering: Boolean = false,
  val isAudioOnly: Boolean = false,
  val isLocalFile: Boolean = false,
  val playbackSpeed: Float = 1.0f,
  val positionMs: Long = 0L,
  val durationMs: Long = 0L
) {
  val hasActiveMedia: Boolean
    get() = !currentVideoId.isNullOrBlank()

  companion object {
    val AVAILABLE_SPEEDS: List<Float> = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    const val SKIP_INCREMENT_MS: Long = 15_000L
  }
}

@Singleton
class PlayerController @Inject constructor(
  @ApplicationContext private val context: Context,
  private val catalogDao: CatalogDao,
  private val downloadDao: DownloadDao,
  private val playbackProgressDao: PlaybackProgressDao,
  private val preferencesRepository: PreferencesRepository
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val controllerMutex = Mutex()
  private var mediaController: MediaController? = null
  private var activeVideoItem: VideoItem? = null
  private var progressJob: Job? = null
  private var activeLanguage: AppLanguage = AppLanguage.SIMPLIFIED_CHINESE

  private val _uiState = MutableStateFlow(PlayerUiState())
  val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

  init {
    scope.launch {
      preferencesRepository.preferencesFlow
        .map { it.language }
        .distinctUntilChanged()
        .collect { lang ->
          activeLanguage = lang
          _uiState.update { current ->
            if (!current.hasActiveMedia) {
              current
            } else {
              current.copy(
                title = ChineseScriptConverter.convert(current.title, lang),
                playlistName = ChineseScriptConverter.convert(current.playlistName, lang)
              )
            }
          }
        }
    }
  }

  private val _playerFlow = MutableStateFlow<Player?>(null)
  val playerFlow: StateFlow<Player?> = _playerFlow.asStateFlow()

  private val playerListener = object : Player.Listener {
    override fun onIsPlayingChanged(isPlaying: Boolean) {
      syncSnapshotFromPlayer()
      if (!isPlaying) {
        persistCurrentPositionAsync()
      }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
      syncSnapshotFromPlayer()
      if (playbackState == Player.STATE_ENDED) {
        persistCurrentPositionAsync()
      }
    }

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
      _uiState.update { it.copy(playbackSpeed = playbackParameters.speed) }
    }
  }

  private suspend fun ensureController(): MediaController = controllerMutex.withLock {
    mediaController?.let { return@withLock it }
    val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
    val built = MediaController.Builder(context, token).buildAsync().await()
    built.addListener(playerListener)
    mediaController = built
    _playerFlow.value = built
    startProgressTicker()
    built
  }

  fun playVideo(
    video: VideoItem,
    audioOnly: Boolean = false,
    preferredLocalFormat: DownloadFormat? = null
  ) {
    scope.launch {
      val controller = runCatching { ensureController() }.getOrNull() ?: return@launch
      persistCurrentPositionSuspend()

      activeVideoItem = video
      val now = System.currentTimeMillis()
      launch(Dispatchers.IO) {
        downloadDao.touchLastPlayedForVideo(video.id, now)
      }

      val completedLocal = kotlinx.coroutines.withContext(Dispatchers.IO) {
        downloadDao.getCompletedDownloadsForVideo(video.id)
          .map { it.toDomain() }
          .filter { File(it.localFilePath).exists() }
      }

      val resolvedSource = resolveMediaSource(
        video = video,
        completedDownloads = completedLocal,
        audioOnly = audioOnly,
        preferredLocalFormat = preferredLocalFormat
      )

      val savedProgress = kotlinx.coroutines.withContext(Dispatchers.IO) {
        playbackProgressDao.getProgress(video.id)
      }
      val resumeMs = savedProgress?.let { progress ->
        if (progress.durationMs > 0L && progress.positionMs >= progress.durationMs - 5_000L) {
          0L
        } else {
          progress.positionMs.coerceAtLeast(0L)
        }
      } ?: 0L

      val localizedTitle = ChineseScriptConverter.convert(video.title, activeLanguage)
      val localizedPlaylist = ChineseScriptConverter.convert(video.playlistName, activeLanguage)
      val fallbackArtist = ChineseScriptConverter.convert("認識基督", activeLanguage)

      val metadata = MediaMetadata.Builder()
        .setTitle(localizedTitle)
        .setArtist(localizedPlaylist.ifBlank { fallbackArtist })
        .setArtworkUri(
          video.thumbnailUrl.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
        )
        .build()

      val mediaItem = MediaItem.Builder()
        .setMediaId(video.id)
        .setUri(resolvedSource.uri)
        .setMediaMetadata(metadata)
        .build()

      _uiState.update {
        it.copy(
          currentVideoId = video.id,
          title = localizedTitle,
          playlistName = localizedPlaylist,
          artworkUrl = video.thumbnailLowUrl.ifBlank { video.thumbnailUrl },
          isAudioOnly = resolvedSource.isAudioOnly,
          isLocalFile = resolvedSource.isLocal,
          positionMs = resumeMs
        )
      }

      controller.setMediaItem(mediaItem, resumeMs)
      controller.prepare()
      controller.play()
    }
  }

  fun playDownloadedRecord(record: DownloadRecord) {
    scope.launch {
      val file = File(record.localFilePath)
      val cachedVideo = kotlinx.coroutines.withContext(Dispatchers.IO) {
        catalogDao.getVideoById(record.videoId)?.toDomain()
      }
      if (cachedVideo != null && file.exists()) {
        playVideo(
          video = cachedVideo,
          audioOnly = record.format.isAudio,
          preferredLocalFormat = record.format
        )
        return@launch
      }

      if (!file.exists()) return@launch
      val controller = runCatching { ensureController() }.getOrNull() ?: return@launch
      persistCurrentPositionSuspend()
      activeVideoItem = cachedVideo

      val now = System.currentTimeMillis()
      launch(Dispatchers.IO) {
        downloadDao.touchLastPlayedForVideo(record.videoId, now)
      }
      val savedProgress = kotlinx.coroutines.withContext(Dispatchers.IO) {
        playbackProgressDao.getProgress(record.videoId)
      }
      val resumeMs = savedProgress?.positionMs?.coerceAtLeast(0L) ?: 0L

      val localizedTitle = ChineseScriptConverter.convert(record.title, activeLanguage)
      val localizedPlaylist = ChineseScriptConverter.convert(record.playlistName, activeLanguage)
      val fallbackArtist = ChineseScriptConverter.convert("認識基督", activeLanguage)

      val metadata = MediaMetadata.Builder()
        .setTitle(localizedTitle)
        .setArtist(localizedPlaylist.ifBlank { fallbackArtist })
        .setArtworkUri(
          record.thumbnailLowUrl.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
        )
        .build()

      val mediaItem = MediaItem.Builder()
        .setMediaId(record.videoId)
        .setUri(Uri.fromFile(file))
        .setMediaMetadata(metadata)
        .build()

      _uiState.update {
        it.copy(
          currentVideoId = record.videoId,
          title = localizedTitle,
          playlistName = localizedPlaylist,
          artworkUrl = record.thumbnailLowUrl,
          isAudioOnly = record.format.isAudio,
          isLocalFile = true,
          positionMs = resumeMs
        )
      }

      controller.setMediaItem(mediaItem, resumeMs)
      controller.prepare()
      controller.play()
    }
  }

  fun togglePlayPause() {
    val controller = mediaController ?: return
    if (controller.isPlaying) {
      controller.pause()
    } else {
      if (controller.playbackState == Player.STATE_ENDED) {
        controller.seekTo(0L)
      }
      controller.play()
    }
  }

  fun seekBy(deltaMs: Long) {
    val controller = mediaController ?: return
    val duration = controller.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
    val target = (controller.currentPosition + deltaMs).coerceIn(0L, duration)
    controller.seekTo(target)
    syncSnapshotFromPlayer()
  }

  fun seekTo(positionMs: Long) {
    val controller = mediaController ?: return
    controller.seekTo(positionMs.coerceAtLeast(0L))
    syncSnapshotFromPlayer()
  }

  fun cyclePlaybackSpeed() {
    val current = _uiState.value.playbackSpeed
    val speeds = PlayerUiState.AVAILABLE_SPEEDS
    val currentIndex = speeds.indexOfFirst { kotlin.math.abs(it - current) < 0.05f }
    val nextSpeed = speeds[(currentIndex + 1) % speeds.size]
    setPlaybackSpeed(nextSpeed)
  }

  fun setPlaybackSpeed(speed: Float) {
    val controller = mediaController ?: return
    controller.setPlaybackSpeed(speed)
    _uiState.update { it.copy(playbackSpeed = speed) }
  }

  fun stopAndClose() {
    scope.launch {
      stopAndCloseSuspend()
    }
  }

  suspend fun stopAndCloseSuspend() {
    kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
      persistCurrentPositionSuspend()
      mediaController?.stop()
      mediaController?.clearMediaItems()
      activeVideoItem = null
      _uiState.value = PlayerUiState()
    }
  }

  private fun startProgressTicker() {
    progressJob?.cancel()
    var ticksSinceSave = 0
    progressJob = scope.launch {
      while (isActive) {
        delay(1_000L)
        val controller = mediaController ?: continue
        if (_uiState.value.hasActiveMedia) {
          syncSnapshotFromPlayer()
          if (controller.isPlaying) {
            ticksSinceSave++
            if (ticksSinceSave >= 5) {
              ticksSinceSave = 0
              persistCurrentPositionSuspend()
            }
          }
        }
      }
    }
  }

  private fun syncSnapshotFromPlayer() {
    val controller = mediaController ?: return
    val duration = controller.duration.takeIf { it > 0L } ?: _uiState.value.durationMs
    val position = controller.currentPosition.coerceAtLeast(0L)
    _uiState.update {
      it.copy(
        isPlaying = controller.isPlaying,
        isBuffering = controller.playbackState == Player.STATE_BUFFERING,
        positionMs = position,
        durationMs = duration
      )
    }
  }

  private fun persistCurrentPositionAsync() {
    scope.launch { persistCurrentPositionSuspend() }
  }

  private suspend fun persistCurrentPositionSuspend() {
    val controller = mediaController ?: return
    val videoId = _uiState.value.currentVideoId ?: return
    val position = controller.currentPosition.coerceAtLeast(0L)
    val duration = controller.duration.coerceAtLeast(0L)
    if (position <= 0L && duration <= 0L) return
    val now = System.currentTimeMillis()
    kotlinx.coroutines.withContext(Dispatchers.IO) {
      playbackProgressDao.upsertProgress(
        PlaybackProgressEntity(
          videoId = videoId,
          positionMs = position,
          durationMs = duration,
          lastPlayedAtEpochMs = now
        )
      )
      downloadDao.touchLastPlayedForVideo(videoId, now)
    }
  }

  private data class ResolvedSource(
    val uri: Uri,
    val isLocal: Boolean,
    val isAudioOnly: Boolean
  )

  /**
   * FR-P3: Automatically prefers locally downloaded files on disk over network streaming.
   * Online streaming always uses SD (`videoUrl`); HD is only available for offline downloads.
   */
  private fun resolveMediaSource(
    video: VideoItem,
    completedDownloads: List<DownloadRecord>,
    audioOnly: Boolean,
    preferredLocalFormat: DownloadFormat? = null
  ): ResolvedSource {
    if (audioOnly) {
      val localMp3 = completedDownloads.firstOrNull { it.format == DownloadFormat.AUDIO_MP3 }
      if (localMp3 != null) {
        return ResolvedSource(
          uri = Uri.fromFile(File(localMp3.localFilePath)),
          isLocal = true,
          isAudioOnly = true
        )
      }
      val localAny = completedDownloads.firstOrNull()
      if (localAny != null) {
        return ResolvedSource(
          uri = Uri.fromFile(File(localAny.localFilePath)),
          isLocal = true,
          isAudioOnly = true
        )
      }
      val streamAudioUrl = video.downloadMp3Url.ifBlank { video.videoUrl }
      return ResolvedSource(
        uri = Uri.parse(streamAudioUrl),
        isLocal = false,
        isAudioOnly = true
      )
    }

    val preferredLocalVideo = preferredLocalFormat?.let { fmt ->
      completedDownloads.firstOrNull { it.format == fmt }
    }
      ?: completedDownloads.firstOrNull { it.format == DownloadFormat.VIDEO_HD }
      ?: completedDownloads.firstOrNull { it.format == DownloadFormat.VIDEO_SD }

    if (preferredLocalVideo != null) {
      return ResolvedSource(
        uri = Uri.fromFile(File(preferredLocalVideo.localFilePath)),
        isLocal = true,
        isAudioOnly = false
      )
    }

    val streamUrl = video.videoUrl.ifBlank { video.videoUrlHd }
    return ResolvedSource(
      uri = Uri.parse(streamUrl),
      isLocal = false,
      isAudioOnly = false
    )
  }
}
