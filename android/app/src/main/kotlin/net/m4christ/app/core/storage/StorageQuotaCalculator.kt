package net.m4christ.app.core.storage

import androidx.compose.runtime.Immutable
import net.m4christ.app.core.model.DownloadRecord
import net.m4christ.app.core.model.DownloadStatus
import net.m4christ.app.core.model.UserPreferences

@Immutable
sealed interface QuotaDecision {
  data object Allowed : QuotaDecision

  data class InsufficientDeviceSpace(
    val requiredBytes: Long,
    val availableBytes: Long
  ) : QuotaDecision

  data class ExceedsLimit(
    val requestedBytes: Long,
    val currentUsageBytes: Long,
    val limitBytes: Long,
    val bytesNeededToFree: Long,
    val lruCandidates: List<DownloadRecord>,
    val bytesFreedByCandidates: Long,
    val canFitAfterEviction: Boolean
  ) : QuotaDecision
}

@Immutable
sealed interface LimitChangeDecision {
  data object FitsWithinNewLimit : LimitChangeDecision

  data class ExceedsNewLimit(
    val newLimitBytes: Long,
    val currentUsageBytes: Long,
    val excessBytes: Long,
    val lruCandidates: List<DownloadRecord>,
    val bytesFreedByCandidates: Long
  ) : LimitChangeDecision
}

/**
 * Pure, deterministic quota & least-recently-played (LRU) eviction calculator (FR-S3, FR-S4, FR-S5).
 * Never mutates disk or database state directly.
 */
object StorageQuotaCalculator {
  const val DEFAULT_DEVICE_SAFETY_MARGIN_BYTES: Long = 32L * 1024L * 1024L // 32 MB

  fun evaluateDownloadQuota(
    requestedFileSizeBytes: Long,
    currentUsageBytes: Long,
    storageLimitBytes: Long,
    deviceFreeBytes: Long,
    completedDownloads: List<DownloadRecord>,
    deviceSafetyMarginBytes: Long = DEFAULT_DEVICE_SAFETY_MARGIN_BYTES
  ): QuotaDecision {
    val safeRequested = requestedFileSizeBytes.coerceAtLeast(0L)

    if (deviceFreeBytes > 0L && safeRequested + deviceSafetyMarginBytes > deviceFreeBytes) {
      return QuotaDecision.InsufficientDeviceSpace(
        requiredBytes = safeRequested,
        availableBytes = deviceFreeBytes
      )
    }

    if (storageLimitBytes <= UserPreferences.UNLIMITED_STORAGE_BYTES) {
      return QuotaDecision.Allowed
    }

    if (currentUsageBytes + safeRequested <= storageLimitBytes) {
      return QuotaDecision.Allowed
    }

    val bytesNeeded = (currentUsageBytes + safeRequested) - storageLimitBytes
    val candidates = selectLruCandidates(
      completedDownloads = completedDownloads,
      bytesNeededToFree = bytesNeeded
    )
    val freedBytes = candidates.sumOf { it.effectiveSizeBytes() }
    val canFit = safeRequested <= storageLimitBytes &&
      (currentUsageBytes - freedBytes + safeRequested) <= storageLimitBytes

    return QuotaDecision.ExceedsLimit(
      requestedBytes = safeRequested,
      currentUsageBytes = currentUsageBytes,
      limitBytes = storageLimitBytes,
      bytesNeededToFree = bytesNeeded,
      lruCandidates = candidates,
      bytesFreedByCandidates = freedBytes,
      canFitAfterEviction = canFit
    )
  }

  fun evaluateLoweredLimit(
    newLimitBytes: Long,
    currentUsageBytes: Long,
    completedDownloads: List<DownloadRecord>
  ): LimitChangeDecision {
    if (newLimitBytes <= UserPreferences.UNLIMITED_STORAGE_BYTES ||
      currentUsageBytes <= newLimitBytes
    ) {
      return LimitChangeDecision.FitsWithinNewLimit
    }

    val excess = currentUsageBytes - newLimitBytes
    val candidates = selectLruCandidates(
      completedDownloads = completedDownloads,
      bytesNeededToFree = excess
    )
    val freed = candidates.sumOf { it.effectiveSizeBytes() }
    return LimitChangeDecision.ExceedsNewLimit(
      newLimitBytes = newLimitBytes,
      currentUsageBytes = currentUsageBytes,
      excessBytes = excess,
      lruCandidates = candidates,
      bytesFreedByCandidates = freed
    )
  }

  /**
   * Selects the minimal list of completed downloads ordered by least-recently-played first
   * (`lastPlayedAtEpochMs ?: createdAtEpochMs` ascending) needed to free `bytesNeededToFree`.
   */
  fun selectLruCandidates(
    completedDownloads: List<DownloadRecord>,
    bytesNeededToFree: Long
  ): List<DownloadRecord> {
    if (bytesNeededToFree <= 0L) return emptyList()
    val sorted = completedDownloads
      .filter { it.status == DownloadStatus.COMPLETED && it.effectiveSizeBytes() > 0L }
      .sortedWith(
        compareBy<DownloadRecord> { it.lruTimestampEpochMs }
          .thenBy { it.createdAtEpochMs }
          .thenBy { it.key }
      )

    val selected = mutableListOf<DownloadRecord>()
    var accumulated = 0L
    for (item in sorted) {
      selected += item
      accumulated += item.effectiveSizeBytes()
      if (accumulated >= bytesNeededToFree) break
    }
    return selected
  }

  private fun DownloadRecord.effectiveSizeBytes(): Long =
    if (downloadedBytes > 0L) downloadedBytes else totalBytes.coerceAtLeast(0L)
}
