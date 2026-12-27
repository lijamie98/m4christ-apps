package net.m4christ.app.core.storage

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import net.m4christ.app.core.database.DownloadDao
import net.m4christ.app.core.database.DownloadEntity
import net.m4christ.app.core.datastore.PreferencesRepository
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.model.DownloadRecord
import net.m4christ.app.core.model.DownloadStatus
import net.m4christ.app.core.model.VideoItem
import net.m4christ.app.core.model.localized
import net.m4christ.app.core.network.M4ChristApiClient

@Immutable
sealed interface DownloadAlertState {
  data class DeviceFull(
    val requiredBytes: Long,
    val availableBytes: Long
  ) : DownloadAlertState

  data class OverLimitBlocked(
    val video: VideoItem,
    val format: DownloadFormat,
    val sourceUrl: String,
    val decision: QuotaDecision.ExceedsLimit
  ) : DownloadAlertState
}

@Immutable
data class AutoCleanNotice(
  val removedCount: Int,
  val freedBytes: Long
)

@Singleton
class DownloadController @Inject constructor(
  @ApplicationContext private val context: Context,
  private val apiClient: M4ChristApiClient,
  private val downloadDao: DownloadDao,
  private val preferencesRepository: PreferencesRepository,
  private val storageManager: StorageManager
) {
  private val workManager: WorkManager
    get() = WorkManager.getInstance(context)

  private val _alertState = MutableStateFlow<DownloadAlertState?>(null)
  val alertState: StateFlow<DownloadAlertState?> = _alertState.asStateFlow()

  private val _autoCleanNotices = MutableSharedFlow<AutoCleanNotice>(extraBufferCapacity = 1)
  val autoCleanNotices: SharedFlow<AutoCleanNotice> = _autoCleanNotices.asSharedFlow()

  private val activeLanguageFlow =
    preferencesRepository.preferencesFlow
      .map { it.language }
      .distinctUntilChanged()

  fun observeAllDownloads(): Flow<List<DownloadRecord>> =
    combine(
      downloadDao.observeAllDownloads(),
      activeLanguageFlow
    ) { list, language ->
      list.map { it.toDomain().localized(language) }
    }

  fun observeDownloadsForVideo(videoId: String): Flow<List<DownloadRecord>> =
    combine(
      downloadDao.observeDownloadsForVideo(videoId),
      activeLanguageFlow
    ) { list, language ->
      list.map { it.toDomain().localized(language) }
    }

  suspend fun probeFormatSizes(video: VideoItem): Map<DownloadFormat, Long> =
    withContext(Dispatchers.IO) {
      val result = mutableMapOf<DownloadFormat, Long>()
      DownloadFormat.entries.forEach { format ->
        val url = resolveDownloadUrl(video, format)
        val size = apiClient.probeContentLength(url)
        if (size != null && size > 0L) {
          result[format] = size
        }
      }
      result
    }

  /**
   * FR-S3 & FR-S4: Resolves exact file size via HTTP HEAD (following 307 redirect), checks against
   * user storage limit & device free space, blocks over-limit downloads with a clear alert, and
   * only auto-cleans when explicit user consent has been granted.
   */
  suspend fun requestDownload(
    video: VideoItem,
    format: DownloadFormat,
    preProbedBytes: Long? = null
  ) {
    val key = DownloadRecord.buildKey(video.id, format)
    val existing = withContext(Dispatchers.IO) { downloadDao.getDownloadByKey(key)?.toDomain() }
    if (existing != null &&
      (existing.status == DownloadStatus.COMPLETED || existing.status == DownloadStatus.DOWNLOADING)
    ) {
      return
    }

    val sourceUrl = resolveDownloadUrl(video, format)
    if (sourceUrl.isBlank()) return

    val probedSize = preProbedBytes?.takeIf { it > 0L }
      ?: apiClient.probeContentLength(sourceUrl)
      ?: fallbackEstimatedSize(format)

    val prefs = preferencesRepository.getCurrentPreferences()
    val usage = storageManager.recalculateDiskUsage()
    val allRecords = withContext(Dispatchers.IO) {
      downloadDao.getAllDownloads().map { it.toDomain().localized(prefs.language) }
    }
    val completed = allRecords.filter { it.status == DownloadStatus.COMPLETED }
    val pendingReservedBytes = allRecords
      .filter {
        it.key != key &&
          (it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING)
      }
      .sumOf { (it.totalBytes - it.downloadedBytes).coerceAtLeast(0L) }

    val effectiveCurrentUsage = usage.downloadedBytes + pendingReservedBytes

    val decision = StorageQuotaCalculator.evaluateDownloadQuota(
      requestedFileSizeBytes = probedSize,
      currentUsageBytes = effectiveCurrentUsage,
      storageLimitBytes = prefs.storageLimitBytes,
      deviceFreeBytes = usage.deviceFreeBytes,
      completedDownloads = completed
    )

    when (decision) {
      QuotaDecision.Allowed -> {
        enqueueDownloadInternal(
          video = video,
          format = format,
          sourceUrl = sourceUrl,
          totalBytes = probedSize,
          wifiOnly = prefs.wifiOnlyDownloads
        )
      }

      is QuotaDecision.InsufficientDeviceSpace -> {
        _alertState.value = DownloadAlertState.DeviceFull(
          requiredBytes = decision.requiredBytes,
          availableBytes = decision.availableBytes
        )
      }

      is QuotaDecision.ExceedsLimit -> {
        if (prefs.autoCleanConsented && decision.canFitAfterEviction && decision.lruCandidates.isNotEmpty()) {
          val candidateKeys = decision.lruCandidates.map { it.key }
          storageManager.deleteDownloadFilesAndRecords(candidateKeys)
          _autoCleanNotices.tryEmit(
            AutoCleanNotice(
              removedCount = candidateKeys.size,
              freedBytes = decision.bytesFreedByCandidates
            )
          )
          enqueueDownloadInternal(
            video = video,
            format = format,
            sourceUrl = sourceUrl,
            totalBytes = probedSize,
            wifiOnly = prefs.wifiOnlyDownloads
          )
        } else {
          // Block first & alert user (FR-S4)
          _alertState.value = DownloadAlertState.OverLimitBlocked(
            video = video,
            format = format,
            sourceUrl = sourceUrl,
            decision = decision
          )
        }
      }
    }
  }

  /**
   * Called only after the user explicitly consents in the Over-Limit Block & Alert dialog (FR-S4).
   */
  suspend fun confirmConsentEvictionAndDownload() {
    val currentAlert = _alertState.value as? DownloadAlertState.OverLimitBlocked ?: return
    _alertState.value = null
    if (!currentAlert.decision.canFitAfterEviction) return

    val keysToRemove = currentAlert.decision.lruCandidates.map { it.key }
    storageManager.deleteDownloadFilesAndRecords(keysToRemove)

    val prefs = preferencesRepository.getCurrentPreferences()
    enqueueDownloadInternal(
      video = currentAlert.video,
      format = currentAlert.format,
      sourceUrl = currentAlert.sourceUrl,
      totalBytes = currentAlert.decision.requestedBytes,
      wifiOnly = prefs.wifiOnlyDownloads
    )
  }

  fun dismissAlert() {
    _alertState.value = null
  }

  suspend fun pauseDownload(key: String) {
    withContext(Dispatchers.IO) {
      downloadDao.updateStatus(key, DownloadStatus.PAUSED.name)
    }
    workManager.cancelUniqueWork(MediaDownloadWorker.uniqueWorkName(key))
  }

  suspend fun resumeDownload(key: String) {
    val record = withContext(Dispatchers.IO) { downloadDao.getDownloadByKey(key)?.toDomain() }
      ?: return
    val prefs = preferencesRepository.getCurrentPreferences()
    withContext(Dispatchers.IO) {
      downloadDao.updateStatus(key, DownloadStatus.QUEUED.name)
    }
    enqueueWorker(key = record.key, wifiOnly = prefs.wifiOnlyDownloads)
  }

  suspend fun deleteDownloads(keys: List<String>) {
    keys.forEach { key ->
      workManager.cancelUniqueWork(MediaDownloadWorker.uniqueWorkName(key))
    }
    storageManager.deleteDownloadFilesAndRecords(keys)
  }

  private suspend fun enqueueDownloadInternal(
    video: VideoItem,
    format: DownloadFormat,
    sourceUrl: String,
    totalBytes: Long,
    wifiOnly: Boolean
  ) {
    val key = DownloadRecord.buildKey(video.id, format)
    val targetFile = storageManager.targetFileFor(video.id, format)
    val partialFile = storageManager.partialFileFor(targetFile)
    val existingBytes = if (partialFile.exists()) partialFile.length().coerceAtLeast(0L) else 0L

    val entity = DownloadEntity(
      key = key,
      videoId = video.id,
      title = video.title,
      playlistName = video.playlistName,
      thumbnailLowUrl = video.thumbnailLowUrl,
      formatCode = format.code,
      sourceUrl = sourceUrl,
      localFilePath = targetFile.absolutePath,
      totalBytes = totalBytes,
      downloadedBytes = existingBytes,
      status = DownloadStatus.QUEUED.name,
      createdAtEpochMs = System.currentTimeMillis(),
      lastPlayedAtEpochMs = null
    )
    withContext(Dispatchers.IO) {
      downloadDao.upsertDownload(entity)
    }
    enqueueWorker(key = key, wifiOnly = wifiOnly)
  }

  private fun enqueueWorker(key: String, wifiOnly: Boolean) {
    val constraints = Constraints.Builder()
      .setRequiredNetworkType(
        if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
      )
      .build()

    val request = OneTimeWorkRequestBuilder<MediaDownloadWorker>()
      .setConstraints(constraints)
      .setInputData(workDataOf(MediaDownloadWorker.KEY_DOWNLOAD_KEY to key))
      .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
      .build()

    workManager.enqueueUniqueWork(
      MediaDownloadWorker.uniqueWorkName(key),
      ExistingWorkPolicy.REPLACE,
      request
    )
  }

  private fun resolveDownloadUrl(video: VideoItem, format: DownloadFormat): String =
    when (format) {
      DownloadFormat.VIDEO_SD -> video.downloadSdUrl.ifBlank { video.videoUrl }
      DownloadFormat.VIDEO_HD -> video.downloadHdUrl.ifBlank { video.videoUrlHd }
      DownloadFormat.AUDIO_MP3 -> video.downloadMp3Url
    }

  private fun fallbackEstimatedSize(format: DownloadFormat): Long =
    when (format) {
      DownloadFormat.AUDIO_MP3 -> 25L * 1024L * 1024L
      DownloadFormat.VIDEO_SD -> 85L * 1024L * 1024L
      DownloadFormat.VIDEO_HD -> 220L * 1024L * 1024L
    }
}
