package app.crate.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Album
import app.crate.player.library.Artists
import app.crate.player.library.Folder
import app.crate.player.library.Found
import app.crate.player.library.ScanState
import app.crate.player.library.SearchIndex
import app.crate.player.library.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

/** How many folders, albums and artists show at first, so the songs below them aren't far away. */
private const val FEW = 4

/** One box for everything, with what is found showing while typing. */
@Composable
fun SearchScreen(
    text: TextFieldState,
    top: Folder,
    artists: Artists,
    playingPath: String?,
    scan: ScanState,
    actions: SongActions,
    pictures: PictureActions,
    pins: Pins?,
    onOpenFolder: (Folder) -> Unit,
    onOpenInLibrary: (String) -> Unit,
    onPlay: (Song) -> Unit,
    onUp: () -> Unit,
) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
    val index by produceState<SearchIndex?>(null, top, artists) {
        value = withContext(Dispatchers.Default) { SearchIndex(top, artists) }
    }
    // Until there are new results, the ones before stay.
    val found by produceState<Found?>(null, index) {
        val ready = index ?: return@produceState
        snapshotFlow { text.text.toString() }.collectLatest { typed ->
            value = withContext(Dispatchers.Default) { ready.search(typed) }
        }
    }

    SearchBox(text, onUp)
    if (scan is ScanState.Reading) {
        Column(Modifier.padding(horizontal = 16.dp)) { ScanProgress(scan, showLooking = false) }
    }
    val results = found ?: return@Column
    if (results.isEmpty) {
        if (results.query.isNotBlank()) {
            Text(
                "Nothing found for \"${results.query.trim()}\".",
                Modifier.padding(20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        Results(results, playingPath, actions, pictures, pins, onOpenFolder, onOpenInLibrary, onPlay)
    }
}

@Composable
private fun SearchBox(text: TextFieldState, onUp: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    // Not after coming back from something that was found, when the results are what matters.
    LaunchedEffect(Unit) { if (text.text.isEmpty()) focus.requestFocus() }
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)
            .fillMaxWidth()
            .height(52.dp)
            .clip(CircleShape)
            .background(colours.soft)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolButton(R.drawable.ic_back, "Close search", onClick = onUp)
        BasicTextField(
            text,
            Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "Search" },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colours.onSurface),
            cursorBrush = SolidColor(colours.accentOnSoft),
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
            onKeyboardAction = { keyboard?.hide() },
            decorator = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.text.isEmpty()) {
                        Text(
                            "Search your music",
                            color = colours.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    field()
                }
            },
        )
        if (text.text.isNotEmpty()) {
            SymbolButton(R.drawable.ic_close, "Clear search") {
                text.clearText()
                focus.requestFocus()
                keyboard?.show()
            }
        }
    }
}

@Composable
private fun Results(
    found: Found,
    playingPath: String?,
    actions: SongActions,
    pictures: PictureActions,
    pins: Pins?,
    onOpenFolder: (Folder) -> Unit,
    onOpenInLibrary: (String) -> Unit,
    onPlay: (Song) -> Unit,
) {
    val list = rememberLazyListState()
    var allFolders by rememberSaveable(found.query) { mutableStateOf(false) }
    var allAlbums by rememberSaveable(found.query) { mutableStateOf(false) }
    var allArtists by rememberSaveable(found.query) { mutableStateOf(false) }

    // Something else was typed, so the best matches are at the top again.
    var shownFor by rememberSaveable { mutableStateOf(found.query) }
    LaunchedEffect(found.query) {
        if (shownFor != found.query) list.requestScrollToItem(0)
        shownFor = found.query
    }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect { if (it is DragInteraction.Start) keyboard?.hide() }
    }

    val own = LocalArtistPictures.current
    val columns = LocalArrangement.current.columns
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 16.dp)) {
        group(columns, "Folders", found.folders, allFolders, { allFolders = true }, { it.folder.path!! }) { (folder, inside) ->
            val count = songs(folder.songCount)
            FolderRow(folder, actions, pins, if (inside != null) "In $inside, $count" else count) { onOpenFolder(folder) }
        }
        group(columns, "Albums", found.albums, allAlbums, { allAlbums = true }, Album::key) { album ->
            GroupRow(
                album.name, describe(album), { album.songs }, actions, { onOpenInLibrary(LibraryPage.keyOf(album)) },
                { groupEntries(album.songs, actions) }, queueButton = true,
            ) { Cover(album.cover, 48.dp) }
        }
        group(columns, "Artists", found.artists, allArtists, { allArtists = true }, { it.key }) { artist ->
            GroupRow(
                artist.name.orEmpty(), describe(artist), { artist.inAlbumOrder }, actions,
                { onOpenInLibrary(LibraryPage.keyOf(artist)) },
                { artistEntries(artist, own[artist.key] != null, actions, pictures) }, queueButton = true,
            ) { Cover(pictureOf(artist), 48.dp, CircleShape) }
        }
        group(columns, "Songs", found.songs, all = true, {}, Song::path) { song ->
            SongRow(song, artistAndLength(song), song.path == playingPath, actions, { keyboard?.hide(); onPlay(song) }) {
                SymbolButton(R.drawable.ic_queue_add, "Add ${song.title} to the queue") { actions.add(listOf(song)) }
            }
        }
    }
}

/** One kind of thing that was found. Shows the first few, unless [all] should be there. */
private fun <T> LazyListScope.group(
    columns: Int,
    title: String,
    found: List<T>,
    all: Boolean,
    onShowAll: () -> Unit,
    key: (T) -> String,
    row: @Composable LazyItemScope.(T) -> Unit,
) {
    if (found.isEmpty()) return
    // One more row takes no more room than a button that would show it.
    val shown = if (all || found.size <= FEW + 1) found else found.take(FEW)
    item(key = title, contentType = "title") { SectionTitle(title) }
    rows(columns, shown, { "$title ${key(it)}" }, title) { _, item -> row(item) }
    if (shown.size < found.size) {
        item(key = "all $title", contentType = "all") {
            TextButton(onShowAll, Modifier.padding(start = 8.dp)) { Text("Show all ${found.size} ${title.lowercase()}") }
        }
    }
}
