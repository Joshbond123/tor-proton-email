pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    // Patched third-party Proton SDK (honest identity) installed by CI from
    // the SDK build job. Must come before mavenCentral so the patched
    // artifact (distinct version 0.168.2-thirdparty.1) is the only match.
    mavenLocal()
    google()
    mavenCentral()
    maven { url = uri("https://raw.githubusercontent.com/guardianproject/gpmaven/master") }
  }
}

rootProject.name = "Tor Proton Email"

include(":app")
