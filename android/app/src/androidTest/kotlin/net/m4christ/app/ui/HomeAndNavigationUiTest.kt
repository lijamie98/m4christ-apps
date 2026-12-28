package net.m4christ.app.ui

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.m4christ.app.core.player.PlayerUiState
import net.m4christ.app.core.ui.components.MiniPlayerBar
import net.m4christ.app.core.update.AvailableAppUpdate
import net.m4christ.app.core.update.UpdateUrgency
import net.m4christ.app.feature.home.HomeScreenContent
import net.m4christ.app.feature.home.HomeUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Automated UI tests for Home feed & docked MiniPlayerBar (UI-HOME-01..02, UI-NAV-02, A11Y-02).
 */
@RunWith(AndroidJUnit4::class)
class HomeAndNavigationUiTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun homeScreen_rendersHeroQuickEntriesAndLatestVideosWithDownloadedBadge() {
    val downloadedVideo = TestFixtures.sampleVideo(
      id = "vid-dl",
      title = "主日信息：在基督裡的平安"
    )
    val remoteVideo = TestFixtures.sampleVideo(
      id = "vid-remote",
      title = "福音見證：恩典之路"
    )

    var navigatedToMedia = false
    var navigatedToDownloads = false
    var openedVideoId: String? = null

    composeTestRule.setContent {
      LocalizedTestTheme {
        HomeScreenContent(
          state = HomeUiState(
            isRefreshing = false,
            isOfflineOrError = false,
            latestVideos = listOf(downloadedVideo, remoteVideo),
            featuredSections = emptyList(),
            downloadedVideoIds = setOf("vid-dl")
          ),
          onNavigateToMedia = { navigatedToMedia = true },
          onNavigateToDownloads = { navigatedToDownloads = true },
          onOpenVideo = { openedVideoId = it }
        )
      }
    }

    composeTestRule.onNodeWithContentDescription("认识基督").assertIsDisplayed()
    // UI-HOME-03: BrandHeroCard must not render a duplicate visible "认识基督" text heading
    composeTestRule.onNodeWithText("认识基督").assertDoesNotExist()
    composeTestRule.onNodeWithText("福音使命").assertIsDisplayed()
    composeTestRule.onNodeWithText("最新影音").assertIsDisplayed()
    composeTestRule.onNodeWithText("已下载").assertIsDisplayed()

    composeTestRule.onNodeWithText("观看我们的最新讲道与活动回顾", substring = true)
      .performClick()
    assertTrue(navigatedToMedia)

    composeTestRule.onNodeWithText("随时离线收看讲道视频或收听 MP3 音频", substring = true)
      .performClick()
    assertTrue(navigatedToDownloads)

    composeTestRule.onNodeWithText("主日信息：在基督裡的平安").performClick()
    assertEquals("vid-dl", openedVideoId)
  }

  @Test
  fun homeScreen_whenOffline_displaysOfflineCachedBannerAlongsideCachedContent() {
    composeTestRule.setContent {
      LocalizedTestTheme {
        HomeScreenContent(
          state = HomeUiState(
            isRefreshing = false,
            isOfflineOrError = true,
            latestVideos = listOf(TestFixtures.sampleVideo(title = "離線快取講道"))
          )
        )
      }
    }

    composeTestRule.onNodeWithText("当前处于离线或网络异常状态，正在显示已缓存内容。")
      .assertIsDisplayed()
    composeTestRule.onNodeWithText("離線快取講道").assertIsDisplayed()
  }

  @Test
  fun miniPlayerBar_whenIdle_rendersNothing() {
    composeTestRule.setContent {
      LocalizedTestTheme {
        MiniPlayerBar(
          state = PlayerUiState(currentVideoId = null),
          onOpenCurrentVideo = {},
          onTogglePlayPause = {},
          onSkipForward = {},
          onStopAndClose = {}
        )
      }
    }

    composeTestRule.onNodeWithContentDescription("播放").assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription("暂停").assertDoesNotExist()
  }

  @Test
  fun miniPlayerBar_whenActive_rendersSourceBadgeControlsAndAccessibleTouchTargets() {
    var openedVideoId: String? = null
    var toggledPlayPause = false
    var skippedForward = false
    var stopped = false

    composeTestRule.setContent {
      LocalizedTestTheme {
        MiniPlayerBar(
          state = PlayerUiState(
            currentVideoId = "vid-99",
            title = "通勤靈修信息",
            isPlaying = true,
            isLocalFile = true,
            positionMs = 30_000L,
            durationMs = 120_000L
          ),
          onOpenCurrentVideo = { openedVideoId = it },
          onTogglePlayPause = { toggledPlayPause = true },
          onSkipForward = { skippedForward = true },
          onStopAndClose = { stopped = true }
        )
      }
    }

    composeTestRule.onNodeWithText("通勤靈修信息").assertIsDisplayed().performClick()
    assertEquals("vid-99", openedVideoId)
    composeTestRule.onNodeWithText("本地文件").assertIsDisplayed()

    // A11Y-02: Verify localized TalkBack descriptions and >= 48dp minimum touch targets
    composeTestRule.onNodeWithContentDescription("暂停")
      .assertWidthIsAtLeast(48.dp)
      .assertHeightIsAtLeast(48.dp)
      .performClick()
    assertTrue(toggledPlayPause)

    composeTestRule.onNodeWithContentDescription("快进 15 秒")
      .assertWidthIsAtLeast(48.dp)
      .assertHeightIsAtLeast(48.dp)
      .performClick()
    assertTrue(skippedForward)

    composeTestRule.onNodeWithContentDescription("停止播放")
      .assertWidthIsAtLeast(48.dp)
      .assertHeightIsAtLeast(48.dp)
      .performClick()
    assertTrue(stopped)
  }

  @Test
  fun homeScreen_whenOptionalUpdateAvailable_rendersBannerAndFiresInstallOrDismiss() {
    val sampleUpdate = AvailableAppUpdate(
      latestVersionCode = 4,
      latestVersionName = "1.1.0",
      urgency = UpdateUrgency.OPTIONAL,
      releaseNotesZhCn = "• 新增应用内版本更新提醒",
      releaseNotesZhTw = "• 新增應用程式內版本更新提醒"
    )

    var installed: AvailableAppUpdate? = null
    var dismissed: AvailableAppUpdate? = null

    composeTestRule.setContent {
      LocalizedTestTheme {
        HomeScreenContent(
          state = HomeUiState(
            isRefreshing = false,
            promptedOptionalUpdate = sampleUpdate
          ),
          onInstallUpdate = { installed = it },
          onDismissUpdate = { dismissed = it }
        )
      }
    }

    composeTestRule.onNodeWithText("发现新版本 v1.1.0").assertIsDisplayed()
    composeTestRule.onNodeWithText("• 新增应用内版本更新提醒").assertIsDisplayed()

    composeTestRule.onNodeWithText("立即更新").performClick()
    assertEquals(sampleUpdate, installed)

    composeTestRule.onNodeWithText("稍后提醒").performClick()
    assertEquals(sampleUpdate, dismissed)
  }
}
