import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
  alias(libs.plugins.hilt)
  alias(libs.plugins.kotlin.serialization)
}

val keystoreProps = Properties().apply {
  val propsFile = rootProject.file("keystore.properties")
  if (propsFile.exists()) propsFile.inputStream().use { load(it) }
}

android {
  namespace = "com.voxleaf.reader"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    // Permanent once published to any store. Matches the tendercrafthq.com contact domain.
    applicationId = "com.tendercrafthq.voxreader"
    minSdk = 26
    targetSdk = 36
    versionCode = 1
    versionName = "1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    ndk {
      // x86_64 for the emulated phone in CI, and in the store bundle for Intel Chromebooks: they would have to
      // translate ARM code, and the voice engine stops there. A phone downloads only its own form.
      val forStore = gradle.startParameter.taskNames.any { "bundle" in it.lowercase() }
      abiFilters += (project.findProperty("testAbi") as String?)?.let(::listOf)
        ?: if (forStore) listOf("arm64-v8a", "x86_64") else listOf("arm64-v8a")
    }
  }

  flavorDimensions += "store"
  productFlavors {
    // Google Play: the voices arrive through the install-time asset pack. The online voice stays
    // off, so no book text leaves the phone.
    create("google") {
      dimension = "store"
      buildConfigField("boolean", "ONLINE_VOICES", "false")
      buildConfigField("boolean", "REQUIRE_PRIVACY_CONSENT", "false")
      // The Windows app's eleven English voices (scripts/fetch-kokoro.sh en). No Chinese reading.
      buildConfigField("boolean", "WINDOWS_VOICES", "true")
      // Free tier: 1 hour of listening per local calendar day; the Pro unlock removes it.
      buildConfigField("int", "DAILY_LISTEN_LIMIT_SECONDS", "3600")
    }
    // AppGallery and the Chinese Android stores install plain APKs, which never contain asset
    // packs, so the voices are packed into the APK itself (see sourceSets). Ship this flavor with
    // assembleHuaweiRelease, not bundleHuaweiRelease. The unofficial Edge endpoint is off here: it
    // sends book text abroad, which Chinese store review and PIPL treat as a cross-border transfer.
    create("huawei") {
      dimension = "store"
      buildConfigField("boolean", "ONLINE_VOICES", "false")
      buildConfigField("boolean", "REQUIRE_PRIVACY_CONSENT", "true")
      buildConfigField("boolean", "WINDOWS_VOICES", "false")
      // Free tier: 1 hour of listening per local calendar day; the Pro unlock (HMS IAP) removes it.
      // 0 means no limit.
      buildConfigField("int", "DAILY_LISTEN_LIMIT_SECONDS", "3600")
      // HMS reads the AppGallery app ID from the manifest instead of agconnect-services.json.
      // Set hmsAppId in ~/.gradle/gradle.properties or with -PhmsAppId=...
      manifestPlaceholders["hmsAppId"] = (project.findProperty("hmsAppId") as String?).orEmpty()
    }
  }

  signingConfigs {
    if (!keystoreProps.isEmpty) {
      create("release") {
        storeFile = file(keystoreProps.getProperty("storeFile"))
        storePassword = keystoreProps.getProperty("storePassword")
        keyAlias = keystoreProps.getProperty("keyAlias")
        keyPassword = keystoreProps.getProperty("keyPassword")
      }
    }
  }

  buildTypes {
    debug {
      applicationIdSuffix = ".debug"
      versionNameSuffix = "-test" + System.getenv("GITHUB_RUN_NUMBER").orEmpty()
    }
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      signingConfig = signingConfigs.findByName("release")
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all {
        it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
      }
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
  packaging {
    jniLibs {
      useLegacyPackaging = false
    }
  }
  // aapt compresses assets by default, which breaks the memory alignment ONNX Runtime needs to map
  // a model directly. espeak's binary tables are read the same way.
  androidResources {
    noCompress += listOf("onnx", "bin", "dict")
  }
  sourceSets {
    getByName("debug") {
      assets.srcDir(rootProject.file("offlinevoices/src/main/assets"))
    }
    getByName("huawei") {
      assets.srcDir(rootProject.file("offlinevoices/src/main/assets"))
    }
    getByName("androidTest") {
      assets.srcDir("$projectDir/schemas")
    }
  }
  assetPacks += listOf(":offlinevoices")
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
  "huaweiImplementation"(libs.hms.iap)
  "googleImplementation"(libs.play.billing)
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.hilt.android)
  implementation(libs.androidx.hilt.navigation.compose)
  implementation(libs.kotlinx.serialization.json)
  implementation("com.tom-roush:pdfbox-android:2.0.27.0") {
    exclude(group = "org.bouncycastle")
  }
  implementation("org.bouncycastle:bcpkix-jdk18on:1.79")
  implementation("com.google.mlkit:text-recognition:16.0.1")
  // Bundled Chinese model (also reads Latin), used when the device language is Chinese.
  implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
  // sherpa-onnx publishes no Maven coordinate; the official artifact is the release-page AAR.
  // This one is packed by scripts/build-voice-engine.sh, with an ONNX Runtime that is quick on phones.
  implementation(files("libs/sherpa-onnx-1.13.5-onnxruntime-1.32.0.aar"))
  // WebSocket client for the Edge TTS online voice engine.
  implementation("com.squareup.okhttp3:okhttp:4.12.0")
  "ksp"(libs.hilt.compiler)
  "ksp"(libs.androidx.room.compiler)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation("io.mockk:mockk:1.13.10")
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.navigation.testing)
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.roborazzi.junit.rule)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  androidTestImplementation(libs.androidx.room.testing)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
}
