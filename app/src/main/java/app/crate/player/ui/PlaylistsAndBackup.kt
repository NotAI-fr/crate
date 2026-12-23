package app.crate.player.ui

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Import
import app.crate.player.library.PlaylistFiles
import app.crate.player.settings.Backup
import app.crate.player.settings.BackupContent
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PlaylistsAndBackupScreen(
    folder: String?,
    onChoose: () -> Unit,
    onStop: () -> Unit,
    transfers: Transfers,
    onUp: () -> Unit,
) = SettingsFrame(SettingsPage.PlaylistsAndBackup, onUp) {
    SectionTitle("Playlist folder")
    Explanation(
        if (folder == null) {
            "Choose a folder, and Crate reads the .m3u and .m3u8 playlists in it and saves yours there too. " +
                "Other music players can use the same files."
        } else {
            "Your playlists are the .m3u and .m3u8 files in this folder. A change on either side shows up on the other."
        },
    )
    if (folder != null) {
        ItemRow(
            title = folder.substringAfterLast('/'),
            subtitle = folder,
            leading = { IconTile(R.drawable.ic_folder_filled) },
        ) { SymbolButton(R.drawable.ic_close, "Stop using $folder", onClick = onStop) }
    }
    ItemRow(
        title = if (folder == null) "Choose a folder" else "Choose another folder",
        subtitle = "",
        onClick = onChoose,
        leading = { IconTile(R.drawable.ic_add) },
    )
    ItemRow(
        title = "Import a playlist",
        subtitle = "Copies one file from anywhere",
        onClick = transfers.askPlaylist,
        leading = { IconTile(R.drawable.ic_playlist_add) },
    )
    SectionTitle("Backup")
    Explanation("Your likes, playlists and settings in one file. Your music isn't in it.")
    ItemRow(
        title = "Back up",
        subtitle = "Save a file where you like",
        onClick = transfers.askWhereToBackUp,
        leading = { IconTile(R.drawable.ic_storage) },
    )
    ItemRow(
        title = "Restore",
        subtitle = "Get everything back from a file",
        onClick = transfers.askBackup,
        leading = { IconTile(R.drawable.ic_folder_open) },
    )
}

/** Asks Android for files to read or write. */
class Transfers(val askPlaylist: () -> Unit, val askWhereToBackUp: () -> Unit, val askBackup: () -> Unit)

@Composable
fun rememberTransfers(files: PlaylistFiles, backup: Backup, insist: Announce, onImported: (Long) -> Unit): Transfers {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val imported by rememberUpdatedState(onImported)
    var restoring by remember { mutableStateOf<BackupContent?>(null) }

    val playlist = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { chosen ->
        if (chosen != null) scope.launch {
            val file = context.read(chosen) ?: return@launch insist("That file can't be opened", null)
            when (val result = files.import(file.name, file.bytes, file.folder)) {
                is Import.Done -> {
                    imported(result.id)
                    insist(
                        "Imported ${result.name}, " +
                            if (result.found == result.total) songs(result.total) else "${result.found} of ${songs(result.total)} found",
                        null,
                    )
                }
                is Import.NothingFound -> insist("None of the songs in ${result.name} are in your music folders", null)
                is Import.AlreadyThere -> insist("${result.name} is already in your playlist folder", null)
                Import.NotAPlaylist -> insist("That isn't an .m3u or .m3u8 playlist", null)
            }
        }
    }
    val newBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { chosen ->
        if (chosen != null) scope.launch {
            val text = backup.write()
            val saved = withContext(Dispatchers.IO) {
                attempt { context.contentResolver.openOutputStream(chosen, "wt")?.use { it.write(text.toByteArray()) } } != null
            }
            insist(if (saved) "Backup saved" else "The backup couldn't be saved there", null)
        }
    }
    val oldBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { chosen ->
        if (chosen != null) scope.launch {
            val content = context.read(chosen)?.let { withContext(Dispatchers.Default) { backup.read(it.bytes.decodeToString()) } }
            if (content == null) insist("That isn't a backup made by Crate", null) else restoring = content
        }
    }

    restoring?.let { content ->
        BottomSheet(
            onClosed = { restoring = null },
            header = { SheetHeader("Restore this backup?", describe(content)) { IconTile(R.drawable.ic_storage) } },
        ) { close ->
            Explanation(
                "The likes and playlists in it are added to the ones you have now. Nothing is removed. " +
                    "Your appearance and other settings are replaced.",
            )
            Row(Modifier.padding(horizontal = 20.dp)) {
                BigButton("Restore", R.drawable.ic_check, CircleShape, main = true, onClick = {
                    close {
                        scope.launch {
                            val complete = backup.restore(content)
                            insist(if (complete) "Backup restored" else "Restored, except for the settings", null)
                        }
                    }
                })
            }
        }
    }
    // Android has no name for playlist files that all apps agree on, so any file can be chosen.
    return remember(playlist, newBackup, oldBackup) {
        Transfers(
            askPlaylist = { playlist.launch(arrayOf("*/*")) },
            askWhereToBackUp = { newBackup.launch("Crate backup ${LocalDate.now()}.json") },
            askBackup = { oldBackup.launch(arrayOf("*/*")) },
        )
    }
}

/** "23 Dec 2026, 63 likes, 4 playlists". */
private fun describe(backup: BackupContent): String {
    val date = runCatching { LocalDate.parse(backup.date).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) }.getOrDefault(backup.date)
    val likes = if (backup.likes.size == 1) "1 like" else "${backup.likes.size} likes"
    val playlists = if (backup.playlists.size == 1) "1 playlist" else "${backup.playlists.size} playlists"
    return "$date, $likes, $playlists"
}

private class ChosenFile(val name: String, val bytes: ByteArray, val folder: String?)

private suspend fun Context.read(file: Uri): ChosenFile? = withContext(Dispatchers.IO) {
    attempt {
        val name = contentResolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: file.lastPathSegment.orEmpty().substringAfterLast('/')
        contentResolver.openInputStream(file)?.use { it.readBytes() }?.let { ChosenFile(name, it, folderOf(file)) }
    }
}

/** Where a file on the phone's own storage is, so that songs next to it can be found. Null for files from elsewhere. */
private fun Context.folderOf(file: Uri): String? {
    if (!DocumentsContract.isDocumentUri(this, file)) return null
    val id = DocumentsContract.getDocumentId(file)
    val path = when (file.authority) {
        "com.android.externalstorage.documents" -> {
            val volume = id.substringBefore(':')
            val top = if (volume == "primary") Environment.getExternalStorageDirectory().path else "/storage/$volume"
            "$top/${id.substringAfter(':')}"
        }
        "com.android.providers.downloads.documents" -> id.removePrefix("raw:").takeIf { it.startsWith("/") }
        else -> null
    }
    return path?.substringBeforeLast('/')
}

/** Other apps can answer with all kinds of errors. */
private inline fun <T> attempt(action: () -> T?): T? = try {
    action()
} catch (e: IOException) {
    null
} catch (e: RuntimeException) {
    null
}
