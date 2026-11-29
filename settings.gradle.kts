pluginManagement {
  repositories {
    google()
    mavenCentral()
    gradlePluginPortal()
  }
}

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    mavenCentral()
  }
}

rootProject.name = "quest3-3d-player"

// Pure-JVM SMB + layout-detection layer. It is its own build so it can be compiled and
// unit-tested without the Android SDK:  cd smb-core && gradle test
includeBuild("smb-core")

include(":app")
