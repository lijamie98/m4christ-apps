package net.m4christ.app.core.update

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import kotlinx.coroutines.flow.StateFlow
import net.m4christ.app.BuildConfig

interface AppUpdateChannel {
  /**
   * True when a background flexible update has finished downloading and is waiting for user
   * confirmation to restart/install (used by Google Play In-App Updates).
   */
  val downloadedUpdateReady: StateFlow<Boolean>

  suspend fun checkForUpdate(
    currentVersionCode: Int = BuildConfig.VERSION_CODE,
    currentVersionName: String = BuildConfig.VERSION_NAME
  ): UpdateCheckResult

  fun triggerUpdate(
    context: Context,
    update: AvailableAppUpdate
  ): Boolean

  fun completeDownloadedUpdate(): Boolean
}

tailrec fun Context.findActivity(): Activity? = when (this) {
  is Activity -> this
  is ContextWrapper -> baseContext.findActivity()
  else -> null
}
