package net.m4christ.app.core.storage

import android.content.Context
import android.os.StatFs
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import net.m4christ.app.core.database.DownloadDao
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.model.DownloadStatus
import net.m4christ.app.core.model.StorageUsage

@Singleton
class StorageManager @Inject constructor(
  @ApplicationContext private val context: Context,
  private val downloadDao: DownloadDao
) {
  private val _usageFlow = MutableStateFlow(StorageUsage())
  val usageFlow: StateFlow<StorageUsage> = _usageFlow.asStateFlow()

  val videoDownloadsDir: File
    get() = File(context.filesDir, "downloads/video").apply { mkdirs() }

  val audioDownloadsDir: File
    get() = File(context.filesDir, "downloads/audio").apply { mkdirs() }

  fun targetFileFor(videoId: String, format: DownloadFormat): File {
    val safeId = videoId.replace(Regex("[^A-Za-z0-9_-]"), "_")
    val dir = if (format.isAudio) audioDownloadsDir else videoDownloadsDir
    return File(dir, "${safeId}_${format.code}.${format.extension}")
  }

  fun partialFileFor(targetFile: File): File =
    File(targetFile.parentFile, "${targetFile.name}.part")

  /**
   * FR-S7: Reconciles database records with real files on disk and recalculates actual disk usage.
   */
  suspend fun recalculateDiskUsage(): StorageUsage = withContext(Dispatchers.IO) {
    reconcileDownloadRecordsOnDisk()

    val videoBytes = sumDirectoryBytes(videoDownloadsDir)
    val audioBytes = sumDirectoryBytes(audioDownloadsDir)
    val cacheBytes = sumDirectoryBytes(context.cacheDir)
    val freeBytes = runCatching {
      StatFs(context.filesDir.absolutePath).availableBytes
    }.getOrDefault(0L)

    val snapshot = StorageUsage(
      videoBytes = videoBytes,
      audioBytes = audioBytes,
      cacheBytes = cacheBytes,
      deviceFreeBytes = freeBytes
    )
    _usageFlow.value = snapshot
    snapshot
  }

  private suspend fun reconcileDownloadRecordsOnDisk() {
    val allRecords = downloadDao.getAllDownloads()
    val staleKeys = mutableListOf<String>()

    for (entity in allRecords) {
      val finalFile = File(entity.localFilePath)
      val partFile = partialFileFor(finalFile)
      val status = runCatching { DownloadStatus.valueOf(entity.status) }
        .getOrDefault(DownloadStatus.FAILED)

      when (status) {
        DownloadStatus.COMPLETED -> {
          if (!finalFile.exists()) {
            staleKeys += entity.key
          } else {
            val realLen = finalFile.length()
            if (realLen > 0L && realLen != entity.downloadedBytes) {
              downloadDao.updateProgress(
                key = entity.key,
                downloadedBytes = realLen,
                totalBytes = realLen,
                status = DownloadStatus.COMPLETED.name
              )
            }
          }
        }
        DownloadStatus.PAUSED, DownloadStatus.FAILED -> {
          if (partFile.exists()) {
            val partialBytes = partFile.length()
            if (partialBytes != entity.downloadedBytes) {
              downloadDao.updateProgress(
                key = entity.key,
                downloadedBytes = partialBytes,
                totalBytes = entity.totalBytes,
                status = status.name
              )
            }
          }
        }
        DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> Unit
      }
    }

    if (staleKeys.isNotEmpty()) {
      downloadDao.deleteByKeys(staleKeys)
    }
  }

  suspend fun deleteDownloadFilesAndRecords(keys: List<String>) = withContext(Dispatchers.IO) {
    if (keys.isEmpty()) return@withContext
    for (key in keys) {
      val entity = downloadDao.getDownloadByKey(key) ?: continue
      val finalFile = File(entity.localFilePath)
      val partFile = partialFileFor(finalFile)
      runCatching { finalFile.delete() }
      runCatching { partFile.delete() }
    }
    downloadDao.deleteByKeys(keys)
    recalculateDiskUsage()
  }

  /**
   * FR-S6: Clears thumbnail and temporary HTTP caches without touching user downloads.
   */
  suspend fun clearCache(): StorageUsage = withContext(Dispatchers.IO) {
    context.cacheDir.listFiles()?.forEach { child ->
      runCatching { child.deleteRecursively() }
    }
    recalculateDiskUsage()
  }

  private fun sumDirectoryBytes(dir: File?): Long {
    if (dir == null || !dir.exists()) return 0L
    var total = 0L
    dir.walkTopDown().forEach { file ->
      if (file.isFile) {
        total += file.length().coerceAtLeast(0L)
      }
    }
    return total
  }
}
