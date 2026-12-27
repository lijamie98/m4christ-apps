package net.m4christ.app.core.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.m4christ.app.R
import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.model.ChineseScriptConverter
import net.m4christ.app.core.model.MediaSortOption

@Composable
fun MediaSortBar(
  selectedSort: MediaSortOption,
  onSelectSort: (MediaSortOption) -> Unit,
  modifier: Modifier = Modifier,
  languageOverride: AppLanguage? = null
) {
  fun localizeLabel(raw: String): String =
    if (languageOverride != null) {
      ChineseScriptConverter.convert(raw, languageOverride)
    } else {
      raw
    }

  CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 36.dp) {
    Row(
      modifier = modifier.horizontalScroll(rememberScrollState()),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      Icon(
        imageVector = Icons.AutoMirrored.Filled.Sort,
        contentDescription = localizeLabel(stringResource(R.string.sort_label)),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(16.dp)
      )
      FilterChip(
        selected = selectedSort == MediaSortOption.PUBLISH_DATE_DESC,
        onClick = { onSelectSort(MediaSortOption.PUBLISH_DATE_DESC) },
        label = {
          Text(
            text = localizeLabel(stringResource(R.string.sort_publish_newest)),
            style = MaterialTheme.typography.labelMedium
          )
        },
        modifier = Modifier.height(32.dp)
      )
      FilterChip(
        selected = selectedSort == MediaSortOption.PUBLISH_DATE_ASC,
        onClick = { onSelectSort(MediaSortOption.PUBLISH_DATE_ASC) },
        label = {
          Text(
            text = localizeLabel(stringResource(R.string.sort_publish_oldest)),
            style = MaterialTheme.typography.labelMedium
          )
        },
        modifier = Modifier.height(32.dp)
      )
      FilterChip(
        selected = selectedSort == MediaSortOption.TITLE_ASC,
        onClick = { onSelectSort(MediaSortOption.TITLE_ASC) },
        label = {
          Text(
            text = localizeLabel(stringResource(R.string.sort_title_asc)),
            style = MaterialTheme.typography.labelMedium
          )
        },
        modifier = Modifier.height(32.dp)
      )
    }
  }
}
