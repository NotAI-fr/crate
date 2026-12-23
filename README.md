<div align="center">

<img src="docs/pictures/icon.svg" width="112" alt="">

# Crate

a not stupid android music player.

<a href="https://github.com/NotAI-fr/crate/releases/latest/download/crate.apk"><img src="docs/pictures/download.svg" width="260" alt="Download the newest version for Android"></a>

Android 12 or newer · [what's new](https://github.com/NotAI-fr/crate/releases)

</div>

Crate plays the music files on your phone, and it's built around folders. Queue a whole folder, shuffle it, clear it and carry on. It has no accounts, ads or tracking, and it can't go online at all.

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
- **Lyrics that scroll along,** from `.lrc` files next to your songs or from inside the songs.
- **Your music by artist and album too,** plus playlists, liked songs and one search for everything.
- **Playlists as files.** Pick a folder, and Crate reads the `.m3u` and `.m3u8` playlists in it and saves yours there too.
- **Backup.** Save your likes, playlists and settings in one file, and get them back on another device.
- **Your colours.** Follow your wallpaper, pick two colours of your own, or go black and white.
- **Fits your screen.** Tablets and phones held sideways get their own layout.
- **Your tabs.** Choose which ones are in the bottom bar, and in what order.

It plays MP3, FLAC, Opus, OGG, M4A, AAC and WAV.

## Installing

1. On your phone, tap **Download for Android** above.
2. Open the downloaded file. If your phone asks, allow your browser to install apps, then go back and tap **Install**.
3. Open Crate and tap **Allow access**. Turn on the switch for Crate, then go back.
4. Tap the folder that holds your music, then **Use this folder**. Crate reads your songs once, which can take a while if you have a lot of them.

**Why does it ask for access to all files?** Android only lets apps read lyrics files with that permission. Crate only looks inside the folders you choose.

**Does your phone say the developer isn't verified?** Google is bringing in this check country by country. [Google explains how to install the app anyway](https://support.google.com/android/answer/17588095). It includes a one-time wait of 24 hours.

**Updating:** download the new version and install it over the old one. Your queue, playlists and settings stay.

## Still being tested

Crate is new and has only been used on one phone so far, a Redmi A5 with Android 15. The tablet layout hasn't been tried on a real tablet yet. If something is off on yours, [tell us what happened](https://github.com/NotAI-fr/crate/issues/new/choose).

## Building it yourself

You need JDK 17 or newer and the Android SDK (platform 37.2).

```
./gradlew testDebugUnitTest assembleRelease
```

The installable file ends up in `app/build/outputs/apk/release/`. To sign it, set
`CRATE_KEYSTORE_PROPERTIES` to the path of your key's properties file. The key for the official
versions is kept outside this repository. A version signed with another key can't install over them.

The plan and the designs are in [`docs/`](docs): the [brief](docs/player-brief.md),
[every screen](docs/final-design.jpg) and the [gestures](docs/gestures.jpg).

## Built with

[Jetpack Compose and Media3](https://developer.android.com/jetpack), [TagLib](https://taglib.org) through
[KyanT0's Android version](https://github.com/Kyant0/taglib), and
[Reorderable](https://github.com/Calvin-LL/Reorderable).

## Licence

Crate is shared under the [GNU General Public License, version 3](LICENSE). You may use, change and share it. If you share your own version, its code has to be open under the same licence.
