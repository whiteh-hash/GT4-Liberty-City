plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
}

android {
  namespace = "com.example"
  compileSdk { version = release(37) { minorApiLevel = 0 } }

  defaultConfig {
    applicationId = "com.aistudio.libertyiv.qvxrmk"
    // minSdk stays 24 (user decision, C-1): no API above 24 is required by the
    // launcher itself, and the engine's real load floor (26, direct AAudio link in
    // runtime/apu/output.cpp:9) is enforced at runtime by Gta4Engine, not by
    // excluding devices from installation. See IMPLEMENTATION_REPORT.md (C-1).
    minSdk = 24
    targetSdk = 37
    versionCode = 1
    versionName = "1.0"

    // The engine ships arm64-v8a exclusively (INTEGRATION_FEASIBILITY.md R9).
    ndk {
      abiFilters += "arm64-v8a"
    }
  }

  // Preserve signing configuration and keystore conventions until a distribution
  // identity and replacement signing key are explicitly established.
  signingConfigs {

  // Bridge ABI v1 (bridge/CMakeLists.txt): compiles without the engine .so, which
  // is resolved at runtime with dlopen, so CI can build and test without the ISO.
  // NOTE: file() resolves relative to the module dir (app/), so ../bridge was
  // leaking outside the repository root (CXX1400 in CI); $rootDir is unambiguous.
  externalNativeBuild {
    cmake {
      path = file("$rootDir/bridge/CMakeLists.txt")
    }
  }

  // CRÍTICO para el motor (vk_driver.cpp:147-151): libgta4iv.so localiza su
  // propio directorio con dladdr() y busca libvulkan_turnip.so + los hooks de
  // adrenotools con access() EN DISCO. Con el empaquetado moderno
  // (extractNativeLibs=false) las .so viven solo dentro del APK y access()
  // falla: el motor caía al driver del teléfono y el renderizador no arrancaba
  // ("native renderer failed to start, fake GPU only" → pantalla negra).
  // useLegacyPackaging=true extrae todas las .so a nativeLibraryDir.
  packaging {
    jniLibs {
      useLegacyPackaging = true
    }
  }

  // Preserve signing configuration and keystore conventions until a distribution
  // identity and replacement signing key are explicitly established.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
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
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      // Robolectric descarga los jars android-all con su propio fetcher (no usa los
      // repositorios de Gradle) y repo.maven.apache.org limita a 429 a los runners
      // de GitHub Actions. Se redirige al espejo oficial de Google de Maven Central.
      all { test ->
        test.systemProperty(
          "robolectric.dependency.repo.url",
          "https://maven-central.storage-download.googleapis.com/maven2",
        )
        test.systemProperty("robolectric.dependency.repo.id", "google-maven-central-mirror")
      }
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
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
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.coil.compose)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)

  testImplementation(libs.junit)
  testImplementation(libs.robolectric)
  debugImplementation(libs.androidx.compose.ui.tooling)
}
