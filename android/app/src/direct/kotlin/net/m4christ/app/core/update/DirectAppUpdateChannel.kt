package net.m4christ.app.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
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
 * 1. Primary (`m4christ.net` — fast & reachable inside Mainland China):
 *    `https://www.m4christ.net/app/version.json`
 * 2. Secondary (GitHub Releases `version.json` asset — works out-of-the-box on GitHub Releases):
 *    `https://github.com/lijamie98/m4christ-apps/releases/latest/download/version.json`
 * 3. Tertiary (GitHub Releases REST API — works even if a release only attached an `.apk` asset):
 *    `https://api.github.com/repos/lijamie98/m4christ-apps/releases/latest`
 */
@Singleton
class DirectAppUpdateChannel internal constructor(
  okHttpClient: OkHttpClient,
  private val json: Json,
  private val primaryManifestUrl: String,
  private val githubManifestUrl: String,
  private val githubLatestReleaseApiUrl: String
) : AppUpdateChannel {

  @Inject
  constructor(
    okHttpClient: OkHttpClient,
    json: Json
  ) : this(
    okHttpClient = okHttpClient,
    json = json,
    primaryManifestUrl = VersionManifestEvaluator.PRIMARY_MANIFEST_URL,
    githubManifestUrl = DEFAULT_GITHUB_MANIFEST_URL,
    githubLatestReleaseApiUrl = DEFAULT_GITHUB_LATEST_RELEASE_API_URL
  )

  private val checkClient: OkHttpClient = okHttpClient.newBuilder()
    .connectTimeout(4_000, TimeUnit.MILLISECONDS)
    .readTimeout(5_000, TimeUnit.MILLISECONDS)
    .callTimeout(7_000, TimeUnit.MILLISECONDS)
    .build()

  private val probeClient: OkHttpClient = okHttpClient.newBuilder()
    .connectTimeout(2_500, TimeUnit.MILLISECONDS)
    .readTimeout(2_500, TimeUnit.MILLISECONDS)
    .callTimeout(3_500, TimeUnit.MILLISECONDS)
    .build()

  private val _downloadedUpdateReady = MutableStateFlow(false)
  override val downloadedUpdateReady: StateFlow<Boolean> = _downloadedUpdateReady.asStateFlow()

  override suspend fun checkForUpdate(
    currentVersionCode: Int,
    currentVersionName: String
  ): UpdateCheckResult = withContext(Dispatchers.IO) {
    val androidInfo = fetchManifestAndroidInfo(primaryManifestUrl)
      ?: fetchManifestAndroidInfo(githubManifestUrl)
      ?: fetchGitHubReleaseAsAndroidInfo(githubLatestReleaseApiUrl)
      ?: return@withContext UpdateCheckResult.Unavailable

    val preEval = VersionManifestEvaluator.evaluateAndroidInfo(
      info = androidInfo,
      currentVersionCode = currentVersionCode,
      currentVersionName = currentVersionName
    )
    if (preEval !is UpdateCheckResult.UpdateAvailable) {
      return@withContext preEval
    }

    val resolvedUrl = resolveReachableDownloadUrl(androidInfo)
    UpdateCheckResult.UpdateAvailable(
      preEval.update.copy(downloadUrl = resolvedUrl)
    )
  }

  private fun fetchManifestAndroidInfo(url: String): AndroidVersionInfoDto? = runCatching {
    if (url.isBlank()) return null
    val request = Request.Builder()
      .url(url)
      .header("Accept", "application/json")
      .get()
      .build()
    checkClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) return@use null
      val bodyText = response.body.string()
      json.decodeFromString<AppVersionManifestDto>(bodyText).android
    }
  }.getOrNull()

  private fun fetchGitHubReleaseAsAndroidInfo(apiUrl: String): AndroidVersionInfoDto? = runCatching {
    if (apiUrl.isBlank()) return null
    val request = Request.Builder()
      .url(apiUrl)
      .header("Accept", "application/vnd.github+json")
      .get()
      .build()
    checkClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) return@use null
      val release = json.decodeFromString<GitHubLatestReleaseDto>(response.body.string())
      if (release.draft || release.prerelease) return@use null

      val versionName = VersionManifestEvaluator.stripVersionPrefix(release.tagName)
      if (versionName.isEmpty()) return@use null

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
  }.getOrNull()

  /**
   * Prefers `apkUrl` (typically on `m4christ.net` for Mainland China accessibility) when reachable,
   * and falls back seamlessly to `fallbackApkUrl` (GitHub Release asset) when `m4christ.net` does
   * not yet host the new binary.
   */
  internal fun resolveReachableDownloadUrl(info: AndroidVersionInfoDto): String {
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

  private fun isUrlReachable(url: String): Boolean = runCatching {
    val headReq = Request.Builder().url(url).head().build()
    probeClient.newCall(headReq).execute().use { resp ->
      if (resp.isSuccessful) return@use true
      if (resp.code == 405) {
        // Fallback to 1-byte Range GET if server disallows HEAD
        val rangeReq = Request.Builder()
          .url(url)
          .header("Range", "bytes=0-0")
          .get()
          .build()
        probeClient.newCall(rangeReq).execute().use { rangeResp -> rangeResp.isSuccessful }
      } else {
        false
      }
    }
  }.getOrDefault(false)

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
  }
}
