package app.crate.player.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Album
import app.crate.player.library.AllPlaylists
import app.crate.player.library.Folder
import app.crate.player.library.Playlist
import app.crate.player.library.Recent
import app.crate.player.library.ScanState
import app.crate.player.library.Song
import app.crate.player.library.sharedFolder
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.QueueEntry
import app.crate.player.playback.QueueState
import app.crate.player.settings.HomeLayout
import app.crate.player.settings.HomePart
import app.crate.player.settings.RecentAs
import app.crate.player.updates.Updates

/** Something recently added that has a page of its own instead of a place on Home. */
enum class RecentPage(val part: HomePart) { Songs(HomePart.RecentSongs), Albums(HomePart.RecentAlbums) }

/** Where Home leads to. */
class HomeLinks(
    val folder: (Folder) -> Unit,
    val album: (Album) -> Unit,
    val playlist: (Playlist) -> Unit,
    val recent: (RecentPage) -> Unit,
    val player: () -> Unit,
    val settings: () -> Unit,
    val search: () -> Unit,
)

@Composable
fun HomeScreen(
    layout: HomeLayout,
    top: Folder,
    pinned: List<Folder>,
    recent: Recent,
    playlists: AllPlaylists,
    state: QueueState,
    queue: PlayQueue,
    scan: ScanState,
    actions: SongActions,
    pins: Pins,
    updates: Updates,
    links: HomeLinks,
) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
    val columns = LocalArrangement.current.columns
    val recentSongs = recentSongs(recent)
    var songsOpen by rememberSaveable { mutableStateOf(false) }
    var albumsOpen by rememberSaveable { mutableStateOf(false) }
    val playingPath = state.current?.song?.path
    val list = rememberLazyListState()
    val update by updates.state.collectAsState()
    val offersUpdate = update.isForHome
    LaunchedEffect(offersUpdate) {
        // The list would keep what is on screen in its place, with the new card out of sight above it.
        if (offersUpdate && list.firstVisibleItemIndex <= 1) list.scrollToItem(0)
    }
    TabTitle("Home", links.settings, links.search)
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 16.dp)) {
        if (offersUpdate) item(key = "update") { Box(Modifier.animateItem()) { UpdateCard(updates, onHome = true) } }
        if (scan is ScanState.Reading || top.songCount == 0) {
            item(key = "scan") {
                Column(Modifier.padding(horizontal = 16.dp)) { ScanProgress(scan, showLooking = top.songCount == 0) }
                if (top.songCount == 0 && scan == ScanState.Idle) NoMusic()
            }
        }
        if (layout.parts.isEmpty()) item(key = "nothing") { Hint("Nothing is on Home. You can choose what is under Settings, Home & tabs.") }
        for (part in layout.parts) {
            // Without music, only the queue could have something to show.
            if (part != HomePart.CarryOn && top.songCount == 0) continue
            when (part) {
                HomePart.CarryOn -> state.current?.let { current ->
                    item(key = "carry on") {
                        Column(Modifier.animateItem()) {
                            SectionTitle("Carry on listening")
                            CarryOn(state, current, top, queue, links.player)
                        }
                    }
                }
                HomePart.ShuffleAll -> item(key = "shuffle all") {
                    Row(Modifier.animateItem().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                        val label = if (top.songCount == 1) "Shuffle all" else "Shuffle all ${songs(top.songCount)}"
                        BigButton(label, R.drawable.ic_shuffle, joined(start = true, end = true)) { actions.shuffle(top.allSongs) }
                    }
                }
                HomePart.Pinned -> {
                    item(key = "pinned") { Box(Modifier.animateItem()) { SectionTitle("Pinned folders") } }
                    if (pinned.isEmpty()) {
                        item(key = "no pins") { Hint("Swipe a folder to the left to pin it here, or use its three dots.", Modifier.animateItem()) }
                    }
                    rows(columns, pinned, { "pinned ${it.path}" }, "folder") { _, folder ->
                        PinnedFolder(folder, Modifier.animateItem(), actions, pins) { links.folder(folder) }
                    }
                }
                HomePart.RecentSongs -> if (recentSongs.isNotEmpty()) {
                    recentPart(
                        layout.songs, part, R.drawable.ic_note, recentSongs.size, songsOpen,
                        onFold = { songsOpen = !songsOpen }, onOpen = { links.recent(RecentPage.Songs) },
                    ) { recentSongRows(columns, recentSongs, playingPath, actions) }
                }
                HomePart.RecentAlbums -> if (recent.albums.isNotEmpty()) {
                    recentPart(
                        layout.albums, part, R.drawable.ic_album, recent.albums.size, albumsOpen,
                        onFold = { albumsOpen = !albumsOpen }, onOpen = { links.recent(RecentPage.Albums) },
                    ) {
                        item(key = "albums") {
                            LazyRow(Modifier.animateItem(), contentPadding = PaddingValues(horizontal = 14.dp)) {
                                items(recent.albums, key = { it.key }) { album ->
                                    AlbumTile(album, album.artist.orEmpty()) { links.album(album) }
                                }
                            }
                        }
                    }
                }
                HomePart.Liked -> item(key = "liked") {
                    LinkButton("Liked songs", R.drawable.ic_heart_filled, playlists.liked.songs.size, Modifier.animateItem()) {
                        links.playlist(playlists.liked)
                    }
                }
                HomePart.Playlists -> {
                    item(key = "playlists") { Box(Modifier.animateItem()) { SectionTitle("Playlists") } }
                    if (playlists.own.isEmpty()) {
                        item(key = "no playlists") { Hint("The playlists you make in the Library show up here.", Modifier.animateItem()) }
                    }
                    rows(columns, playlists.own, { "playlist ${it.id}" }, "playlist") { _, playlist ->
                        Box(Modifier.animateItem()) {
                            ItemRow(
                                playlist.name, songs(playlist.songs.size),
                                onClick = { links.playlist(playlist) }, leading = { IconTile(R.drawable.ic_playlist) },
                            ) {
                                if (playlist.songs.isNotEmpty()) {
                                    SymbolButton(R.drawable.ic_shuffle, "Shuffle ${playlist.name}") { actions.shuffle(playlist.songs) }
                                    SymbolButton(R.drawable.ic_play, "Play ${playlist.name}") { actions.play(playlist.songs) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** An even number where two are next to each other. */
@Composable
private fun recentSongs(recent: Recent): List<Song> {
    val columns = LocalArrangement.current.columns
    return remember(recent, columns) { if (columns == 1) recent.songs.take(5) else recent.songs }
}

private fun LazyListScope.recentSongRows(columns: Int, songs: List<Song>, playingPath: String?, actions: SongActions) =
    rows(columns, songs, { "song ${it.path}" }, "song") { index, song ->
        SongRow(
            song,
            listOfNotNull(song.artist, whenAdded(song.added)).joinToString(", "),
            song.path == playingPath,
            actions,
            { actions.tap(songs, index) },
            Modifier.animateItem(),
        )
    }

/** [content] below its title, folded away below it, or on a page of its own. */
private fun LazyListScope.recentPart(
    shownAs: RecentAs,
    part: HomePart,
    @DrawableRes icon: Int,
    count: Int,
    open: Boolean,
    onFold: () -> Unit,
    onOpen: () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    item(key = part.name) {
        Box(Modifier.animateItem()) {
            when (shownAs) {
                RecentAs.List -> SectionTitle(part.label)
                RecentAs.Button -> LinkButton(part.label, icon, count, onClick = onOpen)
                RecentAs.Dropdown -> FoldTitle(part.label, count, open, onFold)
            }
        }
    }
    if (shownAs == RecentAs.List || shownAs == RecentAs.Dropdown && open) content()
}

/** A title that folds what is below it open and closed. */
@Composable
private fun FoldTitle(title: String, count: Int, open: Boolean, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { stateDescription = if (open) "Open" else "Closed" }
            .heightIn(min = 48.dp)
            .padding(start = 20.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), color = colours.primary, style = MaterialTheme.typography.labelLarge)
        Text("$count", color = colours.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        FoldArrow(open, colours.primary)
    }
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.padding(horizontal = 20.dp, vertical = 6.dp),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.bodyMedium,
)

/** The page behind a button on Home. */
@Composable
fun RecentScreen(
    page: RecentPage,
    recent: Recent,
    playingPath: String?,
    actions: SongActions,
    onOpenAlbum: (Album) -> Unit,
    onUp: () -> Unit,
) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
    val arrangement = LocalArrangement.current
    val songs = recentSongs(recent)
    ScreenTop(page.part.label, onUp)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        when (page) {
            RecentPage.Songs -> recentSongRows(arrangement.columns, songs, playingPath, actions)
            RecentPage.Albums -> tiles(arrangement.tiles, recent.albums, { it.key }, "album tile") { album, space ->
                AlbumInGrid(album, actions, space) { onOpenAlbum(album) }
            }
        }
    }
}

/** The queue as it was left, with one button to go on. */
@Composable
private fun CarryOn(state: QueueState, current: QueueEntry, top: Folder, queue: PlayQueue, onOpenPlayer: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val from = remember(state.entries, top) {
        sharedFolder(state.entries.map { it.song })?.let(top::pathTo)?.last()?.name
    }
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(colours.primaryContainer)
            .clickable(onClickLabel = "Show this song", onClick = onOpenPlayer)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crossfade(current.song, Modifier.weight(1f), label = "song") { song ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(song.cover, 60.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        song.title,
                        color = colours.onPrimaryContainer,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        queueLine(state, from),
                        color = colours.onPrimaryContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        BouncyButton(Modifier.size(52.dp).background(colours.primary, RoundedCornerShape(16.dp)), calm = true, onClick = queue::togglePlaying) {
            PlayPauseIcon(state.playing, tint = colours.onPrimary)
        }
    }
}

@Composable
private fun PinnedFolder(folder: Folder, modifier: Modifier, actions: SongActions, pins: Pins, onOpen: () -> Unit) = SwipeRow(
    modifier,
    right = SwipeAction("Add to queue", R.drawable.ic_queue_add) { actions.add(folder.allSongs) },
    left = SwipeAction("Unpin", R.drawable.ic_unpin, takesRowAway = true) { pins.toggle(folder) },
) {
    ItemRow(folder.name, songs(folder.songCount), onClick = onOpen, leading = { IconTile(R.drawable.ic_folder_filled) }) {
        SymbolButton(R.drawable.ic_shuffle, "Shuffle ${folder.name}") { actions.shuffle(folder.allSongs) }
        SymbolButton(R.drawable.ic_play, "Play ${folder.name}") { actions.play(folder.allSongs) }
    }
}
