# Google Play listing

The store texts live in `metadata/android/<locale>/` in the layout of fastlane's `supply`
(`title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/<versionCode>.txt`),
for `en-US` and `de-DE`. They follow the iOS app's (`penpot-ios/AppStore/`), with what differs
on Android: no AirPlay or Safari, the camera cutout instead of the Dynamic Island.

| File | Play Console field | Limit |
| --- | --- | --- |
| `title.txt` | App name | 30 |
| `short_description.txt` | Short description | 80 |
| `full_description.txt` | Full description | 4000 |
| `changelogs/<versionCode>.txt` | Release notes | 500 |

## Build and signing

- `./gradlew :app:bundleRelease` builds `app/build/outputs/bundle/release/app-release.aab`, the
  bundle Play takes. It is signed with the **upload key** named in `keystore.properties` at the
  repo root (git-ignored). Without that file the bundle is unsigned.
- The key and a copy of the properties live outside the repo, in `../signing/`. Keep both in a
  password manager too: Play re-signs the app with its own key (Play App Signing), and a lost
  upload key can only be reset through Play support.
- `versionCode` counts every upload, `versionName` follows the iOS version with the same
  features.

## Play Console answers (proposals; the account holder decides)

- **App or game / Free:** App, free. **Category:** Art & Design (iOS: Graphics & Design).
- **Privacy policy:** https://girafic.github.io/penpot-ios/privacy/ (covers both apps).
- **Ads:** none.
- **App access:** sign-in required. Give the reviewers a demo account on design.penpot.app with
  a file in it, as for App Review. The credentials go into the Console, never into this repo.
- **Content rating (IARC):** no violence, sexuality, gambling or drugs. Users interact: yes,
  team members comment on files of their private team. No unrestricted web access: the web
  views show only the user's Penpot server, without an address bar.
- **Target audience:** 18 and over (a tool for design teams; not designed for children).
- **Data safety:** Google counts any data that leaves the device as *collected*, even when it
  goes to a server the user chose. The developer receives nothing (`docs/privacy.md`), but
  the app sends the user's Penpot server what the user does. A careful answer:
  - Collected, for app functionality and account management: email address and name
    (sign-in, profile), user-generated content (comments), files and docs (designs, fonts,
    `.penpot` files the user uploads), photos (a profile or team picture the user picks).
  - Shared: no. Sending data to the service the user signed in to is a user-initiated
    transfer the user expects.
  - Encrypted in transit: **no**, strictly, since self-hosted servers may use plain http
    (`network_security_config.xml`); design.penpot.app is https.
  - Deletion: in the app (Settings → Profile → Delete Account) and on the web: the support
    page's "How do I delete my account?" (https://girafic.github.io/penpot-ios/support/).
- **Countries:** as on the App Store.

## Before production

New personal developer accounts must run a **closed test with at least 12 testers for 14
days** before they can publish to production. Testers join through an email list or a
Google Group and install from Play.

Screenshots (phone, 2 to 8, the long side at most twice the short side: 1080 × 2160 rather
than the emulator's 1080 × 2400) are still to be made, ideally with the same demo file as
the iOS screenshots.
