package net.m4christ.app.core.network

import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.m4christ.app.core.model.AppLanguage
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface GeoIpResult {
  data class Resolved(
    val countryCode: String,
    val language: AppLanguage
  ) : GeoIpResult

  data object Unavailable : GeoIpResult
}

@Serializable
internal data class CountryIsResponseDto(
  val country: String = ""
)

/**
 * Lightweight, zero-API-key GeoIP resolver used once on initial app configuration to select
 * Traditional Chinese (TW / HK / MO) vs. Simplified Chinese (CN / SG / MY / global fallback).
 */
@Singleton
class GeoIpLanguageResolver internal constructor(
  okHttpClient: OkHttpClient,
  private val json: Json,
  private val cloudflareTraceUrl: String,
  private val countryIsUrl: String
) {

  @Inject
  constructor(
    okHttpClient: OkHttpClient,
    json: Json
  ) : this(
    okHttpClient = okHttpClient,
    json = json,
    cloudflareTraceUrl = DEFAULT_CLOUDFLARE_TRACE_URL,
    countryIsUrl = DEFAULT_COUNTRY_IS_URL
  )

  private val fastClient: OkHttpClient = okHttpClient.newBuilder()
    .connectTimeout(2_000, TimeUnit.MILLISECONDS)
    .readTimeout(2_000, TimeUnit.MILLISECONDS)
    .callTimeout(2_500, TimeUnit.MILLISECONDS)
    .build()

  suspend fun resolveInitialLanguage(): GeoIpResult = withContext(Dispatchers.IO) {
    val countryCode = probeCloudflareTrace() ?: probeCountryIs()
    if (countryCode != null) {
      GeoIpResult.Resolved(
        countryCode = countryCode,
        language = AppLanguage.fromCountryCode(countryCode)
      )
    } else {
      GeoIpResult.Unavailable
    }
  }

  private fun probeCloudflareTrace(): String? = runCatching {
    val req = Request.Builder().url(cloudflareTraceUrl).get().build()
    fastClient.newCall(req).execute().use { resp ->
      if (!resp.isSuccessful) return@use null
      parseCloudflareTraceCountry(resp.body.string())
    }
  }.getOrNull()

  private fun probeCountryIs(): String? = runCatching {
    val req = Request.Builder().url(countryIsUrl).get().build()
    fastClient.newCall(req).execute().use { resp ->
      if (!resp.isSuccessful) return@use null
      val parsed = json.decodeFromString<CountryIsResponseDto>(resp.body.string())
      normalizeIsoCountry(parsed.country)
    }
  }.getOrNull()

  companion object {
    const val DEFAULT_CLOUDFLARE_TRACE_URL = "https://www.cloudflare.com/cdn-cgi/trace"
    const val DEFAULT_COUNTRY_IS_URL = "https://api.country.is/"

    fun parseCloudflareTraceCountry(traceBody: String): String? {
      for (line in traceBody.lineSequence()) {
        val trimmed = line.trim()
        if (trimmed.startsWith("loc=", ignoreCase = true)) {
          return normalizeIsoCountry(trimmed.substringAfter('='))
        }
      }
      return null
    }

    internal fun normalizeIsoCountry(raw: String?): String? {
      val code = raw?.trim()?.uppercase() ?: return null
      // Ignore Cloudflare special pseudo-codes ("XX" unknown, "T1" Tor)
      if (code.length != 2 || code == "XX" || code == "T1") return null
      if (!code[0].isLetter() || !code[1].isLetter()) return null
      return code
    }
  }
}
