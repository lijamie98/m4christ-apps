package net.m4christ.app.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
  entities = [
    VideoEntity::class,
    PlaylistEntity::class,
    ChannelSectionEntity::class,
    ChannelSectionVideoCrossRef::class,
    DownloadEntity::class,
    PlaybackProgressEntity::class
  ],
  version = 4,
  exportSchema = false
)
abstract class M4ChristDatabase : RoomDatabase() {
  abstract fun catalogDao(): CatalogDao
  abstract fun downloadDao(): DownloadDao
  abstract fun playbackProgressDao(): PlaybackProgressDao
}
