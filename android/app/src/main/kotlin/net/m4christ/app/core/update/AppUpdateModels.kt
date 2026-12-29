package net.m4christ.app.core.update

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.model.ChineseScriptConverter

enum class UpdateUrgency {
  /** Non-blocking recommended update (new features, UI improvements, non-breaking fixes). */
  OPTIONAL,

  /** Required update (`currentVersionCode < minSupportedVersionCode`) for breaking API/critical fixes. */
  REQUIRED
}

@Immutable
data class AvailableAppUpdate(
  val latestVersionCode: Int,
  val latestVersionName: String,
  val minSupportedVersionCode: Int = 1,
  val urgency: UpdateUrgency = UpdateUrgency.OPTIONAL,
  val releaseNotesZhCn: String = "",
  val releaseNotesZhTw: String = "",
  val downloadUrl: String = "",
  val apkSizeBytes: Long? = null,
  val sha256: String? = null
) {
  val isRequired: Boolean
    get() = urgency == UpdateUrgency.REQUIRED

  fun localizedReleaseNotes(language: AppLanguage): String {
    val preferred = when (language) {
      AppLanguage.SIMPLIFIED_CHINESE -> releaseNotesZhCn
      AppLanguage.TRADITIONAL_CHINESE -> releaseNotesZhTw
    }.trim()
    if (preferred.isNotEmpty()) return preferred

    val fallbackRaw = releaseNotesZhTw.ifBlank { releaseNotesZhCn }.trim()
    return if (fallbackRaw.isEmpty()) {
      ""
    } else {
      ChineseScriptConverter.convert(fallbackRaw, language)
    }
  }
}

sealed interface UpdateCheckResult {
  data class UpdateAvailable(val update: AvailableAppUpdate) : UpdateCheckResult
  data class UpToDate(val currentVersionName: String) : UpdateCheckResult
  data object Unavailable : UpdateCheckResult
}

@Serializable
data class AppVersionManifestDto(
  val schemaVersion: Int = 1,
  val android: AndroidVersionInfoDto? = null
)

@Serializable
data class AndroidVersionInfoDto(
  val latestVersionCode: Int = 0,
  val latestVersionName: String = "",
  val minSupportedVersionCode: Int = 1,
  val apkUrl: String = "",
  val fallbackApkUrl: String = "",
  val releasePageUrl: String = "",
  val apkSizeBytes: Long = 0L,
  val sha256: String = "",
  val releaseNotes: LocalizedReleaseNotesDto = LocalizedReleaseNotesDto()
)

@Serializable
data class LocalizedReleaseNotesDto(
  @SerialName("zh-CN") val zhCn: String = "",
  @SerialName("zh-TW") val zhTw: String = ""
)

object VersionManifestEvaluator {
  /** 7-day snooze cooldown when a user dismisses a soft (OPTIONAL) update prompt. */
  const val DEFAULT_SNOOZE_COOLDOWN_MS: Long = 7L * 24L * 60L * 60L * 1_000L

  const val PRIMARY_MANIFEST_URL = "https://www.m4christ.net/app/version.json"
  const val FALLBACK_MANIFEST_URL = "https://video.m4christ.net/app/version.json"

  fun evaluateAndroidInfo(
    info: AndroidVersionInfoDto,
    currentVersionCode: Int,
    currentVersionName: String,
    resolvedDownloadUrl: String = ""
  ): UpdateCheckResult {
    val cleanedLatestName = stripVersionPrefix(info.latestVersionName)
    val hasNewerCode = info.latestVersionCode > currentVersionCode
    val hasNewerSemver = info.latestVersionCode <= 0 &&
      cleanedLatestName.isNotEmpty() &&
      compareSemver(cleanedLatestName, currentVersionName) > 0

    val isRequiredByMinCode = info.minSupportedVersionCode > currentVersionCode

    if (!hasNewerCode && !hasNewerSemver && !isRequiredByMinCode) {
      return UpdateCheckResult.UpToDate(currentVersionName = currentVersionName)
    }

    val effectiveVersionCode = when {
      info.latestVersionCode > 0 -> info.latestVersionCode
      else -> maxOf(currentVersionCode + 1, info.minSupportedVersionCode)
    }
    val effectiveVersionName = cleanedLatestName.ifEmpty { effectiveVersionCode.toString() }
    val urgency = if (isRequiredByMinCode) UpdateUrgency.REQUIRED else UpdateUrgency.OPTIONAL

    return UpdateCheckResult.UpdateAvailable(
      AvailableAppUpdate(
        latestVersionCode = effectiveVersionCode,
        latestVersionName = effectiveVersionName,
        minSupportedVersionCode = info.minSupportedVersionCode.coerceAtLeast(1),
        urgency = urgency,
        releaseNotesZhCn = info.releaseNotes.zhCn.trim(),
        releaseNotesZhTw = info.releaseNotes.zhTw.trim(),
        downloadUrl = resolvedDownloadUrl,
        apkSizeBytes = info.apkSizeBytes.takeIf { it > 0L },
        sha256 = info.sha256.trim().takeIf { it.isNotEmpty() }
      )
    )
  }

  /**
   * Returns true if a soft (OPTIONAL) update banner/dialog should stay hidden because the user
   * already dismissed this exact `latestVersionCode` within the cooldown window.
   * Hard (REQUIRED) updates are never suppressed.
   */
  fun isSoftUpdateSnoozed(
    update: AvailableAppUpdate,
    dismissedVersionCode: Int,
    dismissedAtEpochMs: Long,
    nowEpochMs: Long,
    cooldownMs: Long = DEFAULT_SNOOZE_COOLDOWN_MS
  ): Boolean {
    if (update.isRequired) return false
    if (dismissedVersionCode <= 0 || dismissedVersionCode != update.latestVersionCode) return false
    if (dismissedAtEpochMs <= 0L) return false
    val elapsed = nowEpochMs - dismissedAtEpochMs
    return elapsed in 0L until cooldownMs
  }

  fun stripVersionPrefix(rawVersion: String): String =
    rawVersion.trim().removePrefix("v").removePrefix("V").trim()

  /**
   * Compares two dot-separated version strings (e.g. "1.0.2" vs "1.0.1", "v1.2.0" vs "1.1.9").
   */
  fun compareSemver(leftRaw: String, rightRaw: String): Int {
    val leftParts = parseNumericSegments(leftRaw)
    val rightParts = parseNumericSegments(rightRaw)
    val maxLen = maxOf(leftParts.size, rightParts.size)
    for (i in 0 until maxLen) {
      val l = leftParts.getOrElse(i) { 0 }
      val r = rightParts.getOrElse(i) { 0 }
      if (l != r) return l.compareTo(r)
    }
    return 0
  }

  private fun parseNumericSegments(raw: String): List<Int> {
    val cleaned = stripVersionPrefix(raw)
      .substringBefore('-')
      .substringBefore('+')
    if (cleaned.isEmpty()) return emptyList()
    return cleaned.split('.').map { segment ->
      segment.trim().takeWhile { it.isDigit() }.toIntOrNull() ?: 0
    }
  }
}
