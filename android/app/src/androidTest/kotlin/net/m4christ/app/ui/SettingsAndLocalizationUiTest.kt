package net.m4christ.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.Locale
import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.model.StorageUsage
import net.m4christ.app.core.model.UserPreferences
import net.m4christ.app.core.model.localized
import net.m4christ.app.feature.home.HomeScreenContent
import net.m4christ.app.feature.home.HomeUiState
import net.m4christ.app.feature.settings.SettingsScreenContent
import net.m4christ.app.feature.settings.SettingsUiState
import net.m4christ.app.ui.TestFixtures.GB
import net.m4christ.app.ui.TestFixtures.MB
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Automated UI tests for Settings, auto-clean explicit consent gate, Dark theme rendering,
 * and Simplified/Traditional Chinese UI switching without altering API sermon titles
 * (UI-SET-01..02, L10N-01, THEME-01).
 */
@RunWith(AndroidJUnit4::class)
class SettingsAndLocalizationUiTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun settingsScreen_rendersStorageBreakdownAndHdOnlyForDownloadPreferences() {
    var selectedDownloadFormat: DownloadFormat? = null

    composeTestRule.setContent {
      LocalizedTestTheme {
        SettingsScreenContent(
          state = SettingsUiState(
            preferences = UserPreferences(storageLimitBytes = 2L * GB),
            storageUsage = StorageUsage(
              videoBytes = 320L * MB,
              audioBytes = 40L * MB,
              cacheBytes = 15L * MB
            )
          ),
          onSetDefaultDownloadFormat = { selectedDownloadFormat = it }
        )
      }
    }

    composeTestRule.onNodeWithText("界面语言").assertIsDisplayed()
    composeTestRule.onNodeWithText("简体中文").assertIsDisplayed()
    composeTestRule.onNodeWithText("繁體中文").assertIsDisplayed()
    composeTestRule.onNodeWithText("已使用 360.0 MB / 上限 2.00 GB").assertIsDisplayed()
    composeTestRule.onNodeWithText("视频：320.0 MB").assertIsDisplayed()
    composeTestRule.onNodeWithText("音频：40.0 MB").assertIsDisplayed()
    composeTestRule.onNodeWithText("缓存：15.0 MB").assertIsDisplayed()
    composeTestRule.onNodeWithText("清除图片与接口缓存 (15.0 MB)")
      .performScrollTo()
      .assertIsDisplayed()

    // Online HD playback option must NOT exist; HD is only available for download format preference
    composeTestRule.onNodeWithText("高清 HD").assertDoesNotExist()
    composeTestRule.onNodeWithText("默认在线播放画质").assertDoesNotExist()

    composeTestRule.onNodeWithText("标清视频 (SD MP4)")
      .performScrollTo()
      .assertIsSelected()
    composeTestRule.onNodeWithText("高清视频 (HD MP4)")
      .performScrollTo()
      .performClick()
    assertEquals(DownloadFormat.VIDEO_HD, selectedDownloadFormat)

    composeTestRule.onNodeWithText("官方网站：www.m4christ.net")
      .performScrollTo()
      .assertIsDisplayed()
  }

  @Test
  fun settingsScreen_autoCleanToggleRequiresExplicitConsentDialogBeforeEnabling() {
    var autoCleanConsented = false

    composeTestRule.setContent {
      LocalizedTestTheme {
        SettingsScreenContent(
          state = SettingsUiState(
            preferences = UserPreferences(
              autoCleanConsented = false,
              wifiOnlyDownloads = true
            )
          ),
          onSetAutoCleanConsented = { autoCleanConsented = it }
        )
      }
    }

    val switchMatcher = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)
    // First switch in SettingsScreenContent is the auto-clean consent switch
    composeTestRule.onAllNodes(switchMatcher)[0].performScrollTo().performClick()

    // Must NOT enable before explicit confirmation in consent dialog (FR-S4)
    assertFalse(autoCleanConsented)
    composeTestRule.onNodeWithText("确认授权自动清理？").assertIsDisplayed()

    // Dismissing via Cancel keeps autoCleanConsented == false
    composeTestRule.onNodeWithText("取消").performClick()
    assertFalse(autoCleanConsented)

    // Toggling again and clicking explicit agreement enables consent
    composeTestRule.onAllNodes(switchMatcher)[0].performClick()
    composeTestRule.onNodeWithText("我同意并开启").performClick()
    assertTrue(autoCleanConsented)
  }

  @Test
  fun localization_switchingSimplifiedAndTraditionalUpdatesUiAndLocalizedCatalogContent() {
    var appLanguage by mutableStateOf(AppLanguage.SIMPLIFIED_CHINESE)
    var darkMode by mutableStateOf(false)
    val rawApiVideo = TestFixtures.sampleVideo(title = "聖言與祈禱：認識耶穌基督的救恩")

    composeTestRule.setContent {
      val locale = if (appLanguage == AppLanguage.TRADITIONAL_CHINESE) {
        Locale.TRADITIONAL_CHINESE
      } else {
        Locale.SIMPLIFIED_CHINESE
      }
      LocalizedTestTheme(locale = locale, darkTheme = darkMode) {
        HomeScreenContent(
          state = HomeUiState(
            isRefreshing = false,
            isOfflineOrError = true,
            latestVideos = listOf(rawApiVideo.localized(appLanguage)),
            downloadedVideoIds = setOf("vid-1")
          )
        )
      }
    }

    // Simplified Chinese (zh-CN) UI labels + Simplified sermon title
    composeTestRule.onNodeWithContentDescription("认识基督").assertIsDisplayed()
    composeTestRule.onNodeWithText("离线下载").assertIsDisplayed()
    composeTestRule.onNodeWithText("已下载").assertIsDisplayed()
    composeTestRule.onNodeWithText("圣言与祈祷：认识耶稣基督的救恩").assertIsDisplayed()

    // Switch to Traditional Chinese (zh-TW) + Dark mode (L10N-01 + THEME-01)
    composeTestRule.runOnIdle {
      appLanguage = AppLanguage.TRADITIONAL_CHINESE
      darkMode = true
    }

    composeTestRule.onNodeWithContentDescription("認識基督").assertIsDisplayed()
    composeTestRule.onNodeWithText("離線下載").assertIsDisplayed()
    composeTestRule.onNodeWithText("已下載").assertIsDisplayed()
    composeTestRule.onNodeWithText("聖言與祈禱：認識耶穌基督的救恩").assertIsDisplayed()
  }
}
