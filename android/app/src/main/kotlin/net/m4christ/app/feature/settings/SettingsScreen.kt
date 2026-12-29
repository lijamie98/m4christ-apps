package net.m4christ.app.feature.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.m4christ.app.BuildConfig
import net.m4christ.app.R
import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.model.Formatters
import net.m4christ.app.core.model.StorageUsage
import net.m4christ.app.core.model.UserPreferences
import net.m4christ.app.core.ui.components.AppUpdateDialog
import net.m4christ.app.core.ui.components.LowerStorageLimitDialog
import net.m4christ.app.core.update.AvailableAppUpdate

@Composable
fun SettingsScreen(
  onNavigateToDownloads: () -> Unit,
  onShowMessage: (String) -> Unit,
  viewModel: SettingsViewModel = hiltViewModel()
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current

  SettingsScreenContent(
    state = state,
    onSetLanguage = viewModel::setLanguage,
    onRequestStorageLimitChange = viewModel::requestStorageLimitChange,
    onConfirmLowerLimitWithConsentCleanup = viewModel::confirmLowerLimitWithConsentCleanup,
    onApplyLowerLimitWithoutDeleting = {
      viewModel.applyLowerLimitWithoutDeleting(onOpenDownloads = onNavigateToDownloads)
    },
    onDismissLowerLimitDialog = viewModel::dismissLowerLimitDialog,
    onSetAutoCleanConsented = viewModel::setAutoCleanConsented,
    onSetWifiOnlyDownloads = viewModel::setWifiOnlyDownloads,
    onSetDefaultDownloadFormat = viewModel::setDefaultDownloadFormat,
    onClearCache = viewModel::clearCache,
    onCheckForUpdates = {
      viewModel.checkForUpdates(
        onUpToDate = { currentVer ->
          onShowMessage(context.getString(R.string.settings_update_up_to_date, currentVer))
        },
        onCheckFailed = {
          onShowMessage(context.getString(R.string.settings_update_check_failed))
        }
      )
    },
    onConfirmUpdate = { update -> viewModel.confirmUpdateFromDialog(context, update) },
    onDismissUpdateDialog = viewModel::dismissUpdateDialog,
    onOpenOfflineDownloadsFromRequiredUpdate = {
      viewModel.dismissUpdateDialog()
      onNavigateToDownloads()
    },
    onShowMessage = onShowMessage
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreenContent(
  state: SettingsUiState,
  onSetLanguage: (AppLanguage) -> Unit = {},
  onRequestStorageLimitChange: (Long) -> Unit = {},
  onConfirmLowerLimitWithConsentCleanup: () -> Unit = {},
  onApplyLowerLimitWithoutDeleting: () -> Unit = {},
  onDismissLowerLimitDialog: () -> Unit = {},
  onSetAutoCleanConsented: (Boolean) -> Unit = {},
  onSetWifiOnlyDownloads: (Boolean) -> Unit = {},
  onSetDefaultDownloadFormat: (DownloadFormat) -> Unit = {},
  onClearCache: (() -> Unit) -> Unit = {},
  onCheckForUpdates: () -> Unit = {},
  onConfirmUpdate: (AvailableAppUpdate) -> Unit = {},
  onDismissUpdateDialog: () -> Unit = {},
  onOpenOfflineDownloadsFromRequiredUpdate: () -> Unit = {},
  onShowMessage: (String) -> Unit = {}
) {
  val context = LocalContext.current

  var showAutoCleanConsentDialog by remember { mutableStateOf(false) }
  var showCustomLimitDialog by remember { mutableStateOf(false) }
  var customLimitMbInput by remember { mutableStateOf("") }

  val cacheClearedMessage = stringResource(R.string.settings_cache_cleared)

  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState())
      .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp)
  ) {
    // 1. UI Language Switcher (Simplified Chinese default / Traditional Chinese)
    SettingsSectionCard(title = stringResource(R.string.settings_section_language)) {
      Text(
        text = stringResource(R.string.settings_language_desc),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
      Spacer(modifier = Modifier.height(8.dp))
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
          selected = state.preferences.language == AppLanguage.SIMPLIFIED_CHINESE,
          onClick = { onSetLanguage(AppLanguage.SIMPLIFIED_CHINESE) },
          label = { Text(text = stringResource(R.string.settings_lang_zh_cn)) }
        )
        FilterChip(
          selected = state.preferences.language == AppLanguage.TRADITIONAL_CHINESE,
          onClick = { onSetLanguage(AppLanguage.TRADITIONAL_CHINESE) },
          label = { Text(text = stringResource(R.string.settings_lang_zh_tw)) }
        )
      }
    }

    // 2. Storage Usage Breakdown & Limit (FR-S1, FR-S2, FR-S4, FR-S5, FR-S6)
    SettingsSectionCard(title = stringResource(R.string.settings_section_storage)) {
      StorageUsageBreakdownBar(
        usage = state.storageUsage,
        limitBytes = state.preferences.storageLimitBytes
      )

      Spacer(modifier = Modifier.height(14.dp))
      Text(
        text = stringResource(R.string.settings_storage_limit_label),
        style = MaterialTheme.typography.titleSmall
      )
      Spacer(modifier = Modifier.height(6.dp))

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        UserPreferences.PRESET_LIMITS_BYTES.forEach { preset ->
          val label = if (preset == UserPreferences.UNLIMITED_STORAGE_BYTES) {
            stringResource(R.string.settings_limit_unlimited)
          } else {
            Formatters.formatBytes(preset).removeSuffix(".00 GB").let {
              if (preset >= UserPreferences.GB) "${preset / UserPreferences.GB} GB"
              else "${preset / UserPreferences.MB} MB"
            }
          }
          FilterChip(
            selected = state.preferences.storageLimitBytes == preset,
            onClick = { onRequestStorageLimitChange(preset) },
            label = { Text(text = label) }
          )
        }

        val isCustomSelected =
          state.preferences.storageLimitBytes !in UserPreferences.PRESET_LIMITS_BYTES
        FilterChip(
          selected = isCustomSelected,
          onClick = {
            val currentMb = if (state.preferences.storageLimitBytes > 0L) {
              (state.preferences.storageLimitBytes / UserPreferences.MB).toString()
            } else {
              "2048"
            }
            customLimitMbInput = currentMb
            showCustomLimitDialog = true
          },
          label = {
            val customText = if (isCustomSelected) {
              "${stringResource(R.string.settings_limit_custom)} (${Formatters.formatBytes(state.preferences.storageLimitBytes)})"
            } else {
              stringResource(R.string.settings_limit_custom)
            }
            Text(text = customText)
          }
        )
      }

      Spacer(modifier = Modifier.height(12.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
          Text(
            text = stringResource(R.string.settings_autoclean_title),
            style = MaterialTheme.typography.titleSmall
          )
          Text(
            text = stringResource(R.string.settings_autoclean_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        Switch(
          checked = state.preferences.autoCleanConsented,
          onCheckedChange = { wantEnabled ->
            if (wantEnabled) {
              showAutoCleanConsentDialog = true
            } else {
              onSetAutoCleanConsented(false)
            }
          }
        )
      }

      Spacer(modifier = Modifier.height(12.dp))
      OutlinedButton(
        onClick = {
          onClearCache {
            onShowMessage(cacheClearedMessage)
          }
        },
        modifier = Modifier.fillMaxWidth()
      ) {
        Text(
          text = stringResource(
            R.string.settings_clear_cache_action,
            Formatters.formatBytes(state.storageUsage.cacheBytes)
          )
        )
      }
    }

    // 3. Download Preferences (§5.9)
    SettingsSectionCard(title = stringResource(R.string.settings_section_downloads)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
          Text(
            text = stringResource(R.string.settings_wifi_only_title),
            style = MaterialTheme.typography.titleSmall
          )
          Text(
            text = stringResource(R.string.settings_wifi_only_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        Switch(
          checked = state.preferences.wifiOnlyDownloads,
          onCheckedChange = onSetWifiOnlyDownloads
        )
      }

      Spacer(modifier = Modifier.height(12.dp))
      Text(
        text = stringResource(R.string.settings_default_format_title),
        style = MaterialTheme.typography.titleSmall
      )
      Spacer(modifier = Modifier.height(6.dp))
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        FilterChip(
          selected = state.preferences.defaultDownloadFormat == DownloadFormat.VIDEO_SD,
          onClick = { onSetDefaultDownloadFormat(DownloadFormat.VIDEO_SD) },
          label = { Text(text = stringResource(R.string.download_format_sd)) }
        )
        FilterChip(
          selected = state.preferences.defaultDownloadFormat == DownloadFormat.VIDEO_HD,
          onClick = { onSetDefaultDownloadFormat(DownloadFormat.VIDEO_HD) },
          label = { Text(text = stringResource(R.string.download_format_hd)) }
        )
        FilterChip(
          selected = state.preferences.defaultDownloadFormat == DownloadFormat.AUDIO_MP3,
          onClick = { onSetDefaultDownloadFormat(DownloadFormat.AUDIO_MP3) },
          label = { Text(text = stringResource(R.string.download_format_mp3)) }
        )
      }
    }

    // 4. About (§5.9)
    SettingsSectionCard(title = stringResource(R.string.settings_section_about)) {
      Text(
        text = stringResource(R.string.settings_about_version, BuildConfig.VERSION_NAME),
        style = MaterialTheme.typography.bodyMedium
      )
      state.availableUpdate?.let { candidate ->
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = stringResource(R.string.settings_about_new_version_hint, candidate.latestVersionName),
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary
        )
      }
      Spacer(modifier = Modifier.height(4.dp))
      Text(
        text = stringResource(R.string.settings_about_website),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
      Spacer(modifier = Modifier.height(10.dp))
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Button(
          onClick = onCheckForUpdates,
          enabled = !state.isCheckingUpdate
        ) {
          val label = if (state.isCheckingUpdate) {
            stringResource(R.string.settings_about_checking_update)
          } else {
            stringResource(R.string.settings_about_check_update)
          }
          Text(text = label)
        }
        OutlinedButton(
          onClick = {
            runCatching {
              context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.m4christ.net"))
              )
            }
          }
        ) {
          Text(text = stringResource(R.string.settings_about_open_web))
        }
        TextButton(
          onClick = {
            runCatching {
              context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.m4christ.net/privacy"))
              )
            }
          }
        ) {
          Text(text = stringResource(R.string.settings_about_privacy_policy))
        }
      }
    }
  }

  // Explicit user consent confirmation before enabling future auto-clean (FR-S4)
  if (showAutoCleanConsentDialog) {
    AlertDialog(
      onDismissRequest = { showAutoCleanConsentDialog = false },
      title = { Text(text = stringResource(R.string.settings_autoclean_consent_title)) },
      text = { Text(text = stringResource(R.string.settings_autoclean_consent_message)) },
      confirmButton = {
        Button(
          onClick = {
            showAutoCleanConsentDialog = false
            onSetAutoCleanConsented(true)
          }
        ) {
          Text(text = stringResource(R.string.settings_autoclean_consent_agree))
        }
      },
      dismissButton = {
        TextButton(onClick = { showAutoCleanConsentDialog = false }) {
          Text(text = stringResource(R.string.action_cancel))
        }
      }
    )
  }

  // Custom storage limit input dialog
  if (showCustomLimitDialog) {
    AlertDialog(
      onDismissRequest = { showCustomLimitDialog = false },
      title = { Text(text = stringResource(R.string.settings_custom_limit_title)) },
      text = {
        OutlinedTextField(
          value = customLimitMbInput,
          onValueChange = { value -> customLimitMbInput = value.filter { it.isDigit() } },
          label = { Text(text = stringResource(R.string.settings_custom_limit_hint)) },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
      },
      confirmButton = {
        Button(
          onClick = {
            val mb = customLimitMbInput.toLongOrNull()
            if (mb != null && mb >= 50L) {
              showCustomLimitDialog = false
              onRequestStorageLimitChange(mb * UserPreferences.MB)
            }
          }
        ) {
          Text(text = stringResource(R.string.action_confirm))
        }
      },
      dismissButton = {
        TextButton(onClick = { showCustomLimitDialog = false }) {
          Text(text = stringResource(R.string.action_cancel))
        }
      }
    )
  }

  // Lowering storage limit below current usage alert (FR-S5)
  state.pendingLowerLimitDecision?.let { lowerDecision ->
    LowerStorageLimitDialog(
      decision = lowerDecision,
      onConsentCleanAndApply = onConfirmLowerLimitWithConsentCleanup,
      onApplyAndManageManually = onApplyLowerLimitWithoutDeleting,
      onDismiss = onDismissLowerLimitDialog
    )
  }

  // Manual or available app update dialog
  state.activeUpdateDialog?.let { update ->
    AppUpdateDialog(
      update = update,
      language = state.preferences.language,
      onConfirmUpdate = onConfirmUpdate,
      onDismissOptional = onDismissUpdateDialog,
      onOpenOfflineDownloads = if (update.isRequired) {
        onOpenOfflineDownloadsFromRequiredUpdate
      } else {
        null
      }
    )
  }
}

@Composable
private fun SettingsSectionCard(
  title: String,
  content: @Composable () -> Unit
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.surface
    ),
    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary
      )
      Spacer(modifier = Modifier.height(10.dp))
      content()
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageUsageBreakdownBar(
  usage: StorageUsage,
  limitBytes: Long
) {
  val isUnlimited = limitBytes <= UserPreferences.UNLIMITED_STORAGE_BYTES
  val summaryText = if (isUnlimited) {
    stringResource(
      R.string.settings_storage_usage_unlimited,
      Formatters.formatBytes(usage.downloadedBytes)
    )
  } else {
    stringResource(
      R.string.settings_storage_usage_summary,
      Formatters.formatBytes(usage.downloadedBytes),
      Formatters.formatBytes(limitBytes)
    )
  }

  Text(
    text = summaryText,
    style = MaterialTheme.typography.titleSmall
  )
  Spacer(modifier = Modifier.height(8.dp))

  val denominator = if (!isUnlimited && limitBytes > 0L) {
    maxOf(limitBytes, usage.totalManagedBytes).toFloat()
  } else {
    maxOf(usage.totalManagedBytes, 1L).toFloat()
  }

  val videoWeight = (usage.videoBytes / denominator).coerceIn(0f, 1f)
  val audioWeight = (usage.audioBytes / denominator).coerceIn(0f, 1f)
  val cacheWeight = (usage.cacheBytes / denominator).coerceIn(0f, 1f)
  val remainingWeight = (1f - videoWeight - audioWeight - cacheWeight).coerceAtLeast(0f)

  val videoColor = MaterialTheme.colorScheme.primary
  val audioColor = MaterialTheme.colorScheme.tertiary
  val cacheColor = MaterialTheme.colorScheme.secondary

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .height(14.dp)
      .clip(RoundedCornerShape(7.dp))
      .background(MaterialTheme.colorScheme.surfaceVariant)
  ) {
    if (videoWeight > 0.005f) {
      Box(
        modifier = Modifier
          .weight(videoWeight)
          .fillMaxHeight()
          .background(videoColor)
      )
    }
    if (audioWeight > 0.005f) {
      Box(
        modifier = Modifier
          .weight(audioWeight)
          .fillMaxHeight()
          .background(audioColor)
      )
    }
    if (cacheWeight > 0.005f) {
      Box(
        modifier = Modifier
          .weight(cacheWeight)
          .fillMaxHeight()
          .background(cacheColor)
      )
    }
    if (remainingWeight > 0.005f) {
      Spacer(modifier = Modifier.weight(remainingWeight))
    }
  }

  Spacer(modifier = Modifier.height(8.dp))
  FlowRow(
    horizontalArrangement = Arrangement.spacedBy(14.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp)
  ) {
    LegendDotLabel(
      color = videoColor,
      label = stringResource(R.string.settings_storage_video, Formatters.formatBytes(usage.videoBytes))
    )
    LegendDotLabel(
      color = audioColor,
      label = stringResource(R.string.settings_storage_audio, Formatters.formatBytes(usage.audioBytes))
    )
    LegendDotLabel(
      color = cacheColor,
      label = stringResource(R.string.settings_storage_cache, Formatters.formatBytes(usage.cacheBytes))
    )
  }
}

@Composable
private fun LegendDotLabel(color: Color, label: String) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp)
  ) {
    Box(
      modifier = Modifier
        .size(10.dp)
        .clip(CircleShape)
        .background(color)
    )
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
  }
}
