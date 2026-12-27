package net.m4christ.app.ui

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Density
import java.util.Locale
import net.m4christ.app.core.model.ChannelSectionItem
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.model.DownloadRecord
import net.m4christ.app.core.model.DownloadStatus
import net.m4christ.app.core.model.PlaylistSummary
import net.m4christ.app.core.model.VideoItem
import net.m4christ.app.core.ui.theme.M4ChristTheme

object TestFixtures {
  const val MB: Long = 1024L * 1024L
  const val GB: Long = 1024L * MB

  fun sampleVideo(
    id: String = "vid-1",
    title: String = "聖言與祈禱：認識耶穌基督",
    description: String = "透過分享福音，引導更多人認識耶穌基督並在信仰中成長。",
    playlistId: String = "pl-1",
    playlistName: String = "聖言與祈禱",
    publishedAtEpochMs: Long = 1_766_620_800_000L,
    available: Boolean = true
  ): VideoItem = VideoItem(
    id = id,
    title = title,
    description = description,
    publishedAtEpochMs = publishedAtEpochMs,
    thumbnailUrl = "",
    thumbnailLowUrl = "",
    available = available,
    playlistId = playlistId,
    playlistName = playlistName,
    videoUrl = "https://video.m4christ.net/mp4_low/$id.mp4",
    videoUrlHd = "https://video.m4christ.net/mp4/$id.mp4",
    downloadSdUrl = "https://www.m4christ.net/download/sd/$id",
    downloadHdUrl = "https://www.m4christ.net/download/hd/$id",
    downloadMp3Url = "https://www.m4christ.net/download/mp3/$id"
  )

  fun sampleSection(
    id: String = "sec-1",
    playlistId: String = "pl-1",
    title: String = "主日講道精選",
    videos: List<VideoItem> = listOf(sampleVideo())
  ): ChannelSectionItem = ChannelSectionItem(
    id = id,
    type = "singleplaylist",
    playlistId = playlistId,
    title = title,
    description = "",
    sortOrder = 0,
    videos = videos
  )

  fun samplePlaylistSummary(
    id: String = "pl-1",
    title: String = "聖言與祈禱",
    description: String = "每週主日聖言分享與禱告系列",
    videoCount: Int = 12
  ): PlaylistSummary = PlaylistSummary(
    id = id,
    title = title,
    description = description,
    videoCount = videoCount,
    coverThumbnailLowUrl = ""
  )

  fun sampleDownloadRecord(
    videoId: String = "vid-1",
    title: String = "聖言與祈禱：認識耶穌基督",
    playlistName: String = "聖言與祈禱",
    format: DownloadFormat = DownloadFormat.VIDEO_SD,
    status: DownloadStatus = DownloadStatus.COMPLETED,
    totalBytes: Long = 80L * MB,
    downloadedBytes: Long = 80L * MB,
    createdAtEpochMs: Long = 1_766_620_800_000L,
    lastPlayedAtEpochMs: Long? = null
  ): DownloadRecord = DownloadRecord(
    key = DownloadRecord.buildKey(videoId, format),
    videoId = videoId,
    title = title,
    playlistName = playlistName,
    thumbnailLowUrl = "",
    format = format,
    sourceUrl = "https://www.m4christ.net/download/${format.code.lowercase()}/$videoId",
    localFilePath = "/data/user/0/net.m4christ.app/files/downloads/$videoId.${format.extension}",
    totalBytes = totalBytes,
    downloadedBytes = downloadedBytes,
    status = status,
    createdAtEpochMs = createdAtEpochMs,
    lastPlayedAtEpochMs = lastPlayedAtEpochMs
  )
}

@Composable
fun LocalizedTestTheme(
  locale: Locale = Locale.SIMPLIFIED_CHINESE,
  darkTheme: Boolean = false,
  fontScale: Float = 1.0f,
  content: @Composable () -> Unit
) {
  val baseContext = LocalContext.current
  val baseDensity = LocalDensity.current
  val config = Configuration(baseContext.resources.configuration).apply {
    setLocale(locale)
    this.fontScale = fontScale
  }
  val localizedContext = baseContext.createConfigurationContext(config)

  CompositionLocalProvider(
    LocalConfiguration provides config,
    LocalContext provides localizedContext,
    LocalResources provides localizedContext.resources,
    LocalDensity provides Density(density = baseDensity.density, fontScale = fontScale)
  ) {
    M4ChristTheme(darkTheme = darkTheme, content = content)
  }
}
