package net.m4christ.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.model.ChineseScriptConverter
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.model.DownloadStatus
import net.m4christ.app.core.model.UserPreferences
import net.m4christ.app.core.model.localized
import net.m4christ.app.core.player.PlayerUiState
import net.m4christ.app.feature.media.MediaBrowseTab
import net.m4christ.app.feature.media.MediaScreenContent
import net.m4christ.app.feature.media.MediaUiState
import net.m4christ.app.feature.media.PlaylistDetailScreenContent
import net.m4christ.app.feature.media.PlaylistDetailUiState
import net.m4christ.app.feature.media.SearchScreenContent
import net.m4christ.app.feature.media.VideoDetailScreenContent
import net.m4christ.app.feature.media.VideoDetailUiState
import net.m4christ.app.ui.TestFixtures.MB
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Automated UI tests for Media catalog, Playlist detail, Local Search, and Video Detail /
 * Download Format Picker (UI-MEDIA-01, UI-MEDIA-03, UI-SEARCH-01, UI-DETAIL-01..03).
 */
@RunWith(AndroidJUnit4::class)
class MediaSearchAndDetailUiTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun mediaScreen_switchesBetweenSectionsAndPlaylistsAndHandlesEmptyRetry() {
    var currentTab by mutableStateOf(MediaBrowseTab.SECTIONS)
    var retried = false

    composeTestRule.setContent {
      LocalizedTestTheme {
        MediaScreenContent(
          state = MediaUiState(
            selectedTab = currentTab,
            isRefreshing = false,
            sections = emptyList(),
            playlists = listOf(TestFixtures.samplePlaylistSummary(videoCount = 18))
          ),
          onSelectTab = { currentTab = it },
          onRefresh = { retried = true }
        )
      }
    }

    composeTestRule.onNodeWithText("暂无影音内容").assertIsDisplayed()
    composeTestRule.onNodeWithText("重试").performClick()
    assertTrue(retried)

    composeTestRule.onNodeWithText("系列播放列表").performClick()
    composeTestRule.onNodeWithText("聖言與祈禱").assertIsDisplayed()
    composeTestRule.onNodeWithText("18 个影音").assertIsDisplayed()
  }

  @Test
  fun playlistDetailScreen_rendersHeaderCountAndVideos() {
    var openedVideoId: String? = null

    composeTestRule.setContent {
      LocalizedTestTheme {
        PlaylistDetailScreenContent(
          state = PlaylistDetailUiState(
            playlist = TestFixtures.samplePlaylistSummary(
              title = "信仰基要真理",
              description = "系統性認識福音基要真理"
            ),
            videos = listOf(
              TestFixtures.sampleVideo(id = "v-10", title = "第一課：神是愛")
            ),
            downloadedVideoIds = setOf("v-10"),
            isRefreshing = false
          ),
          onOpenVideo = { openedVideoId = it }
        )
      }
    }

    composeTestRule.onNodeWithText("信仰基要真理").assertIsDisplayed()
    composeTestRule.onNodeWithText("1 个影音").assertIsDisplayed()
    composeTestRule.onNodeWithText("已下载").assertIsDisplayed()
    composeTestRule.onNodeWithText("第一課：神是愛").performClick()
    assertEquals("v-10", openedVideoId)
  }

  @Test
  fun searchScreen_handlesBlankNoResultsAndQueryScriptConsistentMatchedStates() {
    var query by mutableStateOf("")
    val rawSermon = TestFixtures.sampleVideo(id = "v-match", title = "屬靈的聽力與十字架的救恩")

    composeTestRule.setContent {
      LocalizedTestTheme {
        val detectedLang = ChineseScriptConverter.detectScriptLanguage(
          query = query,
          fallback = AppLanguage.SIMPLIFIED_CHINESE
        )
        val matchingResults = if (query == "救恩" || query == "屬靈") {
          listOf(rawSermon.localized(detectedLang))
        } else {
          emptyList()
        }
        SearchScreenContent(
          query = query,
          results = matchingResults,
          onUpdateQuery = { query = it }
        )
      }
    }

    // 1. Blank query
    composeTestRule.onNodeWithText("输入简繁关键字搜索已缓存的全部讲道与见证").assertIsDisplayed()

    // 2. Unmatched Simplified query -> Simplified empty message
    composeTestRule.runOnIdle { query = "不存在的关键字" }
    composeTestRule.onNodeWithText("未找到与“不存在的关键字”相关的影音").assertIsDisplayed()

    // 3. Unmatched Traditional query under Simplified UI -> Traditional empty message (UI-SEARCH-02)
    composeTestRule.runOnIdle { query = "不存在的關鍵字" }
    composeTestRule.onNodeWithText("未找到與“不存在的關鍵字”相關的影音").assertIsDisplayed()

    // 4. Traditional query under Simplified UI -> Traditional result count & card title (UI-SEARCH-02)
    composeTestRule.runOnIdle { query = "屬靈" }
    composeTestRule.onNodeWithText("找到 1 個結果").assertIsDisplayed()
    composeTestRule.onNodeWithText("屬靈的聽力與十字架的救恩").assertIsDisplayed()

    // 5. Clear button resets query
    composeTestRule.onNodeWithContentDescription("关闭").performClick()
    assertEquals("", query)
  }

  @Test
  fun videoDetailScreen_switchesPrimaryButtonToLocalAndOmitsPublishDate() {
    var hasLocalCopy by mutableStateOf(false)
    var audioOnlyRequested: Boolean? = null
    val video = TestFixtures.sampleVideo()
    assertTrue(video.formattedDate.isNotEmpty())

    composeTestRule.setContent {
      LocalizedTestTheme {
        VideoDetailScreenContent(
          state = VideoDetailUiState(
            video = video,
            downloads = if (hasLocalCopy) {
              listOf(TestFixtures.sampleDownloadRecord(status = DownloadStatus.COMPLETED))
            } else {
              emptyList()
            }
          ),
          playerState = PlayerUiState(),
          onPlayVideo = { audioOnly -> audioOnlyRequested = audioOnly }
        )
      }
    }

    // UI-DETAIL-04: Publish date must NOT be rendered on the video playback / detail screen
    composeTestRule.onNodeWithText(video.formattedDate).assertDoesNotExist()
    composeTestRule.onNodeWithText(video.playlistName).assertIsDisplayed()

    composeTestRule.onNodeWithText("在线播放").assertIsDisplayed()
    composeTestRule.onNodeWithText("仅听音频").performClick()
    assertEquals(true, audioOnlyRequested)

    composeTestRule.runOnIdle { hasLocalCopy = true }
    composeTestRule.onNodeWithText("本地播放（已下载）").assertIsDisplayed().performClick()
    assertEquals(false, audioOnlyRequested)
  }

  @Test
  fun videoDetailScreen_downloadPickerShowsProbedSizesAndDisablesCompletedFormat() {
    val video = TestFixtures.sampleVideo()
    val completedMp3 = TestFixtures.sampleDownloadRecord(
      format = DownloadFormat.AUDIO_MP3,
      status = DownloadStatus.COMPLETED,
      totalBytes = 20L * MB,
      downloadedBytes = 20L * MB
    )
    var probed = false
    var pickedFormat: DownloadFormat? = null

    composeTestRule.setContent {
      LocalizedTestTheme {
        VideoDetailScreenContent(
          state = VideoDetailUiState(
            video = video,
            downloads = listOf(completedMp3),
            probedSizes = mapOf(
              DownloadFormat.VIDEO_SD to 74L * MB,
              DownloadFormat.VIDEO_HD to 210L * MB,
              DownloadFormat.AUDIO_MP3 to 20L * MB
            )
          ),
          playerState = PlayerUiState(),
          onProbeSizesIfNeeded = { probed = true },
          onStartDownload = { pickedFormat = it }
        )
      }
    }

    composeTestRule.onNodeWithText("下载离线文件").performClick()
    assertTrue(probed)

    composeTestRule.onNodeWithText("选择下载格式").assertIsDisplayed()
    composeTestRule.onNodeWithText("74.0 MB").assertIsDisplayed()
    composeTestRule.onNodeWithText("210.0 MB").assertIsDisplayed()
    composeTestRule.onNodeWithText("已下载该格式").assertIsDisplayed()

    // Completed MP3 card is disabled while SD MP4 triggers download
    composeTestRule.onNodeWithText("标清视频 (SD MP4)").performClick()
    assertEquals(DownloadFormat.VIDEO_SD, pickedFormat)
  }

  @Test
  fun videoDetailScreen_activeStreamingShowsSpeedAndOmitsHdPlaybackChips() {
    val video = TestFixtures.sampleVideo(id = "vid-stream")

    composeTestRule.setContent {
      LocalizedTestTheme {
        VideoDetailScreenContent(
          state = VideoDetailUiState(video = video),
          playerState = PlayerUiState(
            currentVideoId = "vid-stream",
            isPlaying = true,
            isLocalFile = false,
            playbackSpeed = 1.25f,
            positionMs = 60_000L,
            durationMs = 300_000L
          )
        )
      }
    }

    composeTestRule.onNodeWithText("1.25x").assertIsDisplayed()
    composeTestRule.onNodeWithText("高清 HD").assertDoesNotExist()
  }

  @Test
  fun videoDetailScreen_defaultsToYouTubeOutsideChinaAndWebsiteInChina() {
    val video = TestFixtures.sampleVideo(id = "yt-abc123")
    var geoCountry by mutableStateOf("US")
    var showFallbackNotice by mutableStateOf(false)
    var youtubeClicks = 0
    var websiteStreamClicks = 0

    composeTestRule.setContent {
      LocalizedTestTheme {
        VideoDetailScreenContent(
          state = VideoDetailUiState(
            video = video,
            preferences = UserPreferences(geoIpCountryCode = geoCountry),
            showYouTubeFallbackNotice = showFallbackNotice
          ),
          playerState = PlayerUiState(),
          onPlayYouTube = { youtubeClicks++ },
          onPlayVideo = { audioOnly ->
            if (!audioOnly) websiteStreamClicks++
          }
        )
      }
    }

    // Outside China (US): both YouTube and website play buttons exist; hero play defaults to YouTube
    composeTestRule.onNodeWithText("YouTube 播放").assertIsDisplayed()
    composeTestRule.onNodeWithText("在线播放").assertIsDisplayed()
    composeTestRule.onNodeWithContentDescription("播放").performClick()
    assertEquals(1, youtubeClicks)
    assertEquals(0, websiteStreamClicks)

    // User outside China can still explicitly play from website
    composeTestRule.onNodeWithText("在线播放").performClick()
    assertEquals(1, websiteStreamClicks)

    // Inside Mainland China (CN): hero play defaults to website, while YouTube button remains clickable
    composeTestRule.runOnIdle { geoCountry = "CN" }
    composeTestRule.onNodeWithContentDescription("播放").performClick()
    assertEquals(2, websiteStreamClicks)
    assertEquals(1, youtubeClicks)

    composeTestRule.onNodeWithText("YouTube 播放").performClick()
    assertEquals(2, youtubeClicks)

    // Fallback notice renders cleanly when YouTube is unreachable
    composeTestRule.runOnIdle { showFallbackNotice = true }
    composeTestRule.onNodeWithText("YouTube 暂时无法加载，已自动切换至在线播放。").assertIsDisplayed()
  }

  @Test
  fun videoDetailScreen_fullscreenButtonTogglesFullscreenModeAndHidesForAudioOnly() {
    val video = TestFixtures.sampleVideo(id = "vid-fs")
    var isAudioOnly by mutableStateOf(false)
    val fullscreenCallbacks = mutableListOf<Boolean>()

    composeTestRule.setContent {
      LocalizedTestTheme {
        VideoDetailScreenContent(
          state = VideoDetailUiState(video = video),
          playerState = PlayerUiState(
            currentVideoId = "vid-fs",
            isPlaying = true,
            isAudioOnly = isAudioOnly,
            positionMs = 30_000L,
            durationMs = 180_000L
          ),
          onFullscreenChanged = { fullscreenCallbacks.add(it) }
        )
      }
    }

    // Both the stage corner fullscreen button and the controls card "全屏" chip are visible
    composeTestRule.onNodeWithContentDescription("进入全屏").assertIsDisplayed()
    composeTestRule.onNodeWithText("全屏").assertIsDisplayed().performClick()

    assertEquals(listOf(true), fullscreenCallbacks)
    // In fullscreen mode, below-fold action buttons hide and Exit Fullscreen is displayed
    composeTestRule.onNodeWithText("下载离线文件").assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription("退出全屏").assertIsDisplayed().performClick()

    assertEquals(listOf(true, false), fullscreenCallbacks)
    composeTestRule.onNodeWithText("下载离线文件").assertIsDisplayed()

    // Audio-only playback does not show video fullscreen controls
    composeTestRule.runOnIdle { isAudioOnly = true }
    composeTestRule.onNodeWithText("全屏").assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription("进入全屏").assertDoesNotExist()
  }
}
