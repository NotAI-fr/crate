package app.crate.player.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.equaliser.Equaliser
import app.crate.player.equaliser.builtInPresets

/** Where music is heard, how loud, and how it sounds. Opens over now playing. */
@Composable
fun SoundPanel(equaliser: Equaliser, onAll: () -> Unit, onClosed: () -> Unit) {
    val output by equaliser.current.collectAsState()
    val behaviour by equaliser.behaviour.collectAsState()
    val state by equaliser.state.collectAsState()
    val tuning = state.tuning(output.key)
    var choosing by remember { mutableStateOf(false) }
    BottomSheet(
        onClosed,
        header = {
            Column {
                ItemRow(output.name, "Playing here, tap to change", onClick = equaliser.chooseOutput, leading = { IconTile(output.kind.icon) }) { Leads() }
                VolumeSlider(behaviour.volume, equaliser::setVolume)
            }
        },
    ) { close ->
        Column(Modifier.animateContentSize()) {
            if (choosing) {
                SectionTitle("Preset")
                for (preset in state.presets + builtInPresets) {
                    SheetRow(preset.name, R.drawable.ic_preset, chosen = preset.name == state.find(tuning.preset).name) {
                        equaliser.choose(output.key, preset.name)
                        choosing = false
                    }
                }
                return@Column
            }
            SwitchRow("Equaliser", null, tuning.on) { equaliser.switch(output.key, it) }
            ItemRow(state.find(tuning.preset).name, "Preset", onClick = { choosing = true }, leading = { IconTile(R.drawable.ic_preset) }) { Leads() }
            ToneSliders(tuning) { equaliser.tune(output.key, it) }
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                BigButton("Full equaliser", R.drawable.ic_settings, RoundedCornerShape(16.dp)) {
                    equaliser.show(output.key)
                    close(onAll)
                }
            }
        }
    }
}
