package net.m4christ.app.core.model

import androidx.compose.runtime.Immutable

enum class AppLanguage(val tag: String) {
  SIMPLIFIED_CHINESE("zh-CN"),
  TRADITIONAL_CHINESE("zh-TW");

  companion object {
    private val TRADITIONAL_CHINESE_REGIONS = setOf("TW", "HK", "MO")

    fun fromTag(tag: String?): AppLanguage =
      if (tag?.contains("TW", ignoreCase = true) == true ||
        tag?.contains("HK", ignoreCase = true) == true ||
        tag?.contains("MO", ignoreCase = true) == true ||
        tag?.contains("Hant", ignoreCase = true) == true
      ) {
        TRADITIONAL_CHINESE
      } else {
        SIMPLIFIED_CHINESE
      }

    /**
     * Maps ISO 3166-1 alpha-2 GeoIP country/region codes to initial default Chinese script:
     * Taiwan (TW), Hong Kong (HK), and Macau (MO) -> Traditional Chinese (繁體中文);
     * Mainland China (CN), Singapore (SG), Malaysia (MY), and all other regions -> Simplified Chinese (简体中文).
     */
    fun fromCountryCode(countryCode: String?): AppLanguage {
      val normalized = countryCode?.trim()?.uppercase() ?: return SIMPLIFIED_CHINESE
      return if (normalized in TRADITIONAL_CHINESE_REGIONS) {
        TRADITIONAL_CHINESE
      } else {
        SIMPLIFIED_CHINESE
      }
    }
  }
}

@Immutable
data class UserPreferences(
  val language: AppLanguage = AppLanguage.SIMPLIFIED_CHINESE,
  val geoIpCountryCode: String? = null,
  val storageLimitBytes: Long = DEFAULT_STORAGE_LIMIT_BYTES,
  val autoCleanConsented: Boolean = false,
  val wifiOnlyDownloads: Boolean = true,
  val defaultDownloadFormat: DownloadFormat = DownloadFormat.VIDEO_SD,
  val dismissedUpdateVersionCode: Int = 0,
  val dismissedUpdateAtEpochMs: Long = 0L
) {
  val isUnlimitedStorage: Boolean
    get() = storageLimitBytes <= UNLIMITED_STORAGE_BYTES

  /**
   * True when GeoIP resolves to a country/region outside Mainland China (CN).
   * Outside Mainland China, online video playback defaults to embedded YouTube;
   * inside Mainland China (or when GeoIP is unavailable), playback defaults to website streaming.
   */
  val prefersYouTubePlayback: Boolean
    get() = isOutsideChinaGeoIp(geoIpCountryCode)

  companion object {
    const val MAINLAND_CHINA_COUNTRY_CODE: String = "CN"

    const val MB: Long = 1024L * 1024L
    const val GB: Long = 1024L * MB

    /** Default storage limit initialized to 2 GB on first launch (FR-S1). */
    const val DEFAULT_STORAGE_LIMIT_BYTES: Long = 2L * GB

    /** 0 represents unlimited app storage limit (still bounded by physical device free space). */
    const val UNLIMITED_STORAGE_BYTES: Long = 0L

    /** Default 100 MB cap for Coil thumbnails + HTTP cache (FR-S6). */
    const val DEFAULT_CACHE_LIMIT_BYTES: Long = 100L * MB

    val PRESET_LIMITS_BYTES: List<Long> = listOf(
      500L * MB,
      1L * GB,
      2L * GB,
      5L * GB,
      10L * GB,
      UNLIMITED_STORAGE_BYTES
    )

    fun isOutsideChinaGeoIp(countryCode: String?): Boolean {
      val normalized = countryCode?.trim()?.uppercase() ?: return false
      return normalized.length == 2 &&
        normalized[0].isLetter() &&
        normalized[1].isLetter() &&
        normalized != MAINLAND_CHINA_COUNTRY_CODE &&
        normalized != "XX" &&
        normalized != "T1"
    }
  }
}
