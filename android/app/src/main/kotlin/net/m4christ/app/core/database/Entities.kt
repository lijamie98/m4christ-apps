package net.m4christ.app.core.database

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import net.m4christ.app.core.model.ChineseScriptConverter
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.model.DownloadRecord
import net.m4christ.app.core.model.DownloadStatus
import net.m4christ.app.core.model.PlaylistSummary
import net.m4christ.app.core.model.VideoItem

@Entity(
  tableName = "videos",
  indices = [
    Index(value = ["publishedAtEpochMs"]),
    Index(value = ["playlistId"]),
    Index(value = ["available"])
  ]
)
data class VideoEntity(
  @PrimaryKey val id: String,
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
  val downloadMp3Url: String,
  val normalizedSearchText: String = ""
) {
  fun toDomain(): VideoItem = VideoItem(
    id = id,
    title = title,
    description = description,
    publishedAtEpochMs = publishedAtEpochMs,
    thumbnailUrl = thumbnailUrl,
    thumbnailLowUrl = thumbnailLowUrl,
    available = available,
    playlistId = playlistId,
    playlistName = playlistName,
    videoUrl = videoUrl,
    videoUrlHd = videoUrlHd,
    downloadSdUrl = downloadSdUrl,
    downloadHdUrl = downloadHdUrl,
    downloadMp3Url = downloadMp3Url
  )

  companion object {
    fun fromDomain(item: VideoItem): VideoEntity = VideoEntity(
      id = item.id,
      title = item.title,
      description = item.description,
      publishedAtEpochMs = item.publishedAtEpochMs,
      thumbnailUrl = item.thumbnailUrl,
      thumbnailLowUrl = item.thumbnailLowUrl,
      available = item.available,
      playlistId = item.playlistId,
      playlistName = item.playlistName,
      videoUrl = item.videoUrl,
      videoUrlHd = item.videoUrlHd,
      downloadSdUrl = item.downloadSdUrl,
      downloadHdUrl = item.downloadHdUrl,
      downloadMp3Url = item.downloadMp3Url,
      normalizedSearchText = ChineseScriptConverter.normalizeForSearch(
        "${item.title}\n${item.playlistName}\n${item.description}"
      )
    )
  }
}

@Entity(tableName = "playlists")
data class PlaylistEntity(
  @PrimaryKey val id: String,
  val title: String,
  val description: String,
  val sortOrder: Int,
  val videoCount: Int,
  val coverThumbnailLowUrl: String,
  val latestPublishedAtEpochMs: Long = 0L
) {
  fun toDomain(): PlaylistSummary = PlaylistSummary(
    id = id,
    title = title,
    description = description,
    videoCount = videoCount,
    coverThumbnailLowUrl = coverThumbnailLowUrl,
    latestPublishedAtEpochMs = latestPublishedAtEpochMs
  )
}

@Entity(tableName = "channel_sections")
data class ChannelSectionEntity(
  @PrimaryKey val id: String,
  val type: String,
  val playlistId: String,
  val title: String,
  val description: String,
  val sortOrder: Int
)

@Entity(
  tableName = "channel_section_videos",
  primaryKeys = ["sectionId", "videoId"],
  indices = [Index(value = ["videoId"]), Index(value = ["sectionId", "position"])]
)
data class ChannelSectionVideoCrossRef(
  val sectionId: String,
  val videoId: String,
  val position: Int
)

data class SectionVideoJoinRow(
  @ColumnInfo(name = "sectionId") val sectionId: String,
  @ColumnInfo(name = "position") val position: Int,
  @Embedded val video: VideoEntity
)

@Entity(
  tableName = "downloads",
  indices = [
    Index(value = ["videoId"]),
    Index(value = ["status"])
  ]
)
data class DownloadEntity(
  @PrimaryKey val key: String,
  val videoId: String,
  val title: String,
  val playlistName: String,
  val thumbnailLowUrl: String,
  val formatCode: String,
  val sourceUrl: String,
  val localFilePath: String,
  val totalBytes: Long,
  val downloadedBytes: Long,
  val status: String,
  val createdAtEpochMs: Long,
  val lastPlayedAtEpochMs: Long?
) {
  fun toDomain(): DownloadRecord = DownloadRecord(
    key = key,
    videoId = videoId,
    title = title,
    playlistName = playlistName,
    thumbnailLowUrl = thumbnailLowUrl,
    format = DownloadFormat.fromCode(formatCode),
    sourceUrl = sourceUrl,
    localFilePath = localFilePath,
    totalBytes = totalBytes,
    downloadedBytes = downloadedBytes,
    status = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.FAILED),
    createdAtEpochMs = createdAtEpochMs,
    lastPlayedAtEpochMs = lastPlayedAtEpochMs
  )

  companion object {
    fun fromDomain(record: DownloadRecord): DownloadEntity = DownloadEntity(
      key = record.key,
      videoId = record.videoId,
      title = record.title,
      playlistName = record.playlistName,
      thumbnailLowUrl = record.thumbnailLowUrl,
      formatCode = record.format.code,
      sourceUrl = record.sourceUrl,
      localFilePath = record.localFilePath,
      totalBytes = record.totalBytes,
      downloadedBytes = record.downloadedBytes,
      status = record.status.name,
      createdAtEpochMs = record.createdAtEpochMs,
      lastPlayedAtEpochMs = record.lastPlayedAtEpochMs
    )
  }
}

@Entity(tableName = "playback_progress")
data class PlaybackProgressEntity(
  @PrimaryKey val videoId: String,
  val positionMs: Long,
  val durationMs: Long,
  val lastPlayedAtEpochMs: Long
)
