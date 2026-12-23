package app.crate.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Album
import app.crate.player.library.Folder

/** Big covers next to each other, in reading order. */
fun <T> LazyListScope.tiles(
    perRow: Int,
    all: List<T>,
    key: (T) -> Any,
    contentType: String,
    tile: @Composable (T, Modifier) -> Unit,
) = items(all.indices.step(perRow).toList(), key = { key(all[it]) }, contentType = { contentType }) { first ->
    Row(Modifier.animateItem().padding(horizontal = 14.dp)) {
        for (index in first until first + perRow) {
            val item = all.getOrNull(index)
            if (item == null) Spacer(Modifier.weight(1f)) else key(key(item)) { tile(item, Modifier.weight(1f)) }
        }
    }
}

/** Something with a cover in a grid. Holding it opens the menu that a row has behind its three dots. */
@Composable
fun Tile(
    name: String,
    subtitle: String,
    entries: () -> List<MenuEntry>,
    leadsTo: String,
    modifier: Modifier,
    centred: Boolean,
    /** What is in front of the name at the top of the menu. */
    small: @Composable () -> Unit,
    onOpen: () -> Unit,
    picture: @Composable () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(onClickLabel = leadsTo, onLongClickLabel = "More for $name", onLongClick = { menu = true }, onClick = onOpen)
            .padding(6.dp),
        horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        picture()
        Text(
            name,
            Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            subtitle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            textAlign = if (centred) TextAlign.Center else TextAlign.Start,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (menu) MenuSheet({ menu = false }, { SheetHeader(name, subtitle, small) }, entries)
}

/** The first cover in the folder, with a folder icon so that nobody takes it for an album. */
@Composable
fun FolderTile(folder: Folder, actions: SongActions, pins: Pins?, modifier: Modifier, onOpen: () -> Unit) {
    val cover = remember(folder) { folder.allSongs.firstNotNullOfOrNull { it.cover } }
    Tile(
        folder.name, songs(folder.songCount), { folderEntries(folder, actions, pins) }, "Open this folder", modifier, centred = false,
        { IconTile(R.drawable.ic_folder_filled) }, onOpen,
    ) {
        Box(Modifier.fillMaxWidth()) {
            TileCover(cover, RoundedCornerShape(18.dp))
            Box(Modifier.align(Alignment.BottomStart).padding(8.dp)) { IconTile(R.drawable.ic_folder_filled, 32.dp) }
            if (pins != null && folder.path in pins) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(28.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .semantics { contentDescription = "Pinned to Home" },
                    Alignment.Center,
                ) { Symbol(R.drawable.ic_pin_filled, Modifier.size(16.dp), MaterialTheme.colorScheme.onPrimary) }
            }
        }
    }
}

@Composable
fun AlbumInGrid(album: Album, actions: SongActions, modifier: Modifier, onOpen: () -> Unit) = Tile(
    album.name, describe(album), { groupEntries(album.songs, actions) }, "Show this album", modifier, centred = false,
    { Cover(album.cover, 48.dp) }, onOpen,
) { TileCover(album.cover, RoundedCornerShape(18.dp)) }
