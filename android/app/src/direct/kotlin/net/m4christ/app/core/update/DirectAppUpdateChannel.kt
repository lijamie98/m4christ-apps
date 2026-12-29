package net.m4christ.app.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
internal data class GitHubReleaseAssetDto(
  val name: String = "",
  @SerialName("browser_download_url") val browserDownloadUrl: String = ""
)

@Serializable
internal data class GitHubLatestReleaseDto(
  @SerialName("tag_name") val tagName: String = "",
  val draft: Boolean = false,
  val prerelease: Boolean = false,
  val body: String = "",
  @SerialName("html_url") val htmlUrl: String = "",
  val assets: List<GitHubReleaseAssetDto> = emptyList()
)

/**
 * Direct-APK update channel for website & Mainland China builds (zero GMS / Google Play dependencies).
 *
 * Resolution chain:
 * 1. Primary (`www.m4christ.net` — fast & reachable inside Mainland China):
 *    `https://www.m4christ.net/app/version.json`
 * 2. Mirror (`video.m4christ.net` — direct static CDN origin without web server hop):
 *    `https://video.m4christ.net/app/version.json`
 * 3. Secondary (GitHub Releases `version.json` asset — works out-of-the-box on GitHub Releases):
 *    `https://github.com/lijamie98/m4christ-apps/releases/latest/download/version.json`
 * 4. Tertiary (GitHub Releases REST API — works even if a release only attached an `.apk` asset):
 *    `https://api.github.com/repos/lijamie98/m4christ-apps/releases/latest`
 */
@Singleton
class DirectAppUpdateChannel internal constructor(
  okHttpClient: OkHttpClient,
  private val json: Json,
  private val primaryManifestUrl: String,
  private val githubManifestUrl: String,
  private val githubLatestReleaseApiUrl: String,
  private val fallbackManifestUrl: String = "",
  private val isNetworkAvailable: () -> Boolean = { true },
  private val totalCheckTimeoutMs: Long = DEFAULT_TOTAL_CHECK_TIMEOUT_MS
) : AppUpdateChannel {

  @Inject
  constructor(
    @ApplicationContext appContext: Context,
    okHttpClient: OkHttpClient,
    json: Json
  ) : this(
    okHttpClient = okHttpClient,
    json = json,
    primaryManifestUrl = VersionManifestEvaluator.PRIMARY_MANIFEST_URL,
    githubManifestUrl = DEFAULT_GITHUB_MANIFEST_URL,
    githubLatestReleaseApiUrl = DEFAULT_GITHUB_LATEST_RELEASE_API_URL,
    fallbackManifestUrl = VersionManifestEvaluator.FALLBACK_MANIFEST_URL,
    isNetworkAvailable = { appContext.hasActiveInternetCapability() }
  )

  private val backgroundDispatcher by lazy {
    createBackgroundUpdateHttpDispatcher()
  }

  private val checkClient: OkHttpClient by lazy {
    okHttpClient.newBuilder()
      .dispatcher(backgroundDispatcher)
      .connectTimeout(2_500, TimeUnit.MILLISECONDS)
      .readTimeout(3_000, TimeUnit.MILLISECONDS)
      .callTimeout(4_000, TimeUnit.MILLISECONDS)
      .build()
  }

  private val probeClient: OkHttpClient by lazy {
    okHttpClient.newBuilder()
      .dispatcher(backgroundDispatcher)
      .connectTimeout(2_000, TimeUnit.MILLISECONDS)
      .readTimeout(2_000, TimeUnit.MILLISECONDS)
      .callTimeout(3_000, TimeUnit.MILLISECONDS)
      .build()
  }

  private val _downloadedUpdateReady = MutableStateFlow(false)
  override val downloadedUpdateReady: StateFlow<Boolean> = _downloadedUpdateReady.asStateFlow()

  override suspend fun checkForUpdate(
    currentVersionCode: Int,
    currentVersionName: String
  ): UpdateCheckResult = withContext(Dispatchers.IO) {
    if (!isNetworkAvailable()) {
      return@withContext UpdateCheckResult.Unavailable
    }

    withTimeoutOrNull(totalCheckTimeoutMs) {
      val androidInfo = fetchManifestAndroidInfo(primaryManifestUrl)
        ?: fetchManifestAndroidInfo(fallbackManifestUrl)
        ?: fetchManifestAndroidInfo(githubManifestUrl)
        ?: fetchGitHubReleaseAsAndroidInfo(githubLatestReleaseApiUrl)
        ?: return@withTimeoutOrNull UpdateCheckResult.Unavailable

      val preEval = VersionManifestEvaluator.evaluateAndroidInfo(
        info = androidInfo,
        currentVersionCode = currentVersionCode,
        currentVersionName = currentVersionName
      )
      if (preEval !is UpdateCheckResult.UpdateAvailable) {
        return@withTimeoutOrNull preEval
      }

      val resolvedUrl = resolveReachableDownloadUrl(androidInfo)
      UpdateCheckResult.UpdateAvailable(
        preEval.update.copy(downloadUrl = resolvedUrl)
      )
    } ?: UpdateCheckResult.Unavailable
  }

  private suspend fun fetchManifestAndroidInfo(url: String): AndroidVersionInfoDto? {
    if (url.isBlank()) return null
    val request = runCatching {
      Request.Builder()
        .url(url)
        .header("Accept", "application/json")
        .get()
        .build()
    }.getOrNull() ?: return null

    return checkClient.newCall(request).awaitMappedOrNull { response ->
      if (!response.isSuccessful) return@awaitMappedOrNull null
      val bodyText = response.body.string()
      json.decodeFromString<AppVersionManifestDto>(bodyText).android
        ?.takeIf { it.latestVersionCode > 0 || it.latestVersionName.isNotBlank() }
    }
  }

  private suspend fun fetchGitHubReleaseAsAndroidInfo(apiUrl: String): AndroidVersionInfoDto? {
    if (apiUrl.isBlank()) return null
    val request = runCatching {
      Request.Builder()
        .url(apiUrl)
        .header("Accept", "application/vnd.github+json")
        .get()
        .build()
    }.getOrNull() ?: return null

    return checkClient.newCall(request).awaitMappedOrNull { response ->
      if (!response.isSuccessful) return@awaitMappedOrNull null
      val release = json.decodeFromString<GitHubLatestReleaseDto>(response.body.string())
      if (release.draft || release.prerelease) return@awaitMappedOrNull null

      val versionName = VersionManifestEvaluator.stripVersionPrefix(release.tagName)
      if (versionName.isEmpty()) return@awaitMappedOrNull null

      val apkAsset = release.assets.firstOrNull { asset ->
        asset.name.endsWith(".apk", ignoreCase = true) &&
          !asset.name.contains("-play-", ignoreCase = true) &&
          asset.browserDownloadUrl.isNotBlank()
      } ?: release.assets.firstOrNull { asset ->
        asset.name.endsWith(".apk", ignoreCase = true) && asset.browserDownloadUrl.isNotBlank()
      }

      val cleanedNotes = release.body.trim()
      AndroidVersionInfoDto(
        latestVersionCode = 0,
        latestVersionName = versionName,
        minSupportedVersionCode = 1,
        apkUrl = apkAsset?.browserDownloadUrl.orEmpty(),
        releasePageUrl = release.htmlUrl.ifBlank { DEFAULT_WEBSITE_URL },
        releaseNotes = LocalizedReleaseNotesDto(
          zhCn = cleanedNotes,
          zhTw = ""
        )
      )
    }
  }

  /**
   * Prefers `apkUrl` (typically on `m4christ.net` for Mainland China accessibility) when reachable,
   * and falls back seamlessly to `fallbackApkUrl` (mirror / GitHub Release asset) when `apkUrl` does
   * not yet host the new binary.
   */
  internal suspend fun resolveReachableDownloadUrl(info: AndroidVersionInfoDto): String {
    val primary = info.apkUrl.trim()
    val fallback = info.fallbackApkUrl.trim()
    val releasePage = info.releasePageUrl.trim().ifEmpty { DEFAULT_WEBSITE_URL }

    if (primary.isNotEmpty() && fallback.isNotEmpty() && primary != fallback) {
      return if (isUrlReachable(primary)) primary else fallback
    }
    if (primary.isNotEmpty()) return primary
    if (fallback.isNotEmpty()) return fallback
    return releasePage
  }

  private suspend fun isUrlReachable(url: String): Boolean {
    val headReq = runCatching { Request.Builder().url(url).head().build() }.getOrNull()
      ?: return false
    val headStatus = probeClient.newCall(headReq).awaitMappedOrNull { resp ->
      resp.code to resp.isSuccessful
    } ?: return false

    if (headStatus.second) return true
    if (headStatus.first == 405) {
      // Fallback to 1-byte Range GET if server disallows HEAD
      val rangeReq = runCatching {
        Request.Builder()
          .url(url)
          .header("Range", "bytes=0-0")
          .get()
          .build()
      }.getOrNull() ?: return false
      return probeClient.newCall(rangeReq).awaitMappedOrNull { rangeResp ->
        rangeResp.isSuccessful
      } ?: false
    }
    return false
  }

  override fun triggerUpdate(
    context: Context,
    update: AvailableAppUpdate
  ): Boolean {
    val targetUrl = update.downloadUrl.trim().ifEmpty { DEFAULT_WEBSITE_URL }
    return runCatching {
      val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
        if (context.findActivity() == null) {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      }
      context.startActivity(intent)
      true
    }.getOrDefault(false)
  }

  override fun completeDownloadedUpdate(): Boolean = false

  companion object {
    const val DEFAULT_GITHUB_MANIFEST_URL =
      "https://github.com/lijamie98/m4christ-apps/releases/latest/download/version.json"
    const val DEFAULT_GITHUB_LATEST_RELEASE_API_URL =
      "https://api.github.com/repos/lijamie98/m4christ-apps/releases/latest"
    const val DEFAULT_WEBSITE_URL = "https://www.m4christ.net"
    const val DEFAULT_TOTAL_CHECK_TIMEOUT_MS = 8_000L
  }
}
