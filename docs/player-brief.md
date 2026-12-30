# Folder-first Android music player: project brief

Written 22 December 2026, at the end of planning. Nothing has been built: there is no code yet. This file and two pictures, `final-design.jpg` (every screen) and `gestures.jpg` (finger movements), are meant to be everything a new project needs.

Three labels are used throughout:

- **Decided**: David said so, or saw it drawn and approved it.
- **Proposed**: suggested during planning and shown or told to David without objection, or a technical choice David hasn't been asked about. Fine to start with, easy to change.
- **Untested**: nobody has checked it on the real phone.

The app has no name yet. David is choosing one. The Android package name can't change later without becoming a different app, so settle the name before the first install.

**Changed since:** the app is called Crate. After trying versions 0.3 and 0.4 on 22 December 2026, David changed parts of the queue, now playing, lyrics and mini player. Those changes are written into section 4 below and marked "changed 22 December". Where they differ from the pictures, this text wins.

## 1. What David wants, and why

David plays local music files, not streaming. On the desktop they use rmpc (a terminal player for MPD) and are very happy with it. Android players are the weak spot: in their words the look is "just mid" and the customisation is poor.

How they listen, which the app is built around:

1. Queue up a whole folder and shuffle it.
2. Maybe play one album.
3. Clear or reshuffle the queue quickly and carry on.

What they asked for:

- Material design with a slight blur, proper Material You colours, and monochrome as a choice.
- Folders as the main way to browse.
- Speed.
- A useful home screen, not "a bunch of weird random tiles".
- Proper tabs for albums, artists, folders, playlists, queue and now playing.
- A good lyrics view, mini player and now playing screen.
- Proper tag support, wide format support, and MPD-style play modes, including consume (songs leave the queue once played).

Their current phone player is Booming Music. They use it because it can queue folders and lets them pick the navigation buttons. **Both must be in this app.**

Why build one: several existing players cover parts of this, but none we checked documented all of it, and none documented automatic consume. That came from store pages, docs, reviews and some screenshots. No player was tested on a phone.

## 2. Working with David

- David doesn't code and is new to git. Use plain language and give exact steps for anything they must do.
- They give quick visual feedback, often as comments on pictures. Show screens early, collect the comments, then redraw once.
- They got lost when several mock-up versions were around. Keep one current picture.
- They dislike bloat and prefer the simplest thing that is easy to maintain.
- Say plainly what was and wasn't tested. Passing tests doesn't mean it works on the phone.

## 3. The phone and the music

| | |
|---|---|
| Phone | Redmi A5, Android 15 Go edition |
| Chip | Unisoc T7250 (slow, entry level) |
| Memory | 3 GB. The "+1 GB" in its settings is storage used as memory, so plan for 3 |
| Screen | 6.88 inch, 720 x 1640, up to 120 Hz |
| Other | microSD slot, headphone jack |
| How music arrives | Syncthing copies it on, so files appear, change and vanish without the app being told |
| Files | Mostly MP3, some with poor or missing tags, and FLAC |
| Lyrics | David has synced lyrics as `.lrc` files on the desktop. **Untested:** whether they are on the phone too |

Not known: the music folder's path, whether it is on the SD card, and how many songs there are.

## 4. Screens

`final-design.jpg` shows all of these. The songs and covers in it are made up. **David approved the layouts of screens 1 to 6. Search and Shuffle all on Home were added afterwards because they asked for them. Screens 7 to 12 were drawn last, after David asked about albums, artists and search, and David then reduced Library to two sections. The picture shows that version. 13 and 14 have small wording changes they asked for, and 15 (choosing tabs) is newly drawn.**

**1. Home** (decided)
- "Carry on listening": the last queue, with a play button.
- "Pinned folders", each row with shuffle and play.
- "Recently added songs", and under it "Recently added albums" as a row of covers (changed 22 December: David asked for these instead of the new folders in the picture).
- One "Shuffle all" button for the whole library (David asked for it).
- Search and settings buttons at the top right (David asked for search).
- Nothing else.
- Built in 0.6. Search joined in 0.8. Five songs and ten albums, the last to arrive first. The date is when the files landed on the phone, not the older date they carry from the computer.

**2 and 3. Folders** (decided)
- Every folder has a folder icon, never only a cover. David could not tell folders from albums when they had covers.
- Subfolders come first under "Folders (36)". Loose songs follow under "Songs in this folder (2)", with numbers and lengths.
- The path is shown as buttons at the top (Music > Released). Tapping one goes up to it.
- Shuffle, Play and Queue buttons act on the whole folder, including subfolders (proposed).
- Every folder row has a visible add-to-queue button and a three-dot menu.
- The playing song is highlighted.

**4. Queue** (decided)
- One plain list: "Playing now", then "Next songs (31)". No album or shuffle headings inside it.
- Every song has an X to remove it and a handle to drag it. The handle has to be held for 300 ms, with a small vibration, because David kept moving songs while scrolling (25 December). The same goes for playlists and the Home & tabs page.
- **Two panes** (asked for 22 December, approved from a mockup): the upcoming songs, and above those the songs already played, dimmed, oldest first. A thin line with a small heading in the middle sits between them and stays in sight from both: "Played (8)" at the top of the upcoming songs, "Up next (10)" at the bottom of the played ones. Pulling a list past its end stretches a little, then snaps over with the same motion as a swiped cover. The line stays straight: the mockup's bending line and stronger bounces were rejected ("omg are they jiggly"). Tapping the line switches too, and tapping a played song plays it again.
- Songs that Consume took out are remembered for the played pane (up to 500), until the queue is cleared or replaced. They are not part of the queue.
- Shuffle, Consume, Repeat and Clear sit at the bottom as a slim row of icons, the same as on now playing and straight on the list's background (changed 22 December: David picked this from pictures over the old taller bar, and over moving the mini player above it).
- The mini player stays in its usual spot here too, below those buttons (changed 22 December: David asked why it was gone and "all the way up there").

**5. Now playing** (decided)
- Nothing at the top of the screen. Only the title and artist sit between the cover and the progress bar.
- Below them, close together: progress bar, previous/play/next, then a row of small buttons (shuffle, repeat, consume, favourite, lyrics, queue).
- Small buttons that are on get a fill in the theme's colour that lets a little of the blurred cover through, with clear gaps between them (changed 27 December: David picked this from pictures over the cover's own colour, to fit the solid rest of Crate, but wanted "a lil transparency").
- Two quiet centred lines at the bottom: `Night Ferry, 2024, track 3 of 12` and `FLAC, 1012 kbps, 44.1 kHz, 16-bit`. A missing tag is left out, never shown as "Unknown".
- Swipe down to close.
- When the cover is swiped, the title, artist, info lines and song length change as soon as the finger lets go, together with the cover (asked for 22 December).
- The queue slides up over the cover, inside now playing, instead of leading to the Queue tab. The title and all buttons stay where they are, so the same button closes it again (changed 22 December: leaving for another screen was "jarring", with the finger having to move a lot). It sits straight on now playing's own background, with the same rows and heading as the Queue tab and no panel shape or colour of its own (0.4's panel looked "out of place").
- Three dots at the right edge of the title's row, in line with the end of the progress bar (changed 22 December), only for things without a button on this screen: Go to folder, Stop after this song, Sleep timer, Song details and Stop. Go to album, Go to artist and Add to playlist joined in 0.7. No share, delete, equaliser or tag editing (agreed 22 December).

**6. Lyrics** (decided, but David was lukewarm: "I guess this looks best")
- Large text in place of the cover, current line in the accent colour. The title, artist, info lines and all buttons stay exactly where they are on now playing (changed 22 December: the lyrics button used to move, and David missed the title).
- Moving to the next line is a slow, soft glide. 0.4 was "a lil too stiff and fast". Since 0.9 there is a setting for it.
- Build only this one view. Check it again with David once it scrolls on the phone.

**Mini player** (decided): flat, full width, the same shade as the tab bar, with a thin progress line on top. Swiping it down stops playback fully: the mini player and the notification go, and the queue and position are kept (asked for 22 December). Until then, the controls on the lock screen and in the notifications keep working, also while paused and after Crate is closed from the recent apps.

**Menus** (changed 22 December: the first ones popped out "at a weird spot with a weird shape and color"): every three-dot menu, and Sort, is a sheet that slides up from the bottom in the colour of the tab bar, with the song or folder it is about at the top.

**Movement** (asked for 22 December: the lack of animations was "jarring", and David wants "overall fluidity"): screens, folders, songs, lyrics, the queue and button states all move or fade, quickly. Play, pause and skip spring back with a small bounce when pressed. David's phone plays animations at double speed, so times in the code look twice as long as they feel.

**7 to 11. Library.** One tab with **two sections at the top: Album artists and Playlists** (decided). A third section for Albums was drawn and David turned it down: albums are reached through their artist.
- **Album artists:** a list grouped by the **album artist** tag, so guests on single songs don't fill it. If that tag is missing, use the artist tag. The round picture is the cover of their newest album, or the artist's own picture when there is one (next point). The app doesn't go online for photos.
- **Pictures of artists** (asked for 23 and 24 December, for after 1.0): a file called `.artist.jpg` in the artist's folder, hidden so that other apps leave it alone, and optional for each artist. `.artist.png`, `.jpeg` and names without the dot work too. Crate keeps a copy, so the picture stays when the file is deleted, and a new file replaces it. The artist's menu has Choose picture and Remove picture. Choices made there, not yet judged by David: a folder belongs to the artist it is named after, or else to whoever made most of the songs in it. A removed picture stays away until there is a new file. Backups have the copies in them (asked for 24 December).
- **One artist** (David liked this view): Shuffle, Play and Queue for everything, their albums newest first, then all their songs. Albums they only guest on could go in an "Appears on" section later.
- **One album** (opened from the artist, search or now playing): cover, artist, year, song count, length and format, then Shuffle, Play, Queue and the numbered songs.
- **Playlists:** "Liked songs" always comes first, then the user's own playlists and "New playlist". David said this section is good.
- Built in 0.7. Choices made there, not yet judged by David: songs without any artist are together under "No artist" at the end of the list. A missing album artist is taken from the other songs of the same record, and "feat." guests are left off. A missing album tag means the folder, unless that folder holds songs by several people. Playlists can be renamed, deleted and reordered by dragging, and a song is in a playlist only once.

**Playlist files and backup** (built for 0.12). David asked on 23 December for reading and making .m3u files, choosing a folder for them, and importing. The rest is proposed, not yet judged by David:
- With a playlist folder chosen, each .m3u or .m3u8 file directly in it is a playlist, and each playlist is a file. New ones are .m3u8. Liked songs aren't a file.
- A file is only written after a change in Crate. Comments, web addresses, repeated songs and songs that aren't on the phone stay in it, and new songs are written the way the rest of the file writes its paths. Without an example, paths are relative to the playlist.
- When a file was changed elsewhere and in Crate at the same time, both versions are kept. When a file is deleted elsewhere, its playlist goes too, unless several playlists are all gone at once. Deleting a playlist in Crate deletes its file, and Undo brings it back.
- Importing copies files from anywhere, several at once if wanted (asked for 25 December). One message or sheet says what came of all of them. Songs are matched by path, then by how the path ends, then by name and length.
- A backup is one file with likes, playlists, listening history, pictures of artists and settings. A switch for each says what goes in, and what comes back when restoring (asked for 24 December). Restoring adds likes, playlists and history and never removes any. Settings, and pictures of the same artists, are replaced. The file is a .zip since then. Older .json backups still work.

**Shuffle** (asked for 24 December, for 1.1). A tap on the shuffle button turns it on or off. Holding it for a moment (220 ms, shorter than elsewhere: David found the usual wait too long) opens a sheet to choose the kind, which every other Shuffle button then uses too. Swiping sideways on the button goes to the next or previous kind at once, for people who know the app:
- **Normal:** fully random.
- **Smart:** full plays and likes make a song come up more, repeated early skips and having just been played make it come up less. Nothing is banned, and at least every fifth song is one that is rarely played, while there are any. What happened 120 days ago counts for half.
- **Fresh:** songs without a known play first, then those heard longest ago, loosely in that order.
- Smart and Fresh keep songs by one artist from following each other and versions of one song ("[v1]", "[v3]") about 15 songs apart, where there is enough else to play. Each version has its own history.
- The icon on the button shows the kind (proposed).

**Liked songs** (David asked for liking, the place is proposed): like with the heart on now playing, by holding the cover, or from the song's menu. Liked songs show a small filled heart in lists. Likes are saved on the phone only. If a file is moved or renamed, try to match it again by its tags, so a Syncthing tidy-up doesn't lose likes.

**12. Search** (asked for, layout proposed): one box for everything, with results under Folders, Albums, Artists and Songs. Results appear while typing, from the saved library.
- Built in 0.8. The search button is at the top right on Home, Folders and Library.
- Choices made there, not yet judged by David: tapping a song plays it straight away and the queue carries on after it, instead of being replaced. Folders, albums and artists show the first few, with "Show all" below. Accents, capitals and apostrophes don't matter, and "acdc" finds AC/DC. Several words narrow it down, also by artist or album. Songs are found by their artist too, after matches in the title. Going back from something that was found leads to the results again.

**13 and 14. Appearance and Custom colours**: see sections 5 and 6.

**15. Bottom bar** (choosing the tabs is decided, the details are proposed): show, hide and reorder up to five tabs from Home, Folders, Library, Queue, Albums, Artists, Playlists and Songs. Albums is an optional extra tab here, a plain cover grid, and is off by default (proposed). Built in 0.6 for the tabs that exist so far: Home, Folders and Queue, and Library since 0.7. At least one always stays. The gear is on Home, or on another tab when Home is hidden.

### Other screen sizes

David asked on 22 December 2026 for Crate to work well on other screens, tablets included, before version 1. An upright phone looks exactly as described above. David approved the pictures of the rest on the same day. `Arrangement.kt` holds the sizes at which things change.

- **Phone held sideways, and tablets:** the tabs are in a bar on the left, in the same colour. Swiping up and down along it moves between tabs. Settings call it "Side bar". The mini player stays at the bottom, next to it.
- **Lists** show folders, artists, playlists, search results and songs with covers in two or three columns when each still gets as much room as on a phone. Numbered songs and the queue stay in one column, because their order matters.
- **A wide tablet** keeps now playing open on the right, with the same layout and gestures as on the phone, instead of a mini player. Lyrics and the queue open inside it. It goes away on Stop. "Full screen" in its three-dot menu makes it fill the screen.
- **Tablets** also get bigger covers.
- **Now playing held sideways:** the cover and the buttons are both in the middle from top to bottom, with the same room before, between and after them (asked for 22 December: the first version sat too low). Only very small phones have less room at the sides than in between.
- **Low screens:** the info lines at the bottom of now playing give way before any button does. Menus scroll.

### Gestures

David asked for swipes for "adding, removing, liking etc" and left the choice open, so this set is proposed except where marked. They then said liking by swipe isn't important, so it was dropped. `gestures.jpg` shows them. **A swipe is always a shortcut: every action also has a visible button or a menu entry.** Adding and removing show a short "Undo" (see Messages in section 6).

| Where | Gesture | What it does |
|---|---|---|
| Folder or song row | Swipe right | Add to the end of the queue (**decided**). Artist, album and playlist rows do the same |
| Folder row | Swipe left | Pin to Home, or unpin (**decided**) |
| Song row | Swipe left | Play next |
| Queue row | Swipe either way | Remove from the queue |
| Queue | Pull down at the top / up at the bottom | Switch to the played songs / back to the upcoming ones |
| Now playing cover | Swipe left / right | Next / previous song |
| Now playing cover | Tap | Switch to lyrics. Tapping the lyrics brings the cover back (**decided**, David asked for it) |
| Now playing cover | Press and hold | Like, or unlike. Same as the heart button |
| Now playing | Swipe up / down | Slide the queue up / close the queue, then now playing |
| Shuffle button | Swipe left / right | Next / previous kind of shuffle, and turns shuffle on. Holding the button opens the same choices |
| Mini player | Swipe left / right | Next / previous song |
| Mini player | Swipe up | Open now playing |
| Mini player | Swipe down | Stop fully, keeping the queue (**decided**) |
| Tab bar | Swipe sideways, or up and down when it is at the side | Move between tabs |

- Swiping sideways on a page does not change tabs, because it would clash with swiping rows.
- Android's own back gesture starts at both screen edges, so rows must not react to swipes that begin there. **Untested** on the phone.
- Android's swipe home starts at the bottom edge. Now playing ignores swipes that begin there or up to 40 dp above it, and the tab bar ignores those that begin where Android listens. A swipe that Android takes over halfway, or that goes more across than along, changes nothing. A quick swipe up opens the queue only after 32 dp (30 December: David kept opening the queue by accident).
- Don't add a double-tap on the cover. The app would have to wait after every tap to see if a second one follows, so lyrics would open late.
- Because a tap on the lyrics goes back to the cover, tapping a line can't also jump to that part of the song. The lyrics button in the row does the same switch.
- The queue opened from now playing shows the same list as the Queue tab, without the song that is playing and the mode buttons, because those are already on that screen. Pulling its list down leads to the played songs, so the queue closes by swiping down on the title or buttons, with the queue button, or by pulling the played songs down at their top. Without played songs, pulling the list down closes it.

### Rejected, so don't bring back

- A queue split under album and shuffle headings.
- A progress bar floating alone in the middle of the screen.
- Buttons or info at the top of now playing, or controls above the progress bar.
- The mini player as a rounded card in a lighter shade.
- Swiping as the only visible way to queue a folder. David was confused by a picture of a half-swiped row. Swipes are back as shortcuts, but the button stays, and normal screens must never be drawn mid-swipe.
- A now playing screen with big, spread-out song details.
- Three other lyrics views: text over the cover, small centred text, and two lines under the title.
- Plain grey bars and buttons in the coloured themes. Use tinted ones.
- Catppuccin and Gruvbox themes in the app ("nobody uses those").
- Blue-tinted greys in monochrome, and black buttons as the light default.
- The word "cool" in the monochrome description, and "Two colours" as a theme name.
- A home screen of mixes, recaps or suggestions.
- An Albums section inside Library.

Complaints about other players to avoid: a hidden queue, a back button that doesn't go back, slow animations, and artist or album names you can't tap. On now playing, the title, artist and info lines should lead to the artist, album and folder (proposed).

## 5. Colours

Three choices, each in light and dark (decided):

| Name in the app | Text under it | What it does |
|---|---|---|
| Material You | Follows your wallpaper | Android's wallpaper colours |
| Custom | Pick your own colours | The user picks two colours |
| Monochrome | Black and white | Neutral greys only |

**Custom:** the main colour is for the play button, progress bar and highlights. The second is for bars, folder icons and softer buttons. Any colour can be picked, with a live preview, a swap button and saved pairs. If a colour would be hard to read, darken or lighten it until it is readable.

The mock-ups worked it out like this, where "mix A with 7% B" is a straight RGB mix:

| Role | Dark | Light |
|---|---|---|
| Surface | #0C0D10 with 7% second | #FBFBFD with 5% second |
| Primary | main, mixed towards white until contrast with the surface is 6 | main, mixed towards black until contrast is 5.2 |
| On primary | primary with 82% black | white |
| Primary container | second with 50% #0C0D10 | second with 66% white |
| On primary container | second with 82% white | second with 76% black |

**Built in 0.5 (22 December):** all three choices, light, dark or follow phone, pure black, the strength slider, and the Custom screen with any colour, swap and saved pairs. Low and High for Material You and Custom weren't in the pictures, so David hasn't judged them yet. Where the main colour is hard to read on a soft button or the playing row, normal text colour is used there.

**Default:** Material You, following the phone's light or dark mode (decided 22 December. David first asked for Monochrome, then went back to Material You because many people have colourful wallpapers).

**Strength slider** (idea decided, defaults set at the end of planning and David has been told):
- In Material You and Custom it sets how much colour spreads into the bars and background. Default medium, which is what the picture shows. Low and high were described but never drawn.
- In Monochrome it sets how bold the black and white are. **Default high in dark, medium in light.**
- Light and dark each remember their own strength.

Monochrome values. Every grey must be a true grey (equal red, green and blue):

| Role | Dark low | Dark medium | Dark high | Light low | Light medium | Light high |
|---|---|---|---|---|---|---|
| Primary | #C9C9C9 | #F2F2F2 | **#FFFFFF** | #666666 | **#454545** | #000000 |
| On primary | #1E1E1E | #121212 | **#0A0A0A** | #FFFFFF | **#FFFFFF** | #FFFFFF |
| Primary container | #505050 | #424242 | **#333333** | #CACACA | **#D6D6D6** | #D2D2D2 |
| On primary container | #E4E4E4 | #FFFFFF | **#FFFFFF** | #2B2B2B | **#2A2A2A** | #000000 |
| Surface | #262626 | #141414 | **#090909** | #E9E9E9 | **#F5F5F5** | #FFFFFF |
| Highest surface | #4A4A4A | #353535 | **#2A2A2A** | #C6C6C6 | **#CDCDCD** | #CFCFCF |
| Text | #D6D6D6 | #E4E4E4 | **#F4F4F4** | #333333 | **#262626** | #0A0A0A |
| Dim text | #ABABAB | #A0A0A0 | **#A6A6A6** | #5A5A5A | **#5C5C5C** | #575757 |

In all themes, bars are the surface with 42% primary container, and soft buttons are the surface with 62%.

By calculation, normal and dim text reach a contrast of at least 4.5 in all six monochrome versions. The weakest pair is the accent on a soft button in light low, at 3.9, so use normal text colour there.

## 6. Appearance settings

David asked for "a good amount" of these. The list is proposed. It was shown to them and they raised no objection beyond names and colours.

Built in 0.5: colours, light/dark/follow phone, pure black and strength. Built in 0.9: everything else in the list below. The Settings screen (gear on Folders) also holds the music folders and two switches David asked for on 22 December: pause when the volume reaches zero (off at first) and pause when headphones or Bluetooth disconnect (on at first).

- **Overall:** colours, light/dark/follow phone, pure black background, strength, cover blur.
- **Now playing:** cover corner rounding, wavy or straight progress bar, info at the bottom (off, one line, two lines).
- **Lists:** row size, covers in the queue on or off.
- **Lyrics:** text size, left or centred, and how fast and soft they scroll (asked for 22 December).
- **Bottom bar:** tab names on or off, choose and reorder tabs.

Choices made in 0.9, not yet judged by David. Everything starts as it looked in 0.8:
- Cover blur is off (plain background), slight, or strong (as before). Off also gives the small buttons the theme's own colour.
- Cover corners are square, slight, rounded or very round. They only change now playing.
- One info line is the album line, or the file line when the song has no album.
- Row size also changes the covers and icons in the rows, but not the text.
- Lyrics scroll quick, gentle (as before) or very gentle. Very gentle speeds up a little when lines follow each other quickly, so it doesn't fall behind.

**Messages** (asked for 22 December: the bars at the bottom stayed "way too long", in "an annoying spot"): a small pill at the top of the screen, as wide as its text, for 1.5 seconds, or 2.5 with an Undo button. A tap sends it away. One switch in the settings turns them off. Two still show then: a song that can't be played, and Undo after deleting a playlist, because a playlist can't be brought back any other way. The place and the times are proposed.

### The settings since 0.13

David asked for "a settings overhaul" and approved a clickable mockup of it on 23 December 2026, so this replaces the older lists above where they differ. Seven pages: Look, Home & tabs, Now playing, Lyrics, Playback, Queue & gestures, Music & backup. Each has an arrow back beside its title. Where there is room, the list of pages stays open on the left. The open page is always one column, with names on the left and what to choose on the right when it is wide.

- **Home & tabs:** two separate panels, one for what is on Home and one for the tabs. Only the tabs have icons. Recently added songs and albums can each be a list, a button that opens a page, or a dropdown. Liked songs and Playlists can be added.
- **More steps** (asked for): seven for strength and for lyrics scrolling, and six for cover blur.
- **Now playing:** any of the six small buttons can be hidden. Hidden ones move to the three dots.
- **Lists:** Folders and Library as a list or a grid of covers. In a grid, holding a cover opens its menu.
- **Gestures:** a tap on a song plays from there, plays it next, or adds it to the queue. Each swipe direction adds to the queue, plays next, likes, or does nothing. Folders keep their own swipes.
- **Playback:** start again when Bluetooth reconnects (only when disconnecting paused it), even loudness from ReplayGain tags (it can only make songs quieter, never louder), and crossfade up to 10 seconds.
- **Equaliser apps** (promised 25 December) are told when music starts and when it is stopped, not at every pause. The player for the crossfade shares the main one's audio session, so an equaliser covers both.
- **Updates:** Crate looks at GitHub when it is opened, at most every 12 hours. A card on Home offers the new version. After Later it is only in the settings. The download is checked against GitHub's checksum, and Android asks before installing.

Everything new starts as Crate worked before, except the update check, which starts on.

## 7. How playback should behave

The features are decided. The exact rules are proposed, so confirm them by letting David try them.

- **Shuffle** reorders the upcoming songs in the visible queue, so "Next songs" is always the true order. The playing song stays put. Tapping again turns it off and puts the upcoming songs back in their normal order (changed 22 December: David never asked for a second tap to reshuffle).
- **Consume** removes a song once it finishes or is skipped. Going back past a consumed song is not possible, so "previous" restarts the current one.
- **Repeat** cycles off, all, one. Decide what repeat all means while consume is on. Suggestion: consume wins.
- **Single** (stop after this song) is in the three-dot menu on now playing. It works once, then switches itself off.
- **Clear** empties the queue, with a short undo.
- **Play on a folder** replaces the queue. **Queue** adds to the end. "Play next" goes in the menu.
- **Album, then back to the shuffle:** play an album while the current queue waits, then bring that queue back. David chose this for their desktop player. Offered for the phone, no answer yet.
- The queue, position and modes survive the app being closed or the phone restarting.
- Library order follows disc and track numbers, then a natural file name order.

## 8. Technical plan (proposed)

**Basics:** a native Android app in its own repository. Kotlin, Jetpack Compose with Material 3, and Google's Media3 for playback. Media3's latest stable version was [1.11.1](https://developer.android.com/jetpack/androidx/releases/media3) when checked. Look up current versions when starting.

**Playback:** Media3 ExoPlayer inside a `MediaSessionService`, which gives the notification, lock screen, headset and Bluetooth controls. Keep one source of truth for the queue. Consume isn't built into the player as a mode, so the app removes items itself.

**Formats:** MP3, FLAC, Opus, OGG, M4A/AAC and WAV first, using [what Media3 supports](https://developer.android.com/media/media3/exoplayer/supported-formats). Add its FFmpeg extension only if David has files that need it, since it makes builds harder.

**Reading files and `.lrc`:** this shapes the whole app, so settle it first.
- The normal music permission covers audio files. Google's docs say [other files, such as text, need a different route](https://developer.android.com/training/data-storage/shared/media), so expect `.lrc` files not to be readable with it.
- Option A: ["All files access"](https://developer.android.com/training/data-storage/manage-all-files). Direct file paths, simple and works with `.lrc`. Google Play restricts it, which only matters if the app is ever published there.
- Option B: the user picks the music folder in Android's folder picker. Less access, but it may be slow for large folders.
- Suggestion: A, as this is a personal app. Explain to David what the permission means.

**Library:** scan the chosen folder and keep the results in a small on-device database (Room). On opening, show the saved library at once, then rescan in the background and only re-read files whose size or date changed. Ignore Syncthing's temporary files and its `.stfolder` and `.stversions` folders.

**Tags:** needs title, artist, album, album artist, several artists, disc, track number and total, year, embedded cover and lyrics. TagLib is the usual library for this. One ready-made Android version is [io.github.kyant0:taglib](https://central.sonatype.com/artifact/io.github.kyant0/taglib) (Apache 2.0). It was found but not tried. When tags are missing, use the file name as the title and the folder as the album.

**Covers and blur:** embedded cover first, then an image in the folder such as `cover.jpg`. Make small thumbnails once and save them. For the blur, make one small blurred picture per song and stretch it. Never blur live on this phone.

**Lyrics:** a `.lrc` next to the song with the same name first, then embedded lyrics. Unsynced lyrics show as plain scrolling text. No internet lookups in the first version.

**Speed on 3 GB:** lists load only what's on screen, no heavy work while scrolling, small images. Judge speed on release builds on the Redmi, because debug builds of Compose apps are much slower.

**Privacy:** no accounts, ads or tracking. Since 0.13, Crate goes online for one thing: looking at its GitHub releases for a new version (David said yes on 23 December 2026). It has an off switch.

### Building and installing

- **Cloud builds need one setting.** Android's build tools and Google's libraries download from `dl.google.com`. The cloud environment used for planning blocked that address (`maven.google.com` redirects to it). It has to be added to the allowed sites of whichever environment builds the app. Building through GitHub Actions is another route.
- **Signing key.** Make one key early and keep it safe, never in the repository. If it is lost, updates can't install over the old app.
- **Installing.** Google is introducing [developer verification](https://android-developers.googleblog.com/2026/03/android-developer-verification.html?hl=en), which will affect apps installed outside the store. It describes a free account for hobbyists (up to 20 devices) and a one-time "advanced flow" with a one-day wait. Installing by USB cable with ADB was also reported as still allowed. Check what currently applies in David's country before giving them steps.

## 9. First version

Goal: David can use it instead of Booming Music for a few days.

**In:** choosing the music folder and scanning it; Folders; Queue with shuffle, consume, repeat, clear, remove and drag; now playing; lyrics from `.lrc`; mini player; swipe to add, play next or remove; the now playing and mini player gestures, except liking; notification and headset controls; the three colour choices in light and dark; remembering the queue.

**Next:** Home with Shuffle all, Library (album artists, playlists, liked songs), search (built in 0.8), choosing tabs, the remaining gestures, and the rest of the appearance settings (built in 0.9).

**Later, only if wanted:** a home screen widget, an equaliser, tag editing, and a local listening log for a future stats app. The log idea was offered and David hasn't answered. Streaming and Last.fm are not part of this app.

Note that choosing tabs is one of the two reasons David uses Booming, so it should come early in the second round. Until then, the first version's tab bar only needs Folders and Queue.

### Suggested order

1. An almost empty app that builds and installs on the Redmi. This proves the build, signing and install steps.
2. On that same build, check the unknowns in section 10.
3. Scanning and the Folders screen with David's real music.
4. Playback, queue and modes.
5. Now playing, mini player and lyrics.
6. Colours, then a few days of real use.

## 10. Still untested

1. Whether the Redmi A5 gives its wallpaper colours to apps. Searching found no clear answer. If it doesn't, work them out from the wallpaper, or from the cover.
2. Whether `.lrc` files are on the phone, and where the music folder is.
3. How fast scanning and scrolling are with David's real library.
4. Whether the phone's battery saving stops playback in the background.
5. How the lyrics feel when they scroll.
6. How the colours look on the phone's own screen. They were only judged on a computer.
7. Whether the swipes feel right and don't clash with Android's back gesture.
8. Whether the chosen tag library reads all of David's files properly.

## 11. Questions for David

1. What is the app called?
2. Is anything annoying about Booming Music that this should fix? Asked before, no answer yet.
3. Should "album, then back to the shuffle" be in it?
