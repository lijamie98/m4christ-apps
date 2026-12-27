package net.m4christ.app.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

  private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
      db.execSQL(
        "ALTER TABLE videos ADD COLUMN normalizedSearchText TEXT NOT NULL DEFAULT ''"
      )
    }
  }

  private val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
      db.execSQL(
        "ALTER TABLE playlists ADD COLUMN latestPublishedAtEpochMs INTEGER NOT NULL DEFAULT 0"
      )
      db.execSQL(
        """
        UPDATE playlists
        SET latestPublishedAtEpochMs = COALESCE(
          (SELECT MAX(v.publishedAtEpochMs) FROM videos v WHERE v.playlistId = playlists.id AND v.available = 1),
          0
        )
        """.trimIndent()
      )
    }
  }

  @Provides
  @Singleton
  fun provideDatabase(@ApplicationContext context: Context): M4ChristDatabase =
    Room.databaseBuilder(
      context,
      M4ChristDatabase::class.java,
      "m4christ.db"
    )
      .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
      .fallbackToDestructiveMigration(dropAllTables = true)
      .build()

  @Provides
  fun provideCatalogDao(database: M4ChristDatabase): CatalogDao = database.catalogDao()

  @Provides
  fun provideDownloadDao(database: M4ChristDatabase): DownloadDao = database.downloadDao()

  @Provides
  fun providePlaybackProgressDao(database: M4ChristDatabase): PlaybackProgressDao =
    database.playbackProgressDao()
}
