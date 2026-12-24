<div align="center">

<img src="docs/pictures/icon.svg" width="112" alt="">

# Crate

a not stupid android music player.

<a href="https://github.com/NotAI-fr/crate/releases/latest/download/crate.apk"><img src="docs/pictures/download.svg" width="260" alt="Download the newest version for Android"></a>

Android 12 or newer · [what's new](CHANGELOG.md)

</div>

**Crate plays the music files on your phone, and it's built around folders.** Pick a folder, shuffle it, clear the queue and carry on. No accounts, no ads, no tracking.

<p align="center">
  <img src="docs/pictures/home.png" width="24%" alt="Home, with the last queue, pinned folders and recently added songs">
  <img src="docs/pictures/folders.png" width="24%" alt="Folders, in the light black and white theme">
  <img src="docs/pictures/now-playing.png" width="24%" alt="Now playing">
  <img src="docs/pictures/lyrics.png" width="24%" alt="Lyrics that follow the song">
</p>

<p align="center"><sub>The songs and covers in these pictures are made up.</sub></p>

## Why Crate

- **Folders come first.** Shuffle, play or queue any folder with everything in it, and pin your favourites to Home.
- **The queue is yours.** Drag songs around, swipe them away, or let them leave once they've played.
- **Lyrics scroll along,** from `.lrc` files next to your songs or from inside them.
- **It looks how you want.** Take the colours from your wallpaper, pick two of your own, or go black and white. Choose your tabs and what's on Home.
- **It knows your taste, and keeps it to itself.** Smart shuffle and song radio work on your phone, without going online. *Coming in 1.0.*

**[See everything Crate can do, and all the gestures](docs/guide.md)**

## Good to know

- **Swipe a song right** to queue it, or **left** to play it next.
- **Swipe the small player up** to open it, or **down** to stop.
- **Tap the cover** for lyrics, or **hold it** to like the song.

## Installing

1. On your phone, tap **Download for Android** above.
2. Open the downloaded file. If your phone asks, allow your browser to install apps, then go back and tap **Install**.
3. Open Crate and tap **Allow access**. Turn on the switch for Crate, then go back.
4. Tap the folder that holds your music, then **Use this folder**. Crate reads your songs once, which can take a while if you have a lot of them.

**Does it go online?** Only to see if there's a new version of itself. You can turn that off.

**Why does it ask for access to all files?** Android only lets apps read lyrics files with that permission. Crate only looks inside the folders you choose.

**Does your phone say the developer isn't verified?** Google is bringing in this check country by country. [Google explains how to install the app anyway](https://support.google.com/android/answer/17588095). It includes a one-time wait of 24 hours.

**Updating:** Crate shows on Home when there's a new version. Tap **Update**, and allow Crate to install apps if your phone asks. Your queue, playlists and settings stay. Versions before 0.13 don't do this yet, so download the new one here and install it over the old one.

## Still being tested

Crate is new and has only been used on one phone and one tablet so far: a Redmi A5 with Android 15 and a Redmi Pad with Android 14. If something is off on yours, [tell us what happened](https://github.com/NotAI-fr/crate/issues/new/choose).

## Building it yourself

You need JDK 17 or newer and the Android SDK (platform 37.2).

```
./gradlew testDebugUnitTest assembleRelease
```

The installable file ends up in `app/build/outputs/apk/release/`. To sign it, set
`CRATE_KEYSTORE_PROPERTIES` to the path of your key's properties file. The key for the official
versions is kept outside this repository. A version signed with another key can't install over them.

The part that listens to songs for radio is written in Rust, in [`native/`](native), and is already built. After
changing it, build it again with `native/build.sh`, which needs Rust and the Android NDK.

The plan and the designs are in [`docs/`](docs): the [brief](docs/player-brief.md),
[every screen](docs/final-design.jpg) and the [gestures](docs/gestures.jpg).

## Built with

[Jetpack Compose and Media3](https://developer.android.com/jetpack), [TagLib](https://taglib.org) through
[KyanT0's Android version](https://github.com/Kyant0/taglib), [bliss](https://github.com/Polochon-street/bliss-rs) and
[Reorderable](https://github.com/Calvin-LL/Reorderable).

## Licence

Crate is shared under the [GNU General Public License, version 3](LICENSE). You may use, change and share it. If you share your own version, its code has to be open under the same licence.
