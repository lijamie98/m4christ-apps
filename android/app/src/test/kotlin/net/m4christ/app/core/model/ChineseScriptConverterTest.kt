package net.m4christ.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChineseScriptConverterTest {

  @Test
  fun `converts Traditional sermon titles and series to Simplified Chinese`() {
    val rawTitle = "【屬靈的聽力】－講員：李家欣弟兄／聖言與祈禱"
    val simplified = ChineseScriptConverter.convert(rawTitle, AppLanguage.SIMPLIFIED_CHINESE)
    assertEquals("【属灵的听力】－讲员：李家欣弟兄／圣言与祈祷", simplified)

    val series = "耶穌臨別的吩咐"
    assertEquals("耶稣临别的吩咐", ChineseScriptConverter.toSimplified(series))
  }

  @Test
  fun `converts Simplified text to Traditional Chinese`() {
    assertEquals(
      "認識基督",
      ChineseScriptConverter.convert("认识基督", AppLanguage.TRADITIONAL_CHINESE)
    )
  }

  @Test
  fun `cross-script search matches Simplified query against Traditional content and vice versa`() {
    val traditionalSermon =
      "【屬靈的聽力】－講員：李家欣弟兄\n聖言與祈禱\n種在心裏的聖言與生命裡面的救贖"
    val indexedHaystack = ChineseScriptConverter.normalizeForSearch(traditionalSermon)

    // 1. Simplified query matches Traditional content
    val simpTokens = ChineseScriptConverter.tokenizeSearchQuery("属灵的听力")
    assertTrue(simpTokens.all { indexedHaystack.contains(it) })

    // 2. Traditional query matches normalized haystack
    val tradTokens = ChineseScriptConverter.tokenizeSearchQuery("聖言與祈禱")
    assertTrue(tradTokens.all { indexedHaystack.contains(it) })

    // 3. Mixed-script multi-keyword query matches
    val mixedTokens = ChineseScriptConverter.tokenizeSearchQuery("李家欣 救赎 里面")
    assertTrue(mixedTokens.all { indexedHaystack.contains(it) })

    // 4. HK/TW character variants (裏 / 裡 / 里) normalize identically
    assertEquals(
      ChineseScriptConverter.normalizeForSearch("心裏"),
      ChineseScriptConverter.normalizeForSearch("心裡")
    )
    assertEquals(
      ChineseScriptConverter.normalizeForSearch("心裏"),
      ChineseScriptConverter.normalizeForSearch("心里")
    )
  }

  @Test
  fun `VideoItem localized converts display fields without mutating media URLs`() {
    val encodedTraditionalUrl =
      "https://video.m4christ.net/mp4_low/PL1/%E3%80%90%E5%B1%AC%E9%9D%88%E3%80%91.mp4"
    val item = VideoItem(
      id = "FqxUhF70HVk",
      title = "【屬靈的聽力】",
      description = "超越失敗的救贖",
      publishedAtEpochMs = 1791340471000L,
      thumbnailUrl = "https://video.m4christ.net/thumbnail/PL1/FqxUhF70HVk.jpg",
      thumbnailLowUrl = "https://video.m4christ.net/thumbnail/PL1/FqxUhF70HVk.jpg",
      available = true,
      playlistId = "PL1",
      playlistName = "聖言與祈禱",
      videoUrl = encodedTraditionalUrl,
      videoUrlHd = encodedTraditionalUrl,
      downloadSdUrl = "https://m4christ.net/download/sd/FqxUhF70HVk",
      downloadHdUrl = "https://m4christ.net/download/hd/FqxUhF70HVk",
      downloadMp3Url = "https://m4christ.net/download/mp3/FqxUhF70HVk"
    )

    val localized = item.localized(AppLanguage.SIMPLIFIED_CHINESE)
    assertEquals("【属灵的听力】", localized.title)
    assertEquals("超越失败的救赎", localized.description)
    assertEquals("圣言与祈祷", localized.playlistName)
    assertEquals(encodedTraditionalUrl, localized.videoUrl)
    assertEquals("https://m4christ.net/download/sd/FqxUhF70HVk", localized.downloadSdUrl)
  }

  @Test
  fun `detectScriptLanguage matches query Chinese script and falls back when neutral`() {
    // Simplified query while UI is Traditional -> results must use Simplified
    assertEquals(
      AppLanguage.SIMPLIFIED_CHINESE,
      ChineseScriptConverter.detectScriptLanguage("属灵的听力", fallback = AppLanguage.TRADITIONAL_CHINESE)
    )
    assertEquals(
      AppLanguage.SIMPLIFIED_CHINESE,
      ChineseScriptConverter.detectScriptLanguage("救赎", fallback = AppLanguage.TRADITIONAL_CHINESE)
    )

    // Traditional & HK/TW variant query while UI is Simplified -> results must use Traditional
    assertEquals(
      AppLanguage.TRADITIONAL_CHINESE,
      ChineseScriptConverter.detectScriptLanguage("屬靈的聽力", fallback = AppLanguage.SIMPLIFIED_CHINESE)
    )
    assertEquals(
      AppLanguage.TRADITIONAL_CHINESE,
      ChineseScriptConverter.detectScriptLanguage("心裏的聖言", fallback = AppLanguage.SIMPLIFIED_CHINESE)
    )

    // Script-neutral query (identical in Simplified & Traditional) -> falls back to UI language
    assertEquals(
      AppLanguage.SIMPLIFIED_CHINESE,
      ChineseScriptConverter.detectScriptLanguage("李家欣", fallback = AppLanguage.SIMPLIFIED_CHINESE)
    )
    assertEquals(
      AppLanguage.TRADITIONAL_CHINESE,
      ChineseScriptConverter.detectScriptLanguage("李家欣", fallback = AppLanguage.TRADITIONAL_CHINESE)
    )
  }
}
