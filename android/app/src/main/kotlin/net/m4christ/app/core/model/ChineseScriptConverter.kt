package net.m4christ.app.core.model

import android.icu.text.Transliterator
import java.util.Locale

/**
 * High-performance Traditional <-> Simplified Chinese converter backed by Android's built-in
 * ICU `Transliterator` (API 24+, 0 KB APK overhead) with a reflection fallback to ICU4J in local
 * JVM unit tests and a bounded LRU cache to avoid repeated work on budget phones.
 */
object ChineseScriptConverter {
  private const val ID_TRAD_TO_SIMP = "Traditional-Simplified"
  private const val ID_SIMP_TO_TRAD = "Simplified-Traditional"
  private const val MAX_CACHE_ENTRIES = 1_024

  private fun interface TextTransliterator {
    fun transliterate(input: String): String
  }

  private val tradToSimpLocal = ThreadLocal.withInitial<TextTransliterator> {
    createTransliterator(ID_TRAD_TO_SIMP)
  }

  private val simpToTradLocal = ThreadLocal.withInitial<TextTransliterator> {
    createTransliterator(ID_SIMP_TO_TRAD)
  }

  private val simplifiedCache = createBoundedLruCache()
  private val traditionalCache = createBoundedLruCache()

  fun toSimplified(text: String): String {
    if (text.isEmpty() || isAsciiOnly(text)) return text
    synchronized(simplifiedCache) {
      simplifiedCache[text]?.let { return it }
    }
    val converted = tradToSimpLocal.get()?.transliterate(text) ?: text
    synchronized(simplifiedCache) {
      simplifiedCache[text] = converted
    }
    return converted
  }

  fun toTraditional(text: String): String {
    if (text.isEmpty() || isAsciiOnly(text)) return text
    synchronized(traditionalCache) {
      traditionalCache[text]?.let { return it }
    }
    val converted = simpToTradLocal.get()?.transliterate(text) ?: text
    synchronized(traditionalCache) {
      traditionalCache[text] = converted
    }
    return converted
  }

  fun convert(text: String, targetLanguage: AppLanguage): String =
    when (targetLanguage) {
      AppLanguage.SIMPLIFIED_CHINESE -> toSimplified(text)
      AppLanguage.TRADITIONAL_CHINESE -> toTraditional(text)
    }

  /**
   * Canonicalizes both Traditional and Simplified Chinese (including regional character variants
   * such as 裡/裏 -> 里, 臺/檯 -> 台) into lowercase Simplified text for script-agnostic search.
   */
  fun normalizeForSearch(text: String): String {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return ""
    return toSimplified(trimmed)
      .replace('⧸', '/')
      .replace('／', '/')
      .replace('－', '-')
      .lowercase(Locale.ROOT)
  }

  fun tokenizeSearchQuery(rawQuery: String): List<String> =
    rawQuery
      .trim()
      .split(Regex("\\s+"))
      .map { normalizeForSearch(it) }
      .filter { it.isNotEmpty() }

  /**
   * Detects whether user input `query` is written in Simplified or Traditional Chinese so search
   * results render in the exact same Chinese script as the user's search query. Falls back to
   * `fallback` when all characters in `query` are script-neutral (identical in both scripts).
   */
  fun detectScriptLanguage(query: String, fallback: AppLanguage): AppLanguage {
    val trimmed = query.trim()
    if (trimmed.isEmpty() || isAsciiOnly(trimmed)) return fallback

    var simpSpecificCount = 0
    var tradSpecificCount = 0
    var index = 0
    while (index < trimmed.length) {
      val cp = trimmed.codePointAt(index)
      index += Character.charCount(cp)
      if (cp <= 0x7F || Character.isWhitespace(cp)) continue

      val chStr = String(Character.toChars(cp))
      val asSimp = toSimplified(chStr)
      if (asSimp != chStr) {
        // Changed when converted to Simplified -> definitely a Traditional / HK / TW character
        tradSpecificCount++
      } else if (toTraditional(chStr) != chStr) {
        // Already Simplified and has a distinct Traditional form -> definitely Simplified
        simpSpecificCount++
      }
    }

    return when {
      simpSpecificCount > tradSpecificCount -> AppLanguage.SIMPLIFIED_CHINESE
      tradSpecificCount > simpSpecificCount -> AppLanguage.TRADITIONAL_CHINESE
      else -> fallback
    }
  }

  private fun isAsciiOnly(text: String): Boolean {
    for (i in text.indices) {
      if (text[i].code > 0x7F) return false
    }
    return true
  }

  private fun createBoundedLruCache(): MutableMap<String, String> =
    object : LinkedHashMap<String, String>(256, 0.75f, true) {
      override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
        size > MAX_CACHE_ENTRIES
    }

  private fun createTransliterator(id: String): TextTransliterator {
    // 1. Android framework ICU (API 24+, zero APK size)
    runCatching {
      val androidTrans = Transliterator.getInstance(id)
      // Verify it's not an unmocked JVM unit-test stub
      androidTrans.transliterate("聖")
      return TextTransliterator { input -> androidTrans.transliterate(input) }
    }

    // 2. Desktop JVM unit-test fallback via com.ibm.icu.text.Transliterator (testImplementation)
    runCatching {
      val clazz = Class.forName("com.ibm.icu.text.Transliterator")
      val getInstance = clazz.getMethod("getInstance", String::class.java)
      val transliterate = clazz.getMethod("transliterate", String::class.java)
      val instance = getInstance.invoke(null, id)
      return TextTransliterator { input -> transliterate.invoke(instance, input) as String }
    }

    return TextTransliterator { input -> input }
  }
}

fun VideoItem.localized(language: AppLanguage): VideoItem =
  copy(
    title = ChineseScriptConverter.convert(title, language),
    description = ChineseScriptConverter.convert(description, language),
    playlistName = ChineseScriptConverter.convert(playlistName, language)
  )

fun PlaylistSummary.localized(language: AppLanguage): PlaylistSummary =
  copy(
    title = ChineseScriptConverter.convert(title, language),
    description = ChineseScriptConverter.convert(description, language)
  )

fun ChannelSectionItem.localized(language: AppLanguage): ChannelSectionItem =
  copy(
    title = ChineseScriptConverter.convert(title, language),
    description = ChineseScriptConverter.convert(description, language),
    videos = videos.map { it.localized(language) }
  )

fun DownloadRecord.localized(language: AppLanguage): DownloadRecord =
  copy(
    title = ChineseScriptConverter.convert(title, language),
    playlistName = ChineseScriptConverter.convert(playlistName, language)
  )
