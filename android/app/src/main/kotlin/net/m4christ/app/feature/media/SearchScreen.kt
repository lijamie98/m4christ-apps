package net.m4christ.app.feature.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.m4christ.app.R
import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.model.ChineseScriptConverter
import net.m4christ.app.core.model.MediaSortOption
import net.m4christ.app.core.model.VideoItem
import net.m4christ.app.core.ui.components.MediaSortBar
import net.m4christ.app.core.ui.components.VerticalVideoRowCard

@Composable
fun SearchScreen(
  onOpenVideo: (String) -> Unit,
  viewModel: SearchViewModel = hiltViewModel()
) {
  val query by viewModel.query.collectAsStateWithLifecycle()
  val sortOption by viewModel.sortOption.collectAsStateWithLifecycle()
  val results by viewModel.results.collectAsStateWithLifecycle()
  val downloadedIds by viewModel.downloadedVideoIds.collectAsStateWithLifecycle()

  SearchScreenContent(
    query = query,
    results = results,
    sortOption = sortOption,
    downloadedIds = downloadedIds,
    onUpdateQuery = viewModel::updateQuery,
    onSelectSortOption = viewModel::selectSortOption,
    onOpenVideo = onOpenVideo
  )
}

@Composable
fun SearchScreenContent(
  query: String,
  results: List<VideoItem>,
  sortOption: MediaSortOption = MediaSortOption.PUBLISH_DATE_DESC,
  downloadedIds: Set<String> = emptySet(),
  onUpdateQuery: (String) -> Unit = {},
  onSelectSortOption: (MediaSortOption) -> Unit = {},
  onOpenVideo: (String) -> Unit = {}
) {
  val currentLocaleTag = LocalConfiguration.current.locales[0]?.toLanguageTag()
  val uiLanguage = AppLanguage.fromTag(currentLocaleTag)
  val queryLanguage = ChineseScriptConverter.detectScriptLanguage(
    query = query,
    fallback = uiLanguage
  )

  Column(modifier = Modifier.fillMaxSize()) {
    OutlinedTextField(
      value = query,
      onValueChange = onUpdateQuery,
      singleLine = true,
      placeholder = { Text(text = stringResource(R.string.search_hint)) },
      leadingIcon = {
        Icon(imageVector = Icons.Default.Search, contentDescription = null)
      },
      trailingIcon = {
        if (query.isNotEmpty()) {
          IconButton(onClick = { onUpdateQuery("") }) {
            Icon(
              imageVector = Icons.Default.Clear,
              contentDescription = stringResource(R.string.action_close)
            )
          }
        }
      },
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 10.dp)
    )

    when {
      query.isBlank() -> {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
          contentAlignment = Alignment.Center
        ) {
          Text(
            text = stringResource(R.string.search_empty_prompt),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }

      results.isEmpty() -> {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
          contentAlignment = Alignment.Center
        ) {
          Text(
            text = ChineseScriptConverter.convert(
              stringResource(R.string.search_no_results, query.trim()),
              queryLanguage
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }

      else -> {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(vertical = 4.dp),
          verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
          item(key = "result_count") {
            Column(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Text(
                text = ChineseScriptConverter.convert(
                  stringResource(R.string.search_result_count, results.size),
                  queryLanguage
                ),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
              )
              if (results.size > 1) {
                MediaSortBar(
                  selectedSort = sortOption,
                  onSelectSort = onSelectSortOption,
                  languageOverride = queryLanguage,
                  modifier = Modifier.fillMaxWidth()
                )
              }
            }
          }
          items(items = results, key = { it.id }) { video ->
            VerticalVideoRowCard(
              video = video,
              isDownloaded = video.id in downloadedIds,
              onClick = { onOpenVideo(video.id) }
            )
          }
        }
      }
    }
  }
}
