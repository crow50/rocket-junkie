# Ads: one native advanced ad in the list, behind Google's consent form

[#21](https://github.com/crow50/rocket-junkie/issues/21). The app shows one AdMob native advanced ad, in the Launch list only. No banners, no interstitial or rewarded ads, and
nothing on the Launch page, the Event page or the Watch screen (YouTube's rules on ads near its player and data are unclear, and
[#9](https://github.com/crow50/rocket-junkie/issues/9)'s Streams stay off the list for the same reason). The Supporter pack ([#22](https://github.com/crow50/rocket-junkie/issues/22))
removes the ad for good.

## What the app does

1. On start, `MainActivity` hands the process's `AdsController` Google's consent flow (the User Messaging Platform SDK, `UmpConsent`).
2. **Consent first.** The controller asks Google whether this person needs a consent form (the EEA, and the US states that require one), shows it if so, and asks for an ad only if the answer
   is that ads may be requested. A failed update (offline) falls back to the choice made before, and none made means no ads.
3. Only then does the app start the Mobile Ads SDK (`MobileAds.initialize`) and load one native advanced ad. The SDK's own start-up provider is removed in the manifest, so nothing of it runs before this.
4. **Hidden when the flag is set.** When `adsRemoved` is set (`SharedPreferencesAdsRemoved`, which #22 writes: [supporter.md](supporter.md)) the controller does nothing at all: no consent form, no SDK start, no request.
5. The list draws the ad after the third row of Next up (the spotlight is the first), as a card marked "Ad" with the advertiser and a call to action, drawn by Google's `NativeAdView` so the AdChoices icon and the
   attribution come with it. It is never above the spotlight or Next up and never inside the Date TBD group. With fewer than three rows in Next up there is no ad, rather than one under the spotlight. **The placement is the
   owner's to confirm**: it is the one place, `AdPlacement.AFTER_ROW`.
6. **Your privacy choices** (#170). Settings has this row for everyone who sees ads, one tap from Settings (California's rules accept this wording as the link people look for to opt out of the sharing of personal information for personalised ads). Where Google's consent flow says a form is required (the EEA, and the US states that require one), it opens Google's privacy options form, as the UMP rules require. Everywhere else the form cannot be opened, so it opens Android's own ad settings (the Google settings action `com.google.android.gms.settings.ADS_PRIVACY`), where a person can reset or delete the advertising ID or turn off ad personalisation; if the phone has no such page, a short sheet says where to find those settings. The row's second line says which of the two it will open. A Supporter has no row: no ad SDK runs for them (#22). `PrivacyChoices.kt` decides which, and `AdsConfigTest` covers the three cases (form required, not required, ads removed). **Not yet checked on a real phone:** that the Google settings action opens on the test phone (the sheet is the fallback).

## No ad in a debug build (27 Dec)

Ads work, so a **debug build shows none**: the controller does nothing (no consent form, no SDK start, no request), the list has no ad slot and no gap,
and Settings has no "Your privacy choices" row (it is about ads). The switch is `BuildConfig.ADS_ENABLED`, set in `app/build.gradle.kts`: `true` in the **release**
build type, always; in the **debug** build type it is `false` unless Gradle is given `-Procketjunkie.adsInDebug=true`, which is how to try the ad or the
consent form on a test phone (see "Testing the consent form on the test phone" below, which also needs it). Nothing else about the release path changed: the ids, the consent flow, the placement
and the Supporter pack are as above.

## Ids: one place

`app/build.gradle.kts` holds them at the top: the app id goes into the manifest as the `admobAppId` placeholder and the ad unit id into `BuildConfig.ADMOB_NATIVE_UNIT_ID`.

| Build | App id | Native ad unit |
| --- | --- | --- |
| debug | `ca-app-pub-3940256099942544~3347511713` (Google's sample) | `ca-app-pub-3940256099942544/2247696110` (Google's sample native unit) |
| release | `ca-app-pub-1473384609663010~7193618670` | `ca-app-pub-1473384609663010/9165175893` (**confirm in AdMob that it was created as a native advanced unit**) |

A debug build never uses the real unit, so nothing it shows counts as an impression or a click. Never tap a live ad of our own: it can get the AdMob account suspended. The sample ids are from Google's
[test ads](https://developers.google.com/admob/android/test-ads) and [quick start](https://developers.google.com/admob/android/quick-start) pages (read 2026-12-26). `AdsConfigTest` fails if a debug build carries
a real id or the release block loses one.

## Testing the consent form on the test phone

The real unit can be tried safely, and the form's EEA and US-state cases forced, on a registered test device. In a debug build:

1. Build with `-Procketjunkie.adsInDebug=true` (a debug build shows no ad otherwise), then install and open the app once with ads on. In `adb logcat -s Ads`, the first request prints "Use RequestConfiguration.Builder().setTestDeviceIds(Arrays.asList("<id>"))": that is the phone's id.
2. Build with `-Procketjunkie.admobTestDeviceId=<id>` to register it, and add `-Procketjunkie.umpDebugGeography=eea` or `us-state` (or `other`) to make the form behave as in that place. Both settings go in `~/.gradle/gradle.properties`
   or on the command line, and neither is committed. A release build ignores both and never reads them.
3. `eea`: the form appears on first start (consent, manage options, do not consent), and Your privacy choices in Settings opens it again. `us-state`: the US states' opt-out form appears, and the row opens it again. `other`: no form, and the row opens Android's ad settings. Clear the app's data to see a form again.

## What the SDKs collect (input to the Play data-safety declaration, [#26](https://github.com/crow50/rocket-junkie/issues/26))

From Google's [Play data disclosure for the Google Mobile Ads SDK](https://developers.google.com/admob/android/privacy/play-data-disclosure) (version 25.6.0, page updated 2026-12-21, read 2026-12-26), which says the
developer alone decides how to answer the form. The SDK collects and shares these **automatically**, for advertising, analytics and fraud prevention, encrypted in transit (TLS):

| Data | What Google says |
| --- | --- |
| IP address | The device's IP address, which may be used to estimate its general location |
| User product interactions | App launch, taps and video views |
| Diagnostic information | Crash logs, app launch time, hang rate and energy usage |
| Device and account identifiers | The Android advertising ID, the app set ID and, if applicable, other identifiers of signed-in accounts on the device |

Notes for the declaration:
- The advertising ID is optional for the SDK and the user can reset or delete it in Android's settings; the app can stop collecting it by removing the `com.google.android.gms.permission.AD_ID` permission in the manifest, which this app does not do.
- Optional features (advanced reporting, tests of new features) can need more disclosure. None is turned on.
- The consent SDK (UMP) stores the user's choice on the phone and talks to Google to learn which rules apply.
- This is in addition to what the app already lists: the Worker (Cloudflare request logs), the opt-in crash reports and usage counts, the opt-in weather at the user's own location, and NASA's storage for pictures ([security.md](security.md)).
- A Supporter who has bought the pack never starts the SDK, so none of the above happens for them (#22).
- **The app does not claim to be non-tracking** (ADR-0002); `AdsConfigTest` fails if the app's strings or README say so.

## Not done here

- The Play listing and app-ads.txt on the developer website (#27): after the listing exists, link the app in AdMob and publish `app-ads.txt` as AdMob then requires. Check AdMob's current steps.
- Not seen on a phone: a release build's real ad, the consent form for each region, and removing the SDK's start-up provider are checked only by tests of the manifest and the controller, not on a device.
- The legacy Mobile Ads SDK (`play-services-ads`) is in maintenance mode, and Google asks new work to use the GMA Next-Gen SDK. That is a separate decision for the owner.
