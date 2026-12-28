package net.m4christ.app.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.m4christ.app.BuildConfig
import net.m4christ.app.R
import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.update.AvailableAppUpdate

/**
 * Non-blocking Home feed banner card for soft (`OPTIONAL`) app updates.
 * Uses `FlowRow` for action buttons so 200% font scaling never clips controls on budget phones.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeUpdateBannerCard(
  update: AvailableAppUpdate,
  language: AppLanguage,
  onInstallUpdate: (AvailableAppUpdate) -> Unit,
  onDismissUpdate: (AvailableAppUpdate) -> Unit,
  modifier: Modifier = Modifier
) {
  val notes = update.localizedReleaseNotes(language)
  val summary = notes.ifBlank { stringResource(R.string.update_banner_desc) }

  Card(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.primaryContainer
    )
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Icon(
          imageVector = Icons.Default.SystemUpdate,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onPrimaryContainer,
          modifier = Modifier.size(24.dp)
        )
        Text(
          text = stringResource(R.string.update_banner_title, update.latestVersionName),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onPrimaryContainer
        )
      }

      Text(
        text = summary,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        maxLines = 4,
        overflow = TextOverflow.Ellipsis
      )

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        Button(onClick = { onInstallUpdate(update) }) {
          Text(text = stringResource(R.string.update_action_view_or_install))
        }
        TextButton(onClick = { onDismissUpdate(update) }) {
          Text(text = stringResource(R.string.update_action_later))
        }
      }
    }
  }
}

/**
 * Scrollable Material 3 dialog for both manual update checks (`OPTIONAL`) and mandatory minimum
 * version gates (`REQUIRED`, which preserve an offline escape hatch to downloaded sermons).
 */
@Composable
fun AppUpdateDialog(
  update: AvailableAppUpdate,
  language: AppLanguage,
  currentVersionName: String = BuildConfig.VERSION_NAME,
  onConfirmUpdate: (AvailableAppUpdate) -> Unit,
  onDismissOptional: () -> Unit = {},
  onOpenOfflineDownloads: (() -> Unit)? = null
) {
  val isRequired = update.isRequired
  val titleText = if (isRequired) {
    stringResource(R.string.update_dialog_required_title, update.latestVersionName)
  } else {
    stringResource(R.string.update_dialog_optional_title, update.latestVersionName)
  }
  val bodyMessage = if (isRequired) {
    stringResource(
      R.string.update_dialog_required_message,
      update.latestVersionName,
      currentVersionName
    )
  } else {
    stringResource(
      R.string.update_dialog_optional_message,
      update.latestVersionName,
      currentVersionName
    )
  }
  val notes = update.localizedReleaseNotes(language)

  AlertDialog(
    onDismissRequest = {
      if (!isRequired) {
        onDismissOptional()
      }
    },
    title = { Text(text = titleText) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Text(
          text = bodyMessage,
          style = MaterialTheme.typography.bodyMedium
        )
        if (notes.isNotEmpty()) {
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth()
          ) {
            Column(modifier = Modifier.padding(12.dp)) {
              Text(
                text = stringResource(R.string.update_dialog_notes_header),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
              Spacer(modifier = Modifier.height(4.dp))
              Text(
                text = notes,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }
        }
        if (isRequired && onOpenOfflineDownloads != null) {
          OutlinedButton(
            onClick = onOpenOfflineDownloads,
            modifier = Modifier.fillMaxWidth()
          ) {
            Text(text = stringResource(R.string.update_action_open_offline_downloads))
          }
        }
      }
    },
    confirmButton = {
      Button(onClick = { onConfirmUpdate(update) }) {
        Text(text = stringResource(R.string.update_action_view_or_install))
      }
    },
    dismissButton = if (!isRequired) {
      {
        TextButton(onClick = onDismissOptional) {
          Text(text = stringResource(R.string.update_action_later))
        }
      }
    } else {
      null
    }
  )
}
