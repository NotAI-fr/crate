package app.crate.player.ui

import android.content.Intent
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.crate.player.R
import app.crate.player.library.Artists
import app.crate.player.library.Covers
import app.crate.player.library.Folder
import app.crate.player.library.FolderSort
import app.crate.player.library.Library
import app.crate.player.library.Playlist
import app.crate.player.library.PlaylistFiles
import app.crate.player.library.Playlists
import app.crate.player.library.Recent
import app.crate.player.library.Song
import app.crate.player.library.buildArtists
import app.crate.player.library.buildFolders
import app.crate.player.library.isInsideAny
import app.crate.player.library.recentlyAdded
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.QueueEntry
import app.crate.player.playback.QueueState
import app.crate.player.playback.Undo
import app.crate.player.settings.Backup
import app.crate.player.settings.Settings as AppSettings
import app.crate.player.settings.Tab
import java.io.Serializable
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Home shows one less where its rows aren't next to each other.
private const val RECENT_SONGS = 6
private const val RECENT_ALBUMS = 10

@Composable
fun CrateScreen(library: Library, playlists: Playlists, files: PlaylistFiles, queue: PlayQueue, covers: Covers, settings: AppSettings) {
    var allowed by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    LifecycleResumeEffect(Unit) {
        val now = Environment.isExternalStorageManager()
        if (now && !allowed) library.rescan()
        allowed = now
        onPauseOrDispose {}
    }
    val roots by library.roots.collectAsState()

    val details by settings.details.collectAsState()

    CompositionLocalProvider(
        LocalCovers provides remember(covers) { CoverLoader(covers) },
        LocalDetails provides details,
    ) {
        Surface(Modifier.fillMaxSize()) {
            when {
                !allowed -> AskForAccess()
                roots.isEmpty() -> FolderPicker(onPick = library::addRoot, onCancel = null)
                else -> {
                    val window = LocalWindowInfo.current.containerSize
                    val playing by remember(queue) { queue.state.map { it?.current != null && !it.stopped } }.collectAsState(false)
                    val arrangement = with(LocalDensity.current) { arrange(window.width.toDp(), window.height.toDp(), playing) }
                    CompositionLocalProvider(LocalArrangement provides arrangement) {
                        Main(library, playlists, files, queue, settings)
                    }
                }
            }
        }
    }
}

@Composable
private fun AskForAccess() {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).centred().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Welcome to Crate", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "To play your music and read the lyrics files next to it, Crate needs access to files on this " +
                "device. You choose the folders next, and Crate only looks inside those. It has no internet access.",
        )
        Text("On the next screen, turn on the switch for Crate, then come back here.")
        Button({
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, "package:${context.packageName}".toUri()),
            )
        }) { Text("Allow access") }
    }
}

@Composable
private fun Main(library: Library, playlists: Playlists, files: PlaylistFiles, queue: PlayQueue, settings: AppSettings) {
    val songs by library.songs.collectAsState()
    val roots by library.roots.collectAsState()
    val allIgnored by library.ignored.collectAsState()
    // The others have no effect.
    val ignored = remember(roots, allIgnored) { allIgnored.filter { isInsideAny(it, roots) } }
    val scan by library.scan.collectAsState()
    val queueState by queue.state.collectAsState()
    val appearance by settings.appearance.collectAsState()
    val behaviour by settings.behaviour.collectAsState()

    val tabs by settings.tabs.collectAsState()
    val pinned by settings.pinned.collectAsState()

    // Shows a folder also when the tab for folders is hidden, because Home and now playing lead there.
    var tab by rememberSaveable { mutableStateOf(tabs.first()) }
    var openFolder by rememberSaveable { mutableStateOf<String?>(null) }
    // The folder or album that was opened from Home, where going back leads to Home again.
    var fromHome by rememberSaveable { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf(FolderSort.Name) }
    var openInLibrary by rememberSaveable { mutableStateOf<String?>(null) }
    var section by rememberSaveable { mutableStateOf(Section.AlbumArtists) }
    var artistSort by rememberSaveable { mutableStateOf(FolderSort.Name) }
    var settingsPage by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    // Search lies over the tab it was opened from.
    var searching by rememberSaveable { mutableStateOf(false) }
    val searchText = rememberTextFieldState()
    var searchedFrom by rememberSaveable { mutableStateOf<SearchedFrom?>(null) }
    // The folder or Library page that was opened from the results, where going back leads to them again.
    var fromSearch by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }

    val top by produceState<Folder?>(null, songs, roots, sort) {
        val known = songs ?: return@produceState
        value = withContext(Dispatchers.Default) { buildFolders(roots, known.values.toList(), sort) }
    }

    val shelves by produceState<Shelves?>(null, songs) {
        val known = songs ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val artists = buildArtists(known.values)
            Shelves(artists, recentlyAdded(known.values, artists, RECENT_SONGS, RECENT_ALBUMS))
        }
    }
    val lists by playlists.all.collectAsState()
    val liked = playlists.liked.collectAsState(emptySet())

    val snackbars = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val accessibility = LocalAccessibilityManager.current
    // For what the user has to know, even with messages switched off.
    val insist: Announce = remember(snackbars, accessibility) {
        { message, undo -> scope.launch { snackbars.showBriefly(message, undo, accessibility) } }
    }
    val announce: Announce = remember(insist) {
        { message, undo -> if (settings.behaviour.value.messages) insist(message, undo) }
    }
    LaunchedEffect(queue) {
        queue.unplayable.collect { insist("Skipped ${it.title}, it can't be played", null) }
    }

    LaunchedEffect(files) { files.notices.collect { insist(it, null) } }

    // Before the pickers, so that an answer from Android always finds them.
    val playlistFolder by files.folder.collectAsState()
    val transfers = rememberTransfers(files, remember(library, playlists, files, settings) { Backup(library, playlists, files, settings) }, insist) {
        settingsPage = null
        searching = false
        tab = Tab.Library
        section = Section.Playlists
        openInLibrary = LibraryPage.keyOf(it)
    }

    when (picking) {
        Picking.Music -> return FolderPicker(
            onPick = {
                library.addRoot(it)
                picking = null
            },
            onCancel = { picking = null },
        )
        Picking.Ignored -> return IgnoredFolderPicker(
            roots,
            ignored,
            onPick = {
                library.ignore(it)
                picking = null
            },
            onCancel = { picking = null },
        )
        Picking.Playlists -> return PlaylistFolderPicker(
            onPick = {
                files.choose(it)
                picking = null
            },
            onCancel = { picking = null },
        )
        null -> Unit
    }

    // These are back within moments of opening the app.
    val folders = top ?: return
    val playback = queueState ?: return
    val everyone = shelves?.artists ?: return
    val recent = shelves?.recent ?: return
    val myLists = lists ?: return
    var addingToPlaylist by remember { mutableStateOf<List<Song>?>(null) }
    val actions = remember(queue, announce) {
        CrateActions(queue, playlists, liked, announce) { if (it.isNotEmpty()) addingToPlaylist = it }
    }
    var naming by remember { mutableStateOf<Naming?>(null) }
    val playlistActions = remember(playlists, announce, transfers) {
        EditPlaylists(playlists, files, announce, insist, transfers.askPlaylist) { naming = it }
    }

    val player = rememberSheet()
    val queueSheet = rememberSheet()
    val current = playback.current
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    val arrangement = LocalArrangement.current
    // With enough room, now playing also stays open beside everything else, with a queue and lyrics of its own.
    val sideQueue = rememberSheet()
    var sideLyrics by rememberSaveable { mutableStateOf(false) }
    val sidePlayer = arrangement.playerWidth != null && current != null && !playback.stopped
    LaunchedEffect(current == null) { if (current == null) player.close() }
    // Now playing always comes back with the cover, whichever way it went.
    LaunchedEffect(player.visible) {
        if (!player.visible) {
            queueSheet.closeAtOnce()
            showLyrics = false
        }
    }
    val nothingOn = current == null || playback.stopped
    LaunchedEffect(nothingOn) {
        if (nothingOn) {
            sideQueue.close()
            sideLyrics = false
        }
    }

    fun openPlayer() {
        showLyrics = false
        queueSheet.closeAtOnce()
        player.open()
    }

    fun stop() {
        player.close()
        announce("Stopped", queue.stop())
    }

    fun goTo(where: Tab) {
        settingsPage = null
        fromHome = null
        fromSearch = null
        searching = false
        tab = where
    }

    /** The tab that is on screen already goes back to where it starts. */
    fun choose(where: Tab) {
        if (where == tab && settingsPage == null && !searching) {
            if (where == Tab.Folders) openFolder = null
            if (where == Tab.Library) openInLibrary = null
        }
        goTo(where)
    }

    fun openSearch() {
        searchedFrom = SearchedFrom(tab, openFolder, openInLibrary, fromHome)
        searchText.clearText()
        searching = true
    }

    /** With everything below as it was, so that closing the search leads there. */
    fun backToSearch() {
        searchedFrom?.let {
            goTo(it.tab)
            openFolder = it.folder
            openInLibrary = it.libraryPage
            fromHome = it.fromHome
        }
        searching = true
    }

    val trail = remember(folders, openFolder) { trailTo(folders, openFolder) }
    val inFolder = tab == Tab.Folders && trail.size > 1
    val libraryPage = remember(everyone, myLists, openInLibrary) { LibraryPage.find(openInLibrary, everyone, myLists) }
    val inLibrary = tab == Tab.Library && libraryPage != LibraryPage.Sections
    val openedPage = when (tab) {
        Tab.Folders -> openFolder
        Tab.Library -> libraryPage.key
        else -> null
    }
    val wasFound = fromSearch != null && fromSearch == openedPage
    BackHandler(enabled = settingsPage != null || searching || wasFound || inFolder || inLibrary || tab != tabs.first()) {
        when {
            settingsPage != null -> settingsPage = settingsPage?.above
            searching -> searching = false
            wasFound -> backToSearch()
            tab == Tab.Folders && fromHome != null && fromHome == openFolder -> goTo(Tab.Home)
            inFolder -> openFolder = trail[trail.size - 2].path
            tab == Tab.Library && fromHome != null && fromHome == openInLibrary -> goTo(Tab.Home)
            inLibrary -> openInLibrary = libraryPage.above
            else -> goTo(tabs.first())
        }
    }

    // Without Home there is nothing to pin to.
    val pins = remember(pinned, Tab.Home in tabs) {
        if (Tab.Home !in tabs) return@remember null
        Pins(pinned) { folder ->
            val path = folder.path ?: return@Pins
            val before = settings.pinned.value
            val wasPinned = path in before
            settings.changePinned { if (wasPinned) this - path else this + path }
            announce(if (wasPinned) "Unpinned ${folder.name}" else "Pinned ${folder.name} to Home") {
                settings.changePinned { before }
            }
        }
    }
    // The queue has no search button, unless there is no other place for one.
    val searchOnQueue = tabs.all { it == Tab.Queue }
    val settingsButton = listOf(Tab.Home, Tab.Folders, Tab.Library, Tab.Queue).first { it in tabs }

    addingToPlaylist?.let { adding ->
        AddToPlaylistSheet(
            adding,
            myLists.own,
            onClosed = { addingToPlaylist = null },
            onAdd = { playlist ->
                val new = playlists.countNew(playlist.id, adding)
                when {
                    new == 0 -> announce("Already in ${playlist.name}", null)
                    adding.size == 1 -> announce("Added to ${playlist.name}", playlists.add(playlist.id, adding))
                    else -> announce("Added ${songs(new)} to ${playlist.name}", playlists.add(playlist.id, adding))
                }
            },
            onCreate = { name ->
                val id = playlists.create(name, adding)
                announce("Added to $name") { playlists.delete(id) }
            },
        )
    }
    naming?.let { asked ->
        NameSheet(asked.playlist?.name, onClosed = { naming = null }) { name ->
            val playlist = asked.playlist
            if (playlist == null) {
                openInLibrary = LibraryPage.keyOf(playlists.create(name))
            } else if (name != playlist.name) {
                announce("Renamed to $name", playlists.rename(playlist.id, name))
            }
        }
    }

    // Nobody sees these screens keep up while now playing covers them, only that it takes time.
    val behind = whenQuiet(playback, unseen = player.covers)

    @Composable
    fun NowPlaying(state: QueueState, current: QueueEntry, sheet: Sheet, lyrics: Boolean, onLyrics: (Boolean) -> Unit, beside: Boolean, modifier: Modifier) =
        NowPlayingScreen(
            state = state,
            current = current,
            queue = queue,
            queueSheet = sheet,
            settled = beside || player.covers,
            showLyrics = lyrics,
            onShowLyrics = onLyrics,
            liked = actions.isLiked(current.song),
            // Without a message, because the heart on the screen says it.
            onLike = { playlists.toggleLiked(current.song) },
            onAddToPlaylist = { actions.addToPlaylist(listOf(current.song)) },
            links = remember(current.song, everyone) {
                fun open(page: String): () -> Unit = {
                    goTo(Tab.Library)
                    openInLibrary = page
                    player.close()
                }
                SongLinks(
                    folder = {
                        goTo(Tab.Folders)
                        openFolder = current.song.folder
                        player.close()
                    },
                    album = everyone.albumOf(current.song)?.let { open(LibraryPage.keyOf(it)) },
                    artist = everyone.artistOf(current.song)?.takeIf { it.name != null }?.let { open(LibraryPage.keyOf(it)) },
                )
            },
            onFullScreen = (::openPlayer).takeIf { beside },
            onStop = ::stop,
            announce = announce,
            modifier = modifier,
        )

    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    // The sides of the screen that nothing else keeps clear of a camera or Android's own buttons.
    val freeSides = when {
        !arrangement.sideTabs -> WindowInsetsSides.Horizontal
        sidePlayer -> null
        else -> WindowInsetsSides.End
    }
    val clearOfSides = if (freeSides != null) Modifier.windowInsetsPadding(bars.only(freeSides)) else Modifier
    val barsHeight = remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().onSizeChanged { player.height = it.height.toFloat() }) {
        Row(Modifier.fillMaxSize().then(if (player.covers) Modifier.hidden() else Modifier)) {
            if (arrangement.sideTabs) SideTabs(tabs, tab.takeUnless { searching }, ::choose)
            Column(Modifier.weight(1f)) {
                Box(Modifier.weight(1f).then(clearOfSides).then(if (searching) Modifier.aboveKeyboard { barsHeight.intValue } else Modifier)) {
                    // Remembers how far each folder was scrolled.
                    val screens = rememberSaveableStateHolder()
                    AnimatedContent(
                        Place(
                            tab, tabs.indexOf(tab).let { if (it < 0) tabs.size else it }, trail, libraryPage, settingsPage,
                            if (searching) Searching.Now else if (fromSearch != null) Searching.Before else Searching.No,
                        ),
                        contentKey = Place::key,
                        transitionSpec = { slideTowards(if (targetState.comesAfter(initialState)) 1 else -1) },
                        label = "screen",
                    ) { place ->
                        screens.SaveableStateProvider(place.key) {
                            val up = { settingsPage = place.settings?.above }
                            when (place.settings) {
                                SettingsPage.All -> AllSettingsScreen(
                                    appearance, behaviour, tabs, roots.size, ignored.size, playlistFolder, settings::changeBehaviour,
                                    { settingsPage = it }, up,
                                )
                                SettingsPage.Appearance -> AppearanceScreen(
                                    appearance,
                                    settings::change,
                                    LocalDetails.current,
                                    settings::changeDetails,
                                    onCustomColours = { settingsPage = SettingsPage.CustomColours },
                                    up,
                                )
                                SettingsPage.CustomColours -> CustomColoursScreen(appearance, settings::change, announce, up)
                                SettingsPage.BottomBar -> BottomBarScreen(
                                    tabs,
                                    onChange = {
                                        settings.changeTabs(it)
                                        // The one below these settings may be hidden now.
                                        if (tab !in settings.tabs.value) tab = settings.tabs.value.first()
                                    },
                                    up,
                                )
                                SettingsPage.MusicFolders -> MusicFoldersScreen(
                                    roots = roots,
                                    ignored = ignored,
                                    songCount = songs?.size ?: 0,
                                    scan = scan,
                                    onAdd = { picking = Picking.Music },
                                    onRemove = library::removeRoot,
                                    onIgnore = { picking = Picking.Ignored },
                                    onStopIgnoring = library::stopIgnoring,
                                    onRescan = library::rescan,
                                    onUp = up,
                                )
                                SettingsPage.PlaylistsAndBackup -> PlaylistsAndBackupScreen(
                                    folder = playlistFolder,
                                    onChoose = { picking = Picking.Playlists },
                                    onStop = { files.choose(null) },
                                    transfers = transfers,
                                    onUp = up,
                                )
                                null -> if (place.searching == Searching.Now) {
                                    SearchScreen(
                                        text = searchText,
                                        top = folders,
                                        artists = everyone,
                                        playingPath = behind.current?.song?.path,
                                        scan = scan,
                                        actions = actions,
                                        pins = pins,
                                        onOpenFolder = {
                                            goTo(Tab.Folders)
                                            openFolder = it.path
                                            fromSearch = it.path
                                        },
                                        onOpenInLibrary = {
                                            goTo(Tab.Library)
                                            openInLibrary = it
                                            fromSearch = it
                                        },
                                        onPlay = actions::playNow,
                                        onUp = { searching = false },
                                    )
                                } else {
                                    val openSettings = { settingsPage = SettingsPage.All }.takeIf { place.tab == settingsButton }
                                    when (place.tab) {
                                        Tab.Home -> if (pins != null) {
                                            HomeScreen(
                                                top = folders,
                                                pinned = remember(folders, pinned) {
                                                    pinned.mapNotNull { folders.pathTo(it)?.last() }
                                                },
                                                recent = recent,
                                                state = behind,
                                                queue = queue,
                                                scan = scan,
                                                actions = actions,
                                                pins = pins,
                                                onOpen = {
                                                    goTo(Tab.Folders)
                                                    openFolder = it.path
                                                    fromHome = it.path
                                                },
                                                onOpenAlbum = {
                                                    goTo(Tab.Library)
                                                    openInLibrary = LibraryPage.keyOf(it)
                                                    fromHome = openInLibrary
                                                },
                                                onOpenPlayer = ::openPlayer,
                                                onSettings = { settingsPage = SettingsPage.All },
                                                onSearch = ::openSearch,
                                            )
                                        }
                                        Tab.Folders -> FoldersScreen(
                                            trail = place.trail,
                                            playingPath = behind.current?.song?.path,
                                            sort = sort,
                                            scan = scan,
                                            actions = actions,
                                            pins = pins,
                                            onOpen = { openFolder = it.path },
                                            onSort = { sort = it },
                                            onSettings = openSettings,
                                            onSearch = ::openSearch,
                                        )
                                        Tab.Library -> LibraryScreen(
                                            page = place.libraryPage,
                                            section = section,
                                            onSection = { section = it },
                                            artists = everyone,
                                            playlists = myLists,
                                            playingPath = behind.current?.song?.path,
                                            scan = scan,
                                            sort = artistSort,
                                            onSort = { artistSort = it },
                                            actions = actions,
                                            playlistActions = playlistActions,
                                            onOpen = { openInLibrary = it },
                                            onSettings = openSettings,
                                            onSearch = ::openSearch,
                                        )
                                        Tab.Queue -> QueueScreen(behind, queue, announce, ::openPlayer, openSettings, (::openSearch).takeIf { searchOnQueue })
                                    }
                                }
                            }
                        }
                    }
                }
                val mini = behind.current != null && !behind.stopped && !sidePlayer
                // Beside the tabs, there is only a bar while it has something in it.
                val barColour = if (mini || !arrangement.sideTabs) MaterialTheme.colorScheme.bar else MaterialTheme.colorScheme.surface
                Column(
                    Modifier
                        .onSizeChanged { barsHeight.intValue = it.height }
                        .background(barColour)
                        .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Bottom))
                        .then(clearOfSides),
                ) {
                    // Kept while it slides away, when there may be no song any more.
                    val song = behind.current
                    var lastShown by remember { mutableStateOf(song) }
                    if (song != null) SideEffect { lastShown = song }
                    AnimatedVisibility(
                        mini,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        (song ?: lastShown)?.let { MiniPlayer(behind, it, queue, player, !player.covers, ::openPlayer, ::stop) }
                    }
                    AnimatedVisibility(
                        !arrangement.sideTabs && (settingsPage == null || settingsPage == SettingsPage.BottomBar),
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        TabBar(tabs, tab.takeUnless { searching }, ::choose)
                    }
                }
            }
            var lastBeside by remember { mutableStateOf(behind.current) }
            behind.current?.let { SideEffect { lastBeside = it } }
            AnimatedVisibility(sidePlayer, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
                (behind.current ?: lastBeside)?.let { shown ->
                    PushedAside(
                        sidePlayer,
                        ::stop,
                        Modifier
                            .width(arrangement.playerWidth ?: 360.dp)
                            .fillMaxHeight()
                            // The keyboard may cover it. Its buttons aren't needed while typing.
                            .consumeWindowInsets(WindowInsets.ime)
                            .consumeWindowInsets(bars.only(WindowInsetsSides.Start)),
                    ) {
                        NowPlaying(
                            behind, shown, sideQueue, sideLyrics, { sideLyrics = it }, beside = true,
                            Modifier.dragsQueue(sideQueue),
                        )
                    }
                }
            }
        }

        if (current != null && player.visible) {
            NowPlaying(
                playback, current, queueSheet, showLyrics, { showLyrics = it }, beside = false,
                Modifier.follows(player).dragsNowPlaying(player, queueSheet),
            )
            BackHandler(enabled = player.isOpen) {
                when {
                    queueSheet.isOpen -> queueSheet.close()
                    showLyrics -> showLyrics = false
                    else -> player.close()
                }
            }
        }
        Messages(snackbars, Modifier.align(Alignment.TopCenter).statusBarsPadding())
    }
}

/** A name is being asked for: for [playlist], or for a new one when that is null. */
private class Naming(val playlist: Playlist?)

private class Shelves(val artists: Artists, val recent: Recent)

/** What was on screen when the search was opened. */
private data class SearchedFrom(val tab: Tab, val folder: String?, val libraryPage: String?, val fromHome: String?) : Serializable

/** [Before] is for a page that was opened from the results. */
private enum class Searching { No, Now, Before }

/** What the part above the mini player shows. */
private class Place(
    val tab: Tab,
    val position: Int,
    val trail: List<Folder>,
    val libraryPage: LibraryPage,
    val settings: SettingsPage?,
    val searching: Searching,
) {
    val key: String
        get() = when {
            settings != null -> "settings ${settings.name}"
            searching == Searching.Now -> "search"
            tab == Tab.Folders -> trail.last().path ?: "top"
            tab == Tab.Library -> libraryPage.key ?: "library"
            else -> tab.name
        }

    fun comesAfter(other: Place) = when {
        settings != other.settings -> (settings?.depth ?: 0) > (other.settings?.depth ?: 0)
        Searching.Now == searching || Searching.Now == other.searching -> searching > other.searching
        tab != other.tab -> position > other.position
        tab == Tab.Library -> libraryPage.depth > other.libraryPage.depth
        else -> trail.size > other.trail.size
    }
}

/** A short slide in the direction of travel. Quick, because it happens all the time. */
fun slideTowards(direction: Int): ContentTransform =
    (slideInHorizontally(tween(300)) { direction * it / 6 } + fadeIn(tween(250, delayMillis = 50))) togetherWith
        (slideOutHorizontally(tween(300)) { -direction * it / 6 } + fadeOut(tween(150)))

/** Not drawn and not read out, but it keeps its place. */
private fun Modifier.hidden() = drawWithContent {}.clearAndSetSemantics {}

/** Ends where the keyboard begins. The keyboard first covers the bars below this, which are [below] high. */
@Composable
private fun Modifier.aboveKeyboard(below: () -> Int): Modifier {
    val keyboard = WindowInsets.ime
    return layout { measurable, constraints ->
        val covered = (keyboard.getBottom(this) - below()).coerceIn(0, constraints.maxHeight)
        val content = measurable.measure(constraints.copy(minHeight = 0, maxHeight = constraints.maxHeight - covered))
        layout(content.width, constraints.maxHeight) { content.place(0, 0) }
    }
}

/** The way down to [path]. When that folder has gone, the nearest one above it that is still there. */
fun trailTo(top: Folder, path: String?): List<Folder> {
    var target = path
    while (!target.isNullOrEmpty()) {
        top.pathTo(target)?.let { return it }
        target = target.substringBeforeLast('/', "")
    }
    return listOf(top)
}

/** Changes playlists and says so, with a way back. */
private class EditPlaylists(
    private val playlists: Playlists,
    private val files: PlaylistFiles,
    private val announce: Announce,
    private val insist: Announce,
    private val askFile: () -> Unit,
    private val askName: (Naming) -> Unit,
) : PlaylistActions {
    override val areFiles get() = files.folder.value != null
    override fun create() = askName(Naming(null))
    override fun import() = askFile()
    override fun rename(playlist: Playlist) = askName(Naming(playlist))
    // The only thing here that can't be done over by hand, so there is always a way back.
    override fun delete(playlist: Playlist) = insist("Deleted ${playlist.name}", playlists.delete(playlist.id))
    override fun remove(playlist: Playlist, song: Song) =
        announce("Removed from ${playlist.name}", playlists.remove(playlist.id, song))
    override fun move(playlist: Playlist, song: Song, above: Song?) = playlists.moveAfter(playlist.id, song, above)
}

/** Changes the queue or the liked songs and says so, with a way back. */
private class CrateActions(
    private val queue: PlayQueue,
    private val playlists: Playlists,
    private val liked: State<Set<String>>,
    private val announce: Announce,
    private val askPlaylist: (List<Song>) -> Unit,
) : SongActions {
    override fun isLiked(song: Song) = song.path in liked.value

    override fun toggleLiked(song: Song) {
        val wasLiked = isLiked(song)
        announce(if (wasLiked) "Removed from Liked songs" else "Added to Liked songs", playlists.toggleLiked(song))
    }

    override fun addToPlaylist(songs: List<Song>) = askPlaylist(songs)

    override fun play(songs: List<Song>, startAt: Int) = replace("Playing ${songs(songs.size)}") { queue.play(songs, startAt) }

    override fun shuffle(songs: List<Song>) = replace("Shuffling ${songs(songs.size)}") { queue.shuffle(songs) }

    fun playNow(song: Song) {
        val state = queue.state.value
        when {
            state?.current == null -> queue.play(listOf(song))
            state.current?.song?.path == song.path -> if (!state.playing) queue.togglePlaying()
            else -> announce("Playing ${song.title}", queue.playNow(song))
        }
    }

    /** Only worth a message when there was a queue to lose. */
    private fun replace(message: String, change: () -> Undo) {
        val hadQueue = queue.state.value?.entries?.isNotEmpty() == true
        val undo = change()
        if (hadQueue) announce(message, undo)
    }

    override fun add(songs: List<Song>) = announce(
        if (songs.size == 1) "Added to the queue" else "Added ${songs(songs.size)} to the queue",
        queue.add(songs),
    )

    override fun playNext(songs: List<Song>) = announce("Playing next", queue.playNext(songs))
}

/**
 * Can be pushed off the right edge of the screen, which stops the music like pushing the mini player down
 * does. The grip on the left also works beside the cover, where a swipe is for the song before.
 */
@Composable
private fun PushedAside(shown: Boolean, onStop: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    val pushed = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    // It comes back when stopping is undone before it has gone.
    LaunchedEffect(shown) { if (shown) pushed.animateTo(0f) }
    val colours = MaterialTheme.colorScheme
    var width by remember { mutableIntStateOf(0) }
    val sideways = Modifier.draggable(
        rememberDraggableState { amount ->
            scope.launch(start = CoroutineStart.UNDISPATCHED) { pushed.snapTo((pushed.value + amount).coerceAtLeast(0f)) }
        },
        Orientation.Horizontal,
        onDragStopped = { velocity ->
            val away = velocity > FLING || velocity > -FLING && pushed.value > width * 0.3f
            if (away) onStop()
            scope.launch { pushed.animateTo(if (away) width.toFloat() else 0f, initialVelocity = velocity) }
        },
    )
    Box(modifier.onSizeChanged { width = it.width }.graphicsLayer { translationX = pushed.value }.clipToBounds().then(sideways)) {
        content()
        // Shows where it ends when a song has no cover.
        Box(Modifier.width(1.dp).fillMaxHeight().background(colours.soft))
        Box(Modifier.width(20.dp).fillMaxHeight().then(sideways), Alignment.Center) {
            Box(Modifier.size(4.dp, 40.dp).background(colours.onSurface.copy(alpha = 0.4f), CircleShape))
        }
    }
}

@Composable
private fun MiniPlayer(
    state: QueueState,
    current: QueueEntry,
    queue: PlayQueue,
    player: Sheet,
    /** Nobody sees long titles move while now playing covers this. */
    onScreen: Boolean,
    onOpen: () -> Unit,
    onStop: () -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    val position by playedPosition(queue, current.id, everyMs = 500)
    // Up pulls now playing onto the screen, down pushes the mini player away and stops the music.
    val pushed = remember { Animatable(0f) }
    var opening by remember { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    val farEnough = with(LocalDensity.current) { 28.dp.toPx() }
    val upOrDown = Modifier.draggable(
        rememberDraggableState { amount ->
            val up = opening ?: (amount < 0).also { opening = it }
            if (up) {
                player.drag(amount)
            } else {
                scope.launch(start = CoroutineStart.UNDISPATCHED) { pushed.snapTo((pushed.value + amount).coerceAtLeast(0f)) }
            }
        },
        Orientation.Vertical,
        onDragStopped = { velocity ->
            if (opening == true) {
                player.letGo(velocity)
            } else if (velocity > FLING || velocity > -FLING && pushed.value > farEnough) {
                onStop()
            } else {
                scope.launch { pushed.animateTo(0f) }
            }
            opening = null
        },
    )
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                val played = if (current.song.durationMs > 0) position / current.song.durationMs.toFloat() else 0f
                drawRect(colours.primary, size = Size(size.width * played.coerceIn(0f, 1f), 2.dp.toPx()))
            }
            .clipToBounds()
            .clickable(onClickLabel = "Open now playing", onClick = onOpen)
            .then(upOrDown)
            .graphicsLayer {
                translationY = pushed.value
                alpha = 1 - (pushed.value / size.height).coerceIn(0f, 1f)
            }
            .padding(end = 8.dp, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SwipeThrough(state, current, queue, Modifier.weight(1f).clipToBounds()) { entry ->
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(entry.song.cover, 44.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    // The neighbours wait out of sight.
                    val scrolling = Modifier.scrollsWhenLong(onScreen && entry.id == current.id)
                    Text(
                        entry.song.title,
                        scrolling,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = scrollingOverflow,
                    )
                    entry.song.artist?.let {
                        Text(
                            it,
                            scrolling,
                            color = colours.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = scrollingOverflow,
                        )
                    }
                }
            }
        }
        BouncyButton(calm = true, onClick = queue::togglePlaying) { PlayPauseIcon(state.playing) }
        BouncyButton(onClick = queue::next) { Icon(painterResource(R.drawable.ic_skip_next), "Next song") }
    }
}
