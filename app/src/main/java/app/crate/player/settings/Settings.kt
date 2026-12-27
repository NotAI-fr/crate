package app.crate.player.settings

import android.content.SharedPreferences
import androidx.core.content.edit
import app.crate.player.equaliser.EqualiserSettings
import app.crate.player.equaliser.readOutputs
import app.crate.player.equaliser.readPresets
import app.crate.player.equaliser.write
import app.crate.player.library.Library
import app.crate.player.library.PlaylistFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

enum class Colours { MaterialYou, Custom, Monochrome }

enum class Mode { Light, Dark, FollowPhone }

/** Low, Medium and High are from before there were seven, so those names are in saved settings. */
enum class Strength { VeryLow, Low, FairlyLow, Medium, FairlyHigh, High, VeryHigh }

/** A main and a second colour, as red, green and blue in one number: 0xFF8A65. */
data class ColourPair(val main: Int, val second: Int)

/** The strength for each look. Bold black and white says nothing about how strong colours should be. */
data class Strengths(
    val colourDark: Strength = Strength.Medium,
    val colourLight: Strength = Strength.Medium,
    val monochromeDark: Strength = Strength.High,
    val monochromeLight: Strength = Strength.Medium,
) {
    fun of(colours: Colours, dark: Boolean): Strength =
        if (colours == Colours.Monochrome) {
            if (dark) monochromeDark else monochromeLight
        } else {
            if (dark) colourDark else colourLight
        }

    fun with(colours: Colours, dark: Boolean, strength: Strength): Strengths =
        if (colours == Colours.Monochrome) {
            if (dark) copy(monochromeDark = strength) else copy(monochromeLight = strength)
        } else {
            if (dark) copy(colourDark = strength) else copy(colourLight = strength)
        }
}

data class Appearance(
    val colours: Colours = Colours.MaterialYou,
    val mode: Mode = Mode.FollowPhone,
    val pureBlack: Boolean = false,
    val strengths: Strengths = Strengths(),
    val custom: ColourPair = startingPairs.first(),
    val savedPairs: List<ColourPair> = startingPairs,
)

private val startingPairs = listOf(
    ColourPair(0xFF8A65, 0x2A9D8F),
    ColourPair(0xC5F05A, 0x7B5BD6),
    ColourPair(0xF6B537, 0x5A7CFA),
    ColourPair(0xE26DB4, 0x49A8E0),
)

/** How soft the cover behind now playing is. Off leaves the plain background. */
enum class Blur { Off, VerySlight, Slight, Medium, Strong, VeryStrong }

enum class Corners { Square, Slight, Rounded, Round }

enum class BarShape { Wavy, Straight }

enum class InfoLines { Off, One, Two }

enum class RowSize { Compact, Normal, Large }

enum class LyricsSize { Small, Medium, Large, VeryLarge }

enum class LyricsPosition { Left, Centre }

/** How fast and soft the lyrics move on to the next line. */
enum class Glide { Instant, VeryQuick, Quick, Medium, Gentle, VeryGentle, Slowest }

enum class Arranged { List, Grid }

/** The small buttons on now playing, in their order. The last one is next to the title. */
enum class PlayerButton { Shuffle, Repeat, Consume, Like, Lyrics, Queue, Speaker }

/** What a tap on a song in a list does. */
enum class SongTap { PlayFromThere, PlayNext, AddToQueue }

/** What swiping a song in a list does. */
enum class SongSwipe { Queue, Next, Like, Off }

/** How everything looks apart from the colours. Kept apart from those, because new colours redraw every screen. */
data class Details(
    val blur: Blur = Blur.Strong,
    val corners: Corners = Corners.Rounded,
    val bar: BarShape = BarShape.Wavy,
    val info: InfoLines = InfoLines.Two,
    val rows: RowSize = RowSize.Normal,
    val queueCovers: Boolean = true,
    val lyricsSize: LyricsSize = LyricsSize.Large,
    val lyricsPosition: LyricsPosition = LyricsPosition.Left,
    val glide: Glide = Glide.Gentle,
    val tabNames: Boolean = true,
    /** Titles that are too long for their line move along instead of being cut off. */
    val scrollTitles: Boolean = true,
    val folders: Arranged = Arranged.List,
    val library: Arranged = Arranged.List,
    val hiddenButtons: Set<PlayerButton> = emptySet(),
    /** While the lyrics are open. */
    val keepScreenOn: Boolean = false,
    val songTap: SongTap = SongTap.PlayFromThere,
    val swipeRight: SongSwipe = SongSwipe.Queue,
    val swipeLeft: SongSwipe = SongSwipe.Next,
)

/** Evens out how loud songs are, with what their ReplayGain tags say. */
enum class Loudness { Off, PerSong, PerAlbum }

/** What Crate does by itself. */
data class Behaviour(
    val pauseAtZeroVolume: Boolean = false,
    val pauseOnDisconnect: Boolean = true,
    /** Says what just happened, mostly with a way to undo it. */
    val messages: Boolean = true,
    /** Only when disconnecting is what paused the music. */
    val resumeOnReconnect: Boolean = false,
    val loudness: Loudness = Loudness.Off,
    /** For how long the end of a song and the start of the next are heard together. 0 is off. */
    val crossfadeSeconds: Int = 0,
    /** The only thing Crate goes online for. */
    val checkForUpdates: Boolean = true,
    /** Offers versions that GitHub calls a pre-release too. */
    val testVersions: Boolean = false,
    /** Notes on this phone what is played. */
    val keepHistory: Boolean = true,
    /** Adds songs that sound like the last ones when the queue ends. */
    val autoplay: Boolean = true,
    val analyse: Analyse = Analyse.Charging,
    /** How loud Crate's own music is, in percent. 100 is as it is in the files. */
    val volume: Int = 100,
) {
    companion object {
        const val MOST_VOLUME = 150
    }
}

/** When Crate listens to how songs sound, for radio and autoplay. */
enum class Analyse { Charging, Always, Never }

/** What the bottom bar can lead to. */
enum class Tab { Home, Folders, Library, Queue }

/** What can be on Home. */
enum class HomePart { Play, CarryOn, ShuffleAll, Pinned, RecentSongs, RecentAlbums, Liked, Playlists }

/** How something recently added is on Home: all there, behind a button, or folded up. */
enum class RecentAs { List, Button, Dropdown }

data class HomeLayout(
    /** From top to bottom. */
    val parts: List<HomePart> = listOf(
        HomePart.Play, HomePart.CarryOn, HomePart.ShuffleAll, HomePart.Pinned, HomePart.RecentSongs, HomePart.RecentAlbums,
    ),
    /** Below the Play button, other songs to start with. */
    val suggestions: Boolean = false,
    val songs: RecentAs = RecentAs.List,
    val albums: RecentAs = RecentAs.List,
    /** How many Home shows. Everything is behind "Show all". */
    val songCount: Int = 5,
    val albumCount: Int = 3,
) {
    companion object {
        val COUNTS = 3..20
    }
}

/** What the user chose, kept on the phone. */
class Settings(private val saved: SharedPreferences) {
    private val _appearance = MutableStateFlow(readAppearance())
    val appearance: StateFlow<Appearance> = _appearance.asStateFlow()

    private val _details = MutableStateFlow(readDetails())
    val details: StateFlow<Details> = _details.asStateFlow()

    private val _behaviour = MutableStateFlow(readBehaviour())
    val behaviour: StateFlow<Behaviour> = _behaviour.asStateFlow()

    private val _tabs = MutableStateFlow(readTabs())

    /** The tabs in the bottom bar, in order. Never empty. */
    val tabs: StateFlow<List<Tab>> = _tabs.asStateFlow()

    private val _home = MutableStateFlow(readHome())
    val home: StateFlow<HomeLayout> = _home.asStateFlow()

    private val _pinned = MutableStateFlow(readPinned())

    /** Paths of the folders on Home. One that has gone keeps its place, in case it comes back. */
    val pinned: StateFlow<List<String>> = _pinned.asStateFlow()

    private val _equaliser = MutableStateFlow(readEqualiser())
    val equaliser: StateFlow<EqualiserSettings> = _equaliser.asStateFlow()

    fun change(change: Appearance.() -> Appearance) {
        val new = _appearance.value.change()
        _appearance.value = new
        saved.edit {
            putString(COLOURS, new.colours.name)
            putString(MODE, new.mode.name)
            putBoolean(PURE_BLACK, new.pureBlack)
            putString(COLOUR_DARK, new.strengths.colourDark.name)
            putString(COLOUR_LIGHT, new.strengths.colourLight.name)
            putString(MONOCHROME_DARK, new.strengths.monochromeDark.name)
            putString(MONOCHROME_LIGHT, new.strengths.monochromeLight.name)
            putString(CUSTOM, write(listOf(new.custom)))
            putString(PAIRS, write(new.savedPairs))
        }
    }

    fun changeDetails(change: Details.() -> Details) {
        val new = _details.value.change()
        _details.value = new
        saved.edit {
            putString(BLUR, new.blur.name)
            putString(CORNERS, new.corners.name)
            putString(BAR, new.bar.name)
            putString(INFO, new.info.name)
            putBoolean(SCROLL_TITLES, new.scrollTitles)
            putString(ROWS, new.rows.name)
            putBoolean(QUEUE_COVERS, new.queueCovers)
            putString(LYRICS_SIZE, new.lyricsSize.name)
            putString(LYRICS_POSITION, new.lyricsPosition.name)
            putString(GLIDE, new.glide.name)
            putBoolean(TAB_NAMES, new.tabNames)
            putString(FOLDERS, new.folders.name)
            putString(LIBRARY, new.library.name)
            putString(HIDDEN_BUTTONS, new.hiddenButtons.joinToString(" ") { it.name })
            putBoolean(KEEP_SCREEN_ON, new.keepScreenOn)
            putString(SONG_TAP, new.songTap.name)
            putString(SWIPE_RIGHT, new.swipeRight.name)
            putString(SWIPE_LEFT, new.swipeLeft.name)
        }
    }

    fun changeBehaviour(change: Behaviour.() -> Behaviour) {
        val new = _behaviour.value.change()
        _behaviour.value = new
        saved.edit {
            putBoolean(ZERO_VOLUME, new.pauseAtZeroVolume)
            putBoolean(DISCONNECT, new.pauseOnDisconnect)
            putBoolean(MESSAGES, new.messages)
            putBoolean(RECONNECT, new.resumeOnReconnect)
            putString(LOUDNESS, new.loudness.name)
            putString(CROSSFADE, new.crossfadeSeconds.toString())
            putBoolean(UPDATES, new.checkForUpdates)
            putBoolean(TEST_VERSIONS, new.testVersions)
            putBoolean(HISTORY, new.keepHistory)
            putBoolean(AUTOPLAY, new.autoplay)
            putString(ANALYSE, new.analyse.name)
            putString(VOLUME, new.volume.toString())
        }
    }

    fun changeTabs(change: List<Tab>.() -> List<Tab>) {
        val new = _tabs.value.change()
        if (new.isEmpty()) return
        _tabs.value = new
        saved.edit { putString(TABS, new.joinToString(" ") { it.name }) }
    }

    fun changeHome(change: HomeLayout.() -> HomeLayout) {
        val new = _home.value.change()
        _home.value = new
        saved.edit {
            putString(HOME, new.parts.joinToString(" ") { it.name })
            putBoolean(KNOWS_PLAY, true)
            putBoolean(SUGGESTIONS, new.suggestions)
            putString(RECENT_SONGS, new.songs.name)
            putString(RECENT_ALBUMS, new.albums.name)
            putString(SONG_COUNT, new.songCount.toString())
            putString(ALBUM_COUNT, new.albumCount.toString())
        }
    }

    fun changePinned(change: List<String>.() -> List<String>) {
        val new = _pinned.value.change()
        _pinned.value = new
        saved.edit { putString(PINNED, JSONArray(new).toString()) }
    }

    fun changeEqualiser(change: EqualiserSettings.() -> EqualiserSettings) {
        val old = _equaliser.value
        val new = old.change()
        _equaliser.value = new
        saved.edit {
            // Presets are long, and a slider changes the rest many times a second.
            if (new.presets != old.presets) putString(PRESETS, write(new.presets))
            putString(OUTPUTS, write(new.outputs))
            putBoolean(DISTORTION, new.avoidDistortion)
        }
    }

    /** Everything in here by name, for a backup. */
    fun export(): Map<String, Any?> = saved.all - NOT_HERE

    /** Takes over what [export] gave, or nothing at all when that can't be read. Returns whether it worked. */
    fun restore(values: Map<String, Any?>): Boolean {
        val before = export()
        replace(before.keys, values - NOT_HERE)
        try {
            readAll()
            return true
        } catch (e: RuntimeException) {
            // Kinds of values that don't belong there would stop Crate from ever opening again.
            replace(values.keys - NOT_HERE, before)
            readAll()
            return false
        }
    }

    private fun replace(old: Set<String>, new: Map<String, Any?>) = saved.edit {
        old.forEach(::remove)
        for ((name, value) in new) {
            when (value) {
                is Boolean -> putBoolean(name, value)
                is String -> putString(name, value)
            }
        }
    }

    private fun readAll() {
        val appearance = readAppearance()
        val details = readDetails()
        val behaviour = readBehaviour()
        val tabs = readTabs()
        val home = readHome()
        val pinned = readPinned()
        val equaliser = readEqualiser()
        _appearance.value = appearance
        _details.value = details
        _behaviour.value = behaviour
        _tabs.value = tabs
        _home.value = home
        _pinned.value = pinned
        _equaliser.value = equaliser
    }

    private fun readEqualiser() = EqualiserSettings(
        readPresets(saved.getString(PRESETS, null) ?: "[]"),
        readOutputs(saved.getString(OUTPUTS, null) ?: "[]"),
        saved.getBoolean(DISTORTION, true),
    )

    private fun readBehaviour(): Behaviour {
        val start = Behaviour()
        return Behaviour(
            saved.getBoolean(ZERO_VOLUME, start.pauseAtZeroVolume),
            saved.getBoolean(DISCONNECT, start.pauseOnDisconnect),
            saved.getBoolean(MESSAGES, start.messages),
            saved.getBoolean(RECONNECT, start.resumeOnReconnect),
            read(LOUDNESS, start.loudness),
            saved.getString(CROSSFADE, null)?.toIntOrNull()?.coerceIn(0, 10) ?: start.crossfadeSeconds,
            saved.getBoolean(UPDATES, start.checkForUpdates),
            saved.getBoolean(TEST_VERSIONS, start.testVersions),
            saved.getBoolean(HISTORY, start.keepHistory),
            saved.getBoolean(AUTOPLAY, start.autoplay),
            read(ANALYSE, start.analyse),
            saved.getString(VOLUME, null)?.toIntOrNull()?.coerceIn(0, Behaviour.MOST_VOLUME) ?: start.volume,
        )
    }

    private fun readHome(): HomeLayout {
        val start = HomeLayout()
        return HomeLayout(
            // Unlike the bottom bar, Home may be empty.
            parts = saved.getString(HOME, null)?.let { readAll<HomePart>(it) }?.let {
                // Chosen before there was a Play button, so nobody left it out on purpose.
                if (it.isEmpty() || saved.getBoolean(KNOWS_PLAY, false)) it else (listOf(HomePart.Play) + it).distinct()
            } ?: start.parts,
            suggestions = saved.getBoolean(SUGGESTIONS, start.suggestions),
            songs = read(RECENT_SONGS, start.songs),
            albums = read(RECENT_ALBUMS, start.albums),
            songCount = readCount(SONG_COUNT, start.songCount),
            albumCount = readCount(ALBUM_COUNT, start.albumCount),
        )
    }

    private fun readCount(key: String, otherwise: Int) =
        saved.getString(key, null)?.toIntOrNull()?.coerceIn(HomeLayout.COUNTS) ?: otherwise

    private fun readPinned(): List<String> = JSONArray(saved.getString(PINNED, "[]")).let { List(it.length(), it::getString) }

    private fun readTabs(): List<Tab> =
        readAll<Tab>(saved.getString(TABS, null).orEmpty()).ifEmpty { Tab.entries }

    private fun readAppearance(): Appearance {
        val start = Appearance()
        return Appearance(
            colours = read(COLOURS, start.colours),
            mode = read(MODE, start.mode),
            pureBlack = saved.getBoolean(PURE_BLACK, start.pureBlack),
            strengths = Strengths(
                read(COLOUR_DARK, start.strengths.colourDark),
                read(COLOUR_LIGHT, start.strengths.colourLight),
                read(MONOCHROME_DARK, start.strengths.monochromeDark),
                read(MONOCHROME_LIGHT, start.strengths.monochromeLight),
            ),
            custom = saved.getString(CUSTOM, null)?.let(::readPairs)?.firstOrNull() ?: start.custom,
            savedPairs = saved.getString(PAIRS, null)?.let(::readPairs) ?: start.savedPairs,
        )
    }

    private fun readDetails(): Details {
        val start = Details()
        return Details(
            blur = read(BLUR, start.blur),
            corners = read(CORNERS, start.corners),
            bar = read(BAR, start.bar),
            info = read(INFO, start.info),
            scrollTitles = saved.getBoolean(SCROLL_TITLES, start.scrollTitles),
            rows = read(ROWS, start.rows),
            queueCovers = saved.getBoolean(QUEUE_COVERS, start.queueCovers),
            lyricsSize = read(LYRICS_SIZE, start.lyricsSize),
            lyricsPosition = read(LYRICS_POSITION, start.lyricsPosition),
            glide = read(GLIDE, start.glide),
            tabNames = saved.getBoolean(TAB_NAMES, start.tabNames),
            folders = read(FOLDERS, start.folders),
            library = read(LIBRARY, start.library),
            hiddenButtons = readAll<PlayerButton>(saved.getString(HIDDEN_BUTTONS, null).orEmpty()).toSet(),
            keepScreenOn = saved.getBoolean(KEEP_SCREEN_ON, start.keepScreenOn),
            songTap = read(SONG_TAP, start.songTap),
            swipeRight = read(SWIPE_RIGHT, start.swipeRight),
            swipeLeft = read(SWIPE_LEFT, start.swipeLeft),
        )
    }

    private inline fun <reified T : Enum<T>> read(key: String, otherwise: T): T =
        saved.getString(key, null)?.let { name -> enumValues<T>().find { it.name == name } } ?: otherwise

    /** The names in [text], each once, without any that this version doesn't know. */
    private inline fun <reified T : Enum<T>> readAll(text: String): List<T> =
        text.split(" ").mapNotNull { name -> enumValues<T>().find { it.name == name } }.distinct()

    private fun write(pairs: List<ColourPair>) = pairs.joinToString(" ") { "${hex(it.main)}-${hex(it.second)}" }

    private fun readPairs(text: String): List<ColourPair> = text.split(" ").mapNotNull { pair ->
        val (main, second) = pair.split("-").mapNotNull(::colourFrom).takeIf { it.size == 2 } ?: return@mapNotNull null
        ColourPair(main, second)
    }

    private companion object {
        /** Folders are kept with the settings, but others look after them. */
        val NOT_HERE = setOf(Library.ROOTS, Library.IGNORED, PlaylistFiles.FOLDER)

        const val COLOURS = "colours"
        const val MODE = "mode"
        const val PURE_BLACK = "pure black"
        const val COLOUR_DARK = "strength dark"
        const val COLOUR_LIGHT = "strength light"
        const val MONOCHROME_DARK = "strength monochrome dark"
        const val MONOCHROME_LIGHT = "strength monochrome light"
        const val CUSTOM = "custom colours"
        const val PAIRS = "saved pairs"
        const val BLUR = "cover blur"
        const val CORNERS = "cover corners"
        const val BAR = "progress bar"
        const val INFO = "info lines"
        const val SCROLL_TITLES = "scrolling titles"
        const val ROWS = "row size"
        const val QUEUE_COVERS = "covers in the queue"
        const val LYRICS_SIZE = "lyrics size"
        const val LYRICS_POSITION = "lyrics position"
        const val GLIDE = "lyrics scrolling"
        const val TAB_NAMES = "tab names"
        const val FOLDERS = "folders as"
        const val LIBRARY = "library as"
        const val HIDDEN_BUTTONS = "hidden player buttons"
        const val KEEP_SCREEN_ON = "keep screen on"
        const val SONG_TAP = "song tap"
        const val SWIPE_RIGHT = "song swipe right"
        const val SWIPE_LEFT = "song swipe left"
        const val RECONNECT = "resume on reconnect"
        const val LOUDNESS = "even loudness"
        const val CROSSFADE = "crossfade seconds"
        const val UPDATES = "check for updates"
        const val TEST_VERSIONS = "test versions"
        const val HISTORY = "listening history"
        const val AUTOPLAY = "autoplay"
        const val ANALYSE = "analyse"
        const val HOME = "home parts"
        const val SUGGESTIONS = "suggestions on home"
        const val KNOWS_PLAY = "home parts know the play button"
        const val RECENT_SONGS = "recent songs as"
        const val RECENT_ALBUMS = "recent albums as"
        const val SONG_COUNT = "recent songs on home"
        const val ALBUM_COUNT = "recent albums on home"
        const val ZERO_VOLUME = "pause at zero volume"
        const val VOLUME = "own volume"
        const val DISCONNECT = "pause on disconnect"
        const val MESSAGES = "messages"
        const val PRESETS = "equaliser presets"
        const val OUTPUTS = "equaliser outputs"
        const val DISTORTION = "avoid distortion"
        const val TABS = "tabs"
        const val PINNED = "pinned folders"
    }
}

/** Written as #FF8A65. */
fun hex(colour: Int) = "#%06X".format(colour and 0xFFFFFF)

/** Reads #FF8A65, with or without the #. Null when it isn't a colour. */
fun colourFrom(text: String): Int? =
    text.trim().removePrefix("#").takeIf { it.length == 6 && it.all { c -> c in "0123456789abcdefABCDEF" } }?.toInt(16)
