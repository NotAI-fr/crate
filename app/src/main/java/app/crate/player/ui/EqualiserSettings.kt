package app.crate.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.equaliser.Equaliser
import app.crate.player.equaliser.EqualiserSettings
import app.crate.player.equaliser.KnownOutput
import app.crate.player.equaliser.OutputKind
import app.crate.player.equaliser.builtInPresets

/** What the pages are about: one output, and all that is set for it. */
private class Shown(val known: KnownOutput, val connected: Boolean, val state: EqualiserSettings) {
    val key = known.output.key
    val tuning = known.tuning
    val preset = state.find(tuning.preset)
}

@Composable
private fun shown(equaliser: Equaliser): Shown {
    val state by equaliser.state.collectAsState()
    val current by equaliser.current.collectAsState()
    val key by equaliser.shown.collectAsState()
    return Shown(state.outputs[key] ?: KnownOutput(current), key == current.key, state)
}

/** "On, Warm", for a line below the name of something. */
fun describe(known: KnownOutput?, state: EqualiserSettings) =
    if (known?.tuning?.on == true) "On, ${state.find(known.tuning.preset).name}" else "Off"

@Composable
fun EqualiserSettings(equaliser: Equaliser, announce: Announce, onOpen: (SettingsPage) -> Unit) {
    val shown = shown(equaliser)
    SwitchRow("Equaliser", if (shown.tuning.on) "Turn off to hear the difference" else "Off for this device", shown.tuning.on) { equaliser.switch(shown.key, it) }
    ItemRow(
        shown.known.output.name,
        if (shown.connected) "Playing here" else "Not in use now",
        onClick = { onOpen(SettingsPage.Devices) },
        leading = { IconTile(shown.known.output.kind.icon) },
    ) { Leads() }
    ItemRow(shown.preset.name, "Preset", onClick = { onOpen(SettingsPage.Presets) }, leading = { IconTile(R.drawable.ic_preset) }) { Leads() }
    CurvePicture(shown.tuning, shown.preset)
    ToneSliders(shown.tuning) { equaliser.tune(shown.key, it) }
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(3.dp)) {
        BigButton("Reset", null, joined(start = true), enabled = shown.tuning.isChanged) { announce("Back to ${shown.preset.name}", equaliser.reset(shown.key)) }
        BigButton("Advanced", R.drawable.ic_equaliser, joined(end = true)) { onOpen(SettingsPage.Bands) }
    }
    Explanation("Do you also use an equaliser app, such as Wavelet? Then turn one of the two off, or you hear both.", Modifier.padding(top = 12.dp))
}

@Composable
fun BandSettings(equaliser: Equaliser, announce: Announce) {
    val shown = shown(equaliser)
    var naming by rememberSaveable { mutableStateOf(false) }
    Explanation("Low sounds on the left, high on the right. Drag a slider up for more of it, down for less.")
    BandSliders(shown.tuning, shown.preset, { index, db -> equaliser.tune(shown.key) { withBand(index, db, shown.preset) } })
    SwitchRow("Avoid distortion", "Turns the music down a little when something is boosted", shown.state.avoidDistortion, equaliser::avoidDistortion)
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(3.dp)) {
        BigButton("Reset", null, joined(start = true), enabled = shown.tuning.isChanged) { announce("Back to ${shown.preset.name}", equaliser.reset(shown.key)) }
        BigButton("Save as preset", R.drawable.ic_add, joined(end = true), main = true) { naming = true }
    }
    if (naming) {
        val own = shown.preset !in builtInPresets
        val name = remember { shown.state.freeName(if (own) shown.preset.name else shown.known.output.name) }
        NameSheet("New preset", "From the sliders as they are now", R.drawable.ic_equaliser, name, "Save", { naming = false }) { chosen ->
            val replaces = shown.state.presets.any { it.name == chosen }
            announce(if (replaces) "Replaced $chosen" else "Saved $chosen", equaliser.save(shown.key, chosen))
        }
    }
}

@Composable
fun PresetSettings(equaliser: Equaliser, announce: Announce, insist: Announce, onImport: () -> Unit) {
    val shown = shown(equaliser)
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    SectionTitle("Yours")
    for (preset in shown.state.presets) {
        val chosen = preset.name == shown.preset.name
        RadioRow(preset.name, "", chosen, { IconTile(R.drawable.ic_preset) }, more = {
            MoreMenu("More for ${preset.name}", { SheetHeader(preset.name, "Preset") { IconTile(R.drawable.ic_preset) } }) {
                listOf(
                    MenuEntry("Rename", R.drawable.ic_edit) { renaming = preset.name },
                    // Can't be made again by hand, so there is always a way back.
                    MenuEntry("Delete", R.drawable.ic_delete) { insist("Deleted ${preset.name}", equaliser.delete(preset.name)) },
                )
            }
        }) { equaliser.choose(shown.key, preset.name) }
    }
    ItemRow("Import preset files", "AutoEq and Wavelet .txt files", onClick = onImport, leading = { IconTile(R.drawable.ic_add) })
    SectionTitle("Built in")
    for (preset in builtInPresets) {
        RadioRow(preset.name, "", preset.name == shown.preset.name, { IconTile(R.drawable.ic_preset) }) { equaliser.choose(shown.key, preset.name) }
    }
    renaming?.let { old ->
        NameSheet("Rename preset", old, R.drawable.ic_edit, old, "Rename", { renaming = null }) { name ->
            if (name != old) announce("Renamed", equaliser.rename(old, name))
        }
    }
}

@Composable
fun DeviceSettings(equaliser: Equaliser, announce: Announce, onChosen: () -> Unit) {
    val state by equaliser.state.collectAsState()
    val current by equaliser.current.collectAsState()
    val key by equaliser.shown.collectAsState()
    @Composable
    fun Device(known: KnownOutput) {
        val output = known.output
        ItemRow(
            output.name,
            if (known.tuning.on) state.find(known.tuning.preset).name else "Equaliser off",
            highlighted = output.key == key,
            onClick = {
                equaliser.show(output.key)
                onChosen()
            },
            leading = { IconTile(output.kind.icon) },
        ) {
            if (output.key != current.key && output.kind != OutputKind.Speaker) {
                MoreMenu("More for ${output.name}", { SheetHeader(output.name, describe(known, state)) { IconTile(output.kind.icon) } }) {
                    listOf(MenuEntry("Forget", R.drawable.ic_delete) { announce("Forgot ${output.name}", equaliser.forget(output.key)) })
                }
            } else {
                Leads()
            }
        }
    }
    Explanation("Each one keeps its own equaliser. Crate switches when you connect it.")
    SectionTitle("In use now")
    Device(state.outputs[current.key] ?: KnownOutput(current))
    val others = state.outputs.values.filter { it.output.key != current.key }
    if (others.isNotEmpty()) SectionTitle("Others")
    others.forEach { Device(it) }
    Explanation(
        "New ones appear here once Crate has played through them. Anything in a headphone jack counts as \"Wired earphones\", because your device can't tell which pair it is.",
        Modifier.padding(top = 12.dp),
    )
}
