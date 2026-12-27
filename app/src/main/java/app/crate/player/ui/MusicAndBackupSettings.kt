package app.crate.player.ui

import android.os.Environment
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.ScanState

private const val PROJECT = "https://github.com/NotAI-fr/crate"

/** A folder as people know it, without the way Android writes the phone's own storage. */
private fun place(path: String): String {
    val phone = Environment.getExternalStorageDirectory().path
    return if (path.startsWith("$phone/")) "Internal storage" + path.removePrefix(phone) else path
}

@Composable
fun MusicAndBackupSettings(parts: SettingsParts) {
    val library = parts.library
    val roots by library.roots.collectAsState()
    val ignored = ignoredInside(library)
    val songs by library.songs.collectAsState()
    val scan by library.scan.collectAsState()
    val playlistFolder by parts.files.folder.collectAsState()

    SectionTitle("Music folders")
    roots.forEach { root ->
        ItemRow(root.substringAfterLast('/'), place(root), leading = { IconTile(R.drawable.ic_folder_filled) }) {
            // Taking out the last one would leave nothing to show. Add the right one first.
            if (roots.size > 1) SymbolButton(R.drawable.ic_close, "Stop using $root") { library.removeRoot(root) }
        }
    }
    ItemRow("Add a folder", "Crate only looks inside these", onClick = { parts.onPickFolder(Picking.Music) }, leading = { IconTile(R.drawable.ic_add) })
    ItemRow(
        "Check for changes now", "${songs(songs?.size ?: 0)} found",
        onClick = library::rescan, leading = { IconTile(R.drawable.ic_search) },
    )
    if (scan != ScanState.Idle) Column(Modifier.padding(horizontal = 16.dp)) { ScanProgress(scan, showLooking = true) }

    SectionTitle("Ignored folders")
    ignored.forEach { folder ->
        ItemRow(folder.substringAfterLast('/'), place(folder), leading = { IconTile(R.drawable.ic_folder) }) {
            SymbolButton(R.drawable.ic_close, "Stop ignoring $folder") { library.stopIgnoring(folder) }
        }
    }
    ItemRow("Ignore a folder", "Crate skips the songs in it", onClick = { parts.onPickFolder(Picking.Ignored) }, leading = { IconTile(R.drawable.ic_add) })

    SectionTitle("Playlists")
    val folder = playlistFolder
    ItemRow(
        "Playlist folder", if (folder == null) "Keeps your playlists as .m3u files" else place(folder),
        onClick = { parts.onPickFolder(Picking.Playlists) }, leading = { IconTile(R.drawable.ic_playlist) },
    ) { if (folder != null) SymbolButton(R.drawable.ic_close, "Stop using $folder") { parts.files.choose(null) } }
    ItemRow("Import playlists", "From .m3u files, one or several", onClick = parts.transfers.askPlaylist, leading = { IconTile(R.drawable.ic_playlist_add) })

    HistorySettings(parts)

    SectionTitle("Backup")
    ItemRow(
        "Back up now", "Choose what to save in one file",
        onClick = parts.transfers.askWhatToBackUp, leading = { IconTile(R.drawable.ic_up) },
    )
    ItemRow("Restore a backup", "Choose what to bring back", onClick = parts.transfers.askBackup, leading = { IconTile(R.drawable.ic_down) })

    AboutAndUpdates(parts)
}

@Composable
private fun AboutAndUpdates(parts: SettingsParts) {
    val context = LocalContext.current
    val updates = parts.updates
    val state by updates.state.collectAsState()
    val behaviour by parts.settings.behaviour.collectAsState()
    SectionTitle("About and updates")
    ItemRow(
        "Crate ${updates.installed}",
        when {
            state.checking -> "Looking for a new version"
            !behaviour.checkForUpdates -> "Not checking for updates"
            state.checkedAt == 0L -> "Not checked yet"
            else -> whenChecked(state.checkedAt)
        },
        leading = { IconTile(R.drawable.ic_info) },
    )
    var reading by rememberSaveable { mutableStateOf(false) }
    updates.changelog.firstOrNull()?.let { newest ->
        ItemRow("What's new", newest.headline, onClick = { reading = true }, leading = { IconTile(R.drawable.ic_lyrics) })
        if (reading) WhatsNewSheet(newest, updates.changelog.drop(1)) { reading = false }
    }
    SwitchRow("Check for updates", "Looks at GitHub when you open Crate. Turn off to stay offline.", behaviour.checkForUpdates) {
        parts.settings.changeBehaviour { copy(checkForUpdates = it) }
    }
    SwitchRow("Get test versions", "New things sooner, but less tried. You still get the normal versions.", behaviour.testVersions, updates::offerTestVersions)
    ItemRow("Check now", "", onClick = updates::checkNow, leading = { IconTile(R.drawable.ic_down) })
    // With the list of settings beside this page, it is at the top of that.
    if (!LocalArrangement.current.settingsBeside) UpdateCard(updates, onHome = false)
    ItemRow(
        "Crate on GitHub", "Code, new versions, reporting problems",
        onClick = { context.openPage(PROJECT) }, leading = { IconTile(R.drawable.ic_link) },
    )
}
