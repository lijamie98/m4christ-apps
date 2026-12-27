package net.m4christ.app.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.m4christ.app.R
import net.m4christ.app.core.model.DownloadRecord
import net.m4christ.app.core.model.Formatters
import net.m4christ.app.core.storage.DownloadAlertState
import net.m4christ.app.core.storage.LimitChangeDecision

@Composable
fun DownloadQuotaAlertDialog(
  alertState: DownloadAlertState,
  onConsentCleanAndDownload: () -> Unit,
  onOpenManageDownloads: () -> Unit,
  onOpenStorageSettings: () -> Unit,
  onDismiss: () -> Unit
) {
  when (alertState) {
    is DownloadAlertState.DeviceFull -> {
      AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.download_device_full_title)) },
        text = {
          Text(
            text = stringResource(
              R.string.download_device_full_message,
              Formatters.formatBytes(alertState.requiredBytes)
            )
          )
        },
        confirmButton = {
          Button(onClick = {
            onDismiss()
            onOpenManageDownloads()
          }) {
            Text(text = stringResource(R.string.storage_action_manage_manual))
          }
        },
        dismissButton = {
          TextButton(onClick = onDismiss) {
            Text(text = stringResource(R.string.action_close))
          }
        }
      )
    }

    is DownloadAlertState.OverLimitBlocked -> {
      val decision = alertState.decision
      AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.storage_over_limit_title)) },
        text = {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Text(
              text = stringResource(
                R.string.storage_over_limit_message,
                Formatters.formatBytes(decision.requestedBytes),
                Formatters.formatBytes(decision.currentUsageBytes),
                Formatters.formatBytes(decision.limitBytes),
                Formatters.formatBytes(decision.bytesNeededToFree)
              ),
              style = MaterialTheme.typography.bodyMedium
            )

            if (decision.canFitAfterEviction && decision.lruCandidates.isNotEmpty()) {
              Text(
                text = stringResource(
                  R.string.storage_lru_preview_header,
                  Formatters.formatBytes(decision.bytesFreedByCandidates)
                ),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
              )
              LruCandidatePreviewList(candidates = decision.lruCandidates)
            } else {
              Text(
                text = stringResource(
                  R.string.storage_over_limit_no_candidates,
                  Formatters.formatBytes(decision.limitBytes)
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
              )
            }

            Spacer(modifier = Modifier.height(4.dp))

            // 3 explicit choices mandated by FR-S4:
            if (decision.canFitAfterEviction && decision.lruCandidates.isNotEmpty()) {
              Button(
                onClick = onConsentCleanAndDownload,
                modifier = Modifier.fillMaxWidth()
              ) {
                Text(text = stringResource(R.string.storage_action_consent_clean))
              }
            }

            FilledTonalButton(
              onClick = {
                onDismiss()
                onOpenManageDownloads()
              },
              modifier = Modifier.fillMaxWidth()
            ) {
              Text(text = stringResource(R.string.storage_action_manage_manual))
            }

            OutlinedButton(
              onClick = {
                onDismiss()
                onOpenStorageSettings()
              },
              modifier = Modifier.fillMaxWidth()
            ) {
              Text(text = stringResource(R.string.storage_action_adjust_limit))
            }
          }
        },
        confirmButton = {},
        dismissButton = {
          TextButton(onClick = onDismiss) {
            Text(text = stringResource(R.string.action_cancel))
          }
        }
      )
    }
  }
}

@Composable
fun LowerStorageLimitDialog(
  decision: LimitChangeDecision.ExceedsNewLimit,
  onConsentCleanAndApply: () -> Unit,
  onApplyAndManageManually: () -> Unit,
  onDismiss: () -> Unit
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(text = stringResource(R.string.storage_lower_limit_title)) },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Text(
          text = stringResource(
            R.string.storage_lower_limit_message,
            Formatters.formatBytes(decision.newLimitBytes),
            Formatters.formatBytes(decision.currentUsageBytes),
            Formatters.formatBytes(decision.excessBytes)
          ),
          style = MaterialTheme.typography.bodyMedium
        )

        if (decision.lruCandidates.isNotEmpty()) {
          Text(
            text = stringResource(
              R.string.storage_lru_preview_header,
              Formatters.formatBytes(decision.bytesFreedByCandidates)
            ),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
          )
          LruCandidatePreviewList(candidates = decision.lruCandidates)

          Button(
            onClick = onConsentCleanAndApply,
            modifier = Modifier.fillMaxWidth()
          ) {
            Text(text = stringResource(R.string.storage_lower_limit_consent_clean))
          }
        }

        FilledTonalButton(
          onClick = onApplyAndManageManually,
          modifier = Modifier.fillMaxWidth()
        ) {
          Text(text = stringResource(R.string.storage_lower_limit_keep_and_manage))
        }
      }
    },
    confirmButton = {},
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text(text = stringResource(R.string.action_cancel))
      }
    }
  )
}

@Composable
private fun LruCandidatePreviewList(candidates: List<DownloadRecord>) {
  Surface(
    shape = RoundedCornerShape(8.dp),
    color = MaterialTheme.colorScheme.surfaceVariant,
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(max = 180.dp)
  ) {
    Column(
      modifier = Modifier.padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      candidates.forEach { item ->
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Text(
            text = "• [${item.format.code}] ${item.title}",
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
          )
          Text(
            text = Formatters.formatBytes(
              if (item.downloadedBytes > 0L) item.downloadedBytes else item.totalBytes
            ),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp)
          )
        }
      }
    }
  }
}
