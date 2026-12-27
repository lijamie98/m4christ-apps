package net.m4christ.app.core.storage

import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.model.DownloadRecord
import net.m4christ.app.core.model.DownloadStatus
import net.m4christ.app.core.model.UserPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageQuotaCalculatorTest {

  private val mb = UserPreferences.MB
  private val gb = UserPreferences.GB

  @Test
  fun `UserPreferences initializes to 2GB storage limit, SD download default, and Simplified Chinese default`() {
    val defaults = UserPreferences()
    assertEquals(2L * gb, defaults.storageLimitBytes)
    assertEquals(AppLanguage.SIMPLIFIED_CHINESE, defaults.language)
    assertEquals(DownloadFormat.VIDEO_SD, defaults.defaultDownloadFormat)
    assertFalse(defaults.autoCleanConsented)
  }

  @Test
  fun `download within 2GB limit is allowed`() {
    val decision = StorageQuotaCalculator.evaluateDownloadQuota(
      requestedFileSizeBytes = 80L * mb,
      currentUsageBytes = 500L * mb,
      storageLimitBytes = 2L * gb,
      deviceFreeBytes = 10L * gb,
      completedDownloads = emptyList()
    )
    assertTrue(decision is QuotaDecision.Allowed)
  }

  @Test
  fun `download exceeding physical device space is blocked before limit check`() {
    val decision = StorageQuotaCalculator.evaluateDownloadQuota(
      requestedFileSizeBytes = 200L * mb,
      currentUsageBytes = 0L,
      storageLimitBytes = 2L * gb,
      deviceFreeBytes = 150L * mb,
      completedDownloads = emptyList()
    )
    assertTrue(decision is QuotaDecision.InsufficientDeviceSpace)
  }

  @Test
  fun `over-limit download selects minimal least-recently-played files in ascending order`() {
    val oldestUnplayed = makeRecord(
      id = "v_oldest",
      sizeBytes = 100L * mb,
      createdAt = 1_000L,
      lastPlayedAt = null
    )
    val playedLongAgo = makeRecord(
      id = "v_played_old",
      sizeBytes = 120L * mb,
      createdAt = 500L,
      lastPlayedAt = 2_000L
    )
    val playedRecently = makeRecord(
      id = "v_recent",
      sizeBytes = 300L * mb,
      createdAt = 800L,
      lastPlayedAt = 9_000L
    )

    // Limit = 500 MB, current = 420 MB, requested = 250 MB -> need to free 170 MB.
    // LRU order: v_oldest (1000) -> v_played_old (2000) -> v_recent (9000).
    // First two free 100 + 120 = 220 MB >= 170 MB; v_recent must NOT be touched.
    val decision = StorageQuotaCalculator.evaluateDownloadQuota(
      requestedFileSizeBytes = 250L * mb,
      currentUsageBytes = 420L * mb,
      storageLimitBytes = 500L * mb,
      deviceFreeBytes = 8L * gb,
      completedDownloads = listOf(playedRecently, playedLongAgo, oldestUnplayed)
    )

    assertTrue(decision is QuotaDecision.ExceedsLimit)
    val over = decision as QuotaDecision.ExceedsLimit
    assertEquals(170L * mb, over.bytesNeededToFree)
    assertTrue(over.canFitAfterEviction)
    assertEquals(listOf("v_oldest:SD", "v_played_old:SD"), over.lruCandidates.map { it.key })
    assertEquals(220L * mb, over.bytesFreedByCandidates)
  }

  @Test
  fun `single requested file larger than storage limit marks canFitAfterEviction false`() {
    val existing = makeRecord("v1", sizeBytes = 100L * mb, createdAt = 1_000L, lastPlayedAt = null)
    val decision = StorageQuotaCalculator.evaluateDownloadQuota(
      requestedFileSizeBytes = 600L * mb,
      currentUsageBytes = 100L * mb,
      storageLimitBytes = 500L * mb,
      deviceFreeBytes = 8L * gb,
      completedDownloads = listOf(existing)
    )
    val over = decision as QuotaDecision.ExceedsLimit
    assertFalse(over.canFitAfterEviction)
  }

  @Test
  fun `lowering limit below current usage returns ExceedsNewLimit with LRU preview`() {
    val d1 = makeRecord("v1", sizeBytes = 300L * mb, createdAt = 1_000L, lastPlayedAt = 1_500L)
    val d2 = makeRecord("v2", sizeBytes = 400L * mb, createdAt = 2_000L, lastPlayedAt = 5_000L)

    val result = StorageQuotaCalculator.evaluateLoweredLimit(
      newLimitBytes = 500L * mb,
      currentUsageBytes = 700L * mb,
      completedDownloads = listOf(d2, d1)
    )
    assertTrue(result is LimitChangeDecision.ExceedsNewLimit)
    val exceeds = result as LimitChangeDecision.ExceedsNewLimit
    assertEquals(200L * mb, exceeds.excessBytes)
    assertEquals(listOf("v1:SD"), exceeds.lruCandidates.map { it.key })
  }

  private fun makeRecord(
    id: String,
    sizeBytes: Long,
    createdAt: Long,
    lastPlayedAt: Long?
  ): DownloadRecord = DownloadRecord(
    key = DownloadRecord.buildKey(id, DownloadFormat.VIDEO_SD),
    videoId = id,
    title = "Sermon $id",
    playlistName = "Series",
    thumbnailLowUrl = "",
    format = DownloadFormat.VIDEO_SD,
    sourceUrl = "https://m4christ.net/download/sd/$id",
    localFilePath = "/data/user/0/net.m4christ.app/files/downloads/video/${id}_SD.mp4",
    totalBytes = sizeBytes,
    downloadedBytes = sizeBytes,
    status = DownloadStatus.COMPLETED,
    createdAtEpochMs = createdAt,
    lastPlayedAtEpochMs = lastPlayedAt
  )
}
