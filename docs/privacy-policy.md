# Privacy policy: Rocket Junkie

> **DRAFT for EJ's review. Not yet published.**
> Written from the code and docs in this repository, and spot-checked against the code. Where something could not be
> confirmed, it is marked as a question. Remove this box before publishing.

**Effective date:** [DATE - EJ to fill in]

**Contact:** [CONTACT EMAIL ADDRESS - EJ to fill in]

## At a glance

| Topic | Off or on by default | Where the data goes | Leaves the phone? |
|---|---|---|---|
| Using the app (the Launch list, Launch pages, Events) | Always on | Our server (a Cloudflare Worker), which gets requests from the phone | Yes, as normal web requests |
| Crash reports and usage events ("Crash reports and usage") | **Off**, until you turn it on | Our own error and usage servers, not a company | Yes, only when on |
| Weather where you are | **Off**, until you turn it on | The US National Weather Service or MET Norway | Yes, only when on: your location rounded to about 11 km |
| Your location (Home) | Not set until you set it | Stays on the phone | No |
| Push notifications (Firebase Cloud Messaging) | On, for the app's own updates | Google, to deliver the message to your phone | Yes, to Google (see section 7) |
| Ads (Google AdMob) | On, unless you buy the Supporter pack or refuse consent where asked | Google and its ad partners | Yes, to Google and its partners |
| Supporter pack (Google Play) | Not bought | Google Play | Yes, to Google Play |

The app has no accounts and no sign-in. It does send some data, described below.

## 1. Who we are and what the app is

Rocket Junkie is an Android app. It shows upcoming rocket launches and other space events in one place: when they are,
where they launch from, how to watch them, and reference links. It can estimate whether a launch might be seen from
where you are. It can remind you before a launch you follow.

The app is made by [DEVELOPER NAME - EJ to confirm]. The app's package name is app.rocketjunkie.

> **Question for EJ:** Which name and address should the policy give as the developer, and does Google Play need a
> different contact or a postal address for this app?

## 2. Accounts

The app has no account and no sign-in. You do not give us a name, an email address or a password. Google Play asks
you to be signed in to your Google account to buy the Supporter pack, and Google handles that (see section 9).

## 3. What our server (Cloudflare Worker) sees

The app reads Launch and Event data from our server. Our server runs on Cloudflare Workers, at the address
rocketjunkie.earthtoorbit.space (and an older address on workers.dev that older app versions use).

**What Cloudflare sees.** Every request the app makes reaches Cloudflare. Cloudflare sees your IP address, the address
asked for, the request method, and the app's User-Agent. The app sets the User-Agent to "RocketJunkie" and the app
version. The app does not send any other identifier with these requests.

**What our code logs.** Our code writes one short log line per request. It holds the method, the route (such as
/launches), the response status and, for some routes, a count of database work. It never holds your IP address, the
User-Agent, the full path, any query string or any body. A failed request logs only the name of the error, not its
message.

**What our code stores.** Our server does not store anything about you. Its database holds Launch, Event, Pad, Stream,
Reference and weather data, plus records of where that data came from. It holds no accounts, no push tokens, no
locations of users and no device identifiers.

**Cloudflare's own request logs.** Cloudflare's own request logging (Workers Logs, invocation logs) is switched on for
the Worker. Those records are kept by Cloudflare, not by us, and they include the request URL and request details, which
can include your IP address.

> **Question for EJ:** Cloudflare's invocation logs are switched on in the Worker's settings (backend/wrangler.jsonc).
> Do you want them on at release, and for how long will Cloudflare keep them? The policy cannot give a retention period
> until you know.

**Rate limiting.** The Worker limits each IP address to 60 requests a minute. It uses your IP address only as the key
for that counter, and our code does not store or log it. Cloudflare keeps the counter.

> **Question for EJ:** How long does Cloudflare keep these rate-limit counters, and does the policy need to say so?

**Metrics.** The Worker counts what it does (calls to the Launch data source, push messages and errors) in Cloudflare's
Analytics Engine. These counts hold no information about any client, and Cloudflare keeps them for three months on the
free plan.

**Other services the Worker calls.** The Worker fetches public data for our use, not for you. It asks The Space Devs
(Launch Library 2) for Launch data, the National Weather Service and MET Norway for forecasts at launch pads, NASA's
image library for pictures, and YouTube for the feeds of the channels on its list. None of these calls carries information
about you.

## 4. Crash reports and usage events (opt-in: "Crash reports and usage")

You can turn this on or off in Settings, under "Crash reports and usage". The switch says: "Off unless you turn it on."
It is **off** when the app is installed. It stays off until you choose to turn it on. Nothing is sent before that.

Turning it off stops sending at once. Events not yet sent are dropped, not sent later.

Not every build of the app has this switch. A build only has it when it has our reporting addresses.

> **Question for EJ:** Will the version of the app published on Google Play include the crash and usage addresses? If
> not, the switch will not appear there and this section needs to change.

**Crash reports go to our own error server.** This is a GlitchTip server (a tool that works like Sentry), run by the
developer. It is not run by a third-party company. The server is reached through a Cloudflare Tunnel.

> **Question for EJ:** The ops notes say this server runs on a computer at your home. This draft says only "run by the
> developer" so as not to publish that. Do you want the policy to name a country, or to say more?

A crash report holds:

- the kind of error (its class name) and the code path it passed through (function, file and line number);
- the app's version and the commit it was built from;
- your phone's make and model, and its Android version;
- the environment the build was made for.

A crash report does not hold:

- the error's message text (the text can echo data the app was given, including a place you set as Home);
- your exact location, or your Home;
- the Launches or Events you follow;
- any ID for you or your phone (no install ID, device ID, serial number or device name);
- breadcrumbs (a trail of recent actions), request URLs, headers, cookies, bodies, screenshots or performance traces.

Our error server keeps a masked part of the sender's IP address. It keeps the network part (the prefix) and hides the
rest. That is not your full address, but it can still point to the network you are on.

**Usage events go to our own usage counter.** This is Umami, also run by the developer, on the same kind of server
and reached through the same Cloudflare Tunnel. Usage events are counted by name, and each carries the app version,
build type, Android version and SDK level, the phone's make and model, its language and its screen size. These
details are the same for every phone of one model, version and language, so they do not identify you.

A usage event shows which screen you were on (for example, the Launch list). It can also show that something happened,
such as:

- you turned crash reports and usage on, or the app started a session;
- a reminder went off, and how late it was (on time, 1 to 5 minutes late, 5 to 30 minutes late, or over 30 minutes);
- you followed, unfollowed or were auto-followed to a Launch or Event (with no name of the Launch or Event);
- you set or cleared Home, and whether you typed it or used your phone's location (with how long the wait was);
- your answer to "Did you see it?", or whether you opened the explanation sheets;
- you changed the theme, tapped an alert, or started a Stream in the app or outside it;
- whether you allowed notifications or exact alarms;
- a push message about a Launch arrived;
- the list showed no connection, an error or old data.

A usage event never holds the Launch, Event or Stream that it is about, your location or Home, what you follow, any
ID for you or your phone, or the text of an error.

Umami reads the operating system and the kind of device from the User-Agent, and works out a country from the
connection. It keeps no IP address. It may also keep a region and a city if it can work them out.

> **Question for EJ:** Umami may keep a region and a city as well as a country. Is that right, and should the policy
> say so?

> **Question for EJ:** How long do GlitchTip and Umami keep crash reports and usage events, and when do they delete
> them? Neither has a retention period written down yet.

> **Question for EJ:** If a crash happens while the phone is away from home, the crash SDK is meant to keep the report
> and send it later. This has not been tested. Does the policy need to say that reports may be kept on the phone until
> the phone can send them, and for how long?

## 5. Weather where you are (opt-in)

This setting is in Settings, under "Weather where you are". It is **off** until you turn it on. When you turn it on, the
app shows a dialog that says what it sends, before anything is sent. You can turn it off at any time. Turning it off
deletes the forecast kept on your phone.

When it is on, your phone asks a weather service for the cloud cover forecast where you have set Home. The request is
made by the app on your phone. Our server is not involved.

- **What is sent:** your Home, rounded to one decimal place (about 11 km). Nothing else about you is sent by the app.
- **Who gets it:** the National Weather Service (api.weather.gov) or MET Norway (api.met.no). The app uses the National
  Weather Service for places inside a box that covers most of North America (latitude 17 to 72, longitude -180 to -64),
  and MET Norway for other places, or where the Service has no forecast. The app sends the request to MET Norway if the
  National Weather Service does not answer for the place.
- **What they can see:** like any website, they see your phone's IP address, the time, and the User-Agent. The User-Agent
  is "RocketJunkie" with the app version and the project's address. It names the app, not your phone or you.
- **What is kept on your phone:** the forecast for that rounded place, until it expires (between 15 minutes and 6 hours).

> **Question for EJ:** The setting's text says the National Weather Service covers "a place in the US". The code sends
> any point inside the box described above to the Service first, including places in Canada, Mexico or the Caribbean
> that fall inside it (app/src/main/java/app/rocketjunkie/weather/SkyClients.kt, line 163). Should the box be narrowed to
> the US, or should the policy and the setting's text say that other places in the box may also be sent to the Service?

## 6. Your location and Home

**Home** is the place you set as your own, so the app can estimate whether a Launch can be seen from there. You can set it in two ways:

- from your phone's approximate location (the app asks for the coarse location permission, ACCESS_COARSE_LOCATION, and
  only when you tap to set it);
- by typing a latitude and longitude.

Home is stored on your phone only. It is not sent to our server, and it is not sent to the weather services unless you
turn on "Weather where you are" (section 5), and then only rounded to about 11 km.

The visibility estimate is worked out on your phone, from Home, the position of each launch pad and the position of the
sun. Our server supplies the pad positions. It does not receive your Home.

The app asks only for the coarse location permission. It does not ask for the fine location permission.

> **Question for EJ:** The phone's location comes from Android's fused location service, which runs in Google Play
> services on the phone. Should the policy say that Google's location service supplies your phone's position when you
> set Home from your phone's location?

## 7. Push notifications (Firebase Cloud Messaging)

The app uses Firebase Cloud Messaging (FCM), a Google service, to receive updates from our server. Our server sends a
message when a Launch or Event changes (for example, its time, its status, or whether a stream went live).
The app joins two topics: "all" and "events". Those topics are the same for every phone. The app decides on your phone
whether to show an alert, using the Launches you follow.

**What Google holds.** To deliver a message to your phone, Google gives your app install an installation ID and a
registration token. Google holds these. The app does not send them to our server, and our server does not store them.
Our server knows only the topic names it sends to, not which phone is on which topic.

The app turns off Firebase Analytics collection in its settings.

> **Question for EJ:** The app's build file includes Google measurement libraries (play-services-measurement-base 20.1.2
> and firebase-measurement-connector 19.0.0 in app/gradle.lockfile), which come in with the ads SDK. The push document says
> analytics is not added. Is it right that no analytics data is collected from the app by Google, or does the policy
> need to say that Google's measurement libraries are present on the phone?

## 8. Ads, and Google's consent form

The app shows one ad from Google AdMob, in the Launch list only. It is a native ad, drawn to look like a row of the list
and marked "Ad". It is not shown on a Launch page, an Event page or the Watch screen.

**Consent comes first.** Before the app asks for any ad, it runs Google's User Messaging Platform (UMP) consent flow.
Google's flow asks whether a consent form is needed where you are (this applies in the European Economic Area and in
some US states). If it is needed, the form is shown. The app asks for ads only if Google says ads may be requested.

If the update fails (for example, you are offline), the app uses the choice you made before. If you have made no choice,
the app shows no ad.

**What Google and its partners may collect.** The AdMob SDK collects and shares some data automatically, for advertising,
analytics and fraud prevention. According to Google, this includes:

- your IP address, which may be used to estimate your general location;
- how you use the app (app launches, taps and video views);
- diagnostic information (crash logs, launch time, hang rate and energy use);
- device and account identifiers, including the Android advertising ID and the app set ID.

You can reset or delete the advertising ID in Android's settings. The app does not remove the advertising ID permission.

> **Question for EJ:** Outside the European Economic Area and the US states that need a form, the consent flow does not
> show a form, and the app's ad request sets no limit on personal advertising (app/src/main/java/app/rocketjunkie/ads/AdMobSource.kt,
> line 56). So ads there may be personalised by default. Is that intended? If so, the policy must say that, and say how a
> person can opt out.

> **Question for EJ:** The app's Settings shows an "Ad privacy options" row only where Google's flow says it is required
> (in practice, the European Economic Area). Outside that, how should a person change their ad choice? Should the policy
> point to Android's settings for the advertising ID?

> **Question for EJ:** The app sets no child-directed or under-age flag on ad requests. See section 12, and confirm the
> answer there before publishing.

**Changing your choice.** Where a form is required, Settings shows "Ad privacy options" and opens Google's form again.
You can also reset the advertising ID in Android's settings.

**Removing ads.** The Supporter pack removes the ad for good (section 9). A Supporter's phone never starts the ad SDK, so
none of the data above is collected from that phone by AdMob.

**Google's own policies.** Google's privacy policy and its advertising policies apply to the ad service. We do not control
them.

## 9. The Supporter pack and Google Play Billing

The Supporter pack is a one-time purchase on Google Play that removes the ad. It is not a subscription. The app uses the
Google Play Billing Library to check, on your phone, whether this Google account has bought it.

**What the app keeps.** The app keeps one yes-or-no value on your phone: whether the ad is removed. It does not keep
your purchase token, order ID, account name or price. It does not send any purchase details to our server.

**What Google holds.** The Billing Library talks to the Google Play Store app on your phone, which talks to Google. Google
holds the purchase, as Google Play always does. The app receives the product's price and the purchases this account has
made for the app.

**If Google Play cannot be reached,** the app keeps the setting it had before. It does not switch the ad on for a Supporter,
and it does not make a free user a Supporter.

> **Question for EJ:** Google publishes its own data disclosure for the Play Billing Library. The Supporter document says
> it has not been checked. Please check it and tell me what the policy needs to add. Until then, this section describes
> only what the app itself does.

## 10. What is stored on your phone

The app keeps the following on your phone, in its own private storage. Android does not back this storage up to the
cloud (the app turns backup off), so it is removed when you uninstall the app.

| What | Why | Can you remove it? |
|---|---|---|
| Launch and Event data for offline use (the last list, Launch pages and Events) | So the app can open offline | Yes: uninstall, or clear the app's data |
| Launches and Events you follow, and reminders already set | Reminders and alerts | Unfollow, or uninstall |
| Home (latitude and longitude, at full precision) | The visibility estimate | Clear Home in the app |
| Your answers to "Did you see it?", and the distances the app tuned from them | Visibility estimate | Reset in the explanation, or uninstall |
| Weather forecast for your rounded Home (only if weather is on) | The sky cover in the estimate | Turn the setting off, which deletes it |
| Crash reports and usage choice (on or off) | To remember your choice | Turn it off, or uninstall |
| Whether the ad is removed (Supporter) | So the ad stays removed | Uninstall |
| The ad consent choice (kept by Google's consent SDK) | To remember your answer | Clear the app's data, or use Ad privacy options |
| Quiet hours, theme, list settings | Your settings | Change them in the app, or uninstall |
| Which stream alerts you have had (up to 100), and which reminders are pending | Not to repeat an alert | Uninstall |
| Pictures from NASA's library that the image loader has cached | Faster loading | Clear the app's data |

The app does not keep an ID for you, and it does not send your phone's Home, follows or answers to our server.

> **Question for EJ:** Does the crash-reporting SDK keep unsent reports on the phone? If so, does that need to be listed
> in this table, and how long are they kept?

## 11. How long we keep things

- **Phone:** kept until you remove it, or uninstall the app (section 10).
- **Our server's database:** keeps no information about you. It holds only Launch, Event and forecast data. (Cloudflare's logs and counters are covered above.)
- **Cloudflare request logs:** kept by Cloudflare. See the question in section 3.
- **Metrics:** Cloudflare keeps the counts for three months (free plan). They hold no information about any person.
- **Crash reports and usage events:** kept by the developer's error and usage servers. See the question in section 4.
- **Google (push, ads, purchases):** kept as Google describes in its own policies.
- **Weather services:** kept as they describe in their own terms.

## 12. Children

The app is not made for children. We do not knowingly collect
information from children under the age required in the user's country.

> **Question for EJ:** What age rating will the Play listing carry? Please confirm that the app is not aimed at children,
> and whether the ad request should be marked as not directed to children. The ad request currently sets neither flag.

## 13. Your choices

- **Crash reports and usage:** off until you turn it on. Turn it off at any time in Settings. It stops sending at once.
- **Weather where you are:** off until you turn it on. Do not turn it on if you do not want your rounded location sent to a
  weather service. Turn it off at any time; that deletes the forecast kept on your phone.
- **Home:** you choose whether to set it, and how. You can clear it at any time.
- **Ads:** where a consent form is shown, you can decline. If you decline, the app shows no ad. You can change your choice
  later with "Ad privacy options" where that appears. You can also reset the advertising ID in Android's settings.
- **Supporter pack:** buy it to remove the ad. This is a one-time purchase, and it is optional.
- **Notifications:** you decide whether to allow notifications and exact alarms, in Android's settings.
- **Uninstall:** removes the data on your phone (section 10). It does not remove anything already sent to Google, to a
  weather service, or to our servers.

## 14. Other services the app or its pages use

- **YouTube (Streams).** The Watch screen plays a YouTube video inside the app. The player is YouTube's embedded player,
  loaded in a web view on your phone. YouTube and Google receive what that player sends, which includes your IP address.
  If the Stream opens outside the app, YouTube or your browser receives the request.
- **NASA images.** Pictures on Launch and Event pages load from NASA's image storage. NASA sees your phone's IP address and
  the picture requested. The app does not proxy the pictures.
- **The Space Devs (Launch Library 2).** The app's data comes from The Space Devs through our server. The app's requests to
  our server are not passed to them.

> **Question for EJ:** The YouTube player is loaded in a web view. Does the policy need to say that YouTube may set its own
> cookies in that view, or is a link to YouTube's privacy policy enough?

## 15. Changes to this policy

If we change this policy, we will change the effective date at the top. [EJ to confirm how significant changes will be announced, for example in the app or on the store listing, and before they apply.]

## 16. Contact

Questions about this policy, or requests about your data: email [CONTACT EMAIL ADDRESS - EJ to fill in].

## Open questions for EJ

1. Which name and address should the policy give as the developer, and does Google Play need a different contact or a postal address for this app?
2. Cloudflare's invocation logs are switched on in the Worker's settings (backend/wrangler.jsonc). Do you want them on at release, and for how long will Cloudflare keep them? The policy cannot give a retention period until you know.
3. How long does Cloudflare keep the rate-limit counters, which are keyed on IP address, and does the policy need to say so?
4. Will the version of the app published on Google Play include the crash and usage addresses? If not, the switch will not appear there and section 4 needs to change.
5. The ops notes say the crash server runs on a computer at your home. The draft says only "run by the developer" so as not to publish that. Do you want the policy to name a country, or to say more?
6. Umami may keep a region and a city as well as a country. Is that right, and should the policy say so?
7. How long do GlitchTip and Umami keep crash reports and usage events, and when do they delete them? Neither has a retention period written down yet.
8. Does the crash SDK keep reports on the phone that have not been sent? The docs say it is meant to, and this has not been tested. If so, how long, and should the policy say so?
9. The setting's text says the National Weather Service covers "a place in the US", but the code sends any point in the box latitude 17 to 72, longitude -180 to -64 to the Service first (app/src/main/java/app/rocketjunkie/weather/SkyClients.kt, line 163). Should the box be narrowed to the US, or should the text say that other places in the box may be sent too?
10. Outside the European Economic Area and the US states that need a form, the ad request sets no limit on personal advertising (app/src/main/java/app/rocketjunkie/ads/AdMobSource.kt, line 56). Are personalised ads intended there? If so, the policy must say so and say how to opt out.
11. Outside the European Economic Area, how should a person change their ad choice? The "Ad privacy options" row appears only where Google's flow requires it. Should the policy point to Android's settings for the advertising ID?
12. Does the policy need to say that Google's location service supplies your phone's position when you set Home from your phone's location?
13. The app's build file includes Google measurement libraries (play-services-measurement-base 20.1.2 and firebase-measurement-connector 19.0.0 in app/gradle.lockfile), which come in with the ads SDK. The push document says analytics is not added. Is it right that no analytics data is collected by Google from the app, or does the policy need to say the libraries are present?
14. Google publishes its own data disclosure for the Play Billing Library. It has not been checked. Please check it and say what the policy needs to add.
15. What age rating will the Play listing carry? Confirm the app is not aimed at children, and whether the ad request should be marked as not directed to children. The ad request currently sets neither flag.
16. Does the YouTube player in the web view set its own cookies, and does the policy need to say so, or is a link to YouTube's privacy policy enough?
17. Which builds will go to Google Play, and will they carry the crash and usage addresses (set by Gradle properties or CI secrets)? This decides whether the switch exists in the store version.
18. The developer's name, the contact email address, and the effective date are placeholders. Please fill them in.

## Sources checked

Docs:
- docs/cloudflare.md, docs/security.md (logging policy, storage, Cloudflare invocation logs), docs/error-reporting.md, docs/metrics.md, docs/push.md, docs/ads.md, docs/supporter.md, docs/api.md (weather section), docs/adr/0010-opt-in-error-reporting-to-our-own-glitchtip.md, CONTEXT.md, README.md

App, manifest and build:
- app/src/main/AndroidManifest.xml (permissions, push service, ads app id, Firebase analytics off, io.sentry.auto-init false)
- app/build.gradle.kts (ad ids, crash and usage addresses, build types, dependencies)
- app/gradle.lockfile (Google measurement, ads identifier, UMP, billing, Firebase messaging, Sentry 8.69.0, Coil)
- app/google-services.json (present and tracked in git)
- app/src/main/res/values/strings.xml (setting names and texts: "Crash reports and usage", "Weather where you are", Home, Supporter, ad privacy)

Telemetry:
- app/src/main/java/app/rocketjunkie/telemetry/ErrorReporting.kt (default off at line 37, UsageEvent list, configureReporting, record and stop)
- app/src/main/java/app/rocketjunkie/telemetry/UmamiReporter.kt (payload fields, User-Agent, no IP)
- app/src/main/java/app/rocketjunkie/telemetry/ErrorReportsOption.kt

Ads:
- app/src/main/java/app/rocketjunkie/ads/Ads.kt, UmpConsent.kt, AdMobSource.kt (AdRequest with no limits, line 56), ListAdRow.kt

Supporter:
- app/src/main/java/app/rocketjunkie/supporter/Supporter.kt, PlayBilling.kt

Weather and location:
- app/src/main/java/app/rocketjunkie/weather/OwnSky.kt (default off, stored forecast), SkyClients.kt (User-Agent, NWS box at line 163, MET Norway), SkyForecast.kt (rounding to one decimal)
- app/src/main/java/app/rocketjunkie/RocketJunkieApp.kt (weather User-Agent, line 167)
- app/src/main/java/app/rocketjunkie/home/HomeStore.kt, DeviceLocation.kt (coarse permission, fused provider)

Push and storage:
- app/src/main/java/app/rocketjunkie/push/PushService.kt, PushSubscription.kt (topic subscribe)
- app/src/main/java/app/rocketjunkie/*/ (SharedPreferences names: error_reports, own_sky, home, ads, theme, follows, sightings, launch_list_cache, launch_detail_cache, events_cache, launch_list_settings, quiet_hours, notification_prompt, reminder_alarms, held_alerts, launch_memory, event_memory, stream_alerts, exact_alarm_setup)
- app/src/main/java/app/rocketjunkie/watch/StreamPlayer.kt (YouTube player in a WebView)
- app/src/main/java/app/rocketjunkie/settings/SettingsScreen.kt (Privacy policy row, Ad privacy options row)

Backend:
- backend/wrangler.jsonc (observability and invocation logs on, previews too, workers_dev, routes, rate limit binding, D1, Analytics Engine, cron)
- backend/src/index.ts (request handling, rate limit keyed on CF-Connecting-IP, one log line per request, no query parameters)
- backend/src/metrics.ts (Analytics Engine labels, no client data)
- backend/src/telemetry.ts, backend/src/push/fcm.ts, publisher.ts, settings.ts (FCM and logging; no tokens stored)
- backend/src/weather/nws.ts, metno.ts, refresh.ts (forecasts for pads, from the Worker)
- backend/src/imagery/nasa.ts, backend/src/youtube/feed.ts, videos.ts (upstream fetches)
- backend/migrations/ (table list: launch, pad, stream, event, weather, YouTube and NASA image tables, plus poll and provenance records; no user tables)

Ops notes outside the repository (read for hosting and retention facts only):
- /home/crow50/claude-workspace/sentry/README.md (tunnel, public ingest paths, scrubbing of IP prefix)
- /home/crow50/claude-workspace/umami/README.md (country only, no IP)
