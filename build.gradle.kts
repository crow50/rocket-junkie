// Plugin versions are pinned in one place. Nothing here floats ("latest", "+", ranges).
// Bump deliberately, and keep AGP / Gradle / Kotlin compatible with each other.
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
