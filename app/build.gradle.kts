plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.android)
  alias(libs.plugins.kotlin.compose)
}

android {
  namespace = "io.github.xperia888.vrplayer"
  //noinspection GradleDependency
  compileSdk = 34

  defaultConfig {
    applicationId = "io.github.xperia888.vrplayer"
    // Horizon OS is Android 14 (API 34).
    minSdk = 34
    //noinspection OldTargetApi,ExpiredTargetSdkVersion
    targetSdk = 34
    versionCode = 1
    versionName = "0.1.0"
  }

  packaging {
    resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/versions/9/OSGI-INF/MANIFEST.MF")
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      // Debug-signed so a release build can be sideloaded straight away; swap in your own key later.
      signingConfig = signingConfigs.getByName("debug")
    }
  }

  buildFeatures { compose = true }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  kotlinOptions { jvmTarget = "17" }

  lint { abortOnError = false }
}

dependencies {
  implementation("io.github.xperia888.vrplayer:smb-core")

  implementation(libs.meta.spatial.sdk.base)
  implementation(libs.meta.spatial.sdk.toolkit)
  implementation(libs.meta.spatial.sdk.vr)
  implementation(libs.meta.spatial.sdk.compose)

  implementation(libs.androidx.core.ktx)
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons)

  implementation(libs.media3.exoplayer)
  implementation(libs.kotlinx.coroutines.android)
}
