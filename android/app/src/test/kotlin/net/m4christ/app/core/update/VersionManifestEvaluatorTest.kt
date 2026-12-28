package net.m4christ.app.core.update

import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.network.NetworkModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionManifestEvaluatorTest {

  @Test
  fun `evaluateAndroidInfo returns UpToDate when currentVersionCode matches or exceeds latest`() {
    val info = AndroidVersionInfoDto(
      latestVersionCode = 3,
      latestVersionName = "1.0.2",
      minSupportedVersionCode = 2
    )

    val exactMatch = VersionManifestEvaluator.evaluateAndroidInfo(
      info = info,
      currentVersionCode = 3,
      currentVersionName = "1.0.2"
    )
    assertEquals(UpdateCheckResult.UpToDate("1.0.2"), exactMatch)

    val aheadDevBuild = VersionManifestEvaluator.evaluateAndroidInfo(
      info = info,
      currentVersionCode = 4,
      currentVersionName = "1.0.3"
    )
    assertEquals(UpdateCheckResult.UpToDate("1.0.3"), aheadDevBuild)
  }

  @Test
  fun `evaluateAndroidInfo distinguishes OPTIONAL vs REQUIRED update urgency`() {
    val info = AndroidVersionInfoDto(
      latestVersionCode = 5,
      latestVersionName = "v1.2.0",
      minSupportedVersionCode = 4,
      sha256 = "abc123",
      releaseNotes = LocalizedReleaseNotesDto(
        zhCn = "• 新增聚会时间",
        zhTw = "• 新增聚會時間"
      )
    )

    val optional = VersionManifestEvaluator.evaluateAndroidInfo(
      info = info,
      currentVersionCode = 4,
      currentVersionName = "1.1.0",
      resolvedDownloadUrl = "https://www.m4christ.net/app/m4christ-app-1.2.0.apk"
    ) as UpdateCheckResult.UpdateAvailable
    assertEquals(UpdateUrgency.OPTIONAL, optional.update.urgency)
    assertFalse(optional.update.isRequired)
    assertEquals("1.2.0", optional.update.latestVersionName)
    assertEquals("abc123", optional.update.sha256)

    val required = VersionManifestEvaluator.evaluateAndroidInfo(
      info = info,
      currentVersionCode = 3,
      currentVersionName = "1.0.2"
    ) as UpdateCheckResult.UpdateAvailable
    assertEquals(UpdateUrgency.REQUIRED, required.update.urgency)
    assertTrue(required.update.isRequired)
  }

  @Test
  fun `evaluateAndroidInfo compares semantic version when latestVersionCode is omitted`() {
    val githubFallbackInfo = AndroidVersionInfoDto(
      latestVersionCode = 0,
      latestVersionName = "v1.1.0",
      minSupportedVersionCode = 1
    )

    val newer = VersionManifestEvaluator.evaluateAndroidInfo(
      info = githubFallbackInfo,
      currentVersionCode = 3,
      currentVersionName = "1.0.2"
    )
    assertTrue(newer is UpdateCheckResult.UpdateAvailable)
    val update = (newer as UpdateCheckResult.UpdateAvailable).update
    assertEquals("1.1.0", update.latestVersionName)
    assertEquals(4, update.latestVersionCode)

    val same = VersionManifestEvaluator.evaluateAndroidInfo(
      info = githubFallbackInfo,
      currentVersionCode = 4,
      currentVersionName = "1.1.0"
    )
    assertEquals(UpdateCheckResult.UpToDate("1.1.0"), same)
  }

  @Test
  fun `isSoftUpdateSnoozed suppresses only matching OPTIONAL version within 7-day cooldown`() {
    val now = 1_700_000_000_000L
    val oneDayAgo = now - 24L * 60L * 60L * 1_000L
    val eightDaysAgo = now - 8L * 24L * 60L * 60L * 1_000L

    val optionalV4 = AvailableAppUpdate(
      latestVersionCode = 4,
      latestVersionName = "1.1.0",
      urgency = UpdateUrgency.OPTIONAL
    )
    val requiredV4 = optionalV4.copy(urgency = UpdateUrgency.REQUIRED)

    // Matching version dismissed 1 day ago -> snoozed
    assertTrue(
      VersionManifestEvaluator.isSoftUpdateSnoozed(
        update = optionalV4,
        dismissedVersionCode = 4,
        dismissedAtEpochMs = oneDayAgo,
        nowEpochMs = now
      )
    )

    // Newer version (v5) ships -> NOT snoozed
    assertFalse(
      VersionManifestEvaluator.isSoftUpdateSnoozed(
        update = optionalV4.copy(latestVersionCode = 5, latestVersionName = "1.2.0"),
        dismissedVersionCode = 4,
        dismissedAtEpochMs = oneDayAgo,
        nowEpochMs = now
      )
    )

    // 8 days elapsed -> cooldown expired -> NOT snoozed
    assertFalse(
      VersionManifestEvaluator.isSoftUpdateSnoozed(
        update = optionalV4,
        dismissedVersionCode = 4,
        dismissedAtEpochMs = eightDaysAgo,
        nowEpochMs = now
      )
    )

    // REQUIRED update -> NEVER snoozed
    assertFalse(
      VersionManifestEvaluator.isSoftUpdateSnoozed(
        update = requiredV4,
        dismissedVersionCode = 4,
        dismissedAtEpochMs = oneDayAgo,
        nowEpochMs = now
      )
    )
  }

  @Test
  fun `localizedReleaseNotes returns exact script or transliterates single-script fallback`() {
    val dualNotes = AvailableAppUpdate(
      latestVersionCode = 4,
      latestVersionName = "1.1.0",
      releaseNotesZhCn = "• 简体更新说明",
      releaseNotesZhTw = "• 繁體更新說明"
    )
    assertEquals("• 简体更新说明", dualNotes.localizedReleaseNotes(AppLanguage.SIMPLIFIED_CHINESE))
    assertEquals("• 繁體更新說明", dualNotes.localizedReleaseNotes(AppLanguage.TRADITIONAL_CHINESE))

    val singleScriptNotes = AvailableAppUpdate(
      latestVersionCode = 4,
      latestVersionName = "1.1.0",
      releaseNotesZhCn = "• 优化离线音频播放",
      releaseNotesZhTw = ""
    )
    val convertedTw = singleScriptNotes.localizedReleaseNotes(AppLanguage.TRADITIONAL_CHINESE)
    assertTrue(convertedTw.contains("離線"))
  }

  @Test
  fun `manifest deserialization parses apkSizeBytes and ignores future iOS or Phase 2 fields`() {
    val json = NetworkModule.provideJson()
    val rawManifest = """
      {
        "schemaVersion": 1,
        "android": {
          "latestVersionCode": 4,
          "latestVersionName": "1.1.0",
          "minSupportedVersionCode": 2,
          "apkUrl": "https://www.m4christ.net/app/m4christ-app-1.1.0.apk",
          "fallbackApkUrl": "https://video.m4christ.net/app/m4christ-app-1.1.0.apk",
          "releasePageUrl": "https://www.m4christ.net/app",
          "apkSizeBytes": 4490328,
          "sha256": "dc2a3f5e6cb08ce1117285fc10c265a14f883c0bcb35f915acf8d0176ef2f979",
          "futureAndroidField": "ignored-safely"
        },
        "ios": {
          "latestVersionName": "1.0.0",
          "appStoreUrl": "https://apps.apple.com/app/id0000000000"
        }
      }
    """.trimIndent()

    val parsed = json.decodeFromString<AppVersionManifestDto>(rawManifest)
    val androidInfo = requireNotNull(parsed.android)
    assertEquals(4_490_328L, androidInfo.apkSizeBytes)

    val eval = VersionManifestEvaluator.evaluateAndroidInfo(
      info = androidInfo,
      currentVersionCode = 3,
      currentVersionName = "1.0.2"
    ) as UpdateCheckResult.UpdateAvailable
    assertEquals(4_490_328L, eval.update.apkSizeBytes)

    val withoutSize = VersionManifestEvaluator.evaluateAndroidInfo(
      info = androidInfo.copy(apkSizeBytes = 0L),
      currentVersionCode = 3,
      currentVersionName = "1.0.2"
    ) as UpdateCheckResult.UpdateAvailable
    assertNull(withoutSize.update.apkSizeBytes)
  }
}
