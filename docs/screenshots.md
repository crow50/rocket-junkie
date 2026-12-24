# Review screenshots

`Screenshots` is a GitHub Actions workflow that draws the app's main screens to PNGs from the same fixtures and fixed
clock the unit tests use, so a person, or a Gemini review (see the workspace CLAUDE.md), can look at them in one go
and compare before with after. This is the repeatable set. For how the app looks on the real phone, use
`scripts/device/phone shot` (docs/device-testing.md).

## Why a CI job, and why Roborazzi

Drawing a screen to pixels in a JVM test needs Robolectric's *native* graphics. It has no build for Linux arm64, so it
cannot run on blue (`~/Android/gradle-home/init.d/arm64-robolectric.gradle` forces the legacy mode there). Run with `-Pscreenshots` on blue and it stops with "The Robolectric native runtime is not supported on Linux (aarch64)", rather than writing blank pictures. GitHub's
x86 runners can. [Roborazzi](https://github.com/takahirom/roborazzi) is the library that writes the PNGs from a
Compose test; it sits on the Robolectric and Compose test setup the app already has. The alternative, `adb screencap`
on the test phone, is real hardware but not repeatable: the status bar clock, battery and notifications change, the
list comes from the live backend unless a fake is running, the phone is shared (the lock) and it is one screen size.

## Take them

The workflow also runs by itself on a pull request that changes it or the screenshot test, and on no other.

```bash
gh workflow run screenshots.yml --ref <branch>                      # about ten minutes
gh run list --workflow screenshots.yml --branch <branch> --limit 1  # wait for it to finish
gh run download <run id> -n screenshots -D screenshots/latest       # from the repository root
```

`screenshots/` is git-ignored. Use another folder name to keep a set (`-D screenshots/before`).

## What comes out

```
screenshots/latest/
  phone/        light, 390x844 dp at 2x (780x1688 px)
  phone-dark/   the same, with the phone set to dark
  phone-tall/   the whole launch list at once (390x3000 dp)
    NN-<id>.png
    manifest.json     what each file is, and the clock
```

Hand a folder to a reviewer in one call, for example
`gemini -p "Review these screens" @screenshots/latest/phone/` from the repository root.

## What is pinned

The test is `app/src/test/java/app/rocketjunkie/screenshots/ScreenshotsTest.kt`. It starts the real `MainActivity` with
`FixtureApp` (the fixtures, no network) and the clock `2026-12-14 12:00 UTC`, so the list, the ages and the countdowns are
the same every run. The screen size and night mode are Robolectric qualifiers. Roborazzi writes only when told to:
`-Pscreenshots` (which `build.gradle.kts` turns into its record switch, and into running only these tests). A plain
`testDebugUnitTest`, here or on blue, leaves them out.

Add a screen by adding a step to `everyShot()`.
