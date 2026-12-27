package app.crate.player.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.equaliser.Equaliser
import app.crate.player.radio.Sounds
import app.crate.player.settings.Appearance
import app.crate.player.settings.Arranged
import app.crate.player.settings.BarShape
import app.crate.player.settings.Blur
import app.crate.player.settings.ColourPair
import app.crate.player.settings.Colours
import app.crate.player.settings.Corners
import app.crate.player.settings.Glide
import app.crate.player.settings.InfoLines
import app.crate.player.settings.Loudness
import app.crate.player.settings.LyricsPosition
import app.crate.player.settings.LyricsSize
import app.crate.player.settings.Mode
import app.crate.player.settings.PlayerButton
import app.crate.player.settings.RowSize
import app.crate.player.settings.Settings
import app.crate.player.settings.SongSwipe
import app.crate.player.settings.SongTap
import app.crate.player.settings.Strength
import kotlin.math.abs

val Colours.label
    get() = when (this) {
        Colours.MaterialYou -> "Material You"
        Colours.Custom -> "Custom"
        Colours.Monochrome -> "Monochrome"
    }

private val Colours.explanation
    get() = when (this) {
        Colours.MaterialYou -> "Follows your wallpaper"
        Colours.Custom -> "Pick your own colours"
        Colours.Monochrome -> "Black and white"
    }

val Mode.label
    get() = when (this) {
        Mode.Light -> "Light"
        Mode.Dark -> "Dark"
        Mode.FollowPhone -> "Follow phone"
    }

@Composable
fun LookSettings(settings: Settings, onCustomColours: () -> Unit) {
    val appearance by settings.appearance.collectAsState()
    val details by settings.details.collectAsState()
    val dark = appearance.isDark()
    SectionTitle("Colours")
    Column(Modifier.selectableGroup()) {
        Colours.entries.forEach { choice ->
            RadioRow(choice.label, choice.explanation, choice == appearance.colours, { ColoursOf(choice, appearance, dark) }) {
                settings.change { copy(colours = choice) }
                if (choice == Colours.Custom) onCustomColours()
            }
        }
    }
    SectionTitle("Light or dark")
    TitledChoices("Mode", Mode.entries, appearance.mode, Mode::label) { settings.change { copy(mode = it) } }
    SwitchRow("Pure black background", "In dark mode", appearance.pureBlack) { settings.change { copy(pureBlack = it) } }
    StepSlider(
        title = "Strength",
        subtitle = if (appearance.colours == Colours.Monochrome) "How bold the black and white are" else "Colour in the bars and background",
        choices = Strength.entries,
        chosen = appearance.strengths.of(appearance.colours, dark),
        label = Strength::words,
    ) { settings.change { copy(strengths = strengths.with(colours, dark, it)) } }
    SectionTitle("Lists")
    TitledChoices("Folders", Arranged.entries, details.folders, Arranged::name) { settings.changeDetails { copy(folders = it) } }
    TitledChoices("Library", Arranged.entries, details.library, Arranged::name) { settings.changeDetails { copy(library = it) } }
    TitledChoices("Row size", RowSize.entries, details.rows, RowSize::name) { settings.changeDetails { copy(rows = it) } }
    SwitchRow("Scroll long titles", "Turn off to cut them short instead", details.scrollTitles) {
        settings.changeDetails { copy(scrollTitles = it) }
    }
}

/** Two overlapping circles in the colours that a choice would bring. */
@Composable
private fun ColoursOf(choice: Colours, appearance: Appearance, dark: Boolean) {
    val context = LocalContext.current
    val example = remember(choice, dark, appearance, context) {
        if (choice == Colours.Custom) {
            colourOf(appearance.custom.main) to colourOf(appearance.custom.second)
        } else {
            schemeFor(appearance.copy(colours = choice), dark, context).let {
                it.primary to if (choice == Colours.Monochrome) it.surfaceContainerHighest else it.primaryContainer
            }
        }
    }
    TwoCircles(example.first, example.second)
}

fun colourOf(rgb: Int) = Color(0xFF000000 or rgb.toLong())

@Composable
fun TwoCircles(pair: ColourPair) = TwoCircles(colourOf(pair.main), colourOf(pair.second))

@Composable
private fun TwoCircles(main: Color, second: Color) {
    // A thin edge keeps a colour visible that is the same as what is behind it.
    val edge = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
    Canvas(Modifier.size(width = 44.dp, height = 28.dp)) {
        val radius = size.height / 2
        for ((colour, x) in listOf(second to size.width - radius, main to radius)) {
            drawCircle(edge, radius, Offset(x, radius))
            drawCircle(colour, radius - 1.dp.toPx(), Offset(x, radius))
        }
    }
}

private val Corners.label get() = if (this == Corners.Round) "Very round" else name

private val InfoLines.label
    get() = when (this) {
        InfoLines.Off -> "Off"
        InfoLines.One -> "One line"
        InfoLines.Two -> "Two lines"
    }

@Composable
fun NowPlayingSettings(settings: Settings) {
    val details by settings.details.collectAsState()
    SectionTitle("Cover")
    StepSlider("Cover corners", null, Corners.entries, details.corners, Corners::label) { settings.changeDetails { copy(corners = it) } }
    StepSlider("Cover blur", "The soft cover behind now playing", Blur.entries, details.blur, Blur::words) {
        settings.changeDetails { copy(blur = it) }
    }
    SectionTitle("Buttons")
    Explanation("Tap to show or hide. Hidden ones move to the three dots.")
    PlayerButtons(details.hiddenButtons) { button ->
        settings.changeDetails { copy(hiddenButtons = if (button in hiddenButtons) hiddenButtons - button else hiddenButtons + button) }
    }
    SectionTitle("Details")
    TitledChoices("Progress bar", BarShape.entries, details.bar, BarShape::name) { settings.changeDetails { copy(bar = it) } }
    TitledChoices("Info at the bottom", InfoLines.entries, details.info, InfoLines::label) { settings.changeDetails { copy(info = it) } }
}

/** The small buttons of now playing, coloured in while they are shown there. */
@Composable
private fun PlayerButtons(hidden: Set<PlayerButton>, onToggle: (PlayerButton) -> Unit) {
    val colours = MaterialTheme.colorScheme
    val perRow = if (LocalWidePage.current) PlayerButton.entries.size else 4
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
        PlayerButton.entries.chunked(perRow).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { button ->
                    val shown = button !in hidden
                    val background by animateColorAsState(if (shown) colours.primary else colours.soft, label = "background")
                    val content by animateColorAsState(if (shown) colours.onPrimary else colours.onSurfaceVariant, label = "content")
                    Column(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 68.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(background)
                            .toggleable(shown, role = Role.Checkbox) { onToggle(button) },
                        Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                        Alignment.CenterHorizontally,
                    ) {
                        Symbol(button.icon, tint = content)
                        Text(button.name, color = content, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
                // Those in a shorter row are as wide as the rest.
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun LyricsSettings(settings: Settings) {
    val details by settings.details.collectAsState()
    SectionTitle("Text")
    StepSlider("Text size", null, LyricsSize.entries, details.lyricsSize, LyricsSize::words) { settings.changeDetails { copy(lyricsSize = it) } }
    TitledChoices("Position", LyricsPosition.entries, details.lyricsPosition, LyricsPosition::name) {
        settings.changeDetails { copy(lyricsPosition = it) }
    }
    SectionTitle("While reading")
    StepSlider("Scrolling", "How the lyrics move on to the next line", Glide.entries, details.glide, Glide::words) {
        settings.changeDetails { copy(glide = it) }
    }
    SwitchRow("Keep the screen on", "Only while the lyrics are open", details.keepScreenOn) { settings.changeDetails { copy(keepScreenOn = it) } }
}

private val crossfades = listOf(0, 2, 4, 6, 8, 10)

@Composable
fun PlaybackSettings(settings: Settings, sounds: Sounds, equaliser: Equaliser, onEqualiser: () -> Unit) {
    val equalised by equaliser.state.collectAsState()
    val output by equaliser.current.collectAsState()
    val behaviour by settings.behaviour.collectAsState()
    SectionTitle("Pause the music when")
    SwitchRow("The volume reaches zero", null, behaviour.pauseAtZeroVolume) { settings.changeBehaviour { copy(pauseAtZeroVolume = it) } }
    SwitchRow("Headphones or Bluetooth disconnect", null, behaviour.pauseOnDisconnect) {
        settings.changeBehaviour { copy(pauseOnDisconnect = it) }
    }
    SectionTitle("Start again when")
    SwitchRow("Bluetooth reconnects", "Only if disconnecting paused it", behaviour.resumeOnReconnect) {
        settings.changeBehaviour { copy(resumeOnReconnect = it) }
    }
    SectionTitle("Sound")
    ItemRow("Equaliser", describe(equalised.outputs[output.key], equalised), onClick = onEqualiser, leading = { IconTile(R.drawable.ic_equaliser) }) { Leads() }
    TitledChoices("Even loudness", Loudness.entries, behaviour.loudness, Loudness::words, "Uses the ReplayGain tags in your files") {
        settings.changeBehaviour { copy(loudness = it) }
    }
    StepSlider(
        "Crossfade", "Blends the end of a song into the next", crossfades,
        crossfades.minBy { abs(it - behaviour.crossfadeSeconds) }, { if (it == 0) "Off" else "$it seconds" },
    ) { settings.changeBehaviour { copy(crossfadeSeconds = it) } }
    if (sounds.works) RadioSettings(settings, sounds)
}

@Composable
fun QueueAndGesturesSettings(settings: Settings) {
    val details by settings.details.collectAsState()
    val behaviour by settings.behaviour.collectAsState()
    SectionTitle("Tapping a song")
    Column(Modifier.selectableGroup()) {
        SongTap.entries.forEach { tap ->
            val (title, explanation) = when (tap) {
                SongTap.PlayFromThere -> "Plays from there" to "The rest of the list comes after it"
                SongTap.PlayNext -> "Plays it next" to "After the song that's playing now"
                SongTap.AddToQueue -> "Adds it to the queue" to "At the end"
            }
            RadioRow(title, explanation, tap == details.songTap) { settings.changeDetails { copy(songTap = tap) } }
        }
    }
    SectionTitle("Swiping a song")
    TitledChoices("To the right", SongSwipe.entries, details.swipeRight, SongSwipe::name) { settings.changeDetails { copy(swipeRight = it) } }
    TitledChoices("To the left", SongSwipe.entries, details.swipeLeft, SongSwipe::name) { settings.changeDetails { copy(swipeLeft = it) } }
    Explanation("Folders keep theirs: right adds to the queue, left pins.")
    SectionTitle("Queue")
    SwitchRow("Covers in the queue", "Turn off for plain text rows", details.queueCovers) { settings.changeDetails { copy(queueCovers = it) } }
    SwitchRow("Pop-up messages", "Such as \"Added to the queue\", with an Undo button", behaviour.messages) {
        settings.changeBehaviour { copy(messages = it) }
    }
}
