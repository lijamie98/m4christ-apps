package net.m4christ.app.feature.navigation

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import net.m4christ.app.R
import net.m4christ.app.core.datastore.PreferencesRepository
import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.model.Formatters
import net.m4christ.app.core.player.PlayerController
import net.m4christ.app.core.player.PlayerUiState
import net.m4christ.app.core.storage.AutoCleanNotice
import net.m4christ.app.core.storage.DownloadAlertState
import net.m4christ.app.core.storage.DownloadController
import net.m4christ.app.core.ui.components.AppUpdateDialog
import net.m4christ.app.core.ui.components.DownloadQuotaAlertDialog
import net.m4christ.app.core.ui.components.MiniPlayerBar
import net.m4christ.app.core.update.AppUpdateCoordinator
import net.m4christ.app.core.update.AvailableAppUpdate
import net.m4christ.app.feature.downloads.DownloadsScreen
import net.m4christ.app.feature.home.HomeScreen
import net.m4christ.app.feature.media.MediaScreen
import net.m4christ.app.feature.media.PlaylistDetailScreen
import net.m4christ.app.feature.media.SearchScreen
import net.m4christ.app.feature.media.VideoDetailScreen
import net.m4christ.app.feature.settings.SettingsScreen

/**
 * Phase 1 defines 3 top-level destinations, leaving 2 natural Material 3 NavigationBar slots
 * reserved for Phase 1.2 Schedule (聚会时间) and Articles (文章) (§5.1, §5.8).
 */
private enum class TopLevelDestination(
  val route: String,
  @StringRes val labelRes: Int,
  val icon: ImageVector
) {
  HOME("home", R.string.nav_home, Icons.Default.Home),
  MEDIA("media", R.string.nav_media, Icons.Default.VideoLibrary),
  DOWNLOADS("downloads", R.string.nav_downloads, Icons.Default.Download)
}

private object AppRoutes {
  const val SEARCH = "search"
  const val SETTINGS = "settings"
  const val PLAYLIST_DETAIL = "playlist/{playlistId}"
  const val VIDEO_DETAIL = "video/{videoId}"

  fun playlistDetail(playlistId: String): String = "playlist/${Uri.encode(playlistId)}"
  fun videoDetail(videoId: String): String = "video/${Uri.encode(videoId)}"
}

@HiltViewModel
class AppShellViewModel @Inject constructor(
  private val playerController: PlayerController,
  private val downloadController: DownloadController,
  private val appUpdateCoordinator: AppUpdateCoordinator,
  preferencesRepository: PreferencesRepository
) : ViewModel() {

  val playerState: StateFlow<PlayerUiState> = playerController.uiState
  val downloadAlertState: StateFlow<DownloadAlertState?> = downloadController.alertState
  val autoCleanNotices: SharedFlow<AutoCleanNotice> = downloadController.autoCleanNotices
  val downloadedUpdateReady: StateFlow<Boolean> = appUpdateCoordinator.downloadedUpdateReady

  val appLanguage: StateFlow<AppLanguage> = preferencesRepository.preferencesFlow
    .map { it.language }
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = AppLanguage.SIMPLIFIED_CHINESE
    )

  val requiredUpdate: StateFlow<AvailableAppUpdate?> = appUpdateCoordinator.availableUpdate
    .map { candidate -> candidate?.takeIf { it.isRequired } }
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = null
    )

  fun startStartupUpdateCheck() {
    appUpdateCoordinator.startStartupCheckInBackground()
  }

  fun togglePlayPause() = playerController.togglePlayPause()

  fun skipForward() = playerController.seekBy(PlayerUiState.SKIP_INCREMENT_MS)

  fun stopAndClosePlayer() = playerController.stopAndClose()

  fun confirmConsentCleanAndDownload() {
    viewModelScope.launch {
      downloadController.confirmConsentEvictionAndDownload()
    }
  }

  fun dismissDownloadAlert() = downloadController.dismissAlert()

  fun triggerUpdate(context: Context, update: AvailableAppUpdate) {
    appUpdateCoordinator.triggerUpdate(context, update)
  }

  fun completeDownloadedUpdate() {
    appUpdateCoordinator.completeDownloadedUpdate()
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun M4ChristAppShell(
  shellViewModel: AppShellViewModel = hiltViewModel()
) {
  val navController = rememberNavController()
  val backStackEntry by navController.currentBackStackEntryAsState()
  val currentRoute = backStackEntry?.destination?.route

  val playerState by shellViewModel.playerState.collectAsStateWithLifecycle()
  val downloadAlert by shellViewModel.downloadAlertState.collectAsStateWithLifecycle()
  val requiredUpdate by shellViewModel.requiredUpdate.collectAsStateWithLifecycle()
  val appLanguage by shellViewModel.appLanguage.collectAsStateWithLifecycle()
  val downloadedUpdateReady by shellViewModel.downloadedUpdateReady.collectAsStateWithLifecycle()

  val snackbarHostState = remember { SnackbarHostState() }
  val coroutineScope = rememberCoroutineScope()
  val context = LocalContext.current

  LaunchedEffect(Unit) {
    // Let the initial UI frame render before kicking off the background version check.
    withFrameNanos { }
    shellViewModel.startStartupUpdateCheck()
  }

  LaunchedEffect(Unit) {
    shellViewModel.autoCleanNotices.collect { notice ->
      val msg = context.getString(
        R.string.download_autoclean_notice,
        notice.removedCount,
        Formatters.formatBytes(notice.freedBytes)
      )
      snackbarHostState.showSnackbar(msg)
    }
  }

  LaunchedEffect(downloadedUpdateReady) {
    if (downloadedUpdateReady) {
      val result = snackbarHostState.showSnackbar(
        message = context.getString(R.string.update_downloaded_ready_notice),
        actionLabel = context.getString(R.string.update_action_restart_apply)
      )
      if (result == SnackbarResult.ActionPerformed) {
        shellViewModel.completeDownloadedUpdate()
      }
    }
  }

  val topLevelRoutes = remember { TopLevelDestination.entries.map { it.route }.toSet() }
  val isTopLevel = currentRoute == null || currentRoute in topLevelRoutes
  var isVideoFullscreen by rememberSaveable { mutableStateOf(false) }
  var offlineDownloadsBypassActive by rememberSaveable { mutableStateOf(false) }

  LaunchedEffect(currentRoute) {
    if (currentRoute != AppRoutes.VIDEO_DETAIL && isVideoFullscreen) {
      isVideoFullscreen = false
    }
    if (offlineDownloadsBypassActive &&
      currentRoute != TopLevelDestination.DOWNLOADS.route &&
      currentRoute != AppRoutes.VIDEO_DETAIL
    ) {
      offlineDownloadsBypassActive = false
    }
  }

  fun navigateTopLevel(route: String) {
    navController.navigate(route) {
      popUpTo(navController.graph.findStartDestination().id) {
        saveState = true
      }
      launchSingleTop = true
      restoreState = true
    }
  }

  val topBarTitle = when (currentRoute) {
    TopLevelDestination.HOME.route, null -> stringResource(R.string.app_name)
    TopLevelDestination.MEDIA.route -> stringResource(R.string.nav_media)
    TopLevelDestination.DOWNLOADS.route -> stringResource(R.string.nav_downloads)
    AppRoutes.SEARCH -> stringResource(R.string.action_search)
    AppRoutes.SETTINGS -> stringResource(R.string.settings_title)
    AppRoutes.VIDEO_DETAIL -> stringResource(R.string.video_detail_title)
    else -> stringResource(R.string.nav_media)
  }

  Scaffold(
    topBar = {
      if (!isVideoFullscreen) {
        TopAppBar(
          title = { Text(text = topBarTitle) },
          navigationIcon = {
            if (!isTopLevel) {
              IconButton(onClick = { navController.popBackStack() }) {
                Icon(
                  imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                  contentDescription = stringResource(R.string.action_back)
                )
              }
            }
          },
          actions = {
            if (currentRoute != AppRoutes.SEARCH) {
              IconButton(onClick = { navController.navigate(AppRoutes.SEARCH) }) {
                Icon(
                  imageVector = Icons.Default.Search,
                  contentDescription = stringResource(R.string.action_search)
                )
              }
            }
            if (currentRoute != AppRoutes.SETTINGS) {
              IconButton(onClick = { navController.navigate(AppRoutes.SETTINGS) }) {
                Icon(
                  imageVector = Icons.Default.Settings,
                  contentDescription = stringResource(R.string.action_settings)
                )
              }
            }
          }
        )
      }
    },
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    bottomBar = {
      if (!isVideoFullscreen) {
        Column {
          if (playerState.hasActiveMedia && currentRoute != AppRoutes.VIDEO_DETAIL) {
            MiniPlayerBar(
              state = playerState,
              onOpenCurrentVideo = { videoId ->
                navController.navigate(AppRoutes.videoDetail(videoId)) {
                  launchSingleTop = true
                }
              },
              onTogglePlayPause = shellViewModel::togglePlayPause,
              onSkipForward = shellViewModel::skipForward,
              onStopAndClose = shellViewModel::stopAndClosePlayer
            )
          }
          if (isTopLevel) {
            NavigationBar {
              TopLevelDestination.entries.forEach { dest ->
                NavigationBarItem(
                  selected = currentRoute == dest.route ||
                    (currentRoute == null && dest == TopLevelDestination.HOME),
                  onClick = { navigateTopLevel(dest.route) },
                  icon = {
                    Icon(
                      imageVector = dest.icon,
                      contentDescription = stringResource(dest.labelRes)
                    )
                  },
                  label = { Text(text = stringResource(dest.labelRes)) }
                )
              }
            }
          }
        }
      }
    }
  ) { innerPadding ->
    NavHost(
      navController = navController,
      startDestination = TopLevelDestination.HOME.route,
      modifier = Modifier
        .fillMaxSize()
        .then(if (isVideoFullscreen) Modifier else Modifier.padding(innerPadding))
    ) {
      composable(TopLevelDestination.HOME.route) {
        HomeScreen(
          onNavigateToMedia = { navigateTopLevel(TopLevelDestination.MEDIA.route) },
          onNavigateToDownloads = { navigateTopLevel(TopLevelDestination.DOWNLOADS.route) },
          onOpenPlaylist = { id -> navController.navigate(AppRoutes.playlistDetail(id)) },
          onOpenVideo = { id -> navController.navigate(AppRoutes.videoDetail(id)) }
        )
      }

      composable(TopLevelDestination.MEDIA.route) {
        MediaScreen(
          onOpenPlaylist = { id -> navController.navigate(AppRoutes.playlistDetail(id)) },
          onOpenVideo = { id -> navController.navigate(AppRoutes.videoDetail(id)) }
        )
      }

      composable(TopLevelDestination.DOWNLOADS.route) {
        DownloadsScreen(
          onOpenVideoDetail = { id -> navController.navigate(AppRoutes.videoDetail(id)) }
        )
      }

      composable(AppRoutes.SEARCH) {
        SearchScreen(
          onOpenVideo = { id -> navController.navigate(AppRoutes.videoDetail(id)) }
        )
      }

      composable(AppRoutes.SETTINGS) {
        SettingsScreen(
          onNavigateToDownloads = { navigateTopLevel(TopLevelDestination.DOWNLOADS.route) },
          onShowMessage = { message ->
            coroutineScope.launch {
              snackbarHostState.showSnackbar(message)
            }
          }
        )
      }

      composable(
        route = AppRoutes.PLAYLIST_DETAIL,
        arguments = listOf(navArgument("playlistId") { type = NavType.StringType })
      ) {
        PlaylistDetailScreen(
          onOpenVideo = { id -> navController.navigate(AppRoutes.videoDetail(id)) }
        )
      }

      composable(
        route = AppRoutes.VIDEO_DETAIL,
        arguments = listOf(navArgument("videoId") { type = NavType.StringType })
      ) {
        VideoDetailScreen(
          onFullscreenChanged = { fullscreen -> isVideoFullscreen = fullscreen }
        )
      }
    }
  }

  downloadAlert?.let { alert ->
    DownloadQuotaAlertDialog(
      alertState = alert,
      onConsentCleanAndDownload = shellViewModel::confirmConsentCleanAndDownload,
      onOpenManageDownloads = { navigateTopLevel(TopLevelDestination.DOWNLOADS.route) },
      onOpenStorageSettings = { navController.navigate(AppRoutes.SETTINGS) },
      onDismiss = shellViewModel::dismissDownloadAlert
    )
  }

  val isActivelyPlayingMedia = playerState.hasActiveMedia && playerState.isPlaying
  requiredUpdate?.takeIf {
    !isVideoFullscreen && !isActivelyPlayingMedia && !offlineDownloadsBypassActive
  }?.let { mandatoryUpdate ->
    AppUpdateDialog(
      update = mandatoryUpdate,
      language = appLanguage,
      onConfirmUpdate = { update -> shellViewModel.triggerUpdate(context, update) },
      onOpenOfflineDownloads = {
        offlineDownloadsBypassActive = true
        navigateTopLevel(TopLevelDestination.DOWNLOADS.route)
      }
    )
  }
}
