<div align="center">

<img src="docs/pictures/icon.svg" width="112" alt="">

# Crate

a not stupid android music player.

<a href="https://github.com/NotAI-fr/crate/releases/latest/download/crate.apk"><img src="docs/pictures/download.svg" width="260" alt="Download the newest version for Android"></a>

Android 12 or newer · [what's new](https://github.com/NotAI-fr/crate/releases)

</div>

Crate plays the music files on your phone, and it's built around folders. Queue a whole folder, shuffle it, clear it and carry on. It has no accounts, ads or tracking. The only thing it goes online for is to see if there's a new version of itself, and you can turn that off.

<p align="center">
  <img src="docs/pictures/home.png" width="31%" alt="Home, with the last queue, pinned folders and recently added songs">
  <img src="docs/pictures/folders.png" width="31%" alt="Folders, in the light black and white theme">
  <img src="docs/pictures/now-playing.png" width="31%" alt="Now playing">
</p>
<p align="center">
  <img src="docs/pictures/lyrics.png" width="31%" alt="Lyrics that follow the song">
  <img src="docs/pictures/album.png" width="31%" alt="An album">
  <img src="docs/pictures/search.png" width="31%" alt="Search results for folders, albums and songs">
</p>

<p align="center"><sub>The songs and covers in these pictures are made up.</sub></p>

## What it does

- **Folders first.** Shuffle, play or queue any folder, with everything inside it. Pin your favourites to Home. Leave out folders you don't want to see.
- **A queue you can see and change.** Drag songs around, swipe them away, or turn on Consume so songs leave the queue once they've played.
- **Lyrics that scroll along,** from `.lrc` files next to your songs or from inside the songs. Lyrics without times show as plain text.
- **Your music by artist and album too,** plus playlists, liked songs and one search for everything. Put a picture called `.artist.jpg` in an artist's folder to show it, or choose one in the app.
- **Playlists as files.** Pick a folder, and Crate reads the `.m3u` and `.m3u8` playlists in it and saves yours there too.
- **A listening history that stays with you.** Crate remembers what you play, only on your phone and in backups you make. Bring in your Last.fm history from a file, clear it, or turn it off.
- **Three ways to shuffle.** Hold the shuffle button to choose: fully random, more of what you enjoy, or songs you haven't heard in a while.
- **Song radio.** Start a radio from any song, and Crate plays songs of yours that sound like it. Autoplay does the same when your queue runs out, unless you turn it off. Crate listens through each song once for this, on your phone and while it's charging.
- **Backup.** Save your likes, playlists, listening history, artist pictures and settings in one file, or only some of them, and get them back on another device.
- **Your colours.** Follow your wallpaper, pick two colours of your own, or go black and white.
- **Fits your screen.** Tablets and phones held sideways get their own layout.
- **Your Home and tabs.** Choose what's on Home, which tabs are in the bottom bar, and in what order.
- **Your way of playing.** Pick what tapping and swiping a song does, blend songs into each other, or even out how loud they are.

It plays MP3, FLAC, Opus, OGG, M4A, AAC and WAV.

## Installing

1. On your phone, tap **Download for Android** above.
2. Open the downloaded file. If your phone asks, allow your browser to install apps, then go back and tap **Install**.
3. Open Crate and tap **Allow access**. Turn on the switch for Crate, then go back.
4. Tap the folder that holds your music, then **Use this folder**. Crate reads your songs once, which can take a while if you have a lot of them.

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
