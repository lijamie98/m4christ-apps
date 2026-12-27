package net.m4christ.app.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface CatalogDao {

  @Query("SELECT * FROM videos WHERE available = 1 ORDER BY publishedAtEpochMs DESC LIMIT :limit")
  fun observeLatestVideos(limit: Int): Flow<List<VideoEntity>>

  @Query("SELECT * FROM videos WHERE available = 1 ORDER BY publishedAtEpochMs DESC")
  fun observeAllAvailableVideos(): Flow<List<VideoEntity>>

  @Query("SELECT COUNT(*) FROM videos WHERE available = 1")
  suspend fun countAvailableVideos(): Int

  @Query("SELECT COUNT(*) FROM videos WHERE available = 1 AND normalizedSearchText = ''")
  suspend fun countUnindexedVideos(): Int

  @Query("SELECT * FROM videos WHERE available = 1")
  suspend fun getAllAvailableVideos(): List<VideoEntity>

  @Query("SELECT * FROM videos WHERE id = :videoId AND available = 1 LIMIT 1")
  fun observeVideoById(videoId: String): Flow<VideoEntity?>

  @Query("SELECT * FROM videos WHERE id = :videoId AND available = 1 LIMIT 1")
  suspend fun getVideoById(videoId: String): VideoEntity?

  @Query("SELECT * FROM playlists ORDER BY latestPublishedAtEpochMs DESC, sortOrder ASC")
  fun observePlaylists(): Flow<List<PlaylistEntity>>

  @Query(
    """
    UPDATE playlists
    SET latestPublishedAtEpochMs = COALESCE(
      (SELECT MAX(v.publishedAtEpochMs) FROM videos v WHERE v.playlistId = playlists.id AND v.available = 1),
      0
    )
    WHERE latestPublishedAtEpochMs = 0
    """
  )
  suspend fun backfillPlaylistLatestDates()

  @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
  fun observePlaylistById(playlistId: String): Flow<PlaylistEntity?>

  @Query("SELECT * FROM videos WHERE playlistId = :playlistId AND available = 1 ORDER BY publishedAtEpochMs DESC")
  fun observeVideosByPlaylist(playlistId: String): Flow<List<VideoEntity>>

  @Query("SELECT * FROM channel_sections ORDER BY sortOrder ASC")
  fun observeChannelSections(): Flow<List<ChannelSectionEntity>>

  @Query(
    """
    SELECT csv.sectionId AS sectionId, csv.position AS position, v.*
    FROM channel_section_videos csv
    INNER JOIN videos v ON v.id = csv.videoId
    WHERE v.available = 1
    ORDER BY csv.sectionId ASC, csv.position ASC
    """
  )
  fun observeSectionVideos(): Flow<List<SectionVideoJoinRow>>

  @Query(
    """
    SELECT * FROM videos
    WHERE available = 1
      AND (
        normalizedSearchText LIKE '%' || :normalizedToken || '%'
        OR title LIKE '%' || :rawQuery || '%'
        OR description LIKE '%' || :rawQuery || '%'
        OR playlistName LIKE '%' || :rawQuery || '%'
      )
    ORDER BY publishedAtEpochMs DESC
    LIMIT 200
    """
  )
  fun searchVideos(normalizedToken: String, rawQuery: String): Flow<List<VideoEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertVideos(videos: List<VideoEntity>)

  @Query("DELETE FROM videos")
  suspend fun clearVideos()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertPlaylists(playlists: List<PlaylistEntity>)

  @Query("DELETE FROM playlists")
  suspend fun clearPlaylists()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertChannelSections(sections: List<ChannelSectionEntity>)

  @Query("DELETE FROM channel_sections")
  suspend fun clearChannelSections()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertSectionCrossRefs(refs: List<ChannelSectionVideoCrossRef>)

  @Query("DELETE FROM channel_section_videos")
  suspend fun clearSectionCrossRefs()

  @Transaction
  suspend fun replaceVideos(videos: List<VideoEntity>) {
    clearVideos()
    if (videos.isNotEmpty()) {
      upsertVideos(videos)
    }
  }

  @Transaction
  suspend fun replacePlaylists(playlists: List<PlaylistEntity>) {
    clearPlaylists()
    if (playlists.isNotEmpty()) {
      upsertPlaylists(playlists)
    }
  }

  @Transaction
  suspend fun replaceChannelSections(
    sections: List<ChannelSectionEntity>,
    crossRefs: List<ChannelSectionVideoCrossRef>,
    sectionVideos: List<VideoEntity>
  ) {
    if (sectionVideos.isNotEmpty()) {
      upsertVideos(sectionVideos)
    }
    clearSectionCrossRefs()
    clearChannelSections()
    if (sections.isNotEmpty()) {
      upsertChannelSections(sections)
    }
    if (crossRefs.isNotEmpty()) {
      upsertSectionCrossRefs(crossRefs)
    }
  }
}

@Dao
interface DownloadDao {

  @Query("SELECT * FROM downloads ORDER BY createdAtEpochMs DESC")
  fun observeAllDownloads(): Flow<List<DownloadEntity>>

  @Query("SELECT * FROM downloads")
  suspend fun getAllDownloads(): List<DownloadEntity>

  @Query("SELECT * FROM downloads WHERE videoId = :videoId")
  fun observeDownloadsForVideo(videoId: String): Flow<List<DownloadEntity>>

  @Query("SELECT * FROM downloads WHERE videoId = :videoId AND status = 'COMPLETED'")
  suspend fun getCompletedDownloadsForVideo(videoId: String): List<DownloadEntity>

  @Query("SELECT * FROM downloads WHERE `key` = :key LIMIT 1")
  suspend fun getDownloadByKey(key: String): DownloadEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertDownload(download: DownloadEntity)

  @Query(
    """
    UPDATE downloads
    SET downloadedBytes = :downloadedBytes,
        totalBytes = CASE WHEN :totalBytes > 0 THEN :totalBytes ELSE totalBytes END,
        status = :status
    WHERE `key` = :key
    """
  )
  suspend fun updateProgress(
    key: String,
    downloadedBytes: Long,
    totalBytes: Long,
    status: String
  )

  @Query("UPDATE downloads SET status = :status WHERE `key` = :key")
  suspend fun updateStatus(key: String, status: String)

  @Query("UPDATE downloads SET lastPlayedAtEpochMs = :timestampMs WHERE videoId = :videoId")
  suspend fun touchLastPlayedForVideo(videoId: String, timestampMs: Long)

  @Query("DELETE FROM downloads WHERE `key` IN (:keys)")
  suspend fun deleteByKeys(keys: List<String>)
}

@Dao
interface PlaybackProgressDao {

  @Query("SELECT * FROM playback_progress WHERE videoId = :videoId LIMIT 1")
  suspend fun getProgress(videoId: String): PlaybackProgressEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertProgress(progress: PlaybackProgressEntity)
}
