package net.m4christ.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.model.DownloadStatus
import net.m4christ.app.feature.downloads.DownloadsGroupTab
import net.m4christ.app.feature.downloads.DownloadsScreenContent
import net.m4christ.app.feature.downloads.DownloadsUiState
import net.m4christ.app.ui.TestFixtures.MB
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Automated UI tests for Downloads screen tabs, active states, and delete confirmation gates (UI-DL-01..03).
 */
@RunWith(AndroidJUnit4::class)
class DownloadsScreenUiTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun downloadsScreen_displaysVideoAndAudioCountsAndEmptyState() {
    var tab by mutableStateOf(DownloadsGroupTab.VIDEO)
    val videoRecord = TestFixtures.sampleDownloadRecord(format = DownloadFormat.VIDEO_SD)

    composeTestRule.setContent {
      LocalizedTestTheme {
        DownloadsScreenContent(
          state = DownloadsUiState(
            selectedTab = tab,
            videoDownloads = listOf(videoRecord),
            audioDownloads = emptyList()
          ),
          onSelectTab = { tab = it }
        )
      }
    }

    composeTestRule.onNodeWithText("视频 (1)").assertIsDisplayed()
    composeTestRule.onNodeWithText("音频 (0)").performClick()
    composeTestRule.onNodeWithText("暂无已下载的音频").assertIsDisplayed()
  }

  @Test
  fun downloadsScreen_rendersActiveProgressPauseResumeAndCompletedPlayActions() {
    val downloading = TestFixtures.sampleDownloadRecord(
      videoId = "v-dl",
      title = "正在下載的講道",
      status = DownloadStatus.DOWNLOADING,
      totalBytes = 100L * MB,
      downloadedBytes = 45L * MB
    )
    val paused = TestFixtures.sampleDownloadRecord(
      videoId = "v-paused",
      title = "已暫停的講道",
      status = DownloadStatus.PAUSED,
      totalBytes = 100L * MB,
      downloadedBytes = 20L * MB
    )
    val completed = TestFixtures.sampleDownloadRecord(
      videoId = "v-done",
      title = "已完成的講道",
      status = DownloadStatus.COMPLETED
    )

    var pausedKey: String? = null
    var resumedKey: String? = null
    var playedKey: String? = null

    composeTestRule.setContent {
      LocalizedTestTheme {
        DownloadsScreenContent(
          state = DownloadsUiState(
            selectedTab = DownloadsGroupTab.VIDEO,
            videoDownloads = listOf(downloading, paused, completed)
          ),
          onPauseDownload = { pausedKey = it },
          onResumeDownload = { resumedKey = it },
          onPlayDownloaded = { playedKey = it.key }
        )
      }
    }

    composeTestRule.onNodeWithText("下载中 (45%)").assertIsDisplayed()
    composeTestRule.onNodeWithContentDescription("暂停").performClick()
    assertEquals(downloading.key, pausedKey)

    composeTestRule.onNodeWithText("已暂停").assertIsDisplayed()
    composeTestRule.onNodeWithContentDescription("继续").performClick()
    assertEquals(paused.key, resumedKey)

    composeTestRule.onNodeWithContentDescription("播放").performClick()
    assertEquals(completed.key, playedKey)
  }

  @Test
  fun downloadsScreen_singleAndMultiSelectDeleteRequireConfirmationDialog() {
    val item1 = TestFixtures.sampleDownloadRecord(videoId = "v-1", title = "講道一")
    val item2 = TestFixtures.sampleDownloadRecord(videoId = "v-2", title = "講道二")

    var isSelectionMode by mutableStateOf(false)
    var selectedKeys by mutableStateOf(emptySet<String>())
    var deletedSingleKey: String? = null
    var deletedMultiCalled = false

    composeTestRule.setContent {
      LocalizedTestTheme {
        DownloadsScreenContent(
          state = DownloadsUiState(
            selectedTab = DownloadsGroupTab.VIDEO,
            videoDownloads = listOf(item1, item2),
            isSelectionMode = isSelectionMode,
            selectedKeys = selectedKeys
          ),
          onToggleSelectionMode = {
            isSelectionMode = !isSelectionMode
            if (!isSelectionMode) selectedKeys = emptySet()
          },
          onToggleItemSelected = { key ->
            selectedKeys = if (key in selectedKeys) selectedKeys - key else selectedKeys + key
          },
          onDeleteSingle = { deletedSingleKey = it },
          onDeleteSelected = { deletedMultiCalled = true }
        )
      }
    }

    // 1. Single delete: canceling must not delete
    composeTestRule.onAllNodesWithContentDescription("删除")[0].performClick()
    composeTestRule.onNodeWithText("确认删除离线文件？").assertIsDisplayed()
    composeTestRule.onNodeWithText("取消").performClick()
    assertNull(deletedSingleKey)

    // 2. Multi-select delete: requires confirmation before invoking onDeleteSelected
    composeTestRule.onNodeWithText("多选管理").performClick()
    composeTestRule.onNodeWithText("講道一").performClick()
    composeTestRule.onNodeWithText("講道二").performClick()
    composeTestRule.onNodeWithText("删除所选 (2)").performClick()

    assertFalse(deletedMultiCalled)
    composeTestRule.onNodeWithText("确认删除离线文件？").assertIsDisplayed()
    composeTestRule.onNodeWithText("删除").performClick()
    assertTrue(deletedMultiCalled)
  }
}
