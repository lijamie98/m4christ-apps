package net.m4christ.app.core.model

import androidx.compose.runtime.Immutable

enum class DownloadFormat(
  val code: String,
  val extension: String,
  val isAudio: Boolean
) {
  VIDEO_SD("SD", "mp4", false),
  VIDEO_HD("HD", "mp4", false),
  AUDIO_MP3("MP3", "mp3", true);

  companion object {
    fun fromCode(code: String): DownloadFormat =
      entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: VIDEO_SD
  }
}

enum class DownloadStatus {
  QUEUED,
  DOWNLOADING,
  PAUSED,
  COMPLETED,
  FAILED
}

@Immutable
data class DownloadRecord(
  val key: String,
  val videoId: String,
  val title: String,
  val playlistName: String,
  val thumbnailLowUrl: String,
  val format: DownloadFormat,
  val sourceUrl: String,
  val localFilePath: String,
  val totalBytes: Long,
  val downloadedBytes: Long,
  val status: DownloadStatus,
  val createdAtEpochMs: Long,
  val lastPlayedAtEpochMs: Long?
) {
  val progressPercent: Int
    get() = if (totalBytes > 0L) {
      ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
    } else {
      0
    }

  /** Used for least-recently-played (LRU) eviction ordering (FR-S4). */
  val lruTimestampEpochMs: Long
    get() = lastPlayedAtEpochMs ?: createdAtEpochMs

  companion object {
    fun buildKey(videoId: String, format: DownloadFormat): String = "$videoId:${format.code}"
  }
}

@Immutable
data class StorageUsage(
  val videoBytes: Long = 0L,
  val audioBytes: Long = 0L,
  val cacheBytes: Long = 0L,
  val deviceFreeBytes: Long = 0L
) {
  val downloadedBytes: Long
    get() = videoBytes + audioBytes

  val totalManagedBytes: Long
    get() = videoBytes + audioBytes + cacheBytes
}
