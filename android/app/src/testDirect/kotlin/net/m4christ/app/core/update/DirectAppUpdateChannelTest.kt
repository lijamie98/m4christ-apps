package net.m4christ.app.core.update

import kotlinx.coroutines.test.runTest
import net.m4christ.app.core.network.NetworkModule
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectAppUpdateChannelTest {

  private val json = NetworkModule.provideJson()

  @Test
  fun `checkForUpdate uses primary m4christ manifest and primary APK URL when reachable`() = runTest {
    val primaryServer = MockWebServer()
    val githubServer = MockWebServer()
    primaryServer.start()
    githubServer.start()
    try {
      val primaryApkUrl = primaryServer.url("/app/m4christ-app-1.1.0.apk").toString()
      val fallbackApkUrl = githubServer.url("/releases/download/v1.1.0/m4christ-app-1.1.0.apk").toString()

      primaryServer.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBody(
            """
            {
              "schemaVersion": 1,
              "android": {
                "latestVersionCode": 4,
                "latestVersionName": "1.1.0",
                "minSupportedVersionCode": 2,
                "apkUrl": "$primaryApkUrl",
                "fallbackApkUrl": "$fallbackApkUrl",
                "releaseNotes": {
                  "zh-CN": "• 新增检查更新",
                  "zh-TW": "• 新增檢查更新"
                }
              }
            }
            """.trimIndent()
          )
      )
      // HEAD probe on primaryApkUrl succeeds
      primaryServer.enqueue(MockResponse().setResponseCode(200))

      val channel = DirectAppUpdateChannel(
        okHttpClient = OkHttpClient(),
        json = json,
        primaryManifestUrl = primaryServer.url("/app/version.json").toString(),
        githubManifestUrl = githubServer.url("/releases/latest/download/version.json").toString(),
        githubLatestReleaseApiUrl = githubServer.url("/repos/lijamie98/m4christ-apps/releases/latest").toString()
      )

      val result = channel.checkForUpdate(currentVersionCode = 3, currentVersionName = "1.0.2")
      assertTrue(result is UpdateCheckResult.UpdateAvailable)
      val update = (result as UpdateCheckResult.UpdateAvailable).update
      assertEquals(4, update.latestVersionCode)
      assertEquals("1.1.0", update.latestVersionName)
      assertEquals(primaryApkUrl, update.downloadUrl)
      assertEquals(0, githubServer.requestCount)
    } finally {
      primaryServer.shutdown()
      githubServer.shutdown()
    }
  }

  @Test
  fun `checkForUpdate falls back to GitHub version_json and fallbackApkUrl when website files return 404`() =
    runTest {
      val primaryServer = MockWebServer()
      val githubServer = MockWebServer()
      primaryServer.start()
      githubServer.start()
      try {
        val primaryApkUrl = primaryServer.url("/app/m4christ-app-1.1.0.apk").toString()
        val fallbackApkUrl = githubServer.url("/releases/download/v1.1.0/m4christ-app-1.1.0.apk").toString()

        // Website doesn't host version.json yet
        primaryServer.enqueue(MockResponse().setResponseCode(404))
        // GitHub Release serves version.json asset
        githubServer.enqueue(
          MockResponse()
            .setResponseCode(200)
            .setBody(
              """
              {
                "schemaVersion": 1,
                "android": {
                  "latestVersionCode": 4,
                  "latestVersionName": "1.1.0",
                  "minSupportedVersionCode": 2,
                  "apkUrl": "$primaryApkUrl",
                  "fallbackApkUrl": "$fallbackApkUrl"
                }
              }
              """.trimIndent()
            )
        )
        // HEAD probe on primaryApkUrl also returns 404 -> selects fallbackApkUrl!
        primaryServer.enqueue(MockResponse().setResponseCode(404))

        val channel = DirectAppUpdateChannel(
          okHttpClient = OkHttpClient(),
          json = json,
          primaryManifestUrl = primaryServer.url("/app/version.json").toString(),
          githubManifestUrl = githubServer.url("/releases/latest/download/version.json").toString(),
          githubLatestReleaseApiUrl = githubServer.url("/repos/lijamie98/m4christ-apps/releases/latest").toString()
        )

        val result = channel.checkForUpdate(currentVersionCode = 3, currentVersionName = "1.0.2")
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val update = (result as UpdateCheckResult.UpdateAvailable).update
        assertEquals(fallbackApkUrl, update.downloadUrl)
      } finally {
        primaryServer.shutdown()
        githubServer.shutdown()
      }
    }

  @Test
  fun `checkForUpdate falls back to GitHub releases REST API when no version_json asset exists`() =
    runTest {
      val primaryServer = MockWebServer()
      val githubServer = MockWebServer()
      primaryServer.start()
      githubServer.start()
      try {
        val githubApkUrl = githubServer.url("/assets/m4christ-app-1.1.0.apk").toString()

        primaryServer.enqueue(MockResponse().setResponseCode(404))
        githubServer.enqueue(MockResponse().setResponseCode(404))
        githubServer.enqueue(
          MockResponse()
            .setResponseCode(200)
            .setBody(
              """
              {
                "tag_name": "v1.1.0",
                "draft": false,
                "prerelease": false,
                "body": "• 修复若干问题",
                "html_url": "https://github.com/lijamie98/m4christ-apps/releases/tag/v1.1.0",
                "assets": [
                  {
                    "name": "m4christ-app-play-1.1.0.apk",
                    "browser_download_url": "https://example.com/play.apk"
                  },
                  {
                    "name": "m4christ-app-1.1.0.apk",
                    "browser_download_url": "$githubApkUrl"
                  }
                ]
              }
              """.trimIndent()
            )
        )

        val channel = DirectAppUpdateChannel(
          okHttpClient = OkHttpClient(),
          json = json,
          primaryManifestUrl = primaryServer.url("/app/version.json").toString(),
          githubManifestUrl = githubServer.url("/releases/latest/download/version.json").toString(),
          githubLatestReleaseApiUrl = githubServer.url("/repos/lijamie98/m4christ-apps/releases/latest").toString()
        )

        val result = channel.checkForUpdate(currentVersionCode = 3, currentVersionName = "1.0.2")
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val update = (result as UpdateCheckResult.UpdateAvailable).update
        assertEquals("1.1.0", update.latestVersionName)
        assertEquals(githubApkUrl, update.downloadUrl)
        assertEquals("• 修复若干问题", update.releaseNotesZhCn)
      } finally {
        primaryServer.shutdown()
        githubServer.shutdown()
      }
    }
}
