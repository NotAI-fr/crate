package app.crate.player.settings

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

enum class Colours { MaterialYou, Custom, Monochrome }

enum class Mode { Light, Dark, FollowPhone }

enum class Strength { Low, Medium, High }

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

/** When Crate pauses by itself. */
data class Behaviour(
    val pauseAtZeroVolume: Boolean = false,
    val pauseOnDisconnect: Boolean = true,
)

/** What the bottom bar can lead to. */
enum class Tab { Home, Folders, Library, Queue }

/** What the user chose, kept on the phone. */
class Settings(private val saved: SharedPreferences) {
    private val _appearance = MutableStateFlow(readAppearance())
    val appearance: StateFlow<Appearance> = _appearance.asStateFlow()

    private val _behaviour = MutableStateFlow(
        Behaviour().let {
            Behaviour(
                saved.getBoolean(ZERO_VOLUME, it.pauseAtZeroVolume),
                saved.getBoolean(DISCONNECT, it.pauseOnDisconnect),
            )
        },
    )
    val behaviour: StateFlow<Behaviour> = _behaviour.asStateFlow()

    private val _tabs = MutableStateFlow(readTabs())

    /** The tabs in the bottom bar, in order. Never empty. */
    val tabs: StateFlow<List<Tab>> = _tabs.asStateFlow()

    private val _pinned = MutableStateFlow(
        JSONArray(saved.getString(PINNED, "[]")).let { List(it.length(), it::getString) },
    )

    /** Paths of the folders on Home. One that has gone keeps its place, in case it comes back. */
    val pinned: StateFlow<List<String>> = _pinned.asStateFlow()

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

    fun changeBehaviour(change: Behaviour.() -> Behaviour) {
        val new = _behaviour.value.change()
        _behaviour.value = new
        saved.edit {
            putBoolean(ZERO_VOLUME, new.pauseAtZeroVolume)
            putBoolean(DISCONNECT, new.pauseOnDisconnect)
        }
    }

    fun changeTabs(change: List<Tab>.() -> List<Tab>) {
        val new = _tabs.value.change()
        if (new.isEmpty()) return
        _tabs.value = new
        saved.edit { putString(TABS, new.joinToString(" ") { it.name }) }
    }

    fun changePinned(change: List<String>.() -> List<String>) {
        val new = _pinned.value.change()
        _pinned.value = new
        saved.edit { putString(PINNED, JSONArray(new).toString()) }
    }

    private fun readTabs(): List<Tab> =
        saved.getString(TABS, null).orEmpty().split(" ").mapNotNull { name -> Tab.entries.find { it.name == name } }
            .ifEmpty { Tab.entries }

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

    private inline fun <reified T : Enum<T>> read(key: String, otherwise: T): T =
        saved.getString(key, null)?.let { name -> enumValues<T>().find { it.name == name } } ?: otherwise

    private fun write(pairs: List<ColourPair>) = pairs.joinToString(" ") { "${hex(it.main)}-${hex(it.second)}" }

    private fun readPairs(text: String): List<ColourPair> = text.split(" ").mapNotNull { pair ->
        val (main, second) = pair.split("-").mapNotNull(::colourFrom).takeIf { it.size == 2 } ?: return@mapNotNull null
        ColourPair(main, second)
    }

    private companion object {
        const val COLOURS = "colours"
        const val MODE = "mode"
        const val PURE_BLACK = "pure black"
        const val COLOUR_DARK = "strength dark"
        const val COLOUR_LIGHT = "strength light"
        const val MONOCHROME_DARK = "strength monochrome dark"
        const val MONOCHROME_LIGHT = "strength monochrome light"
        const val CUSTOM = "custom colours"
        const val PAIRS = "saved pairs"
        const val ZERO_VOLUME = "pause at zero volume"
        const val DISCONNECT = "pause on disconnect"
        const val TABS = "tabs"
        const val PINNED = "pinned folders"
    }
}

/** Written as #FF8A65. */
fun hex(colour: Int) = "#%06X".format(colour and 0xFFFFFF)

/** Reads #FF8A65, with or without the #. Null when it isn't a colour. */
fun colourFrom(text: String): Int? =
    text.trim().removePrefix("#").takeIf { it.length == 6 && it.all { c -> c in "0123456789abcdefABCDEF" } }?.toInt(16)
