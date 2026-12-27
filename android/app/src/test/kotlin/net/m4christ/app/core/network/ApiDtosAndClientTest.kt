package net.m4christ.app.core.network

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiDtosAndClientTest {

  private val json = NetworkModule.provideJson()

  @Test
  fun `unavailable videos are completely filtered out per FR-V4`() {
    val rawJson = """
      [
        {
          "id": "FqxUhF70HVk",
          "title": "【屬靈的聽力】",
          "publishedAt": { "value": 1791340471000, "dateOnly": false, "tzShift": 0 },
          "description": "講道內容",
          "thumbnail": "/thumbnail/PL1/FqxUhF70HVk.jpg",
          "thumbnailLow": "/thumbnail_low/PL1/FqxUhF70HVk.jpg",
          "available": true,
          "playlistName": "聖言與祈禱",
          "playlistId": "PL1",
          "videoUrl": "https://video.m4christ.net/mp4_low/PL1/a.mp4",
          "videoUrlHd": "https://video.m4christ.net/mp4/PL1/a.mp4",
          "downloadSdUrl": "https://m4christ.net/download/sd/FqxUhF70HVk",
          "downloadHdUrl": "https://m4christ.net/download/hd/FqxUhF70HVk",
          "downloadMp3Url": "/download/mp3/FqxUhF70HVk"
        },
        {
          "id": "unavail_123",
          "title": "Processing video",
          "available": false
        }
      ]
    """.trimIndent()

    val dtos = json.decodeFromString<List<VideoDto>>(rawJson)
    assertEquals(2, dtos.size)

    val domainItems = dtos.mapNotNull { it.toDomainIfAvailable() }
    assertEquals(1, domainItems.size)
    val item = domainItems.single()
    assertEquals("FqxUhF70HVk", item.id)
    assertEquals("https://video.m4christ.net/thumbnail/PL1/FqxUhF70HVk.jpg", item.thumbnailUrl)
    assertEquals("https://video.m4christ.net/thumbnail/PL1/FqxUhF70HVk.jpg", item.thumbnailLowUrl)
    assertEquals("https://m4christ.net/download/mp3/FqxUhF70HVk", item.downloadMp3Url)
    assertNull(dtos[1].toDomainIfAvailable())
  }

  @Test
  fun `probeContentLength follows HTTP 307 redirect and reads exact Content-Length`() = runTest {
    val cdnServer = MockWebServer()
    val redirectServer = MockWebServer()
    cdnServer.start()
    redirectServer.start()

    try {
      val cdnTargetUrl = cdnServer.url("/mp3/PL1/sermon.mp3")
      redirectServer.enqueue(
        MockResponse()
          .setResponseCode(307)
          .addHeader("Location", cdnTargetUrl.toString())
      )
      cdnServer.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setHeader("Content-Length", "11069536")
          .addHeader("Accept-Ranges", "bytes")
      )

      val okHttp = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

      val client = M4ChristApiClient(
        okHttpClient = okHttp,
        json = json,
        baseUrl = redirectServer.url("/").toString()
      )

      val length = client.probeContentLength(redirectServer.url("/download/mp3/FqxUhF70HVk").toString())
      assertEquals(11_069_536L, length)
    } finally {
      redirectServer.shutdown()
      cdnServer.shutdown()
    }
  }

  @Test
  fun `getVideos handles 304 NotModified with If-None-Match ETag`() = runTest {
    val server = MockWebServer()
    server.start()
    try {
      server.enqueue(MockResponse().setResponseCode(304))

      val client = M4ChristApiClient(
        okHttpClient = OkHttpClient(),
        json = Json { ignoreUnknownKeys = true },
        baseUrl = server.url("/").toString()
      )

      val res = client.getVideos(ifNoneMatchEtag = "\"v1-etag\"")
      assertTrue(res is ConditionalVideosResult.NotModified)
      val recorded = server.takeRequest()
      assertEquals("\"v1-etag\"", recorded.getHeader("If-None-Match"))
    } finally {
      server.shutdown()
    }
  }
}
