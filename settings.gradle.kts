// Google's mirror of Maven Central comes before Maven Central itself. Maven Central rate-limits
// shared IPs (HTTP 429 "Your ip has exceeded rate limits"), which is what cloud sessions and CI
// runners use, and Robolectric's ~200 MB android-all-instrumented jar is the usual casualty.
// Maven Central stays as the fallback for anything the mirror doesn't have yet.
pluginManagement {
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/") {
            name = "MavenCentralGoogleMirror"
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/") {
            name = "MavenCentralGoogleMirror"
        }
        mavenCentral()
    }
}

rootProject.name = "rocket-junkie"
include(":app")
