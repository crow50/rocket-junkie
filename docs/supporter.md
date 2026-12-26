# Supporter pack: one purchase, no ads

[#22](https://github.com/crow50/rocket-junkie/issues/22). A **Supporter** (CONTEXT.md) is someone who has bought the one-time "Supporter pack: remove ads (supports development)" on Google Play. It is a non-consumable
in-app product, not a subscription, and it does one thing: it removes the ad of [#21](ads.md). Everyone else uses the free, ad-supported app.

## What the app does

1. **Play first, then the ad.** Every time the app comes to the foreground, `MainActivity` asks Play what this Google account owns (`SupporterController.refresh()`), and only then calls `ads.start(consent)`.
   A reinstalled Supporter therefore gets the flag back before anything of the ad starts: no consent form, no SDK, no request.
2. **The flag.** The result is the `ads_removed` boolean in the app's private `ads` preferences (`SharedPreferencesAdsRemoved`). A completed purchase of `supporter_pack` sets it. Anything else that Play *did* answer
   (nothing owned, a refunded purchase) clears it at the next check. A pending purchase does not set it.
3. **Play unreachable.** If Play cannot be reached (no Play Store, no network, no answer in 8 seconds) the flag stays as it was: a failed check never turns ads on for a Supporter and never makes a free user a Supporter.
   Without Play the ad's start waits for that 8 second timeout.
4. **Buy.** Settings has a "Support Rocket Junkie" section with a buy row and a "Restore purchase" row. The price on the buy row is the one Play reports for this account (it varies by region): it is
   not written anywhere in the app (`SupporterRowsTest` fails if an amount appears in the strings or the rows' code). Until Play has given a price the row says "Not available right now" and cannot be tapped.
   The issue says "the Launch list's menu"; the list has no menu except the gear, so the rows are in Settings.
5. **Acknowledge.** Play refunds a purchase that is not acknowledged within 3 days. A purchase is acknowledged as soon as the app sees it complete: at the purchase, and at any later check for one that
   was missed (the app closed, or Play said no). A failed acknowledgement keeps the ads removed and is tried again at the next check.
6. **Restore.** "Restore purchase" runs the same check on demand and says what happened: restored, nothing to restore on this Google account, or Play could not be reached.
7. **Buying while the ad is on screen** removes it at once (`AdsController.remove()` destroys it).
8. **No server.** Purchases are not verified on our backend, as the issue says. A rooted phone could fake the flag, which is accepted.

The code: `supporter/Supporter.kt` (our `BillingGateway` interface and the controller, no Play code), `supporter/PlayBilling.kt` (the Play Billing Library, `billing-ktx` 8.3.0, behind that interface). Tests use
`FakeBilling` (`SupporterControllerTest`), the Settings rows (`SupporterRowsTest`) and the real activity with the fake (`SupporterInTheAppTest`, and `FixtureApp` for every other activity test).

## What the app stores and what leaves the phone

- **Stored on the phone:** one boolean (`ads_removed`) in the private `ads` preferences. No purchase token, order id, account name or price is stored by the app, or sent to our Worker or to Sentry/GlitchTip.
- **The Play Billing Library** talks to the Google Play Store app on the phone, which talks to Google. The app gets back, for this Google account, the purchases of the app (product id, purchase token,
  state, acknowledged or not) and the product's formatted price. The library adds the `com.android.vending.BILLING` permission to the manifest (merged by the build).
- For the Play data-safety form and the privacy policy ([#26](https://github.com/crow50/rocket-junkie/issues/26)): the app does not collect purchase data itself. **Read Google's own data disclosure for the Play Billing
  Library when filling the form**; it has not been checked here (the one for the ad SDK is in [ads.md](ads.md#what-the-sdks-collect-input-to-the-play-data-safety-declaration-26)). A Supporter's phone sends none of the ad data, because the SDK never starts.

## Play Console: what the owner sets up

Nothing here can be done from CI, and a purchase cannot be tried from a debug build (Play Billing works only in a build installed from Play, signed with the app's real key).

| Setting | Value |
| --- | --- |
| Product type | In-app product, one-time, non-consumable (not a subscription) |
| **Product id** | `supporter_pack` (must be exactly this, `SUPPORTER_PRODUCT_ID`) |
| Name | Supporter pack: remove ads |
| Description | Remove the ad for good with a one-time purchase. It supports development of Rocket Junkie. |
| Price | The owner's choice (the issue says about $1.99); the app shows whatever Play reports |

Play treats a purchase described as a donation as a purchase all the same, so the listing text must say what it buys: removing the ad.

Steps: create the developer account ([#25](https://github.com/crow50/rocket-junkie/issues/25)), the app and the product above, add licence testers, upload a build to an internal testing track and install it from there, then
run the checks below with the tester accounts. The app has no release signing yet (only the debug key), so this needs Play App Signing or an upload key; the key is the owner's.

### Checks with a licence tester

1. Open Settings: the buy row shows the price Play reports. Tap it, complete the test purchase: "Thank you...", the ad is gone from the list, and the Settings row now says "Supporter".
2. Close and reopen the app: still no ad, and no consent form (clear the app's data first to be sure; the flag returns without any tap).
3. Uninstall, reinstall from Play: no ad and no consent form with no action, or "Restore purchase" says "Restored".
4. Refund the test order in Play Console (or let the 3 days pass unacknowledged): after the next time the app comes to the foreground the ad is back.
5. Turn on airplane mode as a Supporter and open the app: still no ad.
6. A test card that is slow to complete (Play's "slow test card"): the app says the payment is processing and shows the ad until Play says complete.
