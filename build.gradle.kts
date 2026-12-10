// Plugin versions are pinned in one place. Nothing here floats ("latest", "+", ranges).
// Bump deliberately, and keep AGP / Gradle / Kotlin compatible with each other.
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    // The Compose compiler plugin is versioned in lockstep with Kotlin.
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}
