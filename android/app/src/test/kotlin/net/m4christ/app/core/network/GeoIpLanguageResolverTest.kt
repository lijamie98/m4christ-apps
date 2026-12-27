package net.m4christ.app.core.network

import kotlinx.coroutines.test.runTest
import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.model.DownloadRecord
import net.m4christ.app.core.model.DownloadStatus
import net.m4christ.app.core.model.UserPreferences
import net.m4christ.app.core.player.buildYouTubeIframeHtml
import net.m4christ.app.core.player.sanitizeYouTubeVideoId
import net.m4christ.app.feature.media.VideoDetailUiState
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoIpLanguageResolverTest {

  private val json = NetworkModule.provideJson()

  @Test
  fun `fromCountryCode maps TW HK MO to Traditional Chinese and others to Simplified Chinese`() {
    assertEquals(AppLanguage.TRADITIONAL_CHINESE, AppLanguage.fromCountryCode("TW"))
    assertEquals(AppLanguage.TRADITIONAL_CHINESE, AppLanguage.fromCountryCode(" hk "))
    assertEquals(AppLanguage.TRADITIONAL_CHINESE, AppLanguage.fromCountryCode("mo"))

    assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromCountryCode("CN"))
    assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromCountryCode("SG"))
    assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromCountryCode("MY"))
    assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromCountryCode("US"))
    assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromCountryCode(null))
    assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromCountryCode(""))
  }

  @Test
  fun `resolveInitialLanguage parses Cloudflare trace loc for Taiwan and US`() = runTest {
    val primary = MockWebServer()
    val fallback = MockWebServer()
    primary.start()
    fallback.start()
    try {
      primary.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBody("fl=542f301\nip=1.2.3.4\nloc=TW\ntls=TLSv1.3\n")
      )
      primary.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBody("fl=542f301\nip=5.6.7.8\nloc=US\ntls=TLSv1.3\n")
      )

      val resolver = GeoIpLanguageResolver(
        okHttpClient = OkHttpClient(),
        json = json,
        cloudflareTraceUrl = primary.url("/cdn-cgi/trace").toString(),
        countryIsUrl = fallback.url("/").toString()
      )

      val twResult = resolver.resolveInitialLanguage()
      assertEquals(
        GeoIpResult.Resolved("TW", AppLanguage.TRADITIONAL_CHINESE),
        twResult
      )
      assertEquals(0, fallback.requestCount)

      val usResult = resolver.resolveInitialLanguage()
      assertEquals(
        GeoIpResult.Resolved("US", AppLanguage.SIMPLIFIED_CHINESE),
        usResult
      )
    } finally {
      primary.shutdown()
      fallback.shutdown()
    }
  }

  @Test
  fun `resolveInitialLanguage falls back to country_is JSON when primary fails or returns XX`() =
    runTest {
      val primary = MockWebServer()
      val fallback = MockWebServer()
      primary.start()
      fallback.start()
      try {
        primary.enqueue(MockResponse().setResponseCode(503))
        fallback.enqueue(
          MockResponse()
            .setResponseCode(200)
            .setBody("""{"ip":"203.0.113.9","country":"HK"}""")
        )

        val resolver = GeoIpLanguageResolver(
          okHttpClient = OkHttpClient(),
          json = json,
          cloudflareTraceUrl = primary.url("/cdn-cgi/trace").toString(),
          countryIsUrl = fallback.url("/").toString()
        )

        val hkResult = resolver.resolveInitialLanguage()
        assertEquals(
          GeoIpResult.Resolved("HK", AppLanguage.TRADITIONAL_CHINESE),
          hkResult
        )

        // Both return unknown / fail -> Unavailable
        primary.enqueue(MockResponse().setResponseCode(200).setBody("loc=XX\n"))
        fallback.enqueue(MockResponse().setResponseCode(500))
        val unavailable = resolver.resolveInitialLanguage()
        assertTrue(unavailable is GeoIpResult.Unavailable)
      } finally {
        primary.shutdown()
        fallback.shutdown()
      }
    }

  @Test
  fun `prefersYouTubePlayback is true outside Mainland China and false in CN or unknown`() {
    assertTrue(UserPreferences(geoIpCountryCode = "US").prefersYouTubePlayback)
    assertTrue(UserPreferences(geoIpCountryCode = "TW").prefersYouTubePlayback)
    assertTrue(UserPreferences(geoIpCountryCode = "hk").prefersYouTubePlayback)
    assertTrue(UserPreferences(geoIpCountryCode = "MO").prefersYouTubePlayback)
    assertTrue(UserPreferences(geoIpCountryCode = "SG").prefersYouTubePlayback)

    assertFalse(UserPreferences(geoIpCountryCode = "CN").prefersYouTubePlayback)
    assertFalse(UserPreferences(geoIpCountryCode = " cn ").prefersYouTubePlayback)
    assertFalse(UserPreferences(geoIpCountryCode = null).prefersYouTubePlayback)
    assertFalse(UserPreferences(geoIpCountryCode = "").prefersYouTubePlayback)
    assertFalse(UserPreferences(geoIpCountryCode = "XX").prefersYouTubePlayback)
    assertFalse(UserPreferences(geoIpCountryCode = "T1").prefersYouTubePlayback)
  }

  @Test
  fun `VideoDetailUiState defaults to YouTube outside China unless local copy is downloaded`() {
    val completedRecord = DownloadRecord(
      key = "abc123:SD",
      videoId = "abc123",
      title = "Sample",
      playlistName = "Series",
      thumbnailLowUrl = "",
      format = DownloadFormat.VIDEO_SD,
      sourceUrl = "https://m4christ.net/download/sd/abc123",
      localFilePath = "/tmp/abc123.mp4",
      totalBytes = 1_000L,
      downloadedBytes = 1_000L,
      status = DownloadStatus.COMPLETED,
      createdAtEpochMs = 1L,
      lastPlayedAtEpochMs = null
    )

    val outsideChinaOnline = VideoDetailUiState(
      preferences = UserPreferences(geoIpCountryCode = "US"),
      downloads = emptyList()
    )
    assertTrue(outsideChinaOnline.prefersYouTubeDefault)

    val outsideChinaWithLocalCopy = VideoDetailUiState(
      preferences = UserPreferences(geoIpCountryCode = "US"),
      downloads = listOf(completedRecord)
    )
    assertFalse(outsideChinaWithLocalCopy.prefersYouTubeDefault)

    val inChinaOnline = VideoDetailUiState(
      preferences = UserPreferences(geoIpCountryCode = "CN"),
      downloads = emptyList()
    )
    assertFalse(inChinaOnline.prefersYouTubeDefault)
  }

  @Test
  fun `YouTube video ID sanitizer and IFrame HTML builder enforce safe origin and IDs`() {
    assertEquals("dQw4w9WgXcQ", sanitizeYouTubeVideoId(" dQw4w9WgXcQ "))
    assertEquals("vid_123-ABC", sanitizeYouTubeVideoId("vid_123-ABC"))
    assertNull(sanitizeYouTubeVideoId(""))
    assertNull(sanitizeYouTubeVideoId(null))
    assertNull(sanitizeYouTubeVideoId("abc' onclick='alert(1)"))
    assertNull(sanitizeYouTubeVideoId("<script>"))

    val html = buildYouTubeIframeHtml(videoId = "dQw4w9WgXcQ", startSeconds = 42L)
    assertTrue(html.contains("videoId: 'dQw4w9WgXcQ'"))
    assertTrue(html.contains("start: 42"))
    assertTrue(html.contains("fs: 0"))
    assertTrue(html.contains("origin: 'https://www.m4christ.net'"))
    assertTrue(html.contains("https://www.youtube.com/iframe_api"))
  }
}
