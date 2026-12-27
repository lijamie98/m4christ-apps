package net.m4christ.app.core.model

import net.m4christ.app.feature.media.MediaUiState
import net.m4christ.app.feature.media.PlaylistDetailUiState
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaSortOptionTest {

  @Test
  fun `default sort option is publish date newest first`() {
    assertEquals(MediaSortOption.PUBLISH_DATE_DESC, MediaUiState().sortOption)
    assertEquals(MediaSortOption.PUBLISH_DATE_DESC, PlaylistDetailUiState().sortOption)
  }

  @Test
  fun `sortPlaylists orders by newest publish date, oldest publish date, and Chinese title`() {
    val older = PlaylistSummary(
      id = "pl-old",
      title = "信心之路",
      description = "",
      videoCount = 4,
      latestPublishedAtEpochMs = 1_700_000_000_000L
    )
    val newer = PlaylistSummary(
      id = "pl-new",
      title = "爱心见证",
      description = "",
      videoCount = 6,
      latestPublishedAtEpochMs = 1_790_000_000_000L
    )
    val undated = PlaylistSummary(
      id = "pl-none",
      title = "短片",
      description = "",
      videoCount = 2,
      latestPublishedAtEpochMs = 0L
    )

    val list = listOf(older, undated, newer)

    assertEquals(
      listOf("pl-new", "pl-old", "pl-none"),
      MediaSortOption.PUBLISH_DATE_DESC.sortPlaylists(list).map { it.id }
    )
    assertEquals(
      listOf("pl-old", "pl-new", "pl-none"),
      MediaSortOption.PUBLISH_DATE_ASC.sortPlaylists(list).map { it.id }
    )
    // Pinyin collation: 爱 (ai) < 短 (duan) < 信 (xin)
    assertEquals(
      listOf("pl-new", "pl-none", "pl-old"),
      MediaSortOption.TITLE_ASC.sortPlaylists(list).map { it.id }
    )
  }

  @Test
  fun `sortVideos orders by publish date desc and asc`() {
    val v1 = makeVideo("v1", "讲道一", 1_710_000_000_000L)
    val v2 = makeVideo("v2", "讲道二", 1_750_000_000_000L)

    assertEquals(
      listOf("v2", "v1"),
      MediaSortOption.PUBLISH_DATE_DESC.sortVideos(listOf(v1, v2)).map { it.id }
    )
    assertEquals(
      listOf("v1", "v2"),
      MediaSortOption.PUBLISH_DATE_ASC.sortVideos(listOf(v2, v1)).map { it.id }
    )
  }

  private fun makeVideo(id: String, title: String, publishedAt: Long) = VideoItem(
    id = id,
    title = title,
    description = "",
    publishedAtEpochMs = publishedAt,
    thumbnailUrl = "",
    thumbnailLowUrl = "",
    available = true,
    playlistId = "pl",
    playlistName = "系列",
    videoUrl = "",
    videoUrlHd = "",
    downloadSdUrl = "",
    downloadHdUrl = "",
    downloadMp3Url = ""
  )
}
