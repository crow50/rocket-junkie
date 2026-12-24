# Rocket Junkie

An Android app that puts everything needed to watch a rocket launch or other space event in one place: live stream, status, reference links, imagery. See [`CONTEXT.md`](CONTEXT.md) for the domain language and [`docs/adr/`](docs/adr/) for decisions. Who the app is for and how it is paid for: [`docs/audiences.md`](docs/audiences.md).

The app is native Kotlin with Jetpack Compose (see [ADR-0001](docs/adr/0001-android-only-native-kotlin.md)). It opens on the Launch list: upcoming Launches read from the backend's [read API](docs/api.md), with live countdowns and how fresh the data is, kept on the phone for offline use. Tapping a Launch opens its page: timing, pad, rocket, mission, Streams, Reference links, the scrub chain, and a "Why am I seeing this?" sheet for where each of those came from. A page opened before can be reopened offline. Once you set your location (from the phone's approximate location, or typed as latitude and longitude), Launches show an estimate of their Visibility from there; your location stays on the phone. After a Launch you followed has flown, the list asks whether you saw it; your answers stay on the phone and gently tune those estimates for where you watch, within 30% of the starting distances, with a reset in the explanation.

## Install on your phone

Every push to GitHub builds an installable debug APK. You do not need Android Studio or a computer to try it.

1. **Find the latest successful build.** On your phone, open the repository on GitHub, tap **Actions**, then the **Android** workflow. Pick the newest run with a green check mark. (Builds start on a pull request that changes the app, or by hand: **Run workflow**, pick a branch. A branch with no pull request is not built on its own. See [`docs/ci.md`](docs/ci.md).) (A red cross means the build or tests failed, so there is no APK worth installing.)
2. **Download the artifact.** Scroll to **Artifacts** at the bottom of the run page and tap **rocket-junkie-debug-apk**. You must be logged in to GitHub, or the download will fail. It downloads as a **zip file**, not an APK.
3. **Unzip it on the phone.** Open the **Files** app (or **Files by Google**), go to **Downloads**, tap the zip, and choose **Extract**. Inside is `app-debug.apk`.
4. **Allow installs from that app.** Tap `app-debug.apk`. Android will say it blocks installs from this source. Tap **Settings** and switch on **Allow from this source** for the app you opened the file with (your browser or file manager), then go back. You only do this once per app. If you also see a Play Protect warning, choose **Install anyway**.
5. **Install and open.** Tap **Install**, then **Open**. You should see a screen titled "Rocket Junkie".

### Installing a newer build over an older one

Repeat steps 1 to 3 with the newer run, then tap the new `app-debug.apk` and choose **Update** (or **Install**). You do **not** need to uninstall first, and your app data is kept. This works because every build is signed with the same committed debug key (`app/debug.keystore`). If Android says **App not installed**, the older copy was signed with a different key (for example one built on another computer): uninstall it, then install again.

## Development

- JDK 17, Android SDK platform 36. The Gradle wrapper pins Gradle; Android Gradle Plugin, Kotlin and Compose versions are pinned in `build.gradle.kts` and `app/build.gradle.kts`.
- Run unit tests (Robolectric, no emulator needed): `./gradlew testDebugUnitTest`
- Build the debug APK: `./gradlew assembleDebug` (output: `app/build/outputs/apk/debug/app-debug.apk`)
- Checks that need a real phone (notifications, alarms, looks) are run with `scripts/device/phone`: see [docs/device-testing.md](docs/device-testing.md).
- Crash reports and anonymous usage events are opt-in, and only in a build that has the addresses to send them to, which are not in the repository: see [docs/error-reporting.md](docs/error-reporting.md).
- The app reads from the deployed Worker named by `rocketjunkie.apiBaseUrl` in `gradle.properties` (`https://rocketjunkie.earthtoorbit.space`; the old `workers.dev` address still answers, see [docs/cloudflare.md](docs/cloudflare.md)). Point a build somewhere else with `-Procketjunkie.apiBaseUrl=https://<your-worker>.workers.dev` (or set it in `~/.gradle/gradle.properties`).

### Debug signing key

`app/debug.keystore` is committed on purpose. Debug keystores are not secret, and sharing one is what lets CI builds install over each other. It is for debug builds only and must never be used to sign a release. Release signing is handled separately.
