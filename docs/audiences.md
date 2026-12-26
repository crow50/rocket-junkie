# Who the app is for

Decided with the owner on 2026-12-20. The words Supporter and Partner are defined in [CONTEXT.md](../CONTEXT.md).

## Three audiences

| Audience | How they use it | How it is paid for | Status |
| --- | --- | --- | --- |
| **Individual, free** | Anyone watching launches, on the free app. | One native advanced ad in the list ([#21](https://github.com/crow50/rocket-junkie/issues/21)); none on the Launch page or the Watch screen. | In progress |
| **Supporter** | An individual who prefers no ads. | A one-time purchase, "Remove ads (supports development)" ([#22](https://github.com/crow50/rocket-junkie/issues/22)). Not a subscription. See [supporter.md](supporter.md). | Built; waits for the Play account (#25) to be tried |
| **Partner** | A tourism agency near a launch site that licenses a version for its visitors, as Brevard County's tourism office has with Space Coast Launches. | A licence from the agency, to be worked out. | Later |

## Order

1. Ship to individuals first, on Android.
2. Approach agencies only after the app has launched and there are real usage numbers to show (the opt-in usage counts, see [error-reporting.md](error-reporting.md)). Not before.

## Platforms

Android only for now, because that is what can be developed today ([ADR-0001](adr/0001-android-only-native-kotlin.md)). iOS and other devices are in the plan for future phases. Agencies will ask about iPhones, since many visitors have them, so expect that to come up in any pitch.

## The Partner version is undecided

Two shapes are open, and the owner wants to revisit this later:
- **A separate rebranded app per agency,** with its own name, store listing and look.
- **A region mode inside this app,** set by configuration.

One idea so far: a rebranded app that shows viewing spots on OpenStreetMap, instead of the Google Maps layer Space Coast Launches uses.

What is already known about what a Partner version would run into:
- **Launch Library 2.** A paid licence is commercial use of their data, which their terms do not cover. The question has not been asked yet ([#24](https://github.com/crow50/rocket-junkie/issues/24)); their answer gates this path.
- **Images.** Images with non-commercial licences cannot appear in a version a Partner pays for, so a Partner version would need agency-owned or permissively licensed pictures ([#30](https://github.com/crow50/rocket-junkie/issues/30)).
- **YouTube.** Selling an app that plays YouTube streams is allowed, but the rules on ads near YouTube data, the 30-day limit on stored data and branding hold for each version ([third-party-streams.md](research/third-party-streams.md)).
- **Local content** such as viewing spots would be asserted by the agency, so it fits the Provenance model as a new source.
- **OpenStreetMap.** Its data needs credit to the contributors, and its public map tile servers are not meant for an app's traffic, so a tile provider or our own tiles would be needed. Check OpenStreetMap's current policy when this is planned.
- **Store and consent setup** (listing, data-safety form, ad consent) is repeated for each separate app, which favours a region mode if agencies are many.

## Data sources

Launch Library 2 is the only source today, and it is not meant to stay the only one. The Space Devs' homepage lists 86 projects that use their data, but whether a paid edition is allowed is still to be asked.

## Open questions

- What does a Partner pay for: a licence fee, a sponsorship, or both?
- Separate app or region mode (above).
- Who maintains local content, and who answers visitors?
- When iOS is planned, and whether a Partner version can wait for it.
