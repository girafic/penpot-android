# Viewer for Penpot (Android)

A native Android app to **browse, review and comment on [Penpot](https://penpot.app)
design files**: the Android version of
[Viewer for Penpot for iPhone](https://github.com/girafic/penpot-ios).

**In testing.** Every feature of the iPhone app is ported; the app is not on Google Play yet.

## Install

Download the APK from the [latest release](https://github.com/girafic/penpot-android/releases)
and open it on your phone or tablet (Android 9 or later). Android asks you once to allow installs from
the app that opens it, such as your browser or file manager.

The APK is signed with the same key as the version that will come to Google Play, so that
one installs over it later, keeping your accounts and offline files. The release lists the
key's SHA-256 fingerprint.

**Unofficial.** This app is not made by or affiliated with Kaleidos, the company behind
Penpot. "Penpot" and its logo are their trademarks.

## Building

The `core` module (API client, models and the app's logic) is plain Kotlin and builds
with any JDK 17+:

```bash
./gradlew :core:test
```

The app needs the Android SDK (a current Android Studio).

```bash
./gradlew :app:assembleGithub   # app/build/outputs/apk/github/app-github.apk
./gradlew :app:bundleRelease    # app/build/outputs/bundle/release/app-release.aab, for Play
```

Both are release builds. Each is signed by the key a git-ignored properties file at the
repo root names: `apk-signing.properties` the APK (the app signing key),
`keystore.properties` the bundle (the upload key). Without the file the build is unsigned.

## License

MIT, see [LICENSE](LICENSE).
