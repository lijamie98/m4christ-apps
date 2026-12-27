package net.m4christ.app.core.model

import androidx.compose.runtime.Immutable
import java.text.Collator
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class MediaSortOption {
  PUBLISH_DATE_DESC,
  PUBLISH_DATE_ASC,
  TITLE_ASC;

  fun sortPlaylists(items: List<PlaylistSummary>): List<PlaylistSummary> =
    when (this) {
      PUBLISH_DATE_DESC -> items.sortedWith(
        compareByDescending<PlaylistSummary> { it.latestPublishedAtEpochMs }
          .thenBy { it.id }
      )
      PUBLISH_DATE_ASC -> items.sortedWith(
        compareBy<PlaylistSummary> {
          if (it.latestPublishedAtEpochMs > 0L) it.latestPublishedAtEpochMs else Long.MAX_VALUE
        }.thenBy { it.id }
      )
      TITLE_ASC -> {
        val collator = Collator.getInstance(Locale.CHINESE)
        items.sortedWith { a, b -> collator.compare(a.title, b.title) }
      }
    }

  fun sortVideos(items: List<VideoItem>): List<VideoItem> =
    when (this) {
      PUBLISH_DATE_DESC -> items.sortedWith(
        compareByDescending<VideoItem> { it.publishedAtEpochMs }
          .thenBy { it.id }
      )
      PUBLISH_DATE_ASC -> items.sortedWith(
        compareBy<VideoItem> {
          if (it.publishedAtEpochMs > 0L) it.publishedAtEpochMs else Long.MAX_VALUE
        }.thenBy { it.id }
      )
      TITLE_ASC -> {
        val collator = Collator.getInstance(Locale.CHINESE)
        items.sortedWith { a, b -> collator.compare(a.title, b.title) }
      }
    }
}

@Immutable
data class VideoItem(
  val id: String,
  val title: String,
  val description: String,
  val publishedAtEpochMs: Long,
  val thumbnailUrl: String,
  val thumbnailLowUrl: String,
  val available: Boolean,
  val playlistId: String,
  val playlistName: String,
  val videoUrl: String,
  val videoUrlHd: String,
  val downloadSdUrl: String,
  val downloadHdUrl: String,
  val downloadMp3Url: String
) {
  val formattedDate: String
    get() = Formatters.formatEpochDate(publishedAtEpochMs)
}

@Immutable
data class PlaylistSummary(
  val id: String,
  val title: String,
  val description: String,
  val videoCount: Int = 0,
  val coverThumbnailLowUrl: String = "",
  val latestPublishedAtEpochMs: Long = 0L
) {
  val formattedLatestDate: String
    get() = Formatters.formatEpochDate(latestPublishedAtEpochMs)
}

@Immutable
data class PlaylistDetail(
  val id: String,
  val title: String,
  val description: String,
  val videos: List<VideoItem>
)

@Immutable
data class ChannelSectionItem(
  val id: String,
  val type: String,
  val playlistId: String,
  val title: String,
  val description: String,
  val sortOrder: Int,
  val videos: List<VideoItem>
)

object Formatters {
  private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

  fun formatEpochDate(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    return runCatching {
      Instant.ofEpochMilli(epochMs)
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
        .format(dateFormatter)
    }.getOrDefault("")
  }

  fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
      bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
      bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
      bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
      else -> "$bytes B"
    }
  }

  fun formatDurationMs(durationMs: Long): String {
    if (durationMs <= 0L) return "00:00"
    val totalSeconds = durationMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
      String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
      String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
  }
}
