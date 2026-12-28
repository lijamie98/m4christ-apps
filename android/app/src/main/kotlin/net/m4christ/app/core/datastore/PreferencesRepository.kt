package net.m4christ.app.core.datastore

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.m4christ.app.core.model.AppLanguage
import net.m4christ.app.core.model.DownloadFormat
import net.m4christ.app.core.model.UserPreferences
import net.m4christ.app.core.network.GeoIpLanguageResolver
import net.m4christ.app.core.network.GeoIpResult

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "m4christ_user_prefs"
)

@Singleton
class PreferencesRepository @Inject constructor(
  @ApplicationContext private val context: Context,
  private val geoIpLanguageResolver: GeoIpLanguageResolver
) {
  private object Keys {
    val INITIALIZED = booleanPreferencesKey("initialized")
    val LANGUAGE_TAG = stringPreferencesKey("language_tag")
    val LANGUAGE_USER_OVERRIDDEN = booleanPreferencesKey("language_user_overridden")
    val LANGUAGE_GEOIP_RESOLVED = booleanPreferencesKey("language_geoip_resolved")
    val GEOIP_COUNTRY_CODE = stringPreferencesKey("geoip_country_code")
    val STORAGE_LIMIT_BYTES = longPreferencesKey("storage_limit_bytes")
    val AUTO_CLEAN_CONSENTED = booleanPreferencesKey("auto_clean_consented")
    val WIFI_ONLY_DOWNLOADS = booleanPreferencesKey("wifi_only_downloads")
    val DEFAULT_DOWNLOAD_FORMAT = stringPreferencesKey("default_download_format")
    val VIDEOS_ETAG = stringPreferencesKey("videos_etag")
    val DISMISSED_UPDATE_VERSION_CODE = intPreferencesKey("dismissed_update_version_code")
    val DISMISSED_UPDATE_AT_EPOCH_MS = longPreferencesKey("dismissed_update_at_epoch_ms")
  }

  private val geoIpMutex = Mutex()

  @Volatile
  private var sessionGeoIpResolved = false

  val preferencesFlow: Flow<UserPreferences> = context.userPreferencesDataStore.data
    .catch { err ->
      if (err is IOException) emit(emptyPreferences()) else throw err
    }
    .map { prefs ->
      UserPreferences(
        language = AppLanguage.fromTag(
          prefs[Keys.LANGUAGE_TAG]
            ?: AppLanguage.fromCountryCode(Locale.getDefault().country).tag
        ),
        geoIpCountryCode = prefs[Keys.GEOIP_COUNTRY_CODE],
        storageLimitBytes = prefs[Keys.STORAGE_LIMIT_BYTES]
          ?: UserPreferences.DEFAULT_STORAGE_LIMIT_BYTES,
        autoCleanConsented = prefs[Keys.AUTO_CLEAN_CONSENTED] ?: false,
        wifiOnlyDownloads = prefs[Keys.WIFI_ONLY_DOWNLOADS] ?: true,
        defaultDownloadFormat = prefs[Keys.DEFAULT_DOWNLOAD_FORMAT]
          ?.let { DownloadFormat.fromCode(it) }
          ?: DownloadFormat.VIDEO_SD,
        dismissedUpdateVersionCode = prefs[Keys.DISMISSED_UPDATE_VERSION_CODE] ?: 0,
        dismissedUpdateAtEpochMs = prefs[Keys.DISMISSED_UPDATE_AT_EPOCH_MS] ?: 0L
      )
    }

  /**
   * Initializes defaults on first launch and refreshes session GeoIP country:
   * - Storage limit explicitly persisted to 2 GB (FR-S1)
   * - Initial UI & content language (Traditional vs Simplified Chinese) determined via GeoIP
   *   (TW / HK / MO -> Traditional Chinese; all other regions -> Simplified Chinese), without
   *   overwriting a language manually chosen by the user in Settings.
   * - GeoIP country code refreshed per app session so YouTube vs. website default routing adapts
   *   when the user travels or changes network/VPN.
   */
  suspend fun ensureInitialized() {
    var shouldApplyInitialGeoIpLanguage = false
    var immediateLanguage = AppLanguage.fromCountryCode(Locale.getDefault().country)

    context.userPreferencesDataStore.edit { prefs ->
      if (prefs[Keys.INITIALIZED] != true) {
        prefs[Keys.INITIALIZED] = true
        prefs[Keys.STORAGE_LIMIT_BYTES] =
          prefs[Keys.STORAGE_LIMIT_BYTES] ?: UserPreferences.DEFAULT_STORAGE_LIMIT_BYTES
        prefs[Keys.AUTO_CLEAN_CONSENTED] = prefs[Keys.AUTO_CLEAN_CONSENTED] ?: false
        prefs[Keys.WIFI_ONLY_DOWNLOADS] = prefs[Keys.WIFI_ONLY_DOWNLOADS] ?: true
        prefs[Keys.DEFAULT_DOWNLOAD_FORMAT] =
          prefs[Keys.DEFAULT_DOWNLOAD_FORMAT] ?: DownloadFormat.VIDEO_SD.code
      }

      val userOverridden = prefs[Keys.LANGUAGE_USER_OVERRIDDEN] == true
      val geoIpResolved = prefs[Keys.LANGUAGE_GEOIP_RESOLVED] == true
      shouldApplyInitialGeoIpLanguage = !userOverridden && !geoIpResolved

      val existingTag = prefs[Keys.LANGUAGE_TAG]
      if (existingTag != null) {
        immediateLanguage = AppLanguage.fromTag(existingTag)
      } else {
        prefs[Keys.LANGUAGE_TAG] = immediateLanguage.tag
      }
    }

    applyAppLocale(immediateLanguage)

    refreshGeoIpCountry(applyInitialLanguage = shouldApplyInitialGeoIpLanguage)
  }

  /**
   * Retries GeoIP resolution if it hasn't succeeded yet in the current app session
   * (e.g., if the app launched offline and later reconnected before opening a video).
   */
  suspend fun refreshGeoIpIfNeeded() {
    if (sessionGeoIpResolved) return
    refreshGeoIpCountry(applyInitialLanguage = false)
  }

  private suspend fun refreshGeoIpCountry(applyInitialLanguage: Boolean) {
    geoIpMutex.withLock {
      if (sessionGeoIpResolved && !applyInitialLanguage) return@withLock

      when (val geoResult = geoIpLanguageResolver.resolveInitialLanguage()) {
        is GeoIpResult.Resolved -> {
          sessionGeoIpResolved = true
          var languageToApply: AppLanguage? = null
          context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.GEOIP_COUNTRY_CODE] = geoResult.countryCode
            if (applyInitialLanguage &&
              prefs[Keys.LANGUAGE_USER_OVERRIDDEN] != true &&
              prefs[Keys.LANGUAGE_GEOIP_RESOLVED] != true
            ) {
              prefs[Keys.LANGUAGE_TAG] = geoResult.language.tag
              prefs[Keys.LANGUAGE_GEOIP_RESOLVED] = true
              languageToApply = geoResult.language
            }
          }
          languageToApply?.let { applyAppLocale(it) }
        }
        GeoIpResult.Unavailable -> {
          // Clear stale country code when GeoIP endpoints are unreachable (e.g. behind GFW)
          // so streaming safely falls back to video.m4christ.net until a probe succeeds.
          context.userPreferencesDataStore.edit { prefs ->
            prefs.remove(Keys.GEOIP_COUNTRY_CODE)
          }
        }
      }
    }
  }

  suspend fun getCurrentPreferences(): UserPreferences = preferencesFlow.first()

  suspend fun setLanguage(language: AppLanguage) {
    context.userPreferencesDataStore.edit { prefs ->
      prefs[Keys.LANGUAGE_TAG] = language.tag
      prefs[Keys.LANGUAGE_USER_OVERRIDDEN] = true
      prefs[Keys.LANGUAGE_GEOIP_RESOLVED] = true
    }
    applyAppLocale(language)
  }

  private suspend fun applyAppLocale(language: AppLanguage) {
    withContext(Dispatchers.Main.immediate) {
      val currentTag = AppCompatDelegate.getApplicationLocales().toLanguageTags()
      if (!currentTag.equals(language.tag, ignoreCase = true)) {
        AppCompatDelegate.setApplicationLocales(
          LocaleListCompat.forLanguageTags(language.tag)
        )
      }
    }
  }

  suspend fun setStorageLimitBytes(limitBytes: Long) {
    context.userPreferencesDataStore.edit { prefs ->
      prefs[Keys.STORAGE_LIMIT_BYTES] = limitBytes.coerceAtLeast(0L)
    }
  }

  suspend fun setAutoCleanConsented(consented: Boolean) {
    context.userPreferencesDataStore.edit { prefs ->
      prefs[Keys.AUTO_CLEAN_CONSENTED] = consented
    }
  }

  suspend fun setWifiOnlyDownloads(wifiOnly: Boolean) {
    context.userPreferencesDataStore.edit { prefs ->
      prefs[Keys.WIFI_ONLY_DOWNLOADS] = wifiOnly
    }
  }

  suspend fun setDefaultDownloadFormat(format: DownloadFormat) {
    context.userPreferencesDataStore.edit { prefs ->
      prefs[Keys.DEFAULT_DOWNLOAD_FORMAT] = format.code
    }
  }

  suspend fun getVideosEtag(): String? =
    context.userPreferencesDataStore.data.first()[Keys.VIDEOS_ETAG]

  suspend fun setVideosEtag(etag: String?) {
    context.userPreferencesDataStore.edit { prefs ->
      if (etag.isNullOrBlank()) {
        prefs.remove(Keys.VIDEOS_ETAG)
      } else {
        prefs[Keys.VIDEOS_ETAG] = etag
      }
    }
  }

  suspend fun setDismissedUpdate(versionCode: Int, dismissedAtEpochMs: Long) {
    context.userPreferencesDataStore.edit { prefs ->
      prefs[Keys.DISMISSED_UPDATE_VERSION_CODE] = versionCode
      prefs[Keys.DISMISSED_UPDATE_AT_EPOCH_MS] = dismissedAtEpochMs
    }
  }
}
