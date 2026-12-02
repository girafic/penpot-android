# Viewer for Penpot (Android)

A native Android app to **browse, review and comment on [Penpot](https://penpot.app)
design files**: the Android version of
[Viewer for Penpot for iPhone](https://github.com/girafic/penpot-ios).

**In testing.** Every feature of the iPhone app is ported; the app is not on Google Play yet.

**Unofficial.** This app is not made by or affiliated with Kaleidos, the company behind
Penpot. "Penpot" and its logo are their trademarks.

## Building

The `core` module (API client, models and the app's logic) is plain Kotlin and builds
with any JDK 17+:

```bash
./gradlew :core:test
```

The app needs the Android SDK (a current Android Studio).

## License

MIT, see [LICENSE](LICENSE).
