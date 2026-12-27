package net.m4christ.app.core.network

import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface ConditionalVideosResult {
  data object NotModified : ConditionalVideosResult
  data class Updated(val videos: List<VideoDto>, val etag: String?) : ConditionalVideosResult
}

@Singleton
class M4ChristApiClient @Inject constructor(
  private val okHttpClient: OkHttpClient,
  private val json: Json,
  private val baseUrl: String
) {

  @OptIn(ExperimentalSerializationApi::class)
  suspend fun getVideos(ifNoneMatchEtag: String? = null): ConditionalVideosResult =
    withContext(Dispatchers.IO) {
      val requestBuilder = Request.Builder()
        .url("${baseUrl.trimEnd('/')}/api/videos")
        .get()
      if (!ifNoneMatchEtag.isNullOrBlank()) {
        requestBuilder.header("If-None-Match", ifNoneMatchEtag)
      }
      okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
        if (response.code == 304) {
          return@withContext ConditionalVideosResult.NotModified
        }
        if (!response.isSuccessful) {
          throw IOException("GET /api/videos failed with HTTP ${response.code}")
        }
        val videos = json.decodeFromStream<List<VideoDto>>(response.body.byteStream())
        ConditionalVideosResult.Updated(
          videos = videos,
          etag = response.header("ETag")
        )
      }
    }

  @OptIn(ExperimentalSerializationApi::class)
  suspend fun getPlaylists(): List<PlaylistDto> = withContext(Dispatchers.IO) {
    val request = Request.Builder()
      .url("${baseUrl.trimEnd('/')}/api/playlists")
      .get()
      .build()
    okHttpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        throw IOException("GET /api/playlists failed with HTTP ${response.code}")
      }
      json.decodeFromStream<PlaylistListResponseDto>(response.body.byteStream()).playlists
    }
  }

  @OptIn(ExperimentalSerializationApi::class)
  suspend fun getPlaylistDetail(playlistId: String): PlaylistDetailDto = withContext(Dispatchers.IO) {
    val request = Request.Builder()
      .url("${baseUrl.trimEnd('/')}/api/playlists/$playlistId")
      .get()
      .build()
    okHttpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        throw IOException("GET /api/playlists/$playlistId failed with HTTP ${response.code}")
      }
      json.decodeFromStream<PlaylistDetailDto>(response.body.byteStream())
    }
  }

  @OptIn(ExperimentalSerializationApi::class)
  suspend fun getChannelSections(): List<ChannelSectionDto> = withContext(Dispatchers.IO) {
    val request = Request.Builder()
      .url("${baseUrl.trimEnd('/')}/api/channelSections")
      .get()
      .build()
    okHttpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        throw IOException("GET /api/channelSections failed with HTTP ${response.code}")
      }
      json.decodeFromStream<List<ChannelSectionDto>>(response.body.byteStream())
    }
  }

  /**
   * Resolves exact file size via HTTP HEAD following HTTP 307 redirects (FR-S3),
   * falling back to a 1-byte Range GET if Content-Length is omitted on HEAD.
   */
  suspend fun probeContentLength(downloadUrl: String): Long? = withContext(Dispatchers.IO) {
    if (downloadUrl.isBlank()) return@withContext null

    val headLength = runCatching {
      val headReq = Request.Builder().url(downloadUrl).head().build()
      okHttpClient.newCall(headReq).execute().use { response ->
        if (response.isSuccessful) {
          response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
        } else {
          null
        }
      }
    }.getOrNull()

    if (headLength != null) return@withContext headLength

    runCatching {
      val rangeReq = Request.Builder()
        .url(downloadUrl)
        .header("Range", "bytes=0-0")
        .get()
        .build()
      okHttpClient.newCall(rangeReq).execute().use { response ->
        val contentRange = response.header("Content-Range")
        val totalFromRange = contentRange
          ?.substringAfterLast('/', "")
          ?.toLongOrNull()
          ?.takeIf { it > 0L }
        totalFromRange ?: response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
      }
    }.getOrNull()
  }
}
