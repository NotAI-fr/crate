package app.crate.player.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Album
import app.crate.player.library.AllPlaylists
import app.crate.player.library.Artist
import app.crate.player.library.Artists
import app.crate.player.library.FolderSort
import app.crate.player.library.Playlist
import app.crate.player.library.Playlists
import app.crate.player.library.ScanState
import app.crate.player.library.Song
import app.crate.player.settings.Arranged
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

enum class Section(val label: String) { AlbumArtists("Album artists"), Playlists("Playlists") }

/** What the Library tab shows. [key] is also how to get there again. */
sealed class LibraryPage(val key: String?, val depth: Int, val above: String?) {
    data object Sections : LibraryPage(null, 1, null)
    class OfArtist(val artist: Artist) : LibraryPage(keyOf(artist), 2, null)
    class OfAlbum(val album: Album, val artist: Artist) : LibraryPage(keyOf(album), 3, keyOf(artist))
    class OfPlaylist(val playlist: Playlist) : LibraryPage(keyOf(playlist.id), 2, null)

    companion object {
        fun keyOf(artist: Artist) = "artist ${artist.key}"
        fun keyOf(album: Album) = "album ${album.key}"
        fun keyOf(playlist: Long) = "playlist $playlist"

        /** The page called [key], or the nearest one above it when that has gone. */
        fun find(key: String?, artists: Artists, playlists: AllPlaylists): LibraryPage {
            val name = key.orEmpty().substringAfter(' ')
            return when (key?.substringBefore(' ')) {
                "artist" -> artists.artist(name)?.let(::OfArtist)
                "album" -> artists.artist(name.substringBefore('\n'))?.let { artist ->
                    artists.album(name)?.let { OfAlbum(it, artist) } ?: OfArtist(artist)
                }
                "playlist" -> playlists.find(name.toLong())?.let(::OfPlaylist)
                else -> null
            } ?: Sections
        }
    }
}

/** What can be done to a playlist, besides playing it. */
interface PlaylistActions {
    /** Whether each playlist also is a file in the user's playlist folder. */
    val areFiles: Boolean
    fun create()
    fun import()
    fun rename(playlist: Playlist)
    fun delete(playlist: Playlist)
    fun remove(playlist: Playlist, song: Song)
    fun move(playlist: Playlist, song: Song, above: Song?)
}

private val Artist.label: String get() = name ?: "No artist"

@Composable
fun LibraryScreen(
    page: LibraryPage,
    section: Section,
    onSection: (Section) -> Unit,
    artists: Artists,
    playlists: AllPlaylists,
    playingPath: String?,
    scan: ScanState,
    sort: FolderSort,
    onSort: (FolderSort) -> Unit,
    actions: SongActions,
    playlistActions: PlaylistActions,
    pictures: PictureActions,
    onOpen: (String?) -> Unit,
    /** Null when the settings are reached from another tab. */
    onSettings: (() -> Unit)?,
    onSearch: () -> Unit,
) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
    fun top(shown: Section) = shown.label to {
        onSection(shown)
        onOpen(null)
    }
    when (page) {
        LibraryPage.Sections -> {
            TabTitle("Library", onSettings, onSearch) {
                if (section == Section.AlbumArtists) SortMenu("Sort album artists", sort, "By name", onSort)
            }
            Column(Modifier.padding(horizontal = 16.dp)) { Choices(Section.entries, section, Section::label, onSection) }
            // Kept here, so each section is where it was left.
            val artistList = rememberLazyListState()
            val playlistList = rememberLazyListState()
            AnimatedContent(
                section,
                transitionSpec = { slideTowards(if (targetState > initialState) 1 else -1) },
                label = "section",
            ) { shown ->
                when (shown) {
                    Section.AlbumArtists -> ArtistList(artists, artistList, scan, sort, actions, pictures, onOpen)
                    Section.Playlists -> PlaylistList(playlists, playlistList, actions, playlistActions, onOpen)
                }
            }
        }
        is LibraryPage.OfArtist -> {
            val artist = page.artist
            val hasPicture = LocalArtistPictures.current[artist.key] != null
            PageTop(onSearch, listOf("Library" to top(Section.AlbumArtists).second)) {
                MoreMenu("More for ${artist.label}", { SheetHeader(artist.label, describe(artist)) { Cover(pictureOf(artist), 48.dp, CircleShape) } }) {
                    artistEntries(artist, hasPicture, actions, pictures)
                }
            }
            ArtistPage(page.artist, playingPath, actions, onOpen)
        }
        is LibraryPage.OfAlbum -> {
            val toArtist = { onOpen(page.above) }
            PageTop(onSearch, listOf("Library" to top(Section.AlbumArtists).second, page.artist.label to toArtist))
            AlbumPage(page.album, playingPath, actions, toArtist)
        }
        is LibraryPage.OfPlaylist -> {
            val playlist = page.playlist
            PageTop(onSearch, listOf("Library" to top(Section.AlbumArtists).second, top(Section.Playlists))) {
                if (playlist.id != Playlists.LIKED) PlaylistMenu(playlist, actions, playlistActions)
            }
            PlaylistPage(playlist, playingPath, actions, playlistActions)
        }
    }
}

@Composable
private fun PageTop(onSearch: () -> Unit, above: List<Pair<String, () -> Unit>>, buttons: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Trail(above, Modifier.weight(1f))
    SearchButton(onSearch)
    buttons()
}

@Composable
private fun PageList(state: LazyListState = rememberLazyListState(), content: LazyListScope.() -> Unit) =
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 16.dp), content = content)

@Composable
private fun ArtistList(
    artists: Artists,
    state: LazyListState,
    scan: ScanState,
    sort: FolderSort,
    actions: SongActions,
    pictures: PictureActions,
    onOpen: (String?) -> Unit,
) {
    val own = LocalArtistPictures.current
    val sorted = remember(artists, sort) {
        if (sort == FolderSort.Newest) artists.all.sortedByDescending { it.newest } else artists.all
    }
    val arrangement = LocalArrangement.current
    val asGrid = LocalDetails.current.library == Arranged.Grid
    PageList(state) {
        if (scan is ScanState.Reading || sorted.isEmpty()) {
            item(key = "scan") {
                Column(Modifier.padding(horizontal = 16.dp)) { ScanProgress(scan, showLooking = sorted.isEmpty()) }
                if (sorted.isEmpty() && scan == ScanState.Idle) NoMusic()
            }
        }
        if (asGrid) {
            tiles(arrangement.tiles, sorted, { LibraryPage.keyOf(it) }, "artist tile") { artist, space ->
                Tile(
                    artist.label, describe(artist), { artistEntries(artist, own[artist.key] != null, actions, pictures) }, "Show this artist", space, centred = true,
                    { Cover(pictureOf(artist), 48.dp, CircleShape) }, { onOpen(LibraryPage.keyOf(artist)) },
                ) { TileCover(pictureOf(artist), CircleShape) }
            }
        } else rows(arrangement.columns, sorted, { LibraryPage.keyOf(it) }, "artist") { _, artist ->
            GroupRow(
                artist.label, describe(artist), { artist.inAlbumOrder }, actions,
                { onOpen(LibraryPage.keyOf(artist)) },
                { artistEntries(artist, own[artist.key] != null, actions, pictures) },
            ) { Cover(pictureOf(artist), 48.dp, CircleShape) }
        }
    }
}

fun artistEntries(artist: Artist, hasPicture: Boolean, actions: SongActions, pictures: PictureActions): List<MenuEntry> {
    val forSongs = groupEntries(artist.inAlbumOrder, actions)
    // Songs without an artist have nobody to show.
    if (artist.name == null) return forSongs
    return forSongs + listOfNotNull(
        MenuEntry("Choose picture", R.drawable.ic_picture) { pictures.choose(artist) },
        MenuEntry("Remove picture", R.drawable.ic_delete) { pictures.remove(artist) }.takeIf { hasPicture },
    )
}

/** An artist, album or playlist in a list. */
@Composable
fun GroupRow(
    name: String,
    subtitle: String,
    songs: () -> List<Song>,
    actions: SongActions,
    onOpen: () -> Unit,
    entries: () -> List<MenuEntry>,
    /** A button for the queue instead of for shuffling. */
    queueButton: Boolean = false,
    leading: @Composable () -> Unit,
) = SwipeRow(right = SwipeAction("Add to queue", R.drawable.ic_queue_add) { actions.add(songs()) }.takeIf { songs().isNotEmpty() }) {
    ItemRow(name, subtitle, onClick = onOpen, leading = leading) {
        if (queueButton) {
            SymbolButton(R.drawable.ic_queue_add, "Add $name to the queue") { actions.add(songs()) }
        } else if (songs().isNotEmpty()) {
            SymbolButton(R.drawable.ic_shuffle, "Shuffle $name") { actions.shuffle(songs()) }
        }
        // The liked songs have no menu while there are none.
        if (entries().isNotEmpty()) MoreMenu("More for $name", { SheetHeader(name, subtitle, leading) }, entries)
    }
}

@Composable
private fun PlaylistList(
    playlists: AllPlaylists,
    state: LazyListState,
    actions: SongActions,
    playlistActions: PlaylistActions,
    onOpen: (String?) -> Unit,
) {
    val columns = LocalArrangement.current.columns
    PageList(state) {
        item(key = "liked") {
            PlaylistRow(playlists.liked, actions, playlistActions) { onOpen(LibraryPage.keyOf(it.id)) }
        }
        item(key = "yours") { SectionTitle("Your playlists") }
        rows(columns, playlists.own, { it.id }, "playlist") { _, playlist ->
            Column(Modifier.animateItem()) {
                PlaylistRow(playlist, actions, playlistActions) { onOpen(LibraryPage.keyOf(it.id)) }
            }
        }
        item(key = "create") {
            ItemRow("New playlist", "", Modifier.animateItem(), onClick = playlistActions::create, leading = { IconTile(R.drawable.ic_add) })
        }
        item(key = "import") {
            ItemRow(
                "Import a playlist", "From an .m3u or .m3u8 file", Modifier.animateItem(),
                onClick = playlistActions::import, leading = { IconTile(R.drawable.ic_folder_open) },
            )
        }
    }
}

@Composable
private fun PlaylistRow(playlist: Playlist, actions: SongActions, playlistActions: PlaylistActions, onOpen: (Playlist) -> Unit) =
    GroupRow(
        playlist.name, songs(playlist.songs.size), { playlist.songs }, actions, { onOpen(playlist) },
        { playlistEntries(playlist, actions, playlistActions) },
    ) { PlaylistTile(playlist) }

@Composable
private fun PlaylistTile(playlist: Playlist) {
    val liked = playlist.id == Playlists.LIKED
    IconTile(if (liked) R.drawable.ic_heart_filled else R.drawable.ic_playlist, main = liked)
}

@Composable
private fun PlaylistMenu(playlist: Playlist, actions: SongActions, playlistActions: PlaylistActions) =
    MoreMenu("More for ${playlist.name}", { SheetHeader(playlist.name, describe(playlist)) { PlaylistTile(playlist) } }) {
        playlistEntries(playlist, actions, playlistActions)
    }

private fun playlistEntries(playlist: Playlist, actions: SongActions, playlistActions: PlaylistActions): List<MenuEntry> {
    val forSongs = if (playlist.songs.isEmpty()) emptyList() else groupEntries(playlist.songs, actions)
    if (playlist.id == Playlists.LIKED) return forSongs
    return forSongs + listOf(
        MenuEntry("Rename", R.drawable.ic_edit) { playlistActions.rename(playlist) },
        MenuEntry(if (playlistActions.areFiles) "Delete playlist and its file" else "Delete playlist", R.drawable.ic_delete) { playlistActions.delete(playlist) },
    )
}

/** The picture, name and a few facts at the top of a page, with the three big buttons below. */
@Composable
private fun PageHeader(
    name: String,
    facts: List<String>,
    actions: SongActions,
    songs: () -> List<Song>,
    /** Leads to the artist, between the name and the facts. */
    link: Pair<String, () -> Unit>? = null,
    picture: @Composable () -> Unit,
) = Column(Modifier.padding(horizontal = 16.dp)) {
    val colours = MaterialTheme.colorScheme
    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        picture()
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                name,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (link != null) {
                Text(
                    link.first,
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClickLabel = "Show this artist", onClick = link.second)
                        .padding(vertical = 4.dp),
                    color = colours.primary,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            for (fact in facts) Text(fact, color = colours.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (songs().isNotEmpty()) PlayRow(actions, songs)
}

@Composable
private fun ArtistPage(artist: Artist, playingPath: String?, actions: SongActions, onOpen: (String?) -> Unit) {
    val arrangement = LocalArrangement.current
    PageList {
        item(key = "header") {
            PageHeader(artist.label, listOf(describe(artist)), actions, { artist.inAlbumOrder }) {
                MediumCover(pictureOf(artist), if (arrangement.roomy) 104.dp else 72.dp, CircleShape)
            }
        }
        if (artist.albums.isNotEmpty()) {
            item(key = "albums") {
                SectionTitle("Albums (${artist.albums.size})")
                LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) {
                    items(artist.albums, key = { it.key }) { album -> AlbumTile(album, album.year?.toString().orEmpty()) { onOpen(LibraryPage.keyOf(album))     }
}
            }
        }
    }
    item(key = "songs") { SectionTitle("Songs (${artist.songs.size})") }
    rows(arrangement.columns, artist.songs, { it.path }, "song") { index, song ->
        SongRow(song, albumAndLength(song), song.path == playingPath, actions, { actions.tap(artist.songs, index) })
    }
} }

@Composable
fun AlbumTile(
    album: Album,
    subtitle: String,
    size: Dp = if (LocalArrangement.current.roomy) 156.dp else 118.dp,
    onOpen: () -> Unit,
) = Column(
    Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClickLabel = "Show this album", onClick = onOpen).padding(6.dp).width(size),
) {
    MediumCover(album.cover, size)
    Text(
        album.name,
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
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun AlbumPage(album: Album, playingPath: String?, actions: SongActions, onOpenArtist: () -> Unit) = PageList {
    val songs = album.songs
    item(key = "header") {
        PageHeader(
            album.name,
            listOf(
                listOfNotNull(album.year?.toString(), songs(songs.size)).joinToString(", "),
                listOfNotNull(album.durationMs.takeIf { it > 0 }?.let(::totalLength), formats(songs)).joinToString(", "),
            ),
            actions,
            { songs },
            link = album.artist?.let { it to onOpenArtist },
        ) { MediumCover(album.cover, if (LocalArrangement.current.roomy) 184.dp else 124.dp) }
        Spacer(Modifier.height(10.dp))
    }
    val discs = songs.mapTo(HashSet()) { it.disc ?: 1 }.size
    // Without any track numbers, the order in the list is the best there is.
    val numbered = songs.any { it.track != null }
    itemsIndexed(songs, key = { _, song -> song.path }, contentType = { _, _ -> "song" }) { index, song ->
        val disc = song.disc ?: 1
        if (discs > 1 && disc != songs.getOrNull(index - 1)?.let { it.disc ?: 1 }) SectionTitle("Disc $disc")
        NumberedSongRow(if (numbered) song.track else index + 1, song, song.path == playingPath, actions) { actions.tap(songs, index) }
    }
}

@Composable
private fun PlaylistPage(playlist: Playlist, playingPath: String?, actions: SongActions, playlistActions: PlaylistActions) {
    val liked = playlist.id == Playlists.LIKED
    // While a song is being dragged, and until the playlist has caught up, the screen shows its own order.
    var dragOrder by remember(playlist) { mutableStateOf<List<Song>?>(null) }
    val songs = dragOrder ?: playlist.songs
    val list = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        val order = songs.toMutableList()
        val start = order.indexOfFirst { it.path == from.key }
        val end = order.indexOfFirst { it.path == to.key }
        if (start >= 0 && end >= 0) dragOrder = order.apply { add(end, removeAt(start)) }
    }
    PageList(list) {
        item(key = "header") {
            PageHeader(playlist.name, listOf(describe(playlist)), actions, { playlist.songs }) {
                IconTile(if (liked) R.drawable.ic_heart_filled else R.drawable.ic_playlist, 64.dp, main = liked)
            }
            Spacer(Modifier.height(10.dp))
        }
        if (songs.isEmpty()) {
            item(key = "empty") {
                Text(
                    if (liked) {
                        "Nothing here yet. Tap the heart on now playing, or press and hold the cover, to like a song."
                    } else {
                        "Nothing here yet. Tap the three dots next to a song, folder or artist, then Add to playlist."
                    },
                    Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        itemsIndexed(songs, key = { _, song -> song.path }, contentType = { _, _ -> "song" }) { index, song ->
            val row = @Composable { extra: List<MenuEntry>, handle: @Composable () -> Unit ->
                SongRow(
                    song, artistAndLength(song), song.path == playingPath, actions, { actions.tap(songs, index) },
                    extraEntries = extra,
                ) { handle() }
            }
            if (liked) {
                Column(Modifier.animateItem()) { row(emptyList()) {} }
            } else {
                ReorderableItem(reorder, song.path) {
                    row(listOf(MenuEntry("Remove from ${playlist.name}", R.drawable.ic_close) { playlistActions.remove(playlist, song) })) {
                        IconButton(
                            onClick = {},
                            Modifier.draggableHandle(
                                onDragStopped = {
                                    val order = dragOrder.orEmpty()
                                    val at = order.indexOf(song)
                                    if (at >= 0) playlistActions.move(playlist, song, order.getOrNull(at - 1))
                                },
                            ),
                        ) { Icon(painterResource(R.drawable.ic_drag), "Drag ${song.title}") }
                    }
                }
            }
        }
    }
}
