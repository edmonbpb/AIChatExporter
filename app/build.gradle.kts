import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

// A public artifact must not carry the owner's AI key: anyone who installs it could spend that
// quota. -PpublicBuild=true strips it; the app then uses only the key the user enters themselves.
val publicBuild = (findProperty("publicBuild") as? String)?.toBoolean() == true

// Measured 2026-10-11: the secrets plugin mutates a list the configuration cache does not
// fingerprint, so a cached entry stored by a -PpublicBuild run was reused by an ordinary debug
// build and silently dropped BuildConfig.GEMINI_API_KEY (compileDebugKotlin: unresolved reference).
// Measured again 2026-10-13: a cache-free configuration is NOT enough on its own - a live daemon
// keeps the mutated ignoreList too, so the next keyed release build fails with the same unresolved
// reference. Both vectors have to be closed: ./gradlew --stop AND --no-configuration-cache. The
// symptom of a leftover state is a Kotlin "unresolved reference", not a message about the key.
if (publicBuild && gradle.startParameter.isConfigurationCacheRequested) {
  throw GradleException(
    "-PpublicBuild=true must be combined with --no-configuration-cache, otherwise the stripped " +
      "key can leak into the next build's cached configuration. Verify every public bundle by " +
      "searching its dex files for the key."
  )
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.aichatexporter"
    minSdk = 29
    targetSdk = 36
    versionCode = 7
    versionName = "1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    if (publicBuild) {
      buildConfigField("String", "GEMINI_API_KEY", "\"\"")
    }
  }

  signingConfigs {
    // A release key only exists on a machine that has one; a debug build must not require it.
    val releaseStoreFile = System.getenv("KEYSTORE_PATH")
    val releaseStorePassword = System.getenv("STORE_PASSWORD")
    val releaseKeyPassword = System.getenv("KEY_PASSWORD")
    if (releaseStoreFile != null && releaseStorePassword != null && releaseKeyPassword != null) {
      create("release") {
        storeFile = file(releaseStoreFile)
        storePassword = releaseStorePassword
        keyAlias = "upload"
        keyPassword = releaseKeyPassword
      }
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.findByName("release")
    }
    debug { signingConfig = signingConfigs.getByName("debugConfig") }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
  if (publicBuild) {
    ignoreList.add("GEMINI_API_KEY")
  }
}

// WARN, not ERROR: a checkout without google-services.json must still build (the file is
// gitignored). scripts/security-gate.sh is what stops an unconfigured artifact from being handed out.
googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  // The app lock asks for the device credential through BiometricPrompt, which can only be
  // constructed from a FragmentActivity; fragment is pinned because the old transitive version
  // does not build against the activity release this project already uses.
  implementation(libs.androidx.biometric)
  implementation(libs.androidx.fragment)
  // Drive backup asks for the drive.file scope through GoogleSignInClient; the credentials
  // library only carries it at runtime, so the compile classpath needs it named here.
  implementation("com.google.android.gms:play-services-auth:21.1.1")
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  
  // Room persistence
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  "ksp"(libs.androidx.room.compiler)

  // Networking & JSON
  implementation(libs.okhttp)

  // Coroutines
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)

  // Google Identity & Credential Manager
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)

  // Real accounts. Only FirebaseAccountService may import these; every other file goes through
  // AccountService so the flow stays testable without a Firebase project.
  implementation(platform(libs.firebase.bom))
  implementation(libs.firebase.auth)

  // The two keys the owner types in. EncryptedSharedPreferences keeps them out of the clear prefs
  // file that also carries the session; the artifact is pinned because the cache holds only this
  // version and a public build must not need a network.
  implementation(libs.androidx.security.crypto)

  // The mockable android.jar leaves org.json methods throwing "not mocked", so JVM tests of the
  // draft codec need the real implementation; the jar is vendored because no network is available.
  testImplementation(files("libs/json-20240303.jar"))
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  androidTestImplementation(libs.androidx.uiautomator)
  androidTestImplementation(libs.androidx.room.testing)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
}
