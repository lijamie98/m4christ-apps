package net.m4christ.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.m4christ.app.core.datastore.PreferencesRepository
import net.m4christ.app.core.model.UserPreferences
import net.m4christ.app.core.storage.StorageManager
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

@HiltAndroidApp
class M4ChristApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {

  @Inject lateinit var workerFactory: HiltWorkerFactory
  @Inject lateinit var okHttpClient: OkHttpClient
  @Inject lateinit var preferencesRepository: PreferencesRepository
  @Inject lateinit var storageManager: StorageManager

  private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

  override val workManagerConfiguration: Configuration
    get() = Configuration.Builder()
      .setWorkerFactory(workerFactory)
      .build()

  override fun onCreate() {
    super.onCreate()
    appScope.launch {
      // Persist 2 GB default storage limit & default Simplified Chinese UI locale on first launch
      preferencesRepository.ensureInitialized()
      // FR-S7: Recalculate actual disk usage on app startup
      storageManager.recalculateDiskUsage()
    }
  }

  /**
   * Bounded memory (15% max heap) and disk cache (100 MB default, FR-S6) for ~$200 USD budget phones.
   */
  override fun newImageLoader(context: PlatformContext): ImageLoader =
    ImageLoader.Builder(context)
      .components {
        add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient }))
      }
      .memoryCache {
        MemoryCache.Builder()
          .maxSizePercent(context, 0.15)
          .build()
      }
      .diskCache {
        DiskCache.Builder()
          .directory(cacheDir.resolve("image_cache").toOkioPath())
          .maxSizeBytes(UserPreferences.DEFAULT_CACHE_LIMIT_BYTES)
          .build()
      }
      .crossfade(false) // Avoid extra alpha blending frames on entry-level GPUs
      .build()
}
