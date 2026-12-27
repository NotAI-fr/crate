package app.crate.player.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.crate.player.R
import app.crate.player.equaliser.Equaliser
import app.crate.player.history.History
import app.crate.player.library.Library
import app.crate.player.library.PlaylistFiles
import app.crate.player.library.isInsideAny
import app.crate.player.radio.Sounds
import app.crate.player.settings.Settings
import app.crate.player.settings.SongTap
import app.crate.player.settings.Tab
import app.crate.player.updates.Updates
import kotlin.math.roundToInt

/** The settings screens, and which one the arrow at the top of each leads back to. */
enum class SettingsPage(val title: String, @DrawableRes val icon: Int, val above: SettingsPage?) {
    All("Settings", R.drawable.ic_settings, null),
    Look("Look", R.drawable.ic_palette, All),
    CustomColours("Custom colours", R.drawable.ic_palette, Look),
    HomeAndTabs("Home & tabs", R.drawable.ic_home_filled, All),
    NowPlaying("Now playing", R.drawable.ic_note, All),
    Lyrics("Lyrics", R.drawable.ic_lyrics, All),
    Playback("Playback", R.drawable.ic_play, All),
    Equaliser("Equaliser", R.drawable.ic_equaliser, Playback),
    Bands("Advanced", R.drawable.ic_equaliser, Equaliser),
    Presets("Presets", R.drawable.ic_preset, Equaliser),
    Devices("Devices", R.drawable.ic_volume, Equaliser),
    QueueAndGestures("Queue & gestures", R.drawable.ic_queue, All),
    MusicAndBackup("Music & backup", R.drawable.ic_folder_filled, All);

    val depth: Int get() = 1 + (above?.depth ?: 0)

    /** Whether it is [page] or was opened from there. */
    fun isIn(page: SettingsPage): Boolean = this == page || above?.isIn(page) == true
}

/** What the settings screens show and change. */
class SettingsParts(
    val settings: Settings,
    val library: Library,
    val files: PlaylistFiles,
    val history: History,
    val sounds: Sounds,
    val equaliser: Equaliser,
    val updates: Updates,
    val transfers: Transfers,
    val announce: Announce,
    /** Also when messages are switched off. */
    val insist: Announce,
    val onPickFolder: (Picking) -> Unit,
    val onTabs: (List<Tab>.() -> List<Tab>) -> Unit,
)

/** The list of settings on the left and the open page on the right, for a wide screen. */
@Composable
fun SettingsBeside(page: SettingsPage, parts: SettingsParts, onOpen: (SettingsPage) -> Unit, onLeave: () -> Unit) = Row(Modifier.fillMaxSize()) {
    Box(Modifier.width(300.dp)) { AllSettings(parts, open = page, onOpen, onLeave) }
    val screens = rememberSaveableStateHolder()
    AnimatedContent(
        page,
        Modifier.weight(1f),
        transitionSpec = { slideTowards(if (targetState > initialState) 1 else -1) },
        label = "settings page",
    ) { shown ->
        screens.SaveableStateProvider(shown.name) {
            // The other pages are always within reach on the left.
            SettingsScreen(shown, parts, onOpen, if (shown.above == SettingsPage.All) null else ({ onOpen(shown.above!!) }))
        }
    }
}

@Composable
fun SettingsScreen(page: SettingsPage, parts: SettingsParts, onOpen: (SettingsPage) -> Unit, onUp: (() -> Unit)?) {
    if (page == SettingsPage.All) return AllSettings(parts, open = null, onOpen, onUp)
    SettingsFrame(page.title, onUp) {
        when (page) {
            SettingsPage.All -> Unit
            SettingsPage.Look -> LookSettings(parts.settings) { onOpen(SettingsPage.CustomColours) }
            SettingsPage.CustomColours -> CustomColoursSettings(parts.settings, parts.announce)
            SettingsPage.HomeAndTabs -> HomeAndTabsSettings(parts.settings, parts.onTabs)
            SettingsPage.NowPlaying -> NowPlayingSettings(parts.settings)
            SettingsPage.Lyrics -> LyricsSettings(parts.settings)
            SettingsPage.Playback -> PlaybackSettings(parts.settings, parts.sounds, parts.equaliser) { onOpen(SettingsPage.Equaliser) }
            SettingsPage.Equaliser -> EqualiserSettings(parts.equaliser, parts.announce, onOpen)
            SettingsPage.Bands -> BandSettings(parts.equaliser, parts.announce)
            SettingsPage.Presets -> PresetSettings(parts.equaliser, parts.announce, parts.insist, parts.transfers.askPresets)
            SettingsPage.Devices -> DeviceSettings(parts.equaliser, parts.announce) { onOpen(SettingsPage.Equaliser) }
            SettingsPage.QueueAndGestures -> QueueAndGesturesSettings(parts.settings)
            SettingsPage.MusicAndBackup -> MusicAndBackupSettings(parts)
        }
    }
}

/** Whether a page has room for the names of settings on the left and what to choose on the right. */
val LocalWidePage = compositionLocalOf { false }

/** What every page shares: a way up and the title on one line, and one column that scrolls. */
@Composable
fun SettingsFrame(title: String, onUp: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTop(title, onUp)
        BoxWithConstraints(Modifier.weight(1f)) {
            CompositionLocalProvider(LocalWidePage provides (maxWidth >= 640.dp)) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), content = content)
            }
        }
    }

/** A large title, with an arrow in front of it when there is somewhere to go back to. */
@Composable
fun ScreenTop(title: String, onUp: (() -> Unit)?) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = if (onUp == null) 20.dp else 4.dp, end = 20.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (onUp != null) SymbolButton(R.drawable.ic_back, "Back", onClick = onUp)
    Text(
        title,
        Modifier.semantics { heading() },
        // The longest ones get a little smaller instead of taking a second line.
        autoSize = TextAutoSize.StepBased(minFontSize = 20.sp, maxFontSize = 28.sp),
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Every page with what is chosen there. [open] is the one beside this list, if there is one. */
@Composable
private fun AllSettings(parts: SettingsParts, open: SettingsPage?, onOpen: (SettingsPage) -> Unit, onUp: (() -> Unit)?) {
    val appearance by parts.settings.appearance.collectAsState()
    val details by parts.settings.details.collectAsState()
    val tabs by parts.settings.tabs.collectAsState()
    val home by parts.settings.home.collectAsState()
    val roots by parts.library.roots.collectAsState()
    val ignored = ignoredInside(parts.library)
    val songs by parts.library.songs.collectAsState()
    SettingsFrame(SettingsPage.All.title, onUp) {
        UpdateCard(parts.updates, onHome = false)
        for (page in SettingsPage.entries.filter { it.above == SettingsPage.All }) {
            val chosen = open?.isIn(page) == true
            ItemRow(
                title = page.title,
                subtitle = when (page) {
                    SettingsPage.Look -> "${appearance.colours.label}, ${appearance.mode.label.lowercase()}"
                    SettingsPage.HomeAndTabs ->
                        "${count(home.parts.size, "part")} on Home, ${count(tabs.size, "tab")}"
                    SettingsPage.NowPlaying -> "Cover, buttons, progress bar"
                    SettingsPage.Lyrics -> "${details.lyricsSize.words} text, ${details.glide.words.lowercase()} scrolling"
                    SettingsPage.Playback -> "Pausing, equaliser, crossfade"
                    SettingsPage.QueueAndGestures -> when (details.songTap) {
                        SongTap.PlayFromThere -> "Tap plays from there"
                        SongTap.PlayNext -> "Tap plays next"
                        SongTap.AddToQueue -> "Tap adds to the queue"
                    }
                    SettingsPage.MusicAndBackup -> listOfNotNull(
                        folders(roots.size),
                        ignored.size.takeIf { it > 0 }?.let { "$it ignored" },
                        songs(songs?.size ?: 0),
                    ).joinToString(", ")
                    else -> ""
                },
                modifier = if (open == null) Modifier else Modifier.semantics { selected = chosen },
                highlighted = chosen,
                onClick = { onOpen(page) },
                leading = { IconTile(page.icon) },
            )
        }
    }
}

/** The ignored folders that are in a music folder. The others have no effect. */
@Composable
fun ignoredInside(library: Library): List<String> {
    val roots by library.roots.collectAsState()
    val all by library.ignored.collectAsState()
    return remember(roots, all) { all.filter { isInsideAny(it, roots) } }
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
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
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
                uncheckedTrackColor = colours.empty,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

/** One of a few, with what they mean. */
@Composable
fun RadioRow(title: String, subtitle: String, chosen: Boolean, leading: (@Composable () -> Unit)? = null, more: (@Composable () -> Unit)? = null, onChoose: () -> Unit) = ItemRow(
    title = title,
    subtitle = subtitle,
    modifier = Modifier.semantics {
        selected = chosen
        role = Role.RadioButton
    },
    highlighted = chosen,
    onClick = onChoose,
    leading = leading,
) {
    RadioButton(chosen, onClick = null, Modifier.padding(end = if (more == null) 16.dp else 0.dp))
    more?.invoke()
}

/** The name of a setting, and below it or on the right where it is chosen. */
@Composable
fun Setting(title: String, subtitle: String?, value: String?, control: @Composable () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val about = @Composable {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (value != null) Text(value, color = colours.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        if (subtitle != null) Text(subtitle, color = colours.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
    if (LocalWidePage.current) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { about() }
            Spacer(Modifier.width(24.dp))
            Box(Modifier.width(400.dp)) { control() }
        }
    } else {
        Column(Modifier.padding(horizontal = 20.dp).padding(top = 8.dp)) {
            about()
            control()
        }
    }
}

@Composable
fun <T> TitledChoices(title: String, choices: List<T>, chosen: T, label: (T) -> String, subtitle: String? = null, onChoose: (T) -> Unit) =
    Setting(title, subtitle, null) { Choices(choices, chosen, label, onChoose) }

/** A joined row of buttons, of which one is chosen. */
@Composable
fun <T> Choices(choices: List<T>, chosen: T, label: (T) -> String, onChoose: (T) -> Unit, small: Boolean = false) {
    val colours = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(vertical = if (small) 4.dp else 8.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        choices.forEachIndexed { index, choice ->
            val on = choice == chosen
            val background by animateColorAsState(if (on) colours.primary else colours.soft, label = "background")
            val content by animateColorAsState(if (on) colours.onPrimary else colours.onSurface, label = "text")
            Box(
                Modifier
                    .weight(1f)
                    .height(if (small) 36.dp else 44.dp)
                    .clip(joined(start = index == 0, end = index == choices.lastIndex))
                    .background(background)
                    .clickable(role = Role.RadioButton) { onChoose(choice) }
                    .semantics { selected = on },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(choice),
                    color = content,
                    style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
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
) = Setting(title, subtitle, label(chosen)) {
    val colours = MaterialTheme.colorScheme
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
                drawLine(colours.empty, Offset(mark, middle), Offset(size.width - line / 2, middle), line, StrokeCap.Round)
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
