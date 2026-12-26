# Privacy policy: Rocket Junkie

> **DRAFT for EJ's review. Not yet published.**
> Written from the code and docs in this repository, and spot-checked against the code. Where something could not be
> confirmed, it is marked as a question. Remove this box before publishing.
>
> This policy describes the **release** version of the app and server. Four things differ today and are tracked as
> issues: Cloudflare invocation logs are on during testing (#168), the weather area is wider than the US (#169), "Your
> privacy choices" (today called "Your privacy choices") shows only in the EEA (#170), push starts on every launch (#171),
> and the Watch player has no notice and is not privacy-enhanced (#172). The policy is true once those are done.
>
> **This draft has not been reviewed by a lawyer and is not legal advice.** It was written to meet the GDPR, the UK GDPR,
> the ePrivacy rules and California's CPRA as far as a developer can check, with sources at the end. Have a privacy lawyer
> read sections 15 to 21 before you offer the app in the EU or UK.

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

**Who is responsible (the data controller).** The app is made by [DEVELOPER NAME - EJ to confirm], based in
[COUNTRY - EJ to fill in]. For the GDPR and the UK GDPR, that is the data controller for what this policy describes.
Contact: [CONTACT EMAIL ADDRESS - EJ to fill in]. The app's package name is app.rocketjunkie.

> **Question for EJ:** Which name, and what contact details, should the policy give for the developer? See the open
> questions.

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

**Cloudflare's own request logs.** For the release, Cloudflare's per-request invocation logs are switched off, so we do
not keep a Cloudflare record of each request. Workers Logs stays on for the short lines our own code writes (above), which
hold no IP address. Cloudflare still handles your IP address to deliver each request, and keeps its own standard records
under its own privacy policy, which we do not control.

> **Note for EJ:** Invocation logs are on during testing and record the request URL and details, including the IP address.
> Turning them off before release is issue #168. If they are ever left on, this paragraph must change and a retention
> period must be given.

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

**How long it is kept.** Crash reports are deleted automatically after 30 days. Usage events are kept for [12 months -
EJ to confirm] and then deleted. See section 11.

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
  Weather Service for a place in the US, and MET Norway for any other place, or where the Service has no forecast. If the
  National Weather Service has no forecast for the place, the app asks MET Norway instead. Near the US border the app's
  outline of the US is approximate, so a place just outside the border may still go to the National Weather Service.
- **What they can see:** like any website, they see your phone's IP address, the time, and the User-Agent. The User-Agent
  is "RocketJunkie" with the app version and the project's address. It names the app, not your phone or you.
- **What is kept on your phone:** the forecast for that rounded place, until it expires (between 15 minutes and 6 hours).

> **Note for EJ:** Today the app sends a wider area to the National Weather Service (latitude 17 to 72, longitude -180 to
> -64, which includes Canada, Mexico and the Caribbean). Narrowing it to the US is issue #169.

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

When you set Home from your phone's location, Android's location service (part of Google Play services, on your phone)
works out your position. Google's own policy covers that service. The app does not send the position anywhere.

## 7. Push notifications (Firebase Cloud Messaging)

The app uses Firebase Cloud Messaging (FCM), a Google service, to receive updates from our server. Our server sends a
message when a Launch or Event changes (for example, its time, its status, or whether a stream went live).
The app joins two topics: "all" and "events". Those topics are the same for every phone. The app decides on your phone
whether to show an alert, using the Launches you follow. In the release version, the app joins the topics (and so asks
Google for a token) only after you follow a Launch or Event and allow notifications, and it leaves them when you follow
nothing. Today it joins at every start; that is issue #171.

**What Google holds.** To deliver a message to your phone, Google gives your app install an installation ID and a
registration token. Google holds these. The app does not send them to our server, and our server does not store them.
Our server knows only the topic names it sends to, not which phone is on which topic.

The app turns off Firebase Analytics collection in its settings.

Google's advertising SDK brings some Google measurement libraries into the app (play-services-measurement-base and
firebase-measurement-connector). Firebase Analytics collection is switched off in the app's settings, and the app does not
add Firebase Analytics. What the advertising SDK itself collects is described in section 8.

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

Where Google's consent flow does not require a form (outside the European Economic Area and the US states that need one),
no form is shown, and the app does not limit personalised advertising in the ad request. Ads there may therefore be
personalised. You can change that in "Your privacy choices" (below) and in Android's ad settings.

> **Question for EJ:** The app sets no child-directed or under-age flag on ad requests. See section 12, and confirm the
> answer there before publishing.

**Changing your choice.** Settings always shows "Your privacy choices" (unless the Supporter pack has removed ads). Where a
consent form is required, it opens Google's form again. Elsewhere it opens Android's ad settings, where you can reset or
delete the advertising ID or opt out of ad personalisation.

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
| The ad consent choice (kept by Google's consent SDK) | To remember your answer | Clear the app's data, or use Your privacy choices |
| Quiet hours, theme, list settings | Your settings | Change them in the app, or uninstall |
| Which stream alerts you have had (up to 100), and which reminders are pending | Not to repeat an alert | Uninstall |
| Pictures from NASA's library that the image loader has cached | Faster loading | Clear the app's data |

The app does not keep an ID for you, and it does not send your phone's Home, follows or answers to our server.

> **Question for EJ:** Does the crash-reporting SDK keep unsent reports on the phone? If so, does that need to be listed
> in this table, and how long are they kept?

## 11. How long we keep things

Where a period is marked "proposed", EJ has not confirmed it yet.

| What | Where | How long |
|---|---|---|
| Everything stored by the app | Your phone | Until you remove it or uninstall the app (section 10) |
| Launch, Event, Pad, Stream and forecast data | Our server's database | As long as it is useful. It holds no information about any person |
| Our own short log lines (method, route, status) | Cloudflare Workers Logs | 7 days. That is the limit on Cloudflare's free plan. They hold no IP address |
| Cloudflare's per-request invocation logs | Cloudflare | Off at release (#168). If on, the same 7 days |
| Rate-limit counters (keyed on your IP address) | Cloudflare | Counted in a 60-second window, in one Cloudflare location. Cloudflare does not publish when it discards the counter |
| Counts of what the server does | Cloudflare Analytics Engine | 3 months. They hold no information about any person |
| Cloudflare's own standard records | Cloudflare | As Cloudflare says in its own privacy policy |
| Crash reports | Our GlitchTip server | 30 days, then deleted automatically |
| Usage events | Our Umami server | Proposed: 12 months, then deleted by a scheduled clean-up (Umami has no automatic purge) |
| Emails you send us | Our mailbox | Proposed: 12 months after we have answered |
| Push token, ad data, purchase records, YouTube | Google | As Google says in its own policies. The token ends when you follow nothing, clear the app's data or uninstall |
| Weather requests | National Weather Service, MET Norway | As they say in their own terms |

## 12. Children

The app is not made for children. We do not knowingly collect
information from children under the age required in the user's country, and we do not knowingly sell or share the
information of anyone under 16.

> **Question for EJ:** What age rating will the Play listing carry? Please confirm that the app is not aimed at children,
> and whether the ad request should be marked as not directed to children. The ad request currently sets neither flag.

## 13. Your choices

- **Crash reports and usage:** off until you turn it on. Turn it off at any time in Settings. It stops sending at once.
- **Weather where you are:** off until you turn it on. Do not turn it on if you do not want your rounded location sent to a
  weather service. Turn it off at any time; that deletes the forecast kept on your phone.
- **Home:** you choose whether to set it, and how. You can clear it at any time.
- **Ads:** where a consent form is shown, you can decline. If you decline, the app shows no ad. You can change your choice
  later with "Your privacy choices" in Settings. You can also reset the advertising ID in Android's settings.
- **Supporter pack:** buy it to remove the ad. This is a one-time purchase, and it is optional.
- **Notifications:** you decide whether to allow notifications and exact alarms, in Android's settings.
- **Your rights:** access, correction, deletion and more. See section 16.
- **Uninstall:** removes the data on your phone (section 10). It does not remove anything already sent to Google, to a
  weather service, or to our servers.

## 14. Other services the app or its pages use

- **YouTube (Streams).** The Watch screen plays a YouTube video inside the app. The player is YouTube's embedded player,
  loaded in a web view on your phone. YouTube and Google receive what that player sends, which includes your IP address,
  and the player may store cookies or other identifiers on your phone. In the release version, the player uses YouTube's
  privacy-enhanced mode, and a notice before the first video lets you choose to watch in the app or open YouTube instead
  (issue #172). If the Stream opens outside the app, YouTube or your browser receives the request.
- **NASA images.** Pictures on Launch and Event pages load from NASA's image storage. NASA sees your phone's IP address and
  the picture requested. The app does not proxy the pictures.
- **The Space Devs (Launch Library 2).** The app's data comes from The Space Devs through our server. The app's requests to
  our server are not passed to them.


## 15. Why we may use your data (legal bases)

The GDPR (EU) and the UK GDPR need a legal reason for each way we use data about you. These are ours. If you are not in
the EU or UK, they still show why each thing happens.

| What happens | Data involved | Legal reason |
|---|---|---|
| Your phone asks our server for Launch and Event data | Your IP address and the request, handled by Cloudflare to deliver the reply | It is needed to give you the app you chose to use (GDPR Article 6(1)(b)) |
| Our short log lines, Cloudflare's own records, and the rate limit (section 3) | Method, route and status; your IP address as a short-lived counter key | Our legitimate interests (Article 6(1)(f)): keeping the server secure, stopping abuse and keeping it running. We keep no IP address in our own lines. You may object (section 16) |
| Crash reports and usage events (section 4) | The details listed there; no ID for you | Your consent (Article 6(1)(a)), given by turning the switch on. You can withdraw it by turning the switch off |
| Weather where you are (section 5) | Your Home rounded to about 11 km, and your IP address, to a weather service | Your consent (Article 6(1)(a)), given in the dialog that names the services. For the US service it is also your explicit consent to the transfer (Article 49(1)(a)) |
| Home, and the visibility estimate (section 6) | Your Home | Stays on your phone. We do not receive it, so we need no legal reason for it |
| Push alerts (section 7) | A token Google creates for your phone | It is needed to deliver the alerts you asked for by following a Launch or Event (Article 6(1)(b)) |
| Ads in the EEA and UK (section 8) | Data the ad SDK collects | Your consent (Article 6(1)(a)), given in Google's form. Google decides how it uses ad data and explains that in its own policy |
| The Supporter pack (section 9) | A purchase made with Google Play | It is needed to carry out your purchase (Article 6(1)(b)). Google Play holds the purchase record |
| Watching a stream in the app (section 14) | Your IP address, and anything YouTube stores | Your consent (Article 6(1)(a)), given in a notice before the first video |
| Answering your emails to us (section 16) | Your email address and what you write | Our legitimate interests (Article 6(1)(f)) in answering you, and the legal duty to answer your requests (Article 6(1)(c)) |

We do not use data about you for automated decisions that have legal or similar effects. We do not collect special
categories of data (such as health or beliefs) on purpose.

You can withdraw a consent at any time. That does not affect what was done before you withdrew.

## 16. Your rights and how to use them

If the GDPR or the UK GDPR applies to you, you have these rights:

- **Access:** to know whether we hold data about you, and to get a copy (Article 15).
- **Correction:** to have wrong data fixed (Article 16).
- **Deletion:** to have data deleted in some cases (Article 17).
- **Restriction:** to ask us to pause using it in some cases (Article 18).
- **A copy you can move:** for data you gave us on the basis of consent or a contract (Article 20).
- **Objection:** to object to use based on our legitimate interests (Article 21).
- **Withdraw consent:** at any time, with no cost (Article 7(3)).
- **Complain:** to a data protection authority. In the EU, that is the authority in the country where you live, work or
  where you think the problem happened (the EDPB keeps a list of them). In the UK, it is the Information Commissioner's
  Office (ico.org.uk).

**How to use them.** Email [CONTACT EMAIL ADDRESS - EJ to fill in]. We answer within one month. If a request is complex we
may take up to two more months, and we will tell you why (Article 12(3)). It is free. We may ask you to prove who you are.

**There are no accounts, so we may not be able to find your data.** We do not give you an ID, and crash reports and usage
events carry none by design. If we cannot link data to you, we cannot show, correct or delete it for you, and the law
allows that (Article 11). If you can give us something that lets us find it, we will use it. Most of what you can control
is on your phone: turn the switches off, clear Home, clear the app's data, or uninstall (section 10).

**Data held by others.** For data Google, Cloudflare, the weather services or YouTube hold about you, you can ask them
directly. Section 18 lists who they are.

## 17. Sending data outside your country (international transfers)

Some of the people who handle data for us are in the United States.

When you use the app, your phone sends data straight to us. The EU's data protection board says that is not a "transfer"
under the GDPR, because you are not a company sending data on. When we then pass data to a company outside the EU or UK
to handle it for us, that is a transfer, and we need a safeguard. This is what we rely on:

| Who | Where | Safeguard |
|---|---|---|
| Cloudflare (the server, the tunnel, rate limiting, logs) | United States and worldwide | Cloudflare says it is certified to the EU-US Data Privacy Framework, and its agreement with customers also includes the EU standard contractual clauses and a UK addendum |
| Google (ads, push, Play Billing, YouTube, Google Play services) | United States and worldwide | Google says Google LLC is certified to the EU-US Data Privacy Framework, the Swiss-US framework and the UK Extension, and it uses standard contractual clauses where it needs them |
| National Weather Service (only if you turn on weather) | United States | No framework. We send only your Home rounded to about 11 km, and your IP address reaches them as with any website. We ask for your explicit consent in the dialog, which names the service and its country (Article 49(1)(a)) |
| MET Norway (only if you turn on weather) | Norway (in the EEA) | None needed for the EU. The UK treats the EEA as adequate |
| NASA image library | United States | None. Your phone asks for pictures directly, so NASA sees your IP address and the picture asked for. See section 14 |
| Our crash and usage server | Run by the developer, reached through Cloudflare | Cloudflare's safeguard above. [LOCATION OF THE DEVELOPER AND THE SERVER - EJ to fill in] |
| The Space Devs | Our server only | Nothing about you is sent to them |

The Data Privacy Framework status of each company is as they state it. We could not read the official list when we wrote
this draft, so check it before publishing.

## 18. Who handles data for us (processors and other recipients)

| Who | What for | What they get | Their role |
|---|---|---|---|
| Cloudflare | Hosts our server, the tunnel to our own servers, rate limiting, logs and counts | Your IP address and the requests your phone makes | Handles it for us (a processor) |
| Google: Firebase Cloud Messaging | Delivers alerts | A token for your phone, the topics it joined | Handles it for us (a processor) |
| Google: AdMob and the consent form | Shows the ad | Ad and device data, as in section 8 | Google decides how it uses ad data, under its own policy |
| Google Play (Billing) | Takes the Supporter purchase | Your purchase and account | Google holds it, under its own policy |
| Google Play services (location) | Gives the app your phone's coarse position when you ask | Your position, on your phone | Part of Android, on your phone |
| YouTube (Google) | Plays streams in the app | Your IP address and anything its player stores | Google decides, under its own policy |
| National Weather Service and MET Norway | Cloud cover forecast, if you turn weather on | Your rounded Home and your IP address | You send it to them, under their own terms |
| NASA | Pictures on Launch and Event pages | Your IP address and the picture asked for | Under its own terms |
| The Space Devs | Where our Launch data comes from | Nothing about you | Not applicable |

GlitchTip (crash reports) and Umami (usage events) are programs we run ourselves on our own server. They are not separate
companies, and no other company gets that data. We do not sell data about you for money.

> **Question for EJ:** Cloudflare and Google agree to data processing terms with their customers. Has your Cloudflare
> account accepted the Cloudflare DPA, and have you accepted Google's data processing terms in the AdMob and Firebase
> consoles? The policy relies on both.

## 19. Representatives in the EU and the UK

If the GDPR applies to us because we offer the app to people in the EU, and we have no office there, the law may require
us to name a representative there (GDPR Article 27). The UK GDPR has the same rule for the UK. The representatives are:

- **EU:** [EU REPRESENTATIVE name and address, or delete this line if EJ decides none is needed]
- **UK:** [UK REPRESENTATIVE name and address, or delete this line if EJ decides none is needed]

If a representative is named, you can write to them about this policy and your rights, as well as to us.

> **Question for EJ:** See the recommendation in the open questions: whether we need one depends on whether the app is
> offered to people in the EU and UK.

## 20. Your phone's storage and the EU rule on it (ePrivacy)

EU law (Article 5(3) of the ePrivacy Directive, and the UK's matching rule) says an app may store or read information on
your phone only if you agree first, unless it is strictly needed for something you asked for. This is how the app works:

- **Needed for what you asked, with no choice asked:** your settings, Home, the Launches and Events you follow,
  reminders, saved Launch data, and whether the Supporter pack removed the ad (section 10). These stay on your phone.
- **Only after you choose:**
  - crash reports and usage events (switch, off at install; the crash library's own start-up is switched off);
  - weather where you are (switch, off at install);
  - ads: the ad SDK's own start-up is removed from the app. The app starts the SDK only after Google's consent step has
    run, and never for a Supporter. Where Google's form is shown, the SDK reads the advertising ID only after you agree;
  - push alerts: the app asks Google for a token only after you follow a Launch or Event and allow notifications;
  - watching a stream in the app: YouTube's player starts only after you choose it in the notice.
- **Never:** Firebase Analytics (its collection is switched off in the app).

Two of these are not true of the app today, and are issues: push starts on every launch (#171), and the Watch player has
no notice and is not privacy-enhanced (#172). This section describes the release version once both are done.

## 21. California and other US states (CPRA)

California law (the CCPA, as changed by the CPRA) gives California residents rights over their personal information. It
applies to a business that meets one of three tests: more than $26,625,000 a year in revenue (the figure from 1 January
2025), buying, selling or sharing the information of 100,000 or more consumers or households a year, or getting 50% or
more of its yearly revenue from selling or sharing personal information. We may not meet any of them. We follow these
rules anyway.

- **What we sell or share.** We do not sell personal information for money. In California law, personalised ads count as
  "sharing", which means giving information to a third party to show you ads based on what you do across apps. When the
  app shows an ad, Google and its ad partners may get your IP address (which can show your general location), your
  advertising ID and information about how you use the ad (section 8). We do not share anything else for ads.
- **Do not sell or share my personal information.** Open Settings and tap "Your privacy choices". Where Google's form is
  required, it opens that form, where you can opt out. Elsewhere it opens Android's ad settings, where you can opt out of
  ad personalisation or reset the advertising ID. You can also buy the Supporter pack, and then the ad SDK never starts.
- **Your rights.** You can ask what we collect, to have it deleted or corrected, and not to be treated worse for using
  these rights. Email [CONTACT EMAIL ADDRESS - EJ to fill in]. As in section 16, we may not be able to find data that
  is not linked to you.
- **Sensitive information.** We do not collect precise location. Home never leaves your phone, and the weather setting
  sends it rounded to about 11 km.
- **Children.** The app is not made for children, and we do not knowingly sell or share the information of anyone under 16.
- **Other US states.** Several other states give similar rights. The same email address and the same "Your privacy choices"
  row apply to you.

## 22. Changes to this policy

If we change this policy, we will change the effective date at the top. [EJ to confirm how significant changes will be announced, for example in the app or on the store listing, and before they apply.]

## 23. Contact

Questions about this policy, or requests about your data: email [CONTACT EMAIL ADDRESS - EJ to fill in].

## Open questions for EJ

Settled by EJ, no longer open: invocation logs off at release (#168); weather area narrowed to the US (#169); the privacy
row shown to everyone and, outside the EEA, opening Android's ad settings (#170); Google measurement libraries and
Firebase Analytics stated in section 7; the crash server's location stays out of the public text.

Each question has my recommendation. They are not legal advice.

1. **Developer name, country and contact.** The policy needs the controller's identity and contact details (GDPR Article
   13(1)(a)). Recommendation: your own name or a business name, your country, and an email address on a domain you
   control rather than a personal one. Add a postal address only if Google Play requires one for your account type.
2. **How to describe where the crash and usage server is.** Recommendation: say the country you are based in, not that it
   is a computer at your home.
3. **EU and UK representatives (Article 27).** I read the text of Article 27 in the GDPR and the UK GDPR. It applies only
   where Article 3(2) applies: you offer the app to people in the EU (or UK), or you monitor their behaviour there. If it
   applies, the one exemption that could fit, "occasional" processing that is unlikely to risk people's rights, does not
   fit an app people use every day, so I would not rely on it. Whether Article 3(2) applies turns on whether you
   *intend* to offer the app there: the Play countries you pick, English only, US-centred data, no euro prices, ads served
   by Google. I could not read the EDPB's guidelines on this (the link returned a 404), so I cannot say how they read "offer".
   Recommendation: for the first release, leave the EU and UK countries off the Play listing, and delete section 19. If EU
   or UK users matter later, have a privacy lawyer confirm, and appoint an EU and a UK representative (paid services
   exist; I did not check prices) before you turn those countries on. If you list the app in the EU or UK from day one,
   appoint both now.
4. **Which Play countries.** This decides question 3. Recommendation: US, Canada and the rest of the world outside the EU,
   EEA and UK first.
5. **Does California's law apply?** One of its three tests is getting half or more of your revenue from selling or
   sharing personal information, and personalised ads count as "sharing". An ad-supported app with little other income may
   meet it at any size. Recommendation: keep section 21 either way, since it costs nothing. Check what share of revenue
   AdMob gives.
6. **Retention periods.** GlitchTip: your ops notes (sentry/README.md) say 30 days is already set, so the policy says 30
   days. Check that is still true after any GlitchTip upgrade, because a newer GlitchTip may rename the setting. Umami has no
   automatic purge. Recommendation: 12 months for usage events and 12 months for emails, with a monthly clean-up job on
   blue for Umami. Say yes and I will set up the job.
7. **Rate-limit counter retention.** Cloudflare's documentation says the counter works in a 10 or 60 second window per
   location and does not say when it discards it. Recommendation: keep the wording in section 11 as it is.
8. **Umami region and city.** Section 4 says Umami may keep them. Recommendation: check Umami's settings; if you cannot
   switch it off, keep the sentence.
9. **Unsent crash reports on the phone.** The crash library may keep a report until it can send it. This has not been
   tested. Recommendation: crash the app with no network, look at the phone's storage, then add one sentence to sections 4
   and 10 with the result.
10. **Check the Data Privacy Framework list yourself.** I could not read the official list (dataprivacyframework.gov).
    Cloudflare's own page says both that it is certified to the UK Extension and that it will rely on the extension "once it
    is approved", which does not agree with itself. Recommendation: look up Cloudflare, Inc. and Google LLC on the list
    (five minutes) and fix section 17 if either is missing.
11. **Processor agreements.** Section 18 assumes Cloudflare's data processing agreement and Google's data processing terms
    are accepted on your accounts. Recommendation: confirm in the Cloudflare dashboard and in the AdMob and Firebase consoles.
12. **Google's data disclosure for Play Billing.** Not checked. Recommendation: let me read Google's published disclosure and
    update section 9.
13. **Age rating and child-directed ads.** Recommendation: rate the app for a general audience, not designed for
    children; leave the ad request's child flags unset, and say the same in the Play data-safety form.
14. **NASA pictures load straight from NASA.** NASA sees your IP address. Recommendation: accept it (section 14 says it);
    if you want it gone later, the Worker can serve the pictures.
15. **Does Google's consent form show in the UK and Switzerland?** Sections 8 and 20 say the EEA. Recommendation: test
    with the consent debug geography set to the UK, and change the wording if the form shows there too.
16. **Lawyer check.** Recommendation: before you offer the app in the EU or UK, pay a privacy lawyer for an hour to read
    sections 15 to 21. I checked Google, Cloudflare and the EDPB, but I cannot give legal advice.
17. **Placeholders.** Developer name, country, contact email, effective date, how big changes are announced, the 12-month
    figures, and the representatives (or delete section 19).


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
- app/src/main/java/app/rocketjunkie/settings/SettingsScreen.kt (Privacy policy row, Your privacy choices row)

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

## Sources for sections 15 to 21

Read while writing (open them to check):
- GDPR Article 27 (representatives): https://gdpr-info.eu/art-27-gdpr/ and, for the UK GDPR, https://www.legislation.gov.uk/eur/2016/679/article/27
- GDPR Article 13(1)(a), the controller's and representative's identity: https://gdpr-info.eu/art-13-gdpr/
- EDPB Guidelines 05/2021 on Article 3 and Chapter V (what is a transfer; Example 1 and Example 2, page 9, and footnote 15, page 8): https://www.edpb.europa.eu/our-work-tools/our-documents/guidelines/guidelines-052021-interplay-between-application-article-3_en
- EDPB Guidelines 2/2023 on Article 5(3) ePrivacy (paragraph 34 on SDKs, page 10; paragraph 63 on identifiers in mobile apps, page 15; footnote 4 for the "strictly necessary" wording): https://www.edpb.europa.eu/system/files/2024-10/edpb_guidelines_202302_technical_scope_art_53_eprivacydirective_v2_en_0.pdf
- Cloudflare on GDPR and the Data Privacy Framework: https://www.cloudflare.com/trust-hub/gdpr/ and its data processing agreement: https://www.cloudflare.com/cloudflare-customer-dpa/
- Google on legal frameworks for data transfers (effective 23 August 2025): https://policies.google.com/privacy/frameworks
- UK-US data bridge: https://www.gov.uk/government/publications/uk-us-data-bridge-supporting-documents
- California thresholds: https://www.cppa.ca.gov/regulations/cpi_adjustment.html
- Cloudflare Workers Logs limits and the rate-limit binding: https://developers.cloudflare.com/workers/observability/logs/workers-logs/ and https://developers.cloudflare.com/workers/runtime-apis/bindings/rate-limit/
- GlitchTip retention: https://glitchtip.com/documentation/install (and sentry/README.md in the ops notes: 30 days)

Cited from general knowledge, not re-read for this draft (check them): GDPR Articles 6, 7(3), 11, 12(3), 15 to 21, 49(1)(a);
the UK treating the EEA as adequate; California Civil Code section 1798.100 and following; EDPB Guidelines 3/2018 on
territorial scope (the link I tried returned 404); the official Data Privacy Framework list (it could not be read).
