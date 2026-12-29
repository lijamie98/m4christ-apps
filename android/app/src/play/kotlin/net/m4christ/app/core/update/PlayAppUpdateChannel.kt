package net.m4christ.app.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Google Play Store update channel (`play` product flavor).
 *
 * Strictly uses Google Play's official In-App Updates API (`AppUpdateManager`) and Play Store
 * listing intents — never downloads or links to external APK files, complying 100% with Google
 * Play's Device and Network Abuse policy.
 */
@Singleton
class PlayAppUpdateChannel @Inject constructor(
  @ApplicationContext private val appContext: Context,
  okHttpClient: OkHttpClient,
  private val json: Json
) : AppUpdateChannel {

  private val appUpdateManager: AppUpdateManager by lazy {
    AppUpdateManagerFactory.create(appContext).also { manager ->
      manager.registerListener(installStateListener)
    }
  }

  private val metadataClient: OkHttpClient by lazy {
    okHttpClient.newBuilder()
      .dispatcher(createBackgroundUpdateHttpDispatcher())
      .connectTimeout(2_500, TimeUnit.MILLISECONDS)
      .readTimeout(2_500, TimeUnit.MILLISECONDS)
      .callTimeout(3_500, TimeUnit.MILLISECONDS)
      .build()
  }

  private val _downloadedUpdateReady = MutableStateFlow(false)
  override val downloadedUpdateReady: StateFlow<Boolean> = _downloadedUpdateReady.asStateFlow()

  @Volatile
  private var cachedPlayUpdateInfo: AppUpdateInfo? = null

  private val installStateListener = InstallStateUpdatedListener { state ->
    if (state.installStatus() == InstallStatus.DOWNLOADED) {
      _downloadedUpdateReady.value = true
    }
  }

  override suspend fun checkForUpdate(
    currentVersionCode: Int,
    currentVersionName: String
  ): UpdateCheckResult = withContext(Dispatchers.IO) {
    withTimeoutOrNull(TOTAL_CHECK_TIMEOUT_MS) {
      coroutineScope {
        val playInfoDeferred = async {
          withTimeoutOrNull(PLAY_INFO_TIMEOUT_MS) {
            runCatching { appUpdateManager.appUpdateInfo.awaitOrNull() }.getOrNull()
          }
        }
        val metadataDeferred = async {
          if (appContext.hasActiveInternetCapability()) {
            fetchOptionalReleaseMetadata(VersionManifestEvaluator.PRIMARY_MANIFEST_URL)
              ?: fetchOptionalReleaseMetadata(VersionManifestEvaluator.FALLBACK_MANIFEST_URL)
          } else {
            null
          }
        }

        val playInfo = playInfoDeferred.await()
        cachedPlayUpdateInfo = playInfo

        if (playInfo?.installStatus() == InstallStatus.DOWNLOADED) {
          _downloadedUpdateReady.value = true
        }

        val metadata = metadataDeferred.await()
        val minSupported = metadata?.minSupportedVersionCode ?: 1
        val isRequiredByPolicy = currentVersionCode < minSupported ||
          (playInfo?.updatePriority() ?: 0) >= HIGH_PRIORITY_THRESHOLD

        if (playInfo != null) {
          val availability = playInfo.updateAvailability()
          val isAvailable = availability == UpdateAvailability.UPDATE_AVAILABLE ||
            availability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS

          if (isAvailable) {
            val playVersionCode = playInfo.availableVersionCode().takeIf { it > 0 }
              ?: maxOf(currentVersionCode + 1, metadata?.latestVersionCode ?: 0)
            val displayVersion = metadata?.latestVersionName
              ?.let { VersionManifestEvaluator.stripVersionPrefix(it) }
              ?.takeIf {
                it.isNotEmpty() &&
                  (metadata.latestVersionCode <= 0 || metadata.latestVersionCode == playVersionCode)
              }
              ?: playVersionCode.toString()

            return@coroutineScope UpdateCheckResult.UpdateAvailable(
              AvailableAppUpdate(
                latestVersionCode = playVersionCode,
                latestVersionName = displayVersion,
                minSupportedVersionCode = minSupported,
                urgency = if (isRequiredByPolicy) UpdateUrgency.REQUIRED else UpdateUrgency.OPTIONAL,
                releaseNotesZhCn = metadata?.releaseNotes?.zhCn?.trim().orEmpty(),
                releaseNotesZhTw = metadata?.releaseNotes?.zhTw?.trim().orEmpty()
              )
            )
          }

          if (!isRequiredByPolicy) {
            return@coroutineScope UpdateCheckResult.UpToDate(currentVersionName = currentVersionName)
          }
        }

        // If currentVersionCode < minSupportedVersionCode (e.g. deprecated API contract), surface required Play Store update
        if (metadata != null && currentVersionCode < minSupported) {
          val latestCode = maxOf(metadata.latestVersionCode, minSupported)
          val latestName = VersionManifestEvaluator.stripVersionPrefix(metadata.latestVersionName)
            .ifEmpty { latestCode.toString() }
          return@coroutineScope UpdateCheckResult.UpdateAvailable(
            AvailableAppUpdate(
              latestVersionCode = latestCode,
              latestVersionName = latestName,
              minSupportedVersionCode = minSupported,
              urgency = UpdateUrgency.REQUIRED,
              releaseNotesZhCn = metadata.releaseNotes.zhCn.trim(),
              releaseNotesZhTw = metadata.releaseNotes.zhTw.trim()
            )
          )
        }

        if (playInfo == null) {
          UpdateCheckResult.Unavailable
        } else {
          UpdateCheckResult.UpToDate(currentVersionName = currentVersionName)
        }
      }
    } ?: UpdateCheckResult.Unavailable
  }

  /**
   * Fetches only release notes and `minSupportedVersionCode` from `version.json` (ignoring APK URLs).
   */
  private suspend fun fetchOptionalReleaseMetadata(url: String): AndroidVersionInfoDto? {
    if (url.isBlank()) return null
    val request = runCatching {
      Request.Builder()
        .url(url)
        .header("Accept", "application/json")
        .get()
        .build()
    }.getOrNull() ?: return null

    return metadataClient.newCall(request).awaitMappedOrNull { response ->
      if (!response.isSuccessful) return@awaitMappedOrNull null
      json.decodeFromString<AppVersionManifestDto>(response.body.string()).android
        ?.takeIf { it.latestVersionCode > 0 || it.latestVersionName.isNotBlank() }
    }
  }

  override fun triggerUpdate(
    context: Context,
    update: AvailableAppUpdate
  ): Boolean {
    val activity = context.findActivity()
    val playInfo = cachedPlayUpdateInfo
    if (activity != null && playInfo != null) {
      val preferredType = if (update.isRequired) AppUpdateType.IMMEDIATE else AppUpdateType.FLEXIBLE
      val resolvedType = when {
        playInfo.isUpdateTypeAllowed(preferredType) -> preferredType
        playInfo.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) -> AppUpdateType.IMMEDIATE
        playInfo.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> AppUpdateType.FLEXIBLE
        else -> null
      }
      if (resolvedType != null) {
        val started = runCatching {
          appUpdateManager.startUpdateFlow(
            playInfo,
            activity,
            AppUpdateOptions.defaultOptions(resolvedType)
          )
          true
        }.getOrDefault(false)
        if (started) return true
      }
    }
    return openPlayStoreListing(context)
  }

  override fun completeDownloadedUpdate(): Boolean = runCatching {
    _downloadedUpdateReady.value = false
    appUpdateManager.completeUpdate()
    true
  }.getOrDefault(false)

  private fun openPlayStoreListing(context: Context): Boolean {
    val pkg = appContext.packageName
    val marketOpened = runCatching {
      val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).apply {
        setPackage("com.android.vending")
        if (context.findActivity() == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      context.startActivity(intent)
      true
    }.getOrDefault(false)
    if (marketOpened) return true

    return runCatching {
      val webIntent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("https://play.google.com/store/apps/details?id=$pkg")
      ).apply {
        if (context.findActivity() == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      context.startActivity(webIntent)
      true
    }.getOrDefault(false)
  }

  private suspend fun <T> Task<T>.awaitOrNull(): T? =
    suspendCancellableCoroutine { cont ->
      addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
      }
      addOnFailureListener {
        if (cont.isActive) cont.resume(null)
      }
      addOnCanceledListener {
        if (cont.isActive) cont.resume(null)
      }
    }

  companion object {
    private const val HIGH_PRIORITY_THRESHOLD = 4
    private const val PLAY_INFO_TIMEOUT_MS = 3_500L
    private const val TOTAL_CHECK_TIMEOUT_MS = 6_000L
  }
}
