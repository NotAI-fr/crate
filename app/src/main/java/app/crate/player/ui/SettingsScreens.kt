package app.crate.player.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.settings.Appearance
import app.crate.player.settings.Behaviour
import app.crate.player.settings.ColourPair
import app.crate.player.settings.Colours
import app.crate.player.settings.Details
import app.crate.player.settings.Mode
import app.crate.player.settings.Strength
import app.crate.player.settings.Tab
import kotlin.math.roundToInt

/** The settings screens, and which one the button at the top of each leads back to. */
enum class SettingsPage(val label: String, val above: SettingsPage?) {
    All("Settings", null),
    Appearance("Appearance", All),
    CustomColours("Custom", Appearance),
    BottomBar("Bottom bar", All),
    MusicFolders("Music folders", All),
    PlaylistsAndBackup("Playlists and backup", All);

    /** The bar with the tabs isn't always at the bottom. */
    val title: String
        @Composable get() = if (this == BottomBar) tabBarName else label

    val depth: Int get() = 1 + (above?.depth ?: 0)
}

val tabBarName: String
    @Composable get() = if (LocalArrangement.current.sideTabs) "Side bar" else "Bottom bar"

/**
 * What every settings screen shares: a way up at the top, a large title, and room to scroll. Where lists
 * have several columns, the parts that start with a [SectionTitle] are divided over two.
 */
@Composable
fun SettingsFrame(page: SettingsPage, onUp: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        SettingsWayUp(page, onUp)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SettingsTitle(page)
            Sections(if (LocalArrangement.current.columns > 1) 2 else 1, content)
        }
    }
}

/** Below each other in one or two columns, in reading order, with the columns about as high as each other. */
@Composable
private fun Sections(columns: Int, content: @Composable () -> Unit) = Layout(content, Modifier.fillMaxWidth()) { measurables, constraints ->
    val width = constraints.maxWidth / columns
    val rows = measurables.map { it.measure(Constraints(maxWidth = width)) }
    val heights = rows.map { it.height }
    // The first row of the second column. It has to be a title, because rows stay with theirs.
    val split = if (columns == 1) {
        rows.size
    } else {
        rows.indices.filter { it > 0 && measurables[it].layoutId == SECTION }
            .minByOrNull { maxOf(heights.take(it).sum(), heights.drop(it).sum()) } ?: rows.size
    }
    layout(constraints.maxWidth, maxOf(heights.take(split).sum(), heights.drop(split).sum())) {
        var y = 0
        rows.forEachIndexed { index, row ->
            if (index == split) y = 0
            row.placeRelative(if (index < split) 0 else width, y)
            y += row.height
        }
    }
}

@Composable
fun SettingsWayUp(page: SettingsPage, onUp: () -> Unit) =
    Row(Modifier.height(56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        TrailButton(page.above?.label ?: "Back", if (page.above == null) "Leave the settings" else "Go up", onUp)
    }

@Composable
fun SettingsTitle(page: SettingsPage) = Text(
    page.title,
    Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
    style = MaterialTheme.typography.headlineMedium,
    fontWeight = FontWeight.SemiBold,
)

@Composable
fun AllSettingsScreen(
    appearance: Appearance,
    behaviour: Behaviour,
    tabs: List<Tab>,
    musicFolders: Int,
    ignoredFolders: Int,
    playlistFolder: String?,
    onBehaviour: (Behaviour.() -> Behaviour) -> Unit,
    onOpen: (SettingsPage) -> Unit,
    onUp: () -> Unit,
) = SettingsFrame(SettingsPage.All, onUp) {
    Spacer(Modifier.height(8.dp))
    ItemRow(
        title = "Appearance",
        subtitle = "${appearance.colours.label}, ${appearance.mode.label.replaceFirstChar(Char::lowercase)}",
        onClick = { onOpen(SettingsPage.Appearance) },
        leading = { IconTile(R.drawable.ic_palette) },
    )
    ItemRow(
        title = tabBarName,
        subtitle = tabs.joinToString(", ") { it.label },
        onClick = { onOpen(SettingsPage.BottomBar) },
        leading = { IconTile(R.drawable.ic_bottom_bar) },
    )
    ItemRow(
        title = "Music folders",
        subtitle = (if (musicFolders == 1) "1 folder" else "$musicFolders folders") +
            if (ignoredFolders > 0) ", $ignoredFolders ignored" else "",
        onClick = { onOpen(SettingsPage.MusicFolders) },
        leading = { IconTile(R.drawable.ic_folder_filled) },
    )
    ItemRow(
        title = "Playlists and backup",
        subtitle = if (playlistFolder == null) "Playlist files, back up and restore" else "Saved in ${playlistFolder.substringAfterLast('/')}",
        onClick = { onOpen(SettingsPage.PlaylistsAndBackup) },
        leading = { IconTile(R.drawable.ic_playlist) },
    )
    SectionTitle("Pause the music when")
    SwitchRow("The volume reaches zero", null, behaviour.pauseAtZeroVolume) {
        onBehaviour { copy(pauseAtZeroVolume = it) }
    }
    SwitchRow("Headphones or Bluetooth disconnect", null, behaviour.pauseOnDisconnect) {
        onBehaviour { copy(pauseOnDisconnect = it) }
    }
    SectionTitle("Messages")
    SwitchRow("Pop-up messages", "Such as \"Added to the queue\", with an Undo button", behaviour.messages) {
        onBehaviour { copy(messages = it) }
    }
}

private val Colours.label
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

private val Mode.label
    get() = when (this) {
        Mode.Light -> "Light"
        Mode.Dark -> "Dark"
        Mode.FollowPhone -> "Follow phone"
    }

@Composable
fun AppearanceScreen(
    appearance: Appearance,
    onChange: (Appearance.() -> Appearance) -> Unit,
    details: Details,
    onDetails: (Details.() -> Details) -> Unit,
    onCustomColours: () -> Unit,
    onUp: () -> Unit,
) = SettingsFrame(SettingsPage.Appearance, onUp) {
    val dark = appearance.isDark()
    SectionTitle("Colours")
    Column(Modifier.selectableGroup()) {
        Colours.entries.forEach { choice ->
            val chosen = choice == appearance.colours
            ItemRow(
                title = choice.label,
                subtitle = choice.explanation,
                modifier = Modifier.semantics { selected = chosen },
                highlighted = chosen,
                onClick = {
                    onChange { copy(colours = choice) }
                    if (choice == Colours.Custom) onCustomColours()
                },
                leading = { ColoursOf(choice, appearance, dark) },
            ) { RadioButton(chosen, onClick = null, Modifier.padding(end = 16.dp)) }
        }
    }
    SectionTitle("Light or dark")
    TitledChoices("Mode", Mode.entries, appearance.mode, Mode::label) { onChange { copy(mode = it) } }
    SwitchRow("Pure black background", "In dark mode", appearance.pureBlack) { onChange { copy(pureBlack = it) } }
    val strength = appearance.strengths.of(appearance.colours, dark)
    StepSlider(
        title = "Strength",
        subtitle = if (appearance.colours == Colours.Monochrome) {
            "How bold the black and white are"
        } else {
            "Colour in the bars and background"
        },
        choices = Strength.entries,
        chosen = strength,
        label = Strength::words,
    ) { onChange { copy(strengths = strengths.with(colours, dark, it)) } }
    DetailSettings(details, onDetails)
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

@Composable
fun SwitchRow(title: String, subtitle: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    val colours = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(on, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 60.dp)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, color = colours.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.width(16.dp))
        Switch(
            on,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colours.onPrimary,
                checkedTrackColor = colours.primary,
                uncheckedThumbColor = colours.onSurfaceVariant,
                uncheckedTrackColor = colours.soft,
                uncheckedBorderColor = colours.soft,
            ),
        )
    }
}

@Composable
fun <T> TitledChoices(title: String, choices: List<T>, chosen: T, label: (T) -> String, onChoose: (T) -> Unit) =
    Column(Modifier.padding(horizontal = 20.dp)) {
        Text(title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge)
        Choices(choices, chosen, label, onChoose)
    }

/** A joined row of buttons, of which one is chosen. */
@Composable
fun <T> Choices(choices: List<T>, chosen: T, label: (T) -> String, onChoose: (T) -> Unit) {
    val colours = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        choices.forEachIndexed { index, choice ->
            val on = choice == chosen
            val background by animateColorAsState(if (on) colours.primary else colours.soft, label = "background")
            val content by animateColorAsState(if (on) colours.onPrimary else colours.onSurface, label = "text")
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(joined(start = index == 0, end = index == choices.lastIndex))
                    .background(background)
                    .clickable(role = Role.RadioButton) { onChoose(choice) }
                    .semantics { selected = on },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(choice),
                    color = content,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A slider with a few fixed stops, drawn like the progress bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> StepSlider(
    title: String,
    subtitle: String?,
    choices: List<T>,
    chosen: T,
    label: (T) -> String,
    onChoose: (T) -> Unit,
) = Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
    val colours = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(label(chosen), color = colours.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
    if (subtitle != null) Text(subtitle, color = colours.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    val last = choices.lastIndex
    val slider = remember { SliderState(choices.indexOf(chosen).toFloat(), steps = last - 1, trackRange = 0f..last.toFloat()) }
    SideEffect { slider.value = choices.indexOf(chosen).toFloat() }
    Slider(
        state = slider,
        onValueChange = { value -> choices[value.roundToInt()].let { if (it != chosen) onChoose(it) } },
        modifier = Modifier.graspable().fillMaxWidth().height(44.dp).semantics {
            contentDescription = title
            stateDescription = label(chosen)
        },
        thumb = { GraspableThumb() },
        track = {
            val at = choices.indexOf(chosen) / last.toFloat()
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                val line = 4.dp.toPx()
                val middle = size.height / 2
                val mark = line / 2 + (size.width - line) * at
                drawLine(colours.soft, Offset(mark, middle), Offset(size.width - line / 2, middle), line, StrokeCap.Round)
                drawLine(colours.primary, Offset(line / 2, middle), Offset(mark, middle), line, StrokeCap.Round)
                for (stop in 0..last) {
                    val x = line / 2 + (size.width - line) * stop / last
                    drawCircle(if (x <= mark) colours.primary else colours.onSurfaceVariant, line, Offset(x, middle))
                }
                drawRoundRect(colours.primary, Offset(mark - line / 2, 0f), Size(line, size.height), CornerRadius(line / 2))
            }
        },
    )
}
