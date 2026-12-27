package app.crate.player.ui

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.equaliser.Equaliser
import app.crate.player.equaliser.presetNameOf
import app.crate.player.equaliser.readPreset
import app.crate.player.history.History
import app.crate.player.history.SongFinder
import app.crate.player.history.readScrobbles
import app.crate.player.library.Artist
import app.crate.player.library.ArtistPictures
import app.crate.player.library.FileText
import app.crate.player.library.Import
import app.crate.player.library.Library
import app.crate.player.library.PlaylistFiles
import app.crate.player.settings.Backup
import app.crate.player.settings.BackupContent
import app.crate.player.settings.Part
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Asks Android for files to read or write. */
class Transfers(val askPlaylist: () -> Unit, val askPresets: () -> Unit, val askHistory: () -> Unit, val askWhatToBackUp: () -> Unit, val askBackup: () -> Unit)

/** A chosen file, and what came of it. Null when it can't be opened. */
private class ImportedFile(val name: String, val result: Import?)

/** What came of a file from Last.fm. [missing] are the songs in it that aren't in the library. */
private class ImportedHistory(val added: Int, val found: Int, val total: Int, val missing: List<String>)

@Composable
fun rememberTransfers(
    files: PlaylistFiles,
    backup: Backup,
    history: History,
    library: Library,
    equaliser: Equaliser,
    insist: Announce,
    /** Gets the new playlist, or null when there are several. */
    onImported: (Long?) -> Unit,
): Transfers {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val imported by rememberUpdatedState(onImported)
    var incomplete by remember { mutableStateOf<Import.Done?>(null) }
    var severalImported by remember { mutableStateOf<List<ImportedFile>?>(null) }
    var importedHistory by remember { mutableStateOf<ImportedHistory?>(null) }
    var restoring by remember { mutableStateOf<BackupContent?>(null) }
    var backingUp by remember { mutableStateOf<Map<Part, Int>?>(null) }
    // Kept, because Android may close Crate while its own screen for choosing a place is open.
    var toBackUp by rememberSaveable { mutableStateOf(Part.entries.toList()) }

    val playlist = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { chosen ->
        if (chosen.isNotEmpty()) scope.launch {
            // One after the other, so that they end up in the order they were chosen in.
            val results = chosen.map { uri ->
                val file = context.read(uri)
                ImportedFile(file?.name ?: context.nameOf(uri), file?.let { files.import(it.name, it.bytes, it.folder) })
            }
            if (results.size > 1) {
                val done = results.mapNotNull { it.result as? Import.Done }
                if (done.isNotEmpty()) imported(done.singleOrNull()?.id)
                if (done.size == results.size && done.all { it.missing.isEmpty() }) {
                    insist("Imported ${done.size} playlists, ${songs(done.sumOf { it.total })}", null)
                } else {
                    severalImported = results
                }
                return@launch
            }
            when (val result = results.single().result) {
                null -> insist("That file can't be opened", null)
                is Import.Done -> {
                    imported(result.id)
                    if (result.missing.isEmpty()) insist("Imported ${result.name}, ${songs(result.total)}", null) else incomplete = result
                }
                is Import.NothingFound -> insist("None of the songs in ${result.name} are in your music folders", null)
                is Import.AlreadyThere -> insist("${result.name} is already in your playlist folder", null)
                Import.NotAPlaylist -> insist("That isn't an .m3u or .m3u8 playlist", null)
            }
        }
    }
    val presets = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { chosen ->
        if (chosen.isNotEmpty()) scope.launch {
            val read = chosen.mapNotNull { uri ->
                val file = context.read(uri) ?: return@mapNotNull null
                withContext(Dispatchers.Default) { FileText.decode(file.bytes)?.let { readPreset(presetNameOf(file.name), it.text) } }
            }
            val names = equaliser.add(read)
            // One alone was surely meant to be used.
            names.singleOrNull()?.let { equaliser.choose(equaliser.shown.value, it) }
            val failed = chosen.size - read.size
            insist(
                when {
                    names.isEmpty() -> if (failed == 1) "That isn't a preset that Crate can read" else "None of those are presets that Crate can read"
                    failed > 0 -> "Imported ${count(names.size, "preset")}, ${count(failed, "file")} couldn't be read"
                    else -> "Imported ${names.singleOrNull() ?: count(names.size, "preset")}"
                },
                null,
            )
        }
    }
    val plays = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { chosen ->
        if (chosen != null) scope.launch {
            val file = context.read(chosen) ?: return@launch insist("That file can't be opened", null)
            val scrobbles = withContext(Dispatchers.Default) { FileText.decode(file.bytes)?.let { readScrobbles(it.text) } }
                ?: return@launch insist("That isn't a Last.fm export that Crate can read", null)
            val added = history.import(scrobbles)
            if (added == 0) return@launch insist("Those plays are already in your history", null)
            importedHistory = withContext(Dispatchers.Default) {
                val finder = SongFinder(library.songs.value.orEmpty().values)
                val (found, missing) = scrobbles.partition { finder.find(it.title, it.artist, it.album) != null }
                val mostPlayed = missing.groupingBy { "${it.artist} - ${it.title}" }.eachCount().entries.sortedByDescending { it.value }
                ImportedHistory(added, found.size, scrobbles.size, mostPlayed.map { it.key })
            }
        }
    }
    val newBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { chosen ->
        if (chosen != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                attempt { context.contentResolver.openOutputStream(chosen, "wt")?.use { backup.write(it, toBackUp.toSet()) } } != null
            }
            insist(if (saved) "Backup saved" else "The backup couldn't be saved there", null)
        }
    }
    val oldBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { chosen ->
        if (chosen != null) scope.launch {
            val content = context.read(chosen)?.let { withContext(Dispatchers.Default) { backup.read(it.bytes) } }
            if (content == null) insist("That isn't a backup made by Crate", null) else restoring = content
        }
    }

    incomplete?.let { result ->
        val missing = result.missing
        BottomSheet(
            onClosed = { incomplete = null },
            header = {
                SheetHeader("Imported ${result.name}", "${result.total - missing.size} of ${songs(result.total)} found") {
                    IconTile(R.drawable.ic_playlist)
                }
            },
        ) {
            Explanation(if (missing.size == 1) "This song isn't in your music folders:" else "These ${missing.size} songs aren't in your music folders:")
            MissingSongs(missing)
        }
    }
    severalImported?.let { SeveralImported(it) { severalImported = null } }
    importedHistory?.let { result ->
        BottomSheet(
            onClosed = { importedHistory = null },
            header = {
                SheetHeader("Imported your Last.fm history", count(result.added, "new play")) { IconTile(R.drawable.ic_check) }
            },
        ) {
            if (result.missing.isEmpty()) {
                Explanation("All of them are songs in your music folders.")
            } else {
                Explanation(
                    "${result.found} of the ${count(result.total, "play")} in the file are songs in your music folders. " +
                        "The rest is kept, in case you add these songs:",
                )
                MissingSongs(result.missing)
            }
        }
    }
    restoring?.let { content ->
        BottomSheet(
            onClosed = { restoring = null },
            header = { SheetHeader("Restore this backup?", "Made on ${dateOf(content)}") { IconTile(R.drawable.ic_storage) } },
        ) { close ->
            ChooseParts(
                content.sizes,
                "Likes, playlists and history are added to what you have now. Settings, and pictures of the same artists, are replaced.",
                "Restore",
            ) { parts ->
                close {
                    scope.launch {
                        val complete = backup.restore(content, parts)
                        insist(if (complete) "Backup restored" else "Restored, except for the settings", null)
                    }
                }
            }
        }
    }
    backingUp?.let { sizes ->
        BottomSheet(
            onClosed = { backingUp = null },
            header = { SheetHeader("Back up", "All in one file") { IconTile(R.drawable.ic_storage) } },
        ) { close ->
            ChooseParts(sizes, "Choose what to save. The music itself isn't in a backup.", "Choose where to save") { parts ->
                close {
                    toBackUp = parts.toList()
                    newBackup.launch("Crate backup ${LocalDate.now()}.zip")
                }
            }
        }
    }
    // Android has no name for playlist files that all apps agree on, so any file can be chosen.
    return remember(playlist, presets, plays, newBackup, oldBackup) {
        Transfers(
            askPlaylist = { playlist.launch(arrayOf("*/*")) },
            askPresets = { presets.launch(arrayOf("*/*")) },
            askHistory = { plays.launch(arrayOf("*/*")) },
            askWhatToBackUp = { scope.launch { backingUp = backup.sizes() } },
            askBackup = { oldBackup.launch(arrayOf("*/*")) },
        )
    }
}

/** Which of the chosen files became playlists, why the others didn't, and which songs are missing from each. */
@Composable
private fun SeveralImported(files: List<ImportedFile>, onClosed: () -> Unit) {
    val done = files.mapNotNull { it.result as? Import.Done }
    val total = done.sumOf { it.total }
    BottomSheet(
        onClosed = onClosed,
        header = {
            SheetHeader(
                if (done.isEmpty()) "Nothing was imported" else "Imported ${done.size} of ${count(files.size, "playlist")}",
                if (done.isEmpty()) count(files.size, "file") else "${total - done.sumOf { it.missing.size }} of ${songs(total)} found",
            ) { IconTile(R.drawable.ic_playlist) }
        },
    ) {
        val failed = files.mapNotNull { file -> file.result.problem?.let { file.name to it } }
        if (failed.isNotEmpty()) {
            SectionTitle("Not imported")
            failed.forEach { (name, problem) -> ItemRow(name, problem, leading = { IconTile(R.drawable.ic_close) }) }
        }
        var room = MOST_MISSING
        for (list in done.filter { it.missing.isNotEmpty() }) {
            SectionTitle("Not in your music folders, from ${list.name}")
            MissingSongs(list.missing, room)
            room = (room - list.missing.size).coerceAtLeast(0)
        }
    }
}

/** Null when it did become a playlist. */
private val Import?.problem: String?
    get() = when (this) {
        null -> "Can't be opened"
        is Import.Done -> null
        is Import.NothingFound -> "None of its songs were found"
        is Import.AlreadyThere -> "Already in your playlist folder"
        Import.NotAPlaylist -> "Not an .m3u or .m3u8 playlist"
    }

/** Choosing and removing the picture of an artist. */
class PictureActions(val choose: (Artist) -> Unit, val remove: (Artist) -> Unit)

@Composable
fun rememberPictureActions(pictures: ArtistPictures, announce: Announce, insist: Announce): PictureActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Kept, because Android may close Crate while its own screen for choosing is open.
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { chosen ->
        val artist = asking
        if (chosen != null && artist != null) scope.launch {
            val file = context.read(chosen)
            if (file == null || !pictures.choose(artist, file.bytes)) insist("That picture can't be opened", null)
        }
    }
    return remember(pictures, picker, announce) {
        PictureActions(
            choose = {
                asking = it.key
                picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            },
            remove = { announce("Removed the picture of ${it.name}", pictures.remove(it.key)) },
        )
    }
}

private const val MOST_MISSING = 200

/** Enough to find out what is wrong, without a sheet that is slow to open. */
@Composable
private fun MissingSongs(names: List<String>, most: Int = MOST_MISSING) {
    names.take(most).forEach { name ->
        Text(name, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyLarge)
    }
    if (names.size > most) Explanation("And ${names.size - most} more")
}

private fun dateOf(backup: BackupContent): String =
    runCatching { LocalDate.parse(backup.date).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) }.getOrDefault(backup.date)

/** A switch for each part there is, all of them on at first. */
@Composable
private fun ChooseParts(sizes: Map<Part, Int>, explanation: String, button: String, onDone: (Set<Part>) -> Unit) {
    var chosen by remember { mutableStateOf(sizes.keys) }
    Explanation(explanation)
    for ((part, size) in sizes) {
        SwitchRow(part.label, part.describe(size), part in chosen) { chosen = if (it) chosen + part else chosen - part }
    }
    if (chosen.isEmpty()) {
        Explanation("Turn on at least one.")
    } else {
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp)) {
            BigButton(button, R.drawable.ic_check, CircleShape, main = true, onClick = { onDone(chosen) })
        }
    }
}

private val Part.label
    get() = when (this) {
        Part.Likes -> "Liked songs"
        Part.Playlists -> "Playlists"
        Part.History -> "Listening history"
        Part.Pictures -> "Artist pictures"
        Part.Settings -> "Settings"
    }

private fun Part.describe(size: Int) = when (this) {
    Part.Likes -> songs(size)
    Part.Playlists -> count(size, "playlist")
    Part.History -> count(size, "play")
    Part.Pictures -> count(size, "picture")
    Part.Settings -> "Look, tabs, chosen folders and the rest"
}

private class ChosenFile(val name: String, val bytes: ByteArray, val folder: String?)

private suspend fun Context.read(file: Uri): ChosenFile? = withContext(Dispatchers.IO) {
    attempt {
        contentResolver.openInputStream(file)?.use { it.readBytes() }?.let { ChosenFile(nameOf(file), it, folderOf(file)) }
    }
}

private suspend fun Context.nameOf(file: Uri): String = withContext(Dispatchers.IO) {
    attempt {
        contentResolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } ?: file.lastPathSegment.orEmpty().substringAfterLast('/')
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
