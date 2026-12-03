# Android-only native app in Kotlin with Jetpack Compose

The app targets Android only, because the owner and the audience are on Android and iOS is out of scope. We build it natively in Kotlin with Jetpack Compose rather than with a cross-platform framework: with a single platform, cross-platform buys nothing, and native gives first-class access to the things the product leans on: FCM push, exact alarms for T-minus reminders, Play Billing for the "Remove ads" purchase, a countdown widget, and picture-in-picture.

## Considered Options

- **React Native (Expo) or Flutter.** Recommended earlier, while iOS and Android were both assumed. Dropped once the platform became Android only.

## Consequences

- An iOS version later is a separate decision and effectively a second codebase.
- The owner does not know Android development, so the project must stay conventional and well tested, and builds reach the owner's phone as installable APKs built by CI.
