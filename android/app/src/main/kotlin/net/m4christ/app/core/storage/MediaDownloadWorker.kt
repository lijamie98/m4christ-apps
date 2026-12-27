package net.m4christ.app.core.storage

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.m4christ.app.R
import net.m4christ.app.core.database.DownloadDao
import net.m4christ.app.core.model.DownloadStatus
import okhttp3.OkHttpClient
import okhttp3.Request

@HiltWorker
class MediaDownloadWorker @AssistedInject constructor(
  @Assisted private val appContext: Context,
  @Assisted workerParams: WorkerParameters,
  private val okHttpClient: OkHttpClient,
  private val downloadDao: DownloadDao,
  private val storageManager: StorageManager
) : CoroutineWorker(appContext, workerParams) {

  override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
    val downloadKey = inputData.getString(KEY_DOWNLOAD_KEY) ?: return@withContext Result.failure()
    val entity = downloadDao.getDownloadByKey(downloadKey) ?: return@withContext Result.failure()

    val finalFile = File(entity.localFilePath)
    finalFile.parentFile?.mkdirs()
    val partFile = storageManager.partialFileFor(finalFile)

    if (finalFile.exists() && finalFile.length() > 0L && entity.status == DownloadStatus.COMPLETED.name) {
      storageManager.recalculateDiskUsage()
      return@withContext Result.success()
    }

    ensureNotificationChannel()
    val notificationId = NOTIFICATION_BASE_ID + (downloadKey.hashCode() and 0x7FFF)
    runCatching {
      setForeground(buildForegroundInfo(notificationId, entity.title, entity.toDomain().progressPercent))
    }

    val existingBytes = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
    downloadDao.updateProgress(
      key = downloadKey,
      downloadedBytes = existingBytes,
      totalBytes = entity.totalBytes,
      status = DownloadStatus.DOWNLOADING.name
    )

    try {
      val requestBuilder = Request.Builder()
        .url(entity.sourceUrl)
        .get()
      if (existingBytes > 0L) {
        requestBuilder.header("Range", "bytes=$existingBytes-")
      }

      okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
        if (response.code == 416 && existingBytes > 0L) {
          // Range already satisfied; finalize file
          if (finalFile.exists()) finalFile.delete()
          partFile.renameTo(finalFile)
          val finalLen = finalFile.length()
          downloadDao.updateProgress(
            key = downloadKey,
            downloadedBytes = finalLen,
            totalBytes = finalLen,
            status = DownloadStatus.COMPLETED.name
          )
          storageManager.recalculateDiskUsage()
          return@withContext Result.success()
        }

        if (!response.isSuccessful) {
          throw IOException("Download HTTP ${response.code}")
        }

        val isPartial = response.code == 206 && existingBytes > 0L
        val body = response.body
        val contentLen = body.contentLength().takeIf { it > 0L } ?: 0L
        val resolvedTotal = when {
          isPartial && contentLen > 0L -> existingBytes + contentLen
          contentLen > 0L -> contentLen
          else -> entity.totalBytes
        }

        var writtenBytes = if (isPartial) existingBytes else 0L
        var lastEmitTimeMs = 0L

        body.byteStream().use { input ->
          FileOutputStream(partFile, /* append = */ isPartial).use { output ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE_BYTES)
            while (true) {
              if (isStopped) {
                throw CancellationException("Worker stopped")
              }
              val read = input.read(buffer)
              if (read == -1) break
              output.write(buffer, 0, read)
              writtenBytes += read

              val now = System.currentTimeMillis()
              if (now - lastEmitTimeMs >= PROGRESS_THROTTLE_MS) {
                lastEmitTimeMs = now
                downloadDao.updateProgress(
                  key = downloadKey,
                  downloadedBytes = writtenBytes,
                  totalBytes = resolvedTotal,
                  status = DownloadStatus.DOWNLOADING.name
                )
                val pct = if (resolvedTotal > 0L) {
                  ((writtenBytes * 100L) / resolvedTotal).toInt().coerceIn(0, 100)
                } else {
                  0
                }
                runCatching {
                  setForeground(buildForegroundInfo(notificationId, entity.title, pct))
                }
              }
            }
            output.flush()
          }
        }

        if (finalFile.exists()) {
          finalFile.delete()
        }
        if (!partFile.renameTo(finalFile)) {
          partFile.copyTo(finalFile, overwrite = true)
          partFile.delete()
        }

        val completedBytes = finalFile.length().coerceAtLeast(writtenBytes)
        downloadDao.updateProgress(
          key = downloadKey,
          downloadedBytes = completedBytes,
          totalBytes = completedBytes,
          status = DownloadStatus.COMPLETED.name
        )
        storageManager.recalculateDiskUsage()
        Result.success()
      }
    } catch (cancelled: CancellationException) {
      val latest = downloadDao.getDownloadByKey(downloadKey)
      if (latest != null && latest.status != DownloadStatus.PAUSED.name) {
        val currentPart = if (partFile.exists()) partFile.length() else latest.downloadedBytes
        downloadDao.updateProgress(
          key = downloadKey,
          downloadedBytes = currentPart,
          totalBytes = latest.totalBytes,
          status = DownloadStatus.PAUSED.name
        )
      }
      storageManager.recalculateDiskUsage()
      throw cancelled
    } catch (ioe: IOException) {
      val currentPart = if (partFile.exists()) partFile.length() else entity.downloadedBytes
      if (runAttemptCount < MAX_AUTO_RETRIES) {
        downloadDao.updateProgress(
          key = downloadKey,
          downloadedBytes = currentPart,
          totalBytes = entity.totalBytes,
          status = DownloadStatus.QUEUED.name
        )
        Result.retry()
      } else {
        downloadDao.updateProgress(
          key = downloadKey,
          downloadedBytes = currentPart,
          totalBytes = entity.totalBytes,
          status = DownloadStatus.FAILED.name
        )
        storageManager.recalculateDiskUsage()
        Result.failure()
      }
    } catch (_: Throwable) {
      val currentPart = if (partFile.exists()) partFile.length() else entity.downloadedBytes
      downloadDao.updateProgress(
        key = downloadKey,
        downloadedBytes = currentPart,
        totalBytes = entity.totalBytes,
        status = DownloadStatus.FAILED.name
      )
      storageManager.recalculateDiskUsage()
      Result.failure()
    }
  }

  private fun ensureNotificationChannel() {
    val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
      ?: return
    if (nm.getNotificationChannel(CHANNEL_ID) == null) {
      val channel = NotificationChannel(
        CHANNEL_ID,
        appContext.getString(R.string.download_notification_channel),
        NotificationManager.IMPORTANCE_LOW
      )
      nm.createNotificationChannel(channel)
    }
  }

  private fun buildForegroundInfo(
    notificationId: Int,
    title: String,
    progressPercent: Int
  ): ForegroundInfo {
    val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
      .setSmallIcon(android.R.drawable.stat_sys_download)
      .setContentTitle(appContext.getString(R.string.download_notification_title, title))
      .setProgress(100, progressPercent.coerceIn(0, 100), progressPercent <= 0)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .build()

    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      ForegroundInfo(
        notificationId,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
      )
    } else {
      ForegroundInfo(notificationId, notification)
    }
  }

  companion object {
    const val KEY_DOWNLOAD_KEY = "download_key"
    private const val CHANNEL_ID = "m4christ_downloads"
    private const val NOTIFICATION_BASE_ID = 4100
    private const val DEFAULT_BUFFER_SIZE_BYTES = 32 * 1024
    private const val PROGRESS_THROTTLE_MS = 450L
    private const val MAX_AUTO_RETRIES = 3

    fun uniqueWorkName(downloadKey: String): String = "m4christ_download_$downloadKey"
  }
}
