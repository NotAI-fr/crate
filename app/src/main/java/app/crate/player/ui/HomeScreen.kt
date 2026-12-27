package app.crate.player.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Album
import app.crate.player.library.AllPlaylists
import app.crate.player.library.Arrived
import app.crate.player.library.Folder
import app.crate.player.library.Playlist
import app.crate.player.library.Recent
import app.crate.player.library.ScanState
import app.crate.player.library.Song
import app.crate.player.library.byArrival
import app.crate.player.library.sharedFolder
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.QueueEntry
import app.crate.player.playback.QueueState
import app.crate.player.radio.Suggested
import app.crate.player.radio.Suggestion
import app.crate.player.settings.HomeLayout
import app.crate.player.settings.HomePart
import app.crate.player.settings.RecentAs
import app.crate.player.updates.Updates
import java.time.LocalDate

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
    knowsFavourites: Boolean,
    /** Null when they are off, or not there yet. */
    suggestions: List<Suggestion>?,
    state: QueueState,
    queue: PlayQueue,
    scan: ScanState,
    actions: SongActions,
    pins: Pins,
    updates: Updates,
    links: HomeLinks,
) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
    val columns = LocalArrangement.current.columns
    val recentSongs = remember(recent, layout.songCount) { recent.songs.take(layout.songCount) }
    val recentAlbums = remember(recent, layout.albumCount) { recent.albums.take(layout.albumCount) }
    var songsOpen by rememberSaveable { mutableStateOf(false) }
    var albumsOpen by rememberSaveable { mutableStateOf(false) }
    val playingPath = state.playingPath
    val list = rememberLazyListState()
    val update by updates.state.collectAsState()
    val offersUpdate = update.isForHome
    // A newer one matters more than what the last one brought.
    val arrived = update.arrived.takeIf { !offersUpdate }
    LaunchedEffect(offersUpdate) {
        // The list would keep what is on screen in its place, with the new card out of sight above it.
        if (offersUpdate && list.firstVisibleItemIndex <= 1) list.scrollToItem(0)
    }
    TabTitle("Home", links.settings, links.search)
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 16.dp)) {
        if (offersUpdate) item(key = "update") { Box(Modifier.animateItem()) { UpdateCard(updates, onHome = true) } }
        if (arrived != null) item(key = "arrived") { Box(Modifier.animateItem()) { ArrivedCard(arrived, updates) } }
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
                HomePart.Play -> item(key = "play") {
                    Column(Modifier.animateItem()) {
                        PlayButton(state.radio, knowsFavourites, actions::startRadioFromFavourite)
                        if (suggestions != null) Suggestions(suggestions, 2 * columns) { actions.startRadio(it.song) }
                    }
                }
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
                        layout.songs, part, R.drawable.ic_note, recentSongs.size, recent.songs.size, songsOpen,
                        onFold = { songsOpen = !songsOpen }, onOpen = { links.recent(RecentPage.Songs) },
                    ) { recentSongRows(columns, recentSongs, playingPath, actions) }
                }
                HomePart.RecentAlbums -> if (recent.albums.isNotEmpty()) {
                    recentPart(
                        layout.albums, part, R.drawable.ic_album, recentAlbums.size, recent.albums.size, albumsOpen,
                        onFold = { albumsOpen = !albumsOpen }, onOpen = { links.recent(RecentPage.Albums) },
                    ) {
                        item(key = "albums") {
                            LazyRow(Modifier.animateItem(), contentPadding = PaddingValues(horizontal = 14.dp)) {
                                items(recentAlbums, key = { it.key }) { album ->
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
    total: Int,
    open: Boolean,
    onFold: () -> Unit,
    onOpen: () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    item(key = part.name) {
        Box(Modifier.animateItem()) {
            when (shownAs) {
                RecentAs.List -> Row {
                    SectionTitle(part.label, Modifier.weight(1f).alignByBaseline())
                    if (total > count) ShowAll(part, Modifier.alignByBaseline().padding(end = 8.dp), onOpen)
                }
                RecentAs.Button -> LinkButton(part.label, icon, null, onClick = onOpen)
                RecentAs.Dropdown -> FoldTitle(part.label, open, onFold) {
                    if (open && total > count) ShowAll(part, onClick = onOpen) else CountText(count)
                }
            }
        }
    }
    if (shownAs == RecentAs.List || shownAs == RecentAs.Dropdown && open) content()
}

@Composable
private fun ShowAll(part: HomePart, modifier: Modifier = Modifier, onClick: () -> Unit) = Text(
    "Show all",
    modifier
        .clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = "Show all ${part.label.lowercase()}" }
        .padding(12.dp),
    color = MaterialTheme.colorScheme.primary,
    style = MaterialTheme.typography.labelLarge,
)

@Composable
private fun CountText(count: Int) =
    Text("$count", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

/** A title that folds what is below it open and closed. */
@Composable
private fun FoldTitle(title: String, open: Boolean, onClick: () -> Unit, beforeArrow: @Composable () -> Unit) {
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
        beforeArrow()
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

/** Everything by when it was added. */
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
    val today = LocalDate.now()
    ScreenTop(page.part.label, onUp)
    when (page) {
        RecentPage.Songs -> {
            val groups = remember(recent, today) { byArrival(recent.songs, Song::added, today) }
            Arrivals(groups) { group, before ->
                rows(arrangement.columns, group, Song::path, "song") { index, song ->
                    SongRow(
                        song, artistAndLength(song), song.path == playingPath, actions,
                        { actions.tap(recent.songs, before + index) }, Modifier.animateItem(),
                    )
                }
            }
        }
        RecentPage.Albums -> {
            val groups = remember(recent, today) { byArrival(recent.albums, Album::added, today) }
            Arrivals(groups) { group, _ ->
                tiles(arrangement.tiles, group, { it.key }, "album tile") { album, space ->
                    AlbumInGrid(album, actions, space) { onOpenAlbum(album) }
                }
            }
        }
    }
}

/** Each group below its title. [content] also gets how many came before the group. */
@Composable
private fun <T> Arrivals(groups: List<Arrived<T>>, content: LazyListScope.(List<T>, before: Int) -> Unit) =
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
        var before = 0
        for (group in groups) {
            item(key = "title ${group.title}", contentType = "title") { SectionTitle(group.title, Modifier.animateItem()) }
            content(group.items, before)
            before += group.items.size
        }
    }

/** For who only wants to hear music. While a radio is on, it goes to another one. */
@Composable
private fun PlayButton(radio: Song?, knowsFavourites: Boolean, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val touches = remember { MutableInteractionSource() }
    AnimatedContent(
        radio,
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .bouncy(touches, calm = true)
            .clip(RoundedCornerShape(32.dp))
            .background(colours.primary)
            .clickable(touches, LocalIndication.current, role = Role.Button, onClick = onClick),
        transitionSpec = { fadeIn(tween(180, delayMillis = 60)) togetherWith fadeOut(tween(120)) },
        contentAlignment = Alignment.CenterStart,
        contentKey = { it?.path },
        label = "play button",
    ) { from ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 104.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
                if (from == null) {
                    Symbol(R.drawable.ic_play, Modifier.size(60.dp), colours.onPrimary)
                } else {
                    Symbol(R.drawable.ic_swap, Modifier.size(44.dp), colours.onPrimary)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (from == null) "Play" else "Something else",
                    color = colours.onPrimary,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    when {
                        from != null -> "Playing songs like ${from.title}"
                        knowsFavourites -> "Starts with a song you love"
                        else -> "Starts with one of your songs"
                    },
                    color = colours.onPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Suggestions(suggestions: List<Suggestion>, columns: Int, onChoose: (Suggestion) -> Unit) {
    if (suggestions.isEmpty()) return Hint("Suggestions come once Crate has analysed your songs and knows what you like.")
    SectionTitle("Or start with")
    Crossfade(suggestions, Modifier.padding(horizontal = 16.dp), label = "suggestions") { shown ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (row in shown.chunked(columns)) {
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (suggestion in row) SuggestionTile(suggestion, Modifier.weight(1f).fillMaxHeight()) { onChoose(suggestion) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun SuggestionTile(suggestion: Suggestion, modifier: Modifier, onClick: () -> Unit) = Row(
    modifier
        .clip(RoundedCornerShape(16.dp))
        .background(MaterialTheme.colorScheme.soft)
        .clickable(role = Role.Button, onClick = onClick)
        .padding(8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Cover(suggestion.song.cover, 44.dp)
    Spacer(Modifier.width(10.dp))
    Text(
        when (suggestion.hint) {
            Suggested.MoreLike -> "More like ${suggestion.song.title}"
            Suggested.NotLately -> "Not heard in a while"
            Suggested.OnRepeat -> "On repeat lately"
            Suggested.BarelyPlayed -> "Barely played yet"
        },
        style = MaterialTheme.typography.labelLarge,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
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
