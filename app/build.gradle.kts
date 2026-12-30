import org.gradle.api.tasks.testing.logging.TestExceptionFormat

// AdMob (#21): the ids live here, in one place. Debug builds use Google's published sample ids, so nothing counts as an impression or a click;
// release builds use ours. The ids are not secrets (they ship inside the APK). Sample ids: https://developers.google.com/admob/android/test-ads
// and https://developers.google.com/admob/android/quick-start (read 2026-12-26).
val admobSampleAppId = "ca-app-pub-3940256099942544~3347511713"
val admobSampleNativeUnitId = "ca-app-pub-3940256099942544/2247696110"
val admobAppId = "ca-app-pub-1473384609663010~7193618670"
val admobNativeUnitId = "ca-app-pub-1473384609663010/9165175893"

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    // PLACEHOLDER: becomes permanent once the app is published on Google Play. Owner to confirm.
    namespace = "app.rocketjunkie"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.rocketjunkie"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        // The commit this build was made from, so a crash report or a usage event can be tied to a build and "fixed
        // in the next build" means something (#96). CI passes it with -Procketjunkie.buildId=$GITHUB_SHA; a local
        // build has none and says "local". Letters, digits, dot, dash and underscore only, the first 12 of them,
        // because it is written into the build as a string. `versionName` stays the user-facing version.
        val buildId = providers.gradleProperty("rocketjunkie.buildId").getOrElse("")
            .filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "._-" }
            .take(12)
            .ifEmpty { "local" }
        buildConfigField("String", "BUILD_ID", "\"$buildId\"")

        // The day CI made this build, shown with the commit in the app. Only yyyy-mm-dd gets in; empty locally.
        val buildDate = providers.gradleProperty("rocketjunkie.buildDate").getOrElse("")
            .takeIf { it.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) }.orEmpty()
        buildConfigField("String", "BUILD_DATE", "\"$buildDate\"")

        // Where the app reads Launches from: the owner's deployed Worker, set in gradle.properties.
        // Override with -Procketjunkie.apiBaseUrl=https://... (or in ~/.gradle/gradle.properties),
        // for example to point a build at a fixture server. Without any, ".invalid" never resolves.
        val apiBaseUrl = providers.gradleProperty("rocketjunkie.apiBaseUrl").getOrElse("https://api.rocketjunkie.invalid")
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")

        // The published privacy policy that Settings links to. Empty until there is one (#26): the row then says so.
        val privacyPolicyUrl = providers.gradleProperty("rocketjunkie.privacyPolicyUrl").getOrElse("")
        buildConfigField("String", "PRIVACY_POLICY_URL", "\"$privacyPolicyUrl\"")

        // Put on every push topic, like the backend's PUSH_TOPIC_PREFIX, so a test build only hears a test deploy.
        val pushTopicPrefix = providers.gradleProperty("rocketjunkie.pushTopicPrefix").getOrElse("")
        buildConfigField("String", "PUSH_TOPIC_PREFIX", "\"$pushTopicPrefix\"")

        // Where opt-in crash reports go (docs/error-reporting.md). A DSN is not committed: set
        // rocketjunkie.sentryDsn in ~/.gradle/gradle.properties or with -P. Without one the build has no
        // crash reporting at all, and the app does not show the control for it.
        val sentryDsn = providers.gradleProperty("rocketjunkie.sentryDsn").getOrElse("")
        buildConfigField("String", "SENTRY_DSN", "\"$sentryDsn\"")

        // Where opt-in usage events go: the owner's Umami address (https, without /api/send) and the id of its
        // site (docs/error-reporting.md). Neither is committed; without both there are no usage events.
        val umamiUrl = providers.gradleProperty("rocketjunkie.umamiUrl").getOrElse("")
        buildConfigField("String", "UMAMI_URL", "\"$umamiUrl\"")
        val umamiWebsiteId = providers.gradleProperty("rocketjunkie.umamiWebsiteId").getOrElse("")
        buildConfigField("String", "UMAMI_WEBSITE_ID", "\"$umamiWebsiteId\"")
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
            manifestPlaceholders["admobAppId"] = admobSampleAppId
            buildConfigField("String", "ADMOB_NATIVE_UNIT_ID", "\"$admobSampleNativeUnitId\"")
            // To try the consent form's EEA and US-state cases on a test phone (debug builds only): -Procketjunkie.umpDebugGeography=eea|us-state
            // and the phone's id from logcat, -Procketjunkie.admobTestDeviceId=... (docs/ads.md). Never set in a release build.
            val geography = providers.gradleProperty("rocketjunkie.umpDebugGeography").getOrElse("")
                .filter { it in 'a'..'z' || it == '-' }.take(12)
            buildConfigField("String", "UMP_DEBUG_GEOGRAPHY", "\"$geography\"")
            val testDevice = providers.gradleProperty("rocketjunkie.admobTestDeviceId").getOrElse("")
                .filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' }.take(64)
            buildConfigField("String", "ADMOB_TEST_DEVICE_ID", "\"$testDevice\"")
            // A debug build and the test phone send usage to their own Umami site, never the live one (#88). With no debug id a
            // debug build sends none, which is safe. The live id above is not read here.
            val umamiDebugWebsiteId = providers.gradleProperty("rocketjunkie.umamiWebsiteIdDebug").getOrElse("")
            buildConfigField("String", "UMAMI_WEBSITE_ID", "\"$umamiDebugWebsiteId\"")
            // Ads work, so a debug build shows none: no consent form, no SDK, no empty slot. To try ads in a debug build, pass
            // -Procketjunkie.adsInDebug=true (docs/ads.md). A release build always has them.
            val adsInDebug = providers.gradleProperty("rocketjunkie.adsInDebug").getOrElse("false").toBoolean()
            buildConfigField("boolean", "ADS_ENABLED", "$adsInDebug")
        }
        release {
            buildConfigField("boolean", "ADS_ENABLED", "true")
            manifestPlaceholders["admobAppId"] = admobAppId
            buildConfigField("String", "ADMOB_NATIVE_UNIT_ID", "\"$admobNativeUnitId\"")
            buildConfigField("String", "UMP_DEBUG_GEOGRAPHY", "\"\"")
            buildConfigField("String", "ADMOB_TEST_DEVICE_ID", "\"\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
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
val robolectricAndroidAll: Configuration = configurations.create("robolectricAndroidAll")

val prepareRobolectricJars = tasks.register<Sync>("prepareRobolectricJars") {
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

    // Review screenshots (docs/screenshots.md). Only with -Pscreenshots, and then only those tests: they need
    // Robolectric's native graphics, which has no build for Linux arm64, so a plain test run leaves them out.
    // Without Roborazzi's record switch the capture calls do nothing, so a run never writes pictures by accident.
    if (providers.gradleProperty("screenshots").isPresent) {
        include("app/rocketjunkie/screenshots/**")
        systemProperty("roborazzi.test.record", "true")
        val label = providers.gradleProperty("screenshots.label").getOrElse("latest")
        systemProperty("screenshots.dir", rootProject.layout.projectDirectory.dir("screenshots/$label").asFile.absolutePath)
    } else {
        exclude("app/rocketjunkie/screenshots/**")
    }
}

// Push (issue #17, docs/push.md): the Google services plugin turns app/google-services.json, the owner's
// Firebase project, into the app's Firebase settings. Without that file the app builds and runs, and push
// stays off.
if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")

dependencies {
    // This app uses no fragments (MainActivity is a ComponentActivity), but Firebase Messaging brings in
    // play-services-base 18.0.1, which asks for androidx.fragment 1.0.0 and resolves to 1.1.0. The release lint
    // reads the resolved version and fails the build on anything below 1.3.0 (InvalidFragmentVersionForActivityResult,
    // issue #80). This only raises that transitive version: 1.8.9 needs nothing newer than what is already here.
    constraints {
        implementation("androidx.fragment:fragment:1.8.9") {
            because("play-services-base resolves Fragment 1.1.0, which the release lint rejects (issue #80)")
        }
    }
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    // Messaging only: no Analytics, so nothing is measured about the user.
    implementation("com.google.firebase:firebase-messaging")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    // Crash reports, only when the user turns them on (docs/error-reporting.md). The core artifact, not the
    // sentry-android bundle: no NDK crash handler and no session replay, which this app has no use for.
    implementation("io.sentry:sentry-android-core:8.69.0")
    // One native advanced ad in the list, behind Google's consent form (#21, docs/ads.md). The legacy Mobile Ads SDK: Google has put it in maintenance mode
    // in favour of the GMA Next-Gen SDK, which is a separate decision. It brings the User Messaging Platform SDK (consent).
    implementation("com.google.android.gms:play-services-ads:25.6.0")
    // The Supporter pack, a one-time purchase that removes the ad (#22, docs/supporter.md), through our own interface (app.rocketjunkie.supporter).
    implementation("com.android.billingclient:billing-ktx:8.3.0")
    // Pictures from NASA's image library on the Launch and Event pages (#31). The images load straight from NASA's storage, so NASA
    // sees the phone's address (docs/security.md). Coil 3.0.x is the line built for the Compose 1.7 of the BOM above.
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")
    // Standard HTTP client for the Worker read API (#216); already on the classpath via coil-network-okhttp.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.compose.ui:ui-test-junit4") // version from the Compose BOM
    // Review screenshots: renders the real screens to PNGs in the Robolectric tests (docs/screenshots.md).
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.32.2")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.32.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    robolectricAndroidAll("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
}
