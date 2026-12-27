package net.m4christ.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.storage.DownloadAlertState
import net.m4christ.app.core.storage.LimitChangeDecision
import net.m4christ.app.core.storage.QuotaDecision
import net.m4christ.app.core.ui.components.DownloadQuotaAlertDialog
import net.m4christ.app.core.ui.components.LowerStorageLimitDialog
import net.m4christ.app.ui.TestFixtures.MB
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Automated UI tests for FR-S3, FR-S4, FR-S5, and 200% font-scale accessibility (UI-QUOTA-01..04, A11Y-01).
 */
@RunWith(AndroidJUnit4::class)
class StorageConsentDialogsTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun overLimitDialog_withEvictionCandidates_rendersPreviewAndAllThreeChoices() {
    val lruCandidate = TestFixtures.sampleDownloadRecord(
      videoId = "vid-old",
      title = "舊約概論第一講",
      format = DownloadFormat.VIDEO_SD,
      totalBytes = 120L * MB,
      downloadedBytes = 120L * MB
    )
    val decision = QuotaDecision.ExceedsLimit(
      requestedBytes = 100L * MB,
      currentUsageBytes = 450L * MB,
      limitBytes = 500L * MB,
      bytesNeededToFree = 50L * MB,
      lruCandidates = listOf(lruCandidate),
      bytesFreedByCandidates = 120L * MB,
      canFitAfterEviction = true
    )

    var consentedClean = false
    var openedManageDownloads = false
    var openedStorageSettings = false

    composeTestRule.setContent {
      LocalizedTestTheme {
        DownloadQuotaAlertDialog(
          alertState = DownloadAlertState.OverLimitBlocked(
            video = TestFixtures.sampleVideo(),
            format = DownloadFormat.VIDEO_SD,
            sourceUrl = "https://www.m4christ.net/download/sd/vid-1",
            decision = decision
          ),
          onConsentCleanAndDownload = { consentedClean = true },
          onOpenManageDownloads = { openedManageDownloads = true },
          onOpenStorageSettings = { openedStorageSettings = true },
          onDismiss = {}
        )
      }
    }

    composeTestRule.onNodeWithText("超出下载存储空间上限").assertIsDisplayed()
    composeTestRule.onNodeWithText("• [SD] 舊約概論第一講").assertIsDisplayed()

    composeTestRule.onNodeWithText("同意清理并开始下载").assertIsDisplayed().performClick()
    assertTrue(consentedClean)

    composeTestRule.onNodeWithText("手动管理下载").assertIsDisplayed().performClick()
    assertTrue(openedManageDownloads)

    composeTestRule.onNodeWithText("调整存储空间上限").assertIsDisplayed().performClick()
    assertTrue(openedStorageSettings)
  }

  @Test
  fun overLimitDialog_whenCannotFitAfterEviction_hidesConsentCleanButton() {
    val decision = QuotaDecision.ExceedsLimit(
      requestedBytes = 700L * MB,
      currentUsageBytes = 100L * MB,
      limitBytes = 500L * MB,
      bytesNeededToFree = 300L * MB,
      lruCandidates = emptyList(),
      bytesFreedByCandidates = 0L,
      canFitAfterEviction = false
    )

    composeTestRule.setContent {
      LocalizedTestTheme {
        DownloadQuotaAlertDialog(
          alertState = DownloadAlertState.OverLimitBlocked(
            video = TestFixtures.sampleVideo(),
            format = DownloadFormat.VIDEO_HD,
            sourceUrl = "https://www.m4christ.net/download/hd/vid-1",
            decision = decision
          ),
          onConsentCleanAndDownload = {},
          onOpenManageDownloads = {},
          onOpenStorageSettings = {},
          onDismiss = {}
        )
      }
    }

    composeTestRule.onNodeWithText("同意清理并开始下载").assertDoesNotExist()
    composeTestRule.onNodeWithText("即使清理已有下载仍超出当前存储上限", substring = true)
      .assertIsDisplayed()
    composeTestRule.onNodeWithText("手动管理下载").assertIsDisplayed()
    composeTestRule.onNodeWithText("调整存储空间上限").assertIsDisplayed()
  }

  @Test
  fun deviceFullDialog_displaysRequiredSpaceAndManageAction() {
    var openedManage = false

    composeTestRule.setContent {
      LocalizedTestTheme {
        DownloadQuotaAlertDialog(
          alertState = DownloadAlertState.DeviceFull(
            requiredBytes = 85L * MB,
            availableBytes = 20L * MB
          ),
          onConsentCleanAndDownload = {},
          onOpenManageDownloads = { openedManage = true },
          onOpenStorageSettings = {},
          onDismiss = {}
        )
      }
    }

    composeTestRule.onNodeWithText("手机可用空间不足").assertIsDisplayed()
    composeTestRule.onNodeWithText("85.0 MB", substring = true).assertIsDisplayed()
    composeTestRule.onNodeWithText("手动管理下载").performClick()
    assertTrue(openedManage)
  }

  @Test
  fun lowerStorageLimitDialog_requiresExplicitChoiceAndNeverDeletesSilently() {
    val lruCandidate = TestFixtures.sampleDownloadRecord(
      videoId = "vid-old",
      title = "福音見證分享",
      format = DownloadFormat.AUDIO_MP3,
      totalBytes = 25L * MB,
      downloadedBytes = 25L * MB
    )
    val decision = LimitChangeDecision.ExceedsNewLimit(
      newLimitBytes = 500L * MB,
      currentUsageBytes = 520L * MB,
      excessBytes = 20L * MB,
      lruCandidates = listOf(lruCandidate),
      bytesFreedByCandidates = 25L * MB
    )

    var consentedClean = false
    var keptAndManaged = false

    composeTestRule.setContent {
      LocalizedTestTheme {
        LowerStorageLimitDialog(
          decision = decision,
          onConsentCleanAndApply = { consentedClean = true },
          onApplyAndManageManually = { keptAndManaged = true },
          onDismiss = {}
        )
      }
    }

    composeTestRule.onNodeWithText("新上限低于当前已用空间").assertIsDisplayed()
    composeTestRule.onNodeWithText("应用不会在未经同意下自动删除您的下载", substring = true)
      .assertIsDisplayed()
    composeTestRule.onNodeWithText("• [MP3] 福音見證分享").assertIsDisplayed()

    composeTestRule.onNodeWithText("同意清理最久未播放文件并应用新上限").performClick()
    assertTrue(consentedClean)

    composeTestRule.onNodeWithText("应用新上限并前往手动清理").performClick()
    assertTrue(keptAndManaged)
  }

  @Test
  fun overLimitDialog_at200PercentFontScale_keepsConsentActionsReachable() {
    val lruCandidate = TestFixtures.sampleDownloadRecord(
      videoId = "vid-old",
      title = "長者字體放大無障礙測試講道",
      totalBytes = 90L * MB,
      downloadedBytes = 90L * MB
    )
    val decision = QuotaDecision.ExceedsLimit(
      requestedBytes = 90L * MB,
      currentUsageBytes = 460L * MB,
      limitBytes = 500L * MB,
      bytesNeededToFree = 50L * MB,
      lruCandidates = listOf(lruCandidate),
      bytesFreedByCandidates = 90L * MB,
      canFitAfterEviction = true
    )

    var adjustedLimitClicked = false

    composeTestRule.setContent {
      LocalizedTestTheme(fontScale = 2.0f) {
        DownloadQuotaAlertDialog(
          alertState = DownloadAlertState.OverLimitBlocked(
            video = TestFixtures.sampleVideo(),
            format = DownloadFormat.VIDEO_SD,
            sourceUrl = "https://www.m4christ.net/download/sd/vid-1",
            decision = decision
          ),
          onConsentCleanAndDownload = {},
          onOpenManageDownloads = {},
          onOpenStorageSettings = { adjustedLimitClicked = true },
          onDismiss = {}
        )
      }
    }

    composeTestRule.onNodeWithText("调整存储空间上限")
      .performScrollTo()
      .assertIsDisplayed()
      .performClick()
    assertTrue(adjustedLimitClicked)
  }
}
