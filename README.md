<div align="center">

<img src="docs/pictures/icon.svg" width="112" alt="">

# Crate

a not stupid android music player.

<a href="https://github.com/NotAI-fr/crate/releases/latest/download/crate.apk"><img src="docs/pictures/download.svg" width="260" alt="Download the newest version for Android"></a>

Android 12 or newer · [what's new](CHANGELOG.md)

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

## Features

Features marked **1.0** are finished but not in the download yet. They come with the next version.

**Playing**
- Shuffle, play or queue a whole folder, album, artist or playlist
- A queue you can reorder, with the songs you've already played above it
- Consume: songs leave the queue once they've played
- Repeat, stop after this song, and a sleep timer
- Crossfade, and even loudness from ReplayGain tags
- Pause when headphones disconnect or the volume reaches zero
- Smart shuffle (more of what you enjoy) and Fresh shuffle (what you haven't heard in a while) · **1.0**
- Song radio and autoplay: songs of yours that sound alike, worked out on your phone · **1.0**

**Your music**
- Browse by folder, or by album artist, with one search for everything
- Pin folders to Home, and ignore the ones you don't want to see
- New, changed and deleted files show up while Crate is open
- Synced lyrics from `.lrc` files or inside the song, and plain ones from `.txt` files too
- Liked songs, and playlists that can be kept as `.m3u8` files
- Listening history, with import from Last.fm
- Backup of your likes, playlists, history and settings in one file
- Pictures for artists, from `.artist.jpg` in their folder or chosen in the app · **1.0**

**Your look**
- Colours from your wallpaper, two of your own, or black and white
- Choose what's on Home, which tabs you see, and what tapping and swiping a song does
- Lists or grids, cover blur and corners, lyrics size and scrolling
- Its own layout for tablets and phones held sideways

It plays MP3, FLAC, Opus, OGG, M4A, AAC and WAV.

## Gestures

Most of these are shortcuts for something that also has a button or a menu.

| Where | Do this | What happens |
|---|---|---|
| Song | Swipe right / left | Add to queue / play next (you can change both) |
| Folder | Swipe right / left | Add to queue / pin to Home |
| Artist, album or playlist | Swipe right | Add to queue |
| Song in the queue | Swipe either way | Remove it |
| Queue | Pull down at the top | See the songs you've already played |
| Mini player | Swipe left / right | Next / previous song |
| Mini player | Swipe up / down | Open now playing / stop |
| Cover on now playing | Swipe left / right | Next / previous song |
| Cover on now playing | Tap / hold | Lyrics / like |
| Now playing | Swipe up / down | Open the queue / close |
| Shuffle button | Hold, or swipe sideways | Choose the kind of shuffle · **1.0** |
| Tabs | Swipe along them | Next or previous tab |
| Player beside the lists (tablets) | Push it off the right edge | Stop |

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
