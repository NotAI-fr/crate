package app.crate.player.ui

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.ScanState
import app.crate.player.library.naturalOrder
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The folders Crate looks in, and which ones inside them it skips. It never looks anywhere else. */
@Composable
fun MusicFoldersScreen(
    roots: List<String>,
    ignored: List<String>,
    songCount: Int,
    scan: ScanState,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
    onIgnore: () -> Unit,
    onStopIgnoring: (String) -> Unit,
    onRescan: () -> Unit,
    onUp: () -> Unit,
) = SettingsFrame(SettingsPage.MusicFolders, onUp) {
    Explanation("Crate only looks inside these folders.")
    roots.forEach { root ->
        ItemRow(
            title = root.substringAfterLast('/'),
            subtitle = root,
            leading = { IconTile(R.drawable.ic_folder_filled) },
        ) {
            // Taking out the last one would leave nothing to show. Add the right one first.
            if (roots.size > 1) SymbolButton(R.drawable.ic_close, "Stop using $root") { onRemove(root) }
        }
    }
    ItemRow(
        title = "Add a folder",
        subtitle = "",
        onClick = onAdd,
        leading = { IconTile(R.drawable.ic_add) },
    )
    SectionTitle("Ignored folders")
    Explanation("Crate skips these. If you stop ignoring a folder, its songs return to your likes and playlists.")
    ignored.forEach { folder ->
        ItemRow(
            title = folder.substringAfterLast('/'),
            subtitle = folder,
            leading = { IconTile(R.drawable.ic_folder) },
        ) { SymbolButton(R.drawable.ic_close, "Stop ignoring $folder") { onStopIgnoring(folder) } }
    }
    ItemRow(
        title = "Ignore a folder",
        subtitle = "",
        onClick = onIgnore,
        leading = { IconTile(R.drawable.ic_add) },
    )
    Column(Modifier.padding(horizontal = 16.dp)) {
        ScanProgress(scan, showLooking = true)
        if (scan == ScanState.Idle) {
            Text(
                "${songs(songCount)} found. Crate checks for changes when you open it.",
                Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onRescan) { Text("Check for changes now") }
        }
    }
}

@Composable
fun Explanation(text: String) = Text(
    text,
    Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.bodyMedium,
)

@Composable
fun ScreenTitle(title: String, subtitle: String) = Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
    Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
    Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

private class Storage(val name: String, val path: String)

/** The phone's own storage, plus the SD card if there is one. */
private fun storages(context: Context): List<Storage> =
    context.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { volume ->
        volume.directory?.let { Storage(volume.getDescription(context), it.path) }
    }

/** What the user is choosing a folder for. */
enum class Picking { Music, Ignored, Playlists }

/** Lets the user walk through the phone's folders and choose one with music. */
@Composable
fun FolderPicker(onPick: (String) -> Unit, onCancel: (() -> Unit)?) {
    val context = LocalContext.current
    val storages = remember { storages(context) }
    val phoneStorage = remember { Environment.getExternalStorageDirectory().path }
    FolderPicker(
        starts = storages,
        startIcon = R.drawable.ic_storage,
        title = { here ->
            when (here) {
                null -> "Where is your music?"
                phoneStorage -> "Choose your music folder"
                else -> null
            }
        },
        subtitle = { here ->
            when (here) {
                null -> "Choose a storage, then a folder."
                phoneStorage -> "Tap the folder that holds your music. Crate won't look anywhere else."
                else -> null
            }
        },
        button = "Use this folder",
        // All of the phone's storage would bring in ringtones and voice messages.
        canPick = { it != phoneStorage },
        onPick = onPick,
        onCancel = onCancel,
    )
}

/** Lets the user choose the folder that playlists are read from and saved in. */
@Composable
fun PlaylistFolderPicker(onPick: (String) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val storages = remember { storages(context) }
    val phoneStorage = remember { Environment.getExternalStorageDirectory().path }
    FolderPicker(
        starts = storages,
        startIcon = R.drawable.ic_storage,
        title = { here -> "Choose your playlist folder".takeIf { here == null || here == phoneStorage } },
        subtitle = { here ->
            when (here) {
                null -> "Choose a storage, then a folder."
                phoneStorage -> "Tap the folder that holds your .m3u files, or where Crate should save them."
                else -> null
            }
        },
        button = "Use this folder",
        canPick = { it != phoneStorage },
        onPick = onPick,
        onCancel = onCancel,
    )
}

/** Lets the user choose a folder inside the music folders that isn't ignored yet. */
@Composable
fun IgnoredFolderPicker(roots: List<String>, ignored: List<String>, onPick: (String) -> Unit, onCancel: () -> Unit) {
    val starts = remember(roots) { roots.map { Storage(it.substringAfterLast('/'), it) } }
    val title = "Choose a folder to ignore"
    FolderPicker(
        starts = starts,
        startIcon = R.drawable.ic_folder_filled,
        title = { here -> title.takeIf { here == null || here == roots.singleOrNull() } },
        subtitle = { here ->
            when (here) {
                null -> "Open a music folder, then the folder to skip."
                roots.singleOrNull() -> "Open the folder that Crate should skip."
                else -> null
            }
        },
        button = "Ignore this folder",
        hidden = ignored,
        // A whole music folder can be taken out of the list instead.
        canPick = { it !in roots },
        onPick = onPick,
        onCancel = onCancel,
    )
}

@Composable
private fun FolderPicker(
    starts: List<Storage>,
    @DrawableRes startIcon: Int,
    /** For the folder that is open, or null for the choice between [starts]. When null, the folder's name and path. */
    title: (String?) -> String?,
    subtitle: (String?) -> String?,
    button: String,
    canPick: (String) -> Boolean,
    onPick: (String) -> Unit,
    onCancel: (() -> Unit)?,
    hidden: List<String> = emptyList(),
) {
    // Null is the choice between several, such as phone storage and SD card. Skipped when there is only one.
    val top = starts.singleOrNull()?.path
    var open by rememberSaveable { mutableStateOf(top) }
    val here = open
    val inside by produceState(emptyList<File>(), here) {
        value = emptyList()
        value = withContext(Dispatchers.IO) {
            here?.let(::File)?.listFiles().orEmpty()
                .filter { !it.name.startsWith(".") && it.path !in hidden && it.isDirectory }
                .sortedWith { a, b -> naturalOrder.compare(a.name, b.name) }
        }
    }
    val atTop = here == top
    BackHandler(enabled = !atTop || onCancel != null) {
        open = when {
            atTop -> return@BackHandler onCancel!!()
            starts.any { it.path == here } -> null
            else -> here!!.substringBeforeLast('/')
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().centred()) {
        val start = starts.find { it.path == here }
        ScreenTitle(
            title = title(here) ?: start?.name ?: here.orEmpty().substringAfterLast('/'),
            subtitle = subtitle(here) ?: here.orEmpty(),
        )
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (here == null) {
                items(starts, key = { it.path }) {
                    ItemRow(it.name, "", onClick = { open = it.path }, leading = { IconTile(startIcon) })
                }
            } else {
                items(inside, key = { it.path }) {
                    ItemRow(it.name, "", onClick = { open = it.path }, leading = { IconTile(R.drawable.ic_folder_filled) })
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!atTop || onCancel != null) {
                TextButton({
                    if (atTop) onCancel!!() else open = if (start != null) null else here!!.substringBeforeLast('/')
                }) { Text(if (atTop) "Cancel" else "Back") }
            }
            if (here != null && canPick(here)) {
                Button({ onPick(here) }, Modifier.padding(start = 12.dp).weight(1f)) { Text(button) }
            }
        }
    }
}
