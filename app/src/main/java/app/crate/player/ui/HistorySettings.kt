package app.crate.player.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.crate.player.R

@Composable
fun HistorySettings(parts: SettingsParts) {
    val behaviour by parts.settings.behaviour.collectAsState()
    val plays by parts.history.count.collectAsState(0)
    var clearing by rememberSaveable { mutableStateOf(false) }

    SectionTitle("Listening history")
    SwitchRow("Remember what I play", "Which songs, when and for how long. Smart and Fresh shuffle use it. Only kept on this device and in your backups.", behaviour.keepHistory) {
        parts.settings.changeBehaviour { copy(keepHistory = it) }
    }
    ItemRow("Import from Last.fm", "From a .csv or .json file", onClick = parts.transfers.askHistory, leading = { IconTile(R.drawable.ic_down) })
    ItemRow(
        "Clear listening history", if (plays == 0) "Nothing in it yet" else "${count(plays, "play")} in it",
        onClick = { if (plays > 0) clearing = true }, leading = { IconTile(R.drawable.ic_delete) },
    )

    if (clearing) {
        BottomSheet(
            onClosed = { clearing = false },
            header = { SheetHeader("Clear your listening history?", count(plays, "play")) { IconTile(R.drawable.ic_delete) } },
        ) { close ->
            Explanation("This includes what you imported, and can't be undone. Your likes and playlists stay.")
            Row(Modifier.padding(horizontal = 20.dp)) {
                BigButton("Clear", R.drawable.ic_delete, CircleShape, main = true, onClick = {
                    close {
                        parts.history.clear()
                        parts.announce("Listening history cleared", null)
                    }
                })
            }
        }
    }
}
