import com.android.build.api.variant.impl.VariantOutputImpl
import groovy.json.JsonGenerator
import groovy.json.JsonOutput
import java.security.MessageDigest
import java.util.Properties
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.ksp)
  alias(libs.plugins.hilt)
  alias(libs.plugins.triplet.play)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
  if (keystorePropertiesFile.isFile) {
    keystorePropertiesFile.inputStream().use { load(it) }
  }
}

fun signingProp(propKey: String, envKey: String): String? =
  keystoreProperties.getProperty(propKey)?.trim()?.takeIf { it.isNotEmpty() }
    ?: providers.environmentVariable(envKey).orNull?.trim()?.takeIf { it.isNotEmpty() }

fun resolveKeystorePath(rawPath: String): File {
  val expanded = if (rawPath.startsWith("~/")) {
    "${System.getProperty("user.home")}/${rawPath.removePrefix("~/")}"
  } else {
    rawPath
  }
  val candidate = File(expanded)
  return if (candidate.isAbsolute) candidate else rootProject.file(expanded)
}

val releaseStoreFilePath = signingProp("storeFile", "M4CHRIST_KEYSTORE_FILE")
val releaseStorePassword = signingProp("storePassword", "M4CHRIST_KEYSTORE_PASSWORD")
val releaseKeyAlias = signingProp("keyAlias", "M4CHRIST_KEY_ALIAS")
val releaseKeyPassword = signingProp("keyPassword", "M4CHRIST_KEY_PASSWORD")

val resolvedReleaseStoreFile = releaseStoreFilePath?.let(::resolveKeystorePath)

val isReleaseSigningConfigured = releaseStoreFilePath != null || keystorePropertiesFile.isFile
if (isReleaseSigningConfigured) {
  require(resolvedReleaseStoreFile != null && resolvedReleaseStoreFile.isFile) {
    "Release signing is configured, but storeFile was not found: ${resolvedReleaseStoreFile?.absolutePath ?: "<missing storeFile>"}"
  }
  require(!releaseStorePassword.isNullOrEmpty() && !releaseKeyAlias.isNullOrEmpty() && !releaseKeyPassword.isNullOrEmpty()) {
    "Release signing requires storePassword, keyAlias, and keyPassword in android/keystore.properties (or M4CHRIST_KEYSTORE_* env vars)."
  }
}

// Google Play App Signing requires an RSA (2048-bit+) upload key; ECDSA is kept for direct-APK upgrade continuity.
val playUploadStoreFilePath = signingProp("playUploadStoreFile", "M4CHRIST_PLAY_UPLOAD_KEYSTORE_FILE")
val playUploadStorePassword = signingProp("playUploadStorePassword", "M4CHRIST_PLAY_UPLOAD_KEYSTORE_PASSWORD")
val playUploadKeyAlias = signingProp("playUploadKeyAlias", "M4CHRIST_PLAY_UPLOAD_KEY_ALIAS")
val playUploadKeyPassword = signingProp("playUploadKeyPassword", "M4CHRIST_PLAY_UPLOAD_KEY_PASSWORD")

val resolvedPlayUploadStoreFile = playUploadStoreFilePath?.let(::resolveKeystorePath)
val isPlayUploadSigningConfigured = playUploadStoreFilePath != null
if (isPlayUploadSigningConfigured) {
  require(resolvedPlayUploadStoreFile != null && resolvedPlayUploadStoreFile.isFile) {
    "Play upload signing is configured, but playUploadStoreFile was not found: ${resolvedPlayUploadStoreFile?.absolutePath ?: "<missing playUploadStoreFile>"}"
  }
  require(!playUploadStorePassword.isNullOrEmpty() && !playUploadKeyAlias.isNullOrEmpty() && !playUploadKeyPassword.isNullOrEmpty()) {
    "Play upload signing requires playUploadStorePassword, playUploadKeyAlias, and playUploadKeyPassword in android/keystore.properties (or M4CHRIST_PLAY_UPLOAD_* env vars)."
  }
}

val useDebugSigningForRelease = providers.gradleProperty("useDebugSigningForRelease")
  .orNull
  ?.toBooleanStrictOrNull() == true

val defaultPlayServiceAccountFile =
  File("${System.getProperty("user.home")}/Keys/m4christ-play-service-account.json")
val configuredPlayServiceAccountPath =
  signingProp("playServiceAccountFile", "M4CHRIST_PLAY_SERVICE_ACCOUNT_FILE")
val resolvedPlayServiceAccountFile = configuredPlayServiceAccountPath?.let { rawPath ->
  val expanded = if (rawPath.startsWith("~/")) {
    "${System.getProperty("user.home")}/${rawPath.removePrefix("~/")}"
  } else {
    rawPath
  }
  val candidate = File(expanded)
  if (candidate.isAbsolute) candidate else rootProject.file(expanded)
} ?: defaultPlayServiceAccountFile.takeIf { it.isFile }

if (configuredPlayServiceAccountPath != null) {
  require(resolvedPlayServiceAccountFile != null && resolvedPlayServiceAccountFile.isFile) {
    "Play Store service account file was configured, but not found: ${resolvedPlayServiceAccountFile?.absolutePath ?: "<missing>"}"
  }
}

val hasAndroidPublisherEnv = !providers.environmentVariable("ANDROID_PUBLISHER_CREDENTIALS")
  .orNull
  ?.trim()
  .isNullOrEmpty()
val isPlayPublishingConfigured =
  resolvedPlayServiceAccountFile?.isFile == true || hasAndroidPublisherEnv

// Auto-provision a local ECDSA P-256 (secp256r1 / SHA256withECDSA) debug keystore if absent
val ecdsaDebugKeystoreFile = rootProject.file("debug-ecdsa.p12")
if (!ecdsaDebugKeystoreFile.isFile) {
  val keytoolBin = File(System.getProperty("java.home"), "bin/keytool")
    .takeIf { it.isFile }?.absolutePath ?: "keytool"
  val proc = ProcessBuilder(
    keytoolBin,
    "-genkeypair",
    "-keystore", ecdsaDebugKeystoreFile.absolutePath,
    "-storetype", "PKCS12",
    "-storepass", "android",
    "-keypass", "android",
    "-alias", "androiddebugkey",
    "-keyalg", "EC",
    "-groupname", "secp256r1",
    "-sigalg", "SHA256withECDSA",
    "-validity", "10000",
    "-dname", "CN=Android Debug ECDSA,O=M4Christ,C=US"
  ).redirectErrorStream(true).start()
  val exitCode = proc.waitFor()
  check(exitCode == 0 && ecdsaDebugKeystoreFile.isFile) {
    "Failed to generate ECDSA debug keystore (exit $exitCode): ${proc.inputStream.bufferedReader().readText()}"
  }
}

android {
  namespace = "net.m4christ.app"
  compileSdk = 37

  defaultConfig {
    applicationId = "net.m4christ.app"
    minSdk = 26
    targetSdk = 36
    versionCode = 9
    versionName = "1.0.8"
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  signingConfigs {
    getByName("debug") {
      storeFile = ecdsaDebugKeystoreFile
      storeType = "PKCS12"
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
      // minSdk = 26 natively supports ECDSA under APK Signature Scheme v2 & v3 without legacy V1 JAR bloat
      enableV1Signing = false
      enableV2Signing = true
      enableV3Signing = true
    }
    if (isReleaseSigningConfigured && resolvedReleaseStoreFile != null) {
      create("release") {
        storeFile = resolvedReleaseStoreFile
        storeType = "PKCS12"
        storePassword = releaseStorePassword
        keyAlias = releaseKeyAlias
        keyPassword = releaseKeyPassword
        enableV1Signing = false
        enableV2Signing = true
        enableV3Signing = true
      }
    }
    if (isPlayUploadSigningConfigured && resolvedPlayUploadStoreFile != null) {
      create("playUpload") {
        storeFile = resolvedPlayUploadStoreFile
        storeType = "PKCS12"
        storePassword = playUploadStorePassword
        keyAlias = playUploadKeyAlias
        keyPassword = playUploadKeyPassword
        // Google Play App Bundles (.aab) require V1 JAR signing with an RSA (2048-bit+) upload key
        enableV1Signing = true
        enableV2Signing = true
        enableV3Signing = true
      }
    }
  }

  flavorDimensions += "distribution"
  productFlavors {
    create("direct") {
      dimension = "distribution"
      isDefault = true
      buildConfigField("String", "DISTRIBUTION_CHANNEL", "\"direct\"")
      if (isReleaseSigningConfigured) {
        signingConfig = signingConfigs.getByName("release")
      } else if (useDebugSigningForRelease) {
        signingConfig = signingConfigs.getByName("debug")
      }
    }
    create("play") {
      dimension = "distribution"
      buildConfigField("String", "DISTRIBUTION_CHANNEL", "\"play\"")
      if (isPlayUploadSigningConfigured) {
        signingConfig = signingConfigs.getByName("playUpload")
      } else if (isReleaseSigningConfigured) {
        signingConfig = signingConfigs.getByName("release")
      } else if (useDebugSigningForRelease) {
        signingConfig = signingConfigs.getByName("debug")
      }
    }
  }

  playConfigs {
    register("direct") {
      enabled.set(false)
    }
  }

  androidResources {
    localeFilters += listOf("zh-rCN", "zh-rTW")
  }

  buildTypes {
    getByName("debug") {
      signingConfig = signingConfigs.getByName("debug")
    }
    release {
      // Enabled for ~$200 USD budget phone APK size & startup optimization
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(
        getDefaultProguardFile("proguard-android-optimize.txt"),
        "proguard-rules.pro"
      )
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
    buildConfig = true
    aidl = false
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

androidComponents {
  onVariants { variant ->
    val isPlayFlavor = variant.flavorName == "play"
    variant.outputs.forEach { output ->
      if (output is VariantOutputImpl) {
        output.outputFileName.set(
          output.versionName.map { version ->
            if (isPlayFlavor) {
              "m4christ-app-play-$version.apk"
            } else {
              "m4christ-app-$version.apk"
            }
          }
        )
      }
    }
  }
}

kotlin {
  jvmToolchain(17)
  compilerOptions {
    freeCompilerArgs.add("-Xannotation-default-target=param-property")
  }
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
  arg("room.incremental", "true")
}

play {
  enabled.set(isPlayPublishingConfigured)
  if (resolvedPlayServiceAccountFile != null && resolvedPlayServiceAccountFile.isFile) {
    serviceAccountCredentials.set(resolvedPlayServiceAccountFile)
  }
  defaultToAppBundles.set(true)
  track.set(
    providers.gradleProperty("playTrack")
      .orElse(providers.environmentVariable("M4CHRIST_PLAY_TRACK"))
      .orElse("internal")
  )
}

abstract class GenerateVersionManifestTask : DefaultTask() {
  @get:Input
  abstract val latestVersionCode: Property<Int>

  @get:Input
  abstract val latestVersionName: Property<String>

  @get:Input
  abstract val minSupportedVersionCode: Property<Int>

  @get:InputFile
  abstract val apkFile: RegularFileProperty

  @get:InputFile
  abstract val releaseNotesZhCnFile: RegularFileProperty

  @get:InputFile
  abstract val releaseNotesZhTwFile: RegularFileProperty

  @get:OutputFile
  abstract val outputManifestFile: RegularFileProperty

  @TaskAction
  fun generate() {
    val apk = apkFile.get().asFile
    require(apk.isFile) { "Direct release APK not found at ${apk.absolutePath}" }

    val digest = MessageDigest.getInstance("SHA-256")
    apk.inputStream().buffered().use { input ->
      val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
      while (true) {
        val read = input.read(buffer)
        if (read <= 0) break
        digest.update(buffer, 0, read)
      }
    }
    val sha256Hex = digest.digest().joinToString("") { "%02x".format(it) }

    val versionName = latestVersionName.get()
    val zhCnNotes = releaseNotesZhCnFile.get().asFile.readText(Charsets.UTF_8).trim()
    val zhTwNotes = releaseNotesZhTwFile.get().asFile.readText(Charsets.UTF_8).trim()

    val payload = linkedMapOf(
      "schemaVersion" to 1,
      "android" to linkedMapOf(
        "latestVersionCode" to latestVersionCode.get(),
        "latestVersionName" to versionName,
        "minSupportedVersionCode" to minSupportedVersionCode.get(),
        "apkUrl" to "https://www.m4christ.net/app/m4christ-app-$versionName.apk",
        "fallbackApkUrl" to "https://video.m4christ.net/app/m4christ-app-$versionName.apk",
        "releasePageUrl" to "https://www.m4christ.net/app",
        "apkSizeBytes" to apk.length(),
        "sha256" to sha256Hex,
        "releaseNotes" to linkedMapOf(
          "zh-CN" to zhCnNotes,
          "zh-TW" to zhTwNotes
        )
      )
    )

    val outFile = outputManifestFile.get().asFile
    outFile.parentFile?.mkdirs()
    val jsonString = JsonGenerator.Options()
      .disableUnicodeEscaping()
      .build()
      .toJson(payload)
    outFile.writeText(JsonOutput.prettyPrint(jsonString, true) + "\n", Charsets.UTF_8)
  }
}

val appVersionCode = android.defaultConfig.versionCode ?: 1
val appVersionName = android.defaultConfig.versionName ?: "1.0.0"
val configuredMinSupportedVersionCode = providers.gradleProperty("minSupportedVersionCode")
  .map { it.toInt() }
  .orElse(2)

tasks.register<GenerateVersionManifestTask>("generateDirectReleaseVersionManifest") {
  description = "Generates version.json manifest with SHA-256 and localized release notes for direct APK releases."
  group = "distribution"
  dependsOn("assembleDirectRelease")

  latestVersionCode.set(appVersionCode)
  latestVersionName.set(appVersionName)
  minSupportedVersionCode.set(configuredMinSupportedVersionCode)
  apkFile.set(layout.buildDirectory.file("outputs/apk/direct/release/m4christ-app-$appVersionName.apk"))
  releaseNotesZhCnFile.set(layout.projectDirectory.file("src/main/play/release-notes/zh-CN/default.txt"))
  releaseNotesZhTwFile.set(layout.projectDirectory.file("src/main/play/release-notes/zh-TW/default.txt"))
  outputManifestFile.set(layout.buildDirectory.file("outputs/apk/direct/release/version.json"))
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.appcompat)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.activity.compose)

  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)
  debugImplementation(libs.androidx.compose.ui.tooling)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  implementation(libs.androidx.navigation.compose)

  implementation(libs.hilt.android)
  ksp(libs.hilt.compiler)
  implementation(libs.androidx.hilt.navigation.compose)
  implementation(libs.androidx.hilt.work)
  ksp(libs.androidx.hilt.compiler)

  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.room.ktx)
  ksp(libs.androidx.room.compiler)

  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.work.runtime.ktx)

  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.ui)
  implementation(libs.androidx.media3.session)
  implementation(libs.androidx.media3.common)

  implementation(libs.coil.compose)
  implementation(libs.coil.network.okhttp)

  implementation(libs.okhttp)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.guava)

  "playImplementation"(libs.google.play.app.update)
  "playImplementation"(libs.google.play.app.update.ktx)

  testImplementation(libs.junit)
  testImplementation(libs.icu4j)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.okhttp.mockwebserver)

  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)
}
