import org.gradle.api.tasks.testing.logging.TestExceptionFormat

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    // PLACEHOLDER: becomes permanent once the app is published on Google Play. Owner to confirm.
    namespace = "app.rocketjunkie"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.rocketjunkie"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        // Where the app reads Launches from: the owner's deployed Worker, set in gradle.properties.
        // Override with -Procketjunkie.apiBaseUrl=https://... (or in ~/.gradle/gradle.properties),
        // for example to point a build at a fixture server. Without any, ".invalid" never resolves.
        val apiBaseUrl = providers.gradleProperty("rocketjunkie.apiBaseUrl").getOrElse("https://api.rocketjunkie.invalid")
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
    }

    signingConfigs {
        // Fixed, non-secret debug key committed to the repo so every CI build carries the same
        // signing certificate and installs over the previous one. DEBUG ONLY: never reuse this
        // key for release signing.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    testOptions {
        // Lets Robolectric unit tests see the merged manifest and resources.
        unitTests.isIncludeAndroidResources = true
    }
}

// Robolectric normally downloads its Android jar at test time with its own fetcher, which has no
// retries and fails the whole test run if Maven Central hiccups. Instead Gradle resolves the jar
// (cached, retried) and Robolectric runs offline against it.
// Keep this version in step with Robolectric: 4.14.1 uses this jar for Android 15 (API 35).
val robolectricAndroidAll: Configuration by configurations.creating

val prepareRobolectricJars by tasks.registering(Sync::class) {
    from(robolectricAndroidAll)
    into(layout.buildDirectory.dir("robolectric-deps"))
}

tasks.withType<Test>().configureEach {
    dependsOn(prepareRobolectricJars)
    systemProperty("robolectric.offline", "true")
    systemProperty(
        "robolectric.dependency.dir",
        layout.buildDirectory.dir("robolectric-deps").get().asFile.absolutePath,
    )
    testLogging { exceptionFormat = TestExceptionFormat.FULL }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.compose.ui:ui-test-junit4") // version from the Compose BOM
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    robolectricAndroidAll("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
}

// PROTOTYPE (issue #53), throwaway: put the mock-up screenshots where CI already uploads from.
tasks.withType<Test>().configureEach {
    doLast {
        val screens = layout.buildDirectory.dir("prototype-screens").get().asFile
        if (screens.isDirectory) screens.copyRecursively(layout.buildDirectory.dir("reports/tests/$name/prototype-screens").get().asFile, overwrite = true)
    }
}
