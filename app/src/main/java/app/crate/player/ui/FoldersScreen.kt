package app.crate.player.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Folder
import app.crate.player.library.FolderSort
import app.crate.player.library.ScanState
import app.crate.player.library.Song

/** What can be done with songs from any list. */
interface SongActions {
    fun play(songs: List<Song>, startAt: Int = 0)
    fun shuffle(songs: List<Song>)
    fun add(songs: List<Song>)
    fun playNext(songs: List<Song>)
}

/** One folder. [trail] leads from the top folder down to the one shown. */
@Composable
fun FoldersScreen(
    trail: List<Folder>,
    playingPath: String?,
    sort: FolderSort,
    scan: ScanState,
    actions: SongActions,
    onOpen: (Folder) -> Unit,
    onSort: (FolderSort) -> Unit,
    onSettings: () -> Unit,
) {
    val folder = trail.last()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Trail(trail.dropLast(1), Modifier.weight(1f), onOpen)
            SortMenu(sort, onSort)
            SymbolButton(R.drawable.ic_settings, "Music folders", onClick = onSettings)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            item(key = "header", contentType = "header") { Header(folder, scan, actions) }
            if (folder.folders.isNotEmpty()) {
                item(key = "folders", contentType = "title") { SectionTitle("Folders (${folder.folders.size})") }
                items(folder.folders, key = { it.path!! }, contentType = { "folder" }) { child ->
                    FolderRow(child, actions) { onOpen(child) }
                }
            }
            if (folder.songs.isNotEmpty()) {
                item(key = "songs", contentType = "title") {
                    SectionTitle("Songs in this folder (${folder.songs.size})")
                }
                itemsIndexed(folder.songs, key = { _, song -> song.path }, contentType = { _, _ -> "song" }) { index, song ->
                    SongRow(index + 1, song, song.path == playingPath, actions) { actions.play(folder.songs, index) }
                }
            }
            if (folder.songCount == 0 && scan == ScanState.Idle) {
                item(key = "empty") {
                    Text(
                        "No music found in here. If that's wrong, check your music folders with the button at the top right.",
                        Modifier.padding(20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** The folders above this one. Tapping one goes up to it. */
@Composable
private fun Trail(above: List<Folder>, modifier: Modifier, onOpen: (Folder) -> Unit) {
    val scroll = rememberScrollState()
    // The nearest folder matters most, so deep trails start at their end.
    LaunchedEffect(above.size, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        above.forEachIndexed { index, folder ->
            if (index > 0) Symbol(R.drawable.ic_chevron, Modifier.padding(horizontal = 2.dp).size(20.dp))
            Text(
                folder.name,
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.soft)
                    .clickable(onClickLabel = "Go up to this folder") { onOpen(folder) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SortMenu(sort: FolderSort, onSort: (FolderSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        SymbolButton(R.drawable.ic_sort, "Sort") { open = true }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            FolderSort.entries.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(if (choice == FolderSort.Name) "By name and track" else "Newest first") },
                    trailingIcon = { if (choice == sort) Symbol(R.drawable.ic_check) },
                    onClick = {
                        open = false
                        onSort(choice)
                    },
                )
            }
        }
    }
}

@Composable
private fun Header(folder: Folder, scan: ScanState, actions: SongActions) {
    val colours = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Symbol(R.drawable.ic_folder_open, Modifier.size(44.dp), colours.primary)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    folder.name,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (folder.songCount > 0) {
                    Text(describe(folder), color = colours.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        ScanProgress(scan, showLooking = folder.songCount == 0)
        if (folder.songCount > 0) {
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                BigButton("Shuffle", R.drawable.ic_shuffle, joined(start = true), main = true) {
                    actions.shuffle(folder.allSongs)
                }
                BigButton("Play", R.drawable.ic_play, joined()) { actions.play(folder.allSongs) }
                BigButton("Queue", R.drawable.ic_queue_add, joined(end = true)) { actions.add(folder.allSongs) }
            }
        }
    }
}

/** Corners for a button in a joined row: round at the outside, nearly square in between. */
private fun joined(start: Boolean = false, end: Boolean = false): Shape {
    val left = if (start) 26.dp else 8.dp
    val right = if (end) 26.dp else 8.dp
    return RoundedCornerShape(topStart = left, bottomStart = left, topEnd = right, bottomEnd = right)
}

@Composable
private fun RowScope.BigButton(
    label: String,
    @DrawableRes icon: Int,
    shape: Shape,
    main: Boolean = false,
    onClick: () -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    val content: Color = if (main) colours.onPrimary else colours.onSurface
    Row(
        Modifier
            .weight(1f)
            .height(52.dp)
            .clip(shape)
            .background(if (main) colours.primary else colours.soft)
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Symbol(icon, Modifier.size(22.dp), content)
        Spacer(Modifier.width(8.dp))
        Text(label, color = content, style = MaterialTheme.typography.titleSmall, maxLines = 1)
    }
}

@Composable
fun ScanProgress(scan: ScanState, showLooking: Boolean) {
    val text = when {
        scan is ScanState.Reading -> "Reading your songs: ${scan.done} of ${scan.total}"
        scan == ScanState.Looking && showLooking -> "Looking for songs"
        else -> return
    }
    Column(Modifier.padding(horizontal = 4.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
        if (scan is ScanState.Reading) {
            LinearProgressIndicator({ scan.done / scan.total.toFloat() }, Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun FolderRow(folder: Folder, actions: SongActions, onOpen: () -> Unit) {
    val add = { actions.add(folder.allSongs) }
    SwipeRow(right = SwipeAction("Add to queue", R.drawable.ic_queue_add, action = add)) {
        ItemRow(
            title = folder.name,
            subtitle = songs(folder.songCount),
            onClick = onOpen,
            leading = { IconTile(R.drawable.ic_folder_filled) },
        ) {
            SymbolButton(R.drawable.ic_queue_add, "Add ${folder.name} to the queue", onClick = add)
            MoreMenu("More for ${folder.name}") {
                listOf(
                    MenuEntry("Shuffle", R.drawable.ic_shuffle) { actions.shuffle(folder.allSongs) },
                    MenuEntry("Play", R.drawable.ic_play) { actions.play(folder.allSongs) },
                    MenuEntry("Play next", R.drawable.ic_play_next) { actions.playNext(folder.allSongs) },
                    MenuEntry("Add to queue", R.drawable.ic_queue_add, add),
                )
            }
        }
    }
}

@Composable
private fun SongRow(number: Int, song: Song, playing: Boolean, actions: SongActions, onPlay: () -> Unit) {
    val add = { actions.add(listOf(song)) }
    val playNext = { actions.playNext(listOf(song)) }
    SwipeRow(
        right = SwipeAction("Add to queue", R.drawable.ic_queue_add, action = add),
        left = SwipeAction("Play next", R.drawable.ic_play_next, action = playNext),
    ) {
        ItemRow(
            title = song.title,
            subtitle = song.artist.orEmpty(),
            highlighted = playing,
            onClick = onPlay,
            leading = {
                Box(Modifier.width(30.dp), contentAlignment = Alignment.Center) {
                    if (playing) {
                        Symbol(R.drawable.ic_playing, tint = MaterialTheme.colorScheme.primary)
                    } else {
                        Text(
                            "$number",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                        )
                    }
                }
            },
        ) {
            if (song.durationMs > 0) {
                Text(
                    songLength(song.durationMs),
                    Modifier.padding(start = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            MoreMenu("More for ${song.title}") {
                listOf(
                    MenuEntry("Play next", R.drawable.ic_play_next, playNext),
                    MenuEntry("Add to queue", R.drawable.ic_queue_add, add),
                )
            }
        }
    }
}
