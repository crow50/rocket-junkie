// Plugin versions are pinned in one place. Nothing here floats ("latest", "+", ranges).
// Bump deliberately, and keep AGP / Gradle / Kotlin compatible with each other.
//
// The pairing (checked 2026-12-19):
//   Gradle 9.9.4 (gradle/wrapper), AGP 9.5.3, Kotlin 2.5.0, JDK 17, SDK Build-Tools 36.0.0.
//   - AGP 9.5 documents Gradle 9.6.0 or newer, JDK 17 and Build-Tools 36.0.0 as its minimums, and no maximum.
//     https://developer.android.com/build/releases/agp-9-5-0-release-notes
//   - Kotlin 2.5.0 documents Gradle 8.14 to 9.8.1 and AGP 8.8.2 to 9.4.1 as "fully supported", and says newer
//     ones work but may warn. Gradle 9.9.4 and AGP 9.5.3 are newer than that, so this is the one edge of the
//     pairing that Kotlin's table does not cover; CI is what shows it works.
//     https://kotlinlang.org/docs/gradle-configure-project.html#apply-the-plugin
//   - Gradle 9.8.1 with AGP 9.4.1 (everything inside both tables) was tried: it builds, but still prints
//     "incompatible with Gradle 10". Gradle 9.9.4 with AGP 9.5.3 prints nothing.
//   When Kotlin's table moves past 9.8.1 / 9.4.1, this edge is gone. AGP 9.6 (preview as of this date) needs
//   Gradle 9.9.3 or newer and brings Kotlin 2.5.0 by default.
plugins {
    id("com.android.application") version "9.5.3" apply false
    // No org.jetbrains.kotlin.android: since AGP 9.0 the Android plugin compiles Kotlin itself ("built-in Kotlin"),
    // and applying that plugin fails the build. AGP would bring its own Kotlin Gradle plugin (2.2.10 in AGP 9.0
    // to 9.5), but the Compose compiler plugin below, being versioned in lockstep with Kotlin, makes Gradle align
    // the Kotlin Gradle plugin to its version. So this one version line is the project's Kotlin version.
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
    // Reads app/google-services.json, the owner's Firebase project (issue #17). Applied only when that file exists.
    id("com.google.gms.google-services") version "4.4.2" apply false
}

// Dependency locking: every resolved version of every library is written to app/gradle.lockfile, and a build whose
// resolution differs from that file fails ("Dependency lock state out of date"), so a library cannot change between
// two builds unseen. The same file is what the SBOM (.github/workflows/sbom.yml) and Renovate read.
// To change a dependency, edit the build file, then rewrite the lock and commit it:
//   ./gradlew :app:dependencies --write-locks
// Lenient mode (Gradle's default) is kept on purpose: a configuration that Android Gradle Plugin creates and that
// the command above does not resolve is simply left unlocked instead of failing the build.
allprojects {
    dependencyLocking {
        lockAllConfigurations()
    }
}
