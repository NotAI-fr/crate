# crate
a not stupid android music player.

The app is called Crate (decided 22 December 2026, just after the brief was written).

The source of truth for this app is in [`docs/`](docs):

- [`player-brief.md`](docs/player-brief.md): what the app should do, and why
- [`final-design.jpg`](docs/final-design.jpg): every screen
- [`gestures.jpg`](docs/gestures.jpg): finger movements

## Building

Needs JDK 17 or newer and the Android SDK (platform 37.2).

```
./gradlew testDebugUnitTest assembleRelease
```

The installable file ends up in `app/build/outputs/apk/release/`. To sign it, set
`CRATE_KEYSTORE_PROPERTIES` to the path of the key's properties file. The key is kept outside this
repository. Without the same key, a new version can't install over the old one.
