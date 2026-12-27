package net.m4christ.app.core.network

import kotlinx.serialization.Serializable
import net.m4christ.app.core.model.ChannelSectionItem
import net.m4christ.app.core.model.PlaylistDetail
import net.m4christ.app.core.model.PlaylistSummary
import net.m4christ.app.core.model.VideoItem

object MediaUrlResolver {
  const val API_BASE_URL = "https://api.m4christ.net"
  const val VIDEO_CDN_BASE_URL = "https://video.m4christ.net"
  const val WEBSITE_BASE_URL = "https://m4christ.net"

  fun resolveThumbnailUrl(rawPath: String?): String {
    val value = rawPath?.trim().orEmpty()
    if (value.isEmpty()) return ""
    if (value.startsWith("https://") || value.startsWith("http://")) return value
    return if (value.startsWith("/")) "$VIDEO_CDN_BASE_URL$value" else "$VIDEO_CDN_BASE_URL/$value"
  }

  fun resolveDownloadUrl(rawPath: String?): String {
    val value = rawPath?.trim().orEmpty()
    if (value.isEmpty()) return ""
    if (value.startsWith("https://") || value.startsWith("http://")) return value
    return if (value.startsWith("/")) "$WEBSITE_BASE_URL$value" else "$WEBSITE_BASE_URL/$value"
  }
}

@Serializable
data class DateTimeDto(
  val value: Long = 0L,
  val dateOnly: Boolean = false,
  val tzShift: Int = 0
)

@Serializable
data class VideoDto(
  val id: String = "",
  val title: String = "",
  val publishedAt: DateTimeDto? = null,
  val description: String = "",
  val thumbnail: String = "",
  val thumbnailLow: String = "",
  val available: Boolean = false,
  val playlistName: String = "",
  val playlistId: String = "",
  val videoUrl: String = "",
  val videoUrlHd: String = "",
  val downloadSdUrl: String = "",
  val downloadHdUrl: String = "",
  val downloadMp3Url: String = ""
) {
  /**
   * Maps to domain VideoItem only if available == true (FR-V4: completely hide unavailable videos).
   * Note: video.m4christ.net serves /thumbnail/{playlistId}/{videoId}.jpg (~24 KB JPEG, HTTP 200)
   * whereas /thumbnail_low/... returns HTTP 404; Coil downsamples the ~24 KB image to exact card size.
   */
  fun toDomainIfAvailable(): VideoItem? {
    if (id.isBlank() || !available) return null
    val resolvedHigh = MediaUrlResolver.resolveThumbnailUrl(thumbnail)
    val resolvedFallback = MediaUrlResolver.resolveThumbnailUrl(thumbnailLow)
    val workingThumbnail = resolvedHigh.ifEmpty { resolvedFallback }
    return VideoItem(
      id = id,
      title = title.trim(),
      description = description.trim(),
      publishedAtEpochMs = publishedAt?.value ?: 0L,
      thumbnailUrl = workingThumbnail,
      thumbnailLowUrl = workingThumbnail,
      available = true,
      playlistId = playlistId,
      playlistName = playlistName.trim(),
      videoUrl = MediaUrlResolver.resolveThumbnailUrl(videoUrl),
      videoUrlHd = MediaUrlResolver.resolveThumbnailUrl(videoUrlHd),
      downloadSdUrl = MediaUrlResolver.resolveDownloadUrl(downloadSdUrl),
      downloadHdUrl = MediaUrlResolver.resolveDownloadUrl(downloadHdUrl),
      downloadMp3Url = MediaUrlResolver.resolveDownloadUrl(downloadMp3Url)
    )
  }
}

@Serializable
data class PlaylistDto(
  val id: String = "",
  val title: String = "",
  val description: String = ""
) {
  fun toSummary(videoCount: Int = 0, coverThumbnailLowUrl: String = ""): PlaylistSummary? {
    if (id.isBlank()) return null
    return PlaylistSummary(
      id = id,
      title = title.trim(),
      description = description.trim(),
      videoCount = videoCount,
      coverThumbnailLowUrl = coverThumbnailLowUrl
    )
  }
}

@Serializable
data class PlaylistListResponseDto(
  val playlists: List<PlaylistDto> = emptyList()
)

@Serializable
data class PlaylistDetailDto(
  val id: String = "",
  val title: String = "",
  val description: String = "",
  val videos: List<VideoDto> = emptyList()
) {
  fun toDomain(): PlaylistDetail? {
    if (id.isBlank()) return null
    return PlaylistDetail(
      id = id,
      title = title.trim(),
      description = description.trim(),
      videos = videos.mapNotNull { it.toDomainIfAvailable() }
    )
  }
}

@Serializable
data class ChannelSectionDto(
  val type: String = "",
  val id: String = "",
  val playlist: PlaylistDetailDto? = null
) {
  fun toDomain(sortOrder: Int): ChannelSectionItem? {
    val detail = playlist?.toDomain() ?: return null
    if (id.isBlank() || detail.videos.isEmpty()) return null
    return ChannelSectionItem(
      id = id,
      type = type,
      playlistId = detail.id,
      title = detail.title,
      description = detail.description,
      sortOrder = sortOrder,
      videos = detail.videos
    )
  }
}
